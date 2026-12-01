package vn.antcontainer;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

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
    // MainActivity.EXTRA_LAUNCH_REGION (private to the activity).
    private static final String EXTRA_LAUNCH_REGION = "launch_region";
    private static boolean installed;
    // Regions whose live sessions currently have view-only watchers, as
    // last reported by the host poll; WebControlSession checks this before
    // spending cycles on preview snapshots.
    private static final java.util.Set<Integer> watchRegions = new java.util.HashSet<>();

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
                int status = pollOnce(appContext, address.trim(), publisherKey.trim());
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

    private static int pollOnce(Context appContext, String address, String publisherKey)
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
            try (OutputStream out = connection.getOutputStream()) {
                out.write(stateReport(appContext).getBytes(StandardCharsets.UTF_8));
            }
            int status = connection.getResponseCode();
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
            return status;
        } finally {
            connection.disconnect();
        }
    }

    /** The region-state report sent with every poll: all regions this
     * phone has, each with its name and whether its display is open. */
    private static String stateReport(Context appContext) {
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
            body.put("regions", regions);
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
        Intent intent = new Intent(appContext, MainActivity.class);
        intent.putExtra(EXTRA_LAUNCH_REGION, regionId);
        // Regions opened from the web open in windowed mode: the launch
        // extra routes the region to a floating window instead of a
        // fullscreen takeover, and the activity steps back so the
        // window is what the phone shows.
        intent.putExtra("launch_windowed", true);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            appContext.startActivity(intent);
        } catch (Exception error) {
            LaunchDiagnostics.record("WebControl: remote open failed region=" + regionId
                    + ": " + error.getMessage());
        }
    }
}
