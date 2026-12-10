package vn.antcontainer;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.entity.am.RunningAppProcessInfo;
import top.niunaijun.blackbox.fake.frameworks.BUserManager;

import vn.antcontainer.virtualdisplay.VirtualDisplayManager;

/**
 * The phone side of the relay's host link: a long-poll the app keeps open
 * so the web can drive this phone's regions. Commands are "open region N"
 * (a buyer holding a customer key, or the operator from /admin) and
 * "close region N" (the operator), executed through the app's normal
 * launch/close paths; once an opened region's display registers,
 * auto-share brings its standing session up by itself. The poll body
 * doubles as a region-state report — every region, its name, and whether
 * its display is open — which the admin page renders as the region board.
 * Runs only while Web Control is configured (saved server address +
 * publisher key), in the main process.
 */
final class WebControlHostLink {
    private static boolean installed;
    // Regions whose live sessions currently have view-only watchers, as
    // last reported by the host poll; WebControlSession checks this before
    // spending cycles on preview snapshots.
    private static final java.util.Set<Integer> watchRegions = new java.util.HashSet<>();

    // Handover wipes: when a machine passes to a different customer
    // key, the relay orders a wipe of the region's game data so the
    // next buyer gets a fresh machine. Both sets persist across app
    // restarts — a wipe must never be lost, and a completed wipe must
    // keep being acknowledged until a poll confirms the relay got it.
    private static final String WIPE_PREFS = "webcontrol_wipe";
    private static final String KEY_PENDING_WIPES = "pending";
    private static final String KEY_WIPED_ACK = "wiped_ack";
    private static final Object wipeLock = new Object();

    /** Last wipe attempt per region (guarded by wipeLock); drives
     * the round-robin in drainWipes so one stuck region cannot
     * starve the rest of the queue. */
    private static final java.util.Map<Integer, Long> wipeAttempts = new java.util.HashMap<>();
    private static boolean wipeWorkerRunning;

    private WebControlHostLink() {}

    static boolean isWatchWanted(int regionId) {
        synchronized (watchRegions) {
            return watchRegions.contains(regionId);
        }
    }

    static synchronized void install(Context appContext) {
        if (installed) return;
        installed = true;
        Thread thread = new Thread(() -> runLoop(appContext), "WebControlHostLink");
        thread.setDaemon(true);
        thread.start();
    }

    private static void runLoop(Context appContext) {
        int backoffSeconds = 5;
        while (true) {
            AutoBackupManager.maybeRun(appContext);
            AutoLogUpload.maybeRun(appContext);
            maybeRunWipes(appContext);
            SharedPreferences prefs = appContext.getSharedPreferences(
                    WebControlDialog.PREFS, Context.MODE_PRIVATE);
            String address = prefs.getString(WebControlDialog.LAST_SERVER, "");
            String publisherKey = prefs.getString(WebControlDialog.PUBLISHER_KEY, "");
            if (address == null || address.trim().isEmpty()
                    || publisherKey == null || publisherKey.trim().isEmpty()) {
                if (!sleepSeconds(30)) return; // Web Control not configured yet.
                continue;
            }
            try {
                long pollStartMs = System.currentTimeMillis();
                // Read per poll pass: a host ID saved in the dialog
                // takes effect on the very next poll, no restart.
                String hostId = WebControlDialog.hostId(prefs);
                int status = pollOnce(appContext, address.trim(), publisherKey.trim(), hostId);
                if (status == 200 || status == 204) {
                    backoffSeconds = 5;
                    // The server holds a poll ~25 s, so an instant answer
                    // means a proxy/tunnel short-circuited it; without a
                    // floor the loop would spin at full speed, draining
                    // the battery and hammering the relay.
                    long elapsedMs = System.currentTimeMillis() - pollStartMs;
                    if (elapsedMs < 2_000L && !sleepMillis(2_000L - elapsedMs)) return;
                    continue; // A poll answered: re-poll immediately.
                }
                if (status == 401) {
                    LaunchDiagnostics.record("WebControl: host link publisher key rejected");
                    if (!sleepSeconds(120)) return;
                    continue;
                }
                if (!sleepSeconds(backoffSeconds)) return;
                backoffSeconds = Math.min(60, backoffSeconds * 2);
            } catch (Exception error) {
                LaunchDiagnostics.record("WebControl: host link poll failed: " + error.getMessage());
                if (!sleepSeconds(backoffSeconds)) return;
                backoffSeconds = Math.min(60, backoffSeconds * 2);
            }
        }
    }

    private static boolean sleepMillis(long millis) {
        try {
            Thread.sleep(millis);
            return true;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static boolean sleepSeconds(int seconds) {
        try {
            Thread.sleep(seconds * 1000L);
            return true;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static int pollOnce(Context appContext, String address, String publisherKey, String hostId)
            throws Exception {
        String base = address.endsWith("/") ? address.substring(0, address.length() - 1) : address;
        HttpURLConnection connection =
                (HttpURLConnection) new URL(base + "/api/host/poll").openConnection();
        try {
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(10_000);
            // The server holds a poll for 25 s; the read timeout must clear it.
            connection.setReadTimeout(45_000);
            connection.setRequestProperty("Authorization", "Bearer " + publisherKey);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setDoOutput(true);
            java.util.List<Integer> sentAcks;
            synchronized (wipeLock) {
                sentAcks = new java.util.ArrayList<>(loadWipeRegions(appContext, KEY_WIPED_ACK));
            }
            try (OutputStream out = connection.getOutputStream()) {
                out.write(stateReport(appContext, sentAcks, hostId).getBytes(StandardCharsets.UTF_8));
            }
            int status = connection.getResponseCode();
            // Any answered poll proves the relay received this report,
            // so the wipe acknowledgements it carried can retire. (On
            // an error status the relay may never have read the body;
            // the acks stay and ride the next poll.)
            if (status == 200 || status == 204) clearWipedAcks(appContext, sentAcks);
            if (status != 200) return status;
            String body;
            try (InputStream in = connection.getInputStream()) {
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                byte[] chunk = new byte[4096];
                int read;
                while ((read = in.read(chunk)) != -1) {
                    buffer.write(chunk, 0, read);
                    if (buffer.size() > 64 * 1024) break;
                }
                body = buffer.toString(StandardCharsets.UTF_8.name());
            }
            JSONObject payload = new JSONObject(body);
            JSONArray regions = payload.optJSONArray("openRegions");
            if (regions != null) {
                for (int i = 0; i < regions.length(); i++) {
                    openRegion(appContext, regions.optInt(i));
                }
            }
            JSONArray closing = payload.optJSONArray("closeRegions");
            if (closing != null) {
                for (int i = 0; i < closing.length(); i++) {
                    closeRegion(appContext, closing.optInt(i));
                }
            }
            JSONArray watched = payload.optJSONArray("watchRegions");
            if (watched != null) {
                synchronized (watchRegions) {
                    watchRegions.clear();
                    for (int i = 0; i < watched.length(); i++) {
                        watchRegions.add(watched.optInt(i));
                    }
                }
            }
            JSONArray cancels = payload.optJSONArray("cancelWipeRegions");
            if (cancels != null && cancels.length() > 0) {
                synchronized (wipeLock) {
                    java.util.Set<Integer> pending = loadWipeRegions(appContext, KEY_PENDING_WIPES);
                    boolean changed = false;
                    for (int i = 0; i < cancels.length(); i++) {
                        int regionId = cancels.optInt(i);
                        if (regionId > 0 && pending.remove(regionId)) {
                            changed = true;
                            LaunchDiagnostics.record(
                                    "WebControl: wipe cancelled by server region=" + regionId);
                        }
                    }
                    if (changed) saveWipeRegions(appContext, KEY_PENDING_WIPES, pending);
                }
            }
            JSONArray wiping = payload.optJSONArray("wipeRegions");
            if (wiping != null) {
                boolean added = false;
                synchronized (wipeLock) {
                    java.util.Set<Integer> pending = loadWipeRegions(appContext, KEY_PENDING_WIPES);
                    java.util.Set<Integer> acked = loadWipeRegions(appContext, KEY_WIPED_ACK);
                    for (int i = 0; i < wiping.length(); i++) {
                        int regionId = wiping.optInt(i);
                        // A region already wiped and awaiting ack is
                        // done, not a new wipe: the relay re-sends the
                        // command when its ack was lost, and wiping
                        // again could erase the new buyer's fresh
                        // start if they already got in.
                        if (regionId > 0 && !acked.contains(regionId) && pending.add(regionId)) {
                            added = true;
                        }
                    }
                    if (added) saveWipeRegions(appContext, KEY_PENDING_WIPES, pending);
                }
                if (added) maybeRunWipes(appContext);
            }
            return status;
        } finally {
            connection.disconnect();
        }
    }

    /** The region-state report sent with every poll: this phone's host
     * ID, all regions it has (each with its name and whether its
     * display is open), plus the handover wipes completed since the
     * relay last heard. Region numbers are this device's own — the
     * relay namespaces them under the host ID. */
    private static String stateReport(Context appContext, java.util.List<Integer> wipedAcks, String hostId) {
        try {
            java.util.Set<Integer> open = new java.util.HashSet<>(
                    VirtualDisplayManager.getActiveRegionIds());
            JSONArray regions = new JSONArray();
            for (int regionId : FloatingBubbleManager.getAllCreatedRegions(appContext)) {
                JSONObject entry = new JSONObject();
                entry.put("id", regionId);
                String name = FloatingBubbleManager.getRegionName(appContext, regionId, null);
                if (name != null && !name.trim().isEmpty()) entry.put("name", name);
                entry.put("open", open.contains(regionId));
                regions.put(entry);
            }
            JSONObject body = new JSONObject();
            body.put("hostId", hostId);
            body.put("regions", regions);
            if (wipedAcks != null && !wipedAcks.isEmpty()) {
                JSONArray wiped = new JSONArray();
                for (int regionId : wipedAcks) wiped.put(regionId);
                body.put("wipedRegions", wiped);
            }
            return body.toString();
        } catch (Exception error) {
            return "{}"; // A failed report must not break the poll itself.
        }
    }

    static void closeRegion(Context appContext, int regionId) {
        if (regionId <= 0) return;
        if (!VirtualDisplayManager.hasSession(regionId)) return; // Already closed.
        if (DataBackupManager.areRegionsSuspended()) {
            LaunchDiagnostics.record(
                    "WebControl: remote close skipped during backup, region=" + regionId);
            return;
        }
        LaunchDiagnostics.record("WebControl: remote close region=" + regionId);
        // The close runs on the main thread, like the floating menu's own
        // close. It must go through closeSingleWindow with the region's
        // real window entry: the broadcast entry point (closeRequested-
        // Window) rejects any request whose task id is not the running
        // window's, so a placeholder id silently closes nothing.
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            FloatingBubbleManager.WindowEntry target = null;
            for (FloatingBubbleManager.WindowEntry entry
                    : RegionSessionCoordinator.getRunningWindowsSnapshot()) {
                if (entry.regionId == regionId) {
                    target = entry;
                    break;
                }
            }
            if (target == null) {
                SharedPreferences prefs = appContext.getSharedPreferences(
                        "regions_v1", Context.MODE_PRIVATE);
                target = new FloatingBubbleManager.WindowEntry(regionId, -1,
                        RegionGame.get(prefs, regionId),
                        FloatingBubbleManager.getRegionName(appContext, regionId, null), false);
            }
            FloatingBubbleManager.closeSingleWindow(appContext, target);
        });
    }

    static void openRegion(Context appContext, int regionId) {
        if (regionId <= 0) return;
        if (VirtualDisplayManager.hasSession(regionId)) return; // Already open.
        if (DataBackupManager.areRegionsSuspended()) {
            LaunchDiagnostics.record(
                    "WebControl: remote open skipped during backup, region=" + regionId);
            return;
        }
        LaunchDiagnostics.record("WebControl: remote open region=" + regionId);
        // Open through the same path as a manual bubble tap
        // (RegionSessionCoordinator.openTargetRegion) instead of
        // firing a MainActivity launch Intent. The Intent path routes
        // through MainActivity.doOpenRegion, whose SharedGameStartup
        // gate refuses to open a region while another region already
        // runs the same game ("Tài nguyên dùng chung chưa sẵn sàng"),
        // so a remote open never landed while region 1 was running.
        // The manual path has no such gate. Runs on the main thread,
        // like the floating menu's own open and like closeRegion below.
        // (The one-shot MainActivity launch token is not needed here:
        // it only guards the exported Activity against Intents from
        // other apps; this call is in-process, and the relay already
        // authenticated the command with the admin/customer key.)
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            try {
                RegionSessionCoordinator.openTargetRegion(appContext, regionId);
            } catch (Exception error) {
                LaunchDiagnostics.record("WebControl: remote open failed region=" + regionId
                        + ": " + error.getMessage());
            }
        });
    }

    private static java.util.Set<Integer> loadWipeRegions(Context appContext, String key) {
        SharedPreferences prefs = appContext.getSharedPreferences(WIPE_PREFS, Context.MODE_PRIVATE);
        java.util.Set<String> raw = prefs.getStringSet(key, java.util.Collections.emptySet());
        java.util.Set<Integer> out = new java.util.HashSet<>();
        if (raw != null) {
            for (String value : raw) {
                try {
                    out.add(Integer.parseInt(value));
                } catch (NumberFormatException ignored) {
                    // A corrupt entry must not wedge the wipe queue.
                }
            }
        }
        return out;
    }

    private static void saveWipeRegions(Context appContext, String key,
                                         java.util.Set<Integer> regions) {
        java.util.Set<String> raw = new java.util.HashSet<>();
        for (int regionId : regions) raw.add(String.valueOf(regionId));
        appContext.getSharedPreferences(WIPE_PREFS, Context.MODE_PRIVATE)
                .edit().putStringSet(key, raw).apply();
    }

    private static void clearWipedAcks(Context appContext, java.util.List<Integer> sent) {
        if (sent == null || sent.isEmpty()) return;
        synchronized (wipeLock) {
            java.util.Set<Integer> acked = loadWipeRegions(appContext, KEY_WIPED_ACK);
            if (acked.removeAll(sent)) {
                saveWipeRegions(appContext, KEY_WIPED_ACK, acked);
            }
        }
    }

    /** Starts the wipe worker when wipe commands are waiting. Called
     * from the poll loop (so persisted wipes resume after a restart)
     * and whenever a new command lands. */
    static void maybeRunWipes(Context appContext) {
        synchronized (wipeLock) {
            if (wipeWorkerRunning) return;
            if (loadWipeRegions(appContext, KEY_PENDING_WIPES).isEmpty()) return;
            wipeWorkerRunning = true;
        }
        Thread thread = new Thread(() -> {
            try {
                drainWipes(appContext);
            } finally {
                synchronized (wipeLock) {
                    wipeWorkerRunning = false;
                }
            }
        }, "WebControlWipe");
        thread.setDaemon(true);
        thread.start();
    }

    private static void drainWipes(Context appContext) {
        while (true) {
            java.util.Set<Integer> pending;
            synchronized (wipeLock) {
                pending = loadWipeRegions(appContext, KEY_PENDING_WIPES);
            }
            if (pending.isEmpty()) return;
            if (DataBackupManager.areRegionsSuspended()) {
                // A backup owns the regions right now; the wipe waits
                // rather than racing it (the relay keeps the claim
                // gated meanwhile).
                if (!sleepSeconds(15)) return;
                continue;
            }
            // Round-robin by oldest attempt: a region whose display
            // refuses to close used to sit at the head of the set
            // and starve every other region's wipe forever. It now
            // cools down while the others proceed.
            int regionId = -1;
            long oldest = Long.MAX_VALUE;
            synchronized (wipeLock) {
                for (int candidate : pending) {
                    long last = wipeAttempts.getOrDefault(candidate, 0L);
                    if (last < oldest) {
                        oldest = last;
                        regionId = candidate;
                    }
                }
            }
            if (System.currentTimeMillis() - oldest < 20_000L) {
                // Every pending region failed within the cooldown;
                // back off like before.
                if (!sleepSeconds(20)) return;
                continue;
            }
            if (wipeRegion(appContext, regionId)) {
                synchronized (wipeLock) {
                    wipeAttempts.remove(regionId);
                    java.util.Set<Integer> left = loadWipeRegions(appContext, KEY_PENDING_WIPES);
                    left.remove(regionId);
                    saveWipeRegions(appContext, KEY_PENDING_WIPES, left);
                    java.util.Set<Integer> acked = loadWipeRegions(appContext, KEY_WIPED_ACK);
                    acked.add(regionId);
                    saveWipeRegions(appContext, KEY_WIPED_ACK, acked);
                }
                LaunchDiagnostics.record("WebControl: handover wipe done region=" + regionId);
            } else {
                // Stamp the attempt and move on to the next region;
                // this one is retried after its cooldown.
                synchronized (wipeLock) {
                    wipeAttempts.put(regionId, System.currentTimeMillis());
                }
                if (!sleepSeconds(2)) return;
            }
        }
    }

    /** Resets one region to a fresh machine: close it, stop its game,
     * delete the BlackBox user (all of the region's app data with it)
     * and recreate the empty user, mirroring the region-delete flow
     * minus removing the region itself. */
    private static boolean wipeRegion(Context appContext, int regionId) {
        try {
            if (VirtualDisplayManager.hasSession(regionId)) {
                closeRegion(appContext, regionId);
            }
            long deadline = System.currentTimeMillis() + 120_000L;
            while (VirtualDisplayManager.hasSession(regionId)) {
                if (System.currentTimeMillis() > deadline) {
                    LaunchDiagnostics.record(
                            "WebControl: wipe waits, region still open region=" + regionId);
                    return false;
                }
                if (!sleepSeconds(2)) return false;
            }
            SharedPreferences regionPrefs = appContext.getSharedPreferences(
                    "regions_v1", Context.MODE_PRIVATE);
            String packageName = RegionGame.get(regionPrefs, regionId);
            if (packageName != null && !packageName.isEmpty()) {
                BlackBoxCore.get().stopPackage(packageName, regionId);
                long processDeadline = System.currentTimeMillis() + 30_000L;
                while (isGameRunning(packageName, regionId)
                        && System.currentTimeMillis() < processDeadline) {
                    if (!sleepSeconds(1)) return false;
                }
                if (!isGameRunningAnywhere(appContext, packageName)) {
                    // Preserve the shared game bundles before the
                    // region's data goes, exactly like region deletion.
                    BEnvironment.migrateRegionAssets(packageName, regionId);
                }
            }
            synchronized (wipeLock) {
                if (!loadWipeRegions(appContext, KEY_PENDING_WIPES).contains(regionId)) {
                    // Cancelled at the last moment (the key was
                    // renewed in time): the data stays. Reporting
                    // success is safe — the relay ignores an ack for
                    // a wipe it no longer holds pending.
                    LaunchDiagnostics.record(
                            "WebControl: wipe aborted, cancelled region=" + regionId);
                    return true;
                }
            }
            BUserManager.get().deleteUserChecked(regionId);
            if (BlackBoxCore.get().createUser(regionId) == null) {
                LaunchDiagnostics.record(
                        "WebControl: wipe could not recreate region=" + regionId);
                return false;
            }
            try {
                RegionGoogleServices.prepare(regionId);
            } catch (Throwable error) {
                // Mirrors region creation: a Google-services hiccup
                // must not fail the reset itself.
                LaunchDiagnostics.record("WebControl: wipe Google prepare region="
                        + regionId + ": " + error.getMessage());
            }
            return true;
        } catch (Throwable error) {
            LaunchDiagnostics.record("WebControl: handover wipe failed region="
                    + regionId + ": " + error);
            return false;
        }
    }

    private static boolean isGameRunning(String packageName, int regionId) {
        try {
            RunningAppProcessInfo processes =
                    BlackBoxCore.getBActivityManager().getRunningAppProcesses(packageName, regionId);
            // A failed query reads as "still running": never wipe
            // under a guest that might be alive.
            return processes == null || processes.mAppProcessInfoList == null
                    || !processes.mAppProcessInfoList.isEmpty();
        } catch (Throwable error) {
            return true;
        }
    }

    private static boolean isGameRunningAnywhere(Context appContext, String packageName) {
        for (int regionId : FloatingBubbleManager.getAllCreatedRegions(appContext)) {
            if (isGameRunning(packageName, regionId)) return true;
        }
        return false;
    }
}
