package vn.antcontainer;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

import vn.antcontainer.virtualdisplay.VirtualDisplayManager;

/**
 * Scheduled full backups for the Settings "Tự động sao lưu định kỳ" toggle.
 * A run only starts when the backup is due AND no region is open: a full
 * export suspends live regions, and an unattended backup must never close a
 * game a customer is playing. When regions are busy the run is simply
 * deferred to the next check. Finished archives are moved next to the
 * manual fallback backups under an "auto" subfolder, keeping the newest
 * {@link #KEEP_AUTO_BACKUPS}; each file is verified by the export path
 * itself before it lands there.
 */
final class AutoBackupManager {

    static final String PREFS = "auto_backup";
    static final String KEY_ENABLED = "enabled";
    static final String KEY_INTERVAL_DAYS = "interval_days";
    static final String KEY_LAST_ATTEMPT_MS = "last_attempt_ms";
    static final String KEY_LAST_RESULT = "last_result";

    static final int INTERVAL_DAILY = 1;
    static final int INTERVAL_WEEKLY = 7;
    private static final int KEEP_AUTO_BACKUPS = 3;

    private static final AtomicBoolean sRunning = new AtomicBoolean(false);

    private AutoBackupManager() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean isEnabled(Context context) {
        return prefs(context).getBoolean(KEY_ENABLED, false);
    }

    static void setEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    static int intervalDays(Context context) {
        return prefs(context).getInt(KEY_INTERVAL_DAYS, INTERVAL_DAILY) == INTERVAL_WEEKLY
                ? INTERVAL_WEEKLY : INTERVAL_DAILY;
    }

    static void setIntervalDays(Context context, int days) {
        prefs(context).edit().putInt(KEY_INTERVAL_DAYS,
                days == INTERVAL_WEEKLY ? INTERVAL_WEEKLY : INTERVAL_DAILY).apply();
    }

    static long lastAttemptMs(Context context) {
        return prefs(context).getLong(KEY_LAST_ATTEMPT_MS, 0L);
    }

    static String lastResult(Context context) {
        return prefs(context).getString(KEY_LAST_RESULT, "");
    }

    static String intervalLabel(int days) {
        return days == INTERVAL_WEEKLY ? "Mỗi tuần" : "Mỗi ngày";
    }

    /**
     * Cheap gate, safe to call often (the Web Control host-link loop calls it
     * every iteration): does nothing unless a backup is enabled, due, and
     * every region is closed.
     */
    static void maybeRun(Context context) {
        Context appCtx = context.getApplicationContext();
        if (!isEnabled(appCtx)) {
            return;
        }
        long now = System.currentTimeMillis();
        long intervalMs = intervalDays(appCtx) * 24L * 60L * 60L * 1000L;
        if (now - lastAttemptMs(appCtx) < intervalMs) {
            return;
        }
        if (DataBackupManager.areRegionsSuspended()
                || DataBackupManager.isBackupOperationActive()) {
            return; // A manual export/restore owns the data right now.
        }
        try {
            if (!VirtualDisplayManager.getActiveRegionIds().isEmpty()) {
                return; // Regions are live; defer instead of disturbing them.
            }
        } catch (Throwable ignored) {
            return;
        }
        if (!sRunning.compareAndSet(false, true)) {
            return;
        }
        prefs(appCtx).edit().putLong(KEY_LAST_ATTEMPT_MS, now).apply();
        LaunchDiagnostics.runBackground("auto-backup", () -> {
            try {
                runNow(appCtx);
            } finally {
                sRunning.set(false);
            }
        });
    }

    private static void runNow(Context appCtx) {
        // Re-verify the world immediately before exporting: a region may
        // have been opened, or a manual operation started, since the
        // gate in maybeRun passed. A full export force-stops regions, so
        // starting one now would break the never-disturb promise.
        try {
            if (DataBackupManager.areRegionsSuspended()
                    || DataBackupManager.isBackupOperationActive()
                    || !VirtualDisplayManager.getActiveRegionIds().isEmpty()) {
                LaunchDiagnostics.record("Auto backup deferred: conditions changed before run");
                return;
            }
        } catch (Throwable ignored) {
            return;
        }
        try {
            DataBackupArchive.ExportResult[] out = new DataBackupArchive.ExportResult[1];
            File produced = DataBackupManager.exportToFallbackFile(
                    appCtx, DataBackupArchive.SCOPE_FULL, null, out);
            File autoDir = new File(produced.getParentFile(), "auto");
            if (!autoDir.isDirectory() && !autoDir.mkdirs() && !autoDir.isDirectory()) {
                throw new IllegalStateException("Không tạo được thư mục sao lưu tự động");
            }
            File target = new File(autoDir, "auto_" + produced.getName());
            Files.move(produced.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            prune(autoDir);
            String result = "Thành công · " + RegionStorageStats.formatSize(target.length())
                    + " · giữ " + KEEP_AUTO_BACKUPS + " bản gần nhất";
            prefs(appCtx).edit().putString(KEY_LAST_RESULT, result).apply();
            LaunchDiagnostics.record("Auto backup completed: " + target.getName()
                    + " (" + target.length() + " bytes)");
        } catch (Throwable error) {
            String result = "Lỗi: " + error.getClass().getSimpleName()
                    + (error.getMessage() != null ? " — " + error.getMessage() : "");
            prefs(appCtx).edit().putString(KEY_LAST_RESULT, result).apply();
            LaunchDiagnostics.record("Auto backup failed: " + result);
        }
    }

    private static void prune(File autoDir) {
        File[] files = autoDir.listFiles((dir, name) -> name.startsWith("auto_"));
        if (files == null || files.length <= KEEP_AUTO_BACKUPS) {
            return;
        }
        Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (int i = KEEP_AUTO_BACKUPS; i < files.length; i++) {
            files[i].delete();
        }
    }
}
