package vn.antcontainer;

import android.content.Context;

import java.io.File;
import java.nio.file.Files;
import java.util.Locale;

/**
 * Per-region on-disk usage for the Settings "Dung lượng từng vùng" view.
 * A region's data lives in three roots (see DataBackupArchive.StorageLayout):
 * the BlackBox CE user dir, the DE user dir, and the emulated external dir.
 * Symlinks are not followed: shared game assets are linked into every region
 * and counting their targets per region would report the shared data once
 * per region (and a symlink cycle could loop the walk forever).
 */
final class RegionStorageStats {

    private RegionStorageStats() {
    }

    static long sizeBytes(Context context, int regionId) {
        DataBackupArchive.StorageLayout layout = DataBackupManager.buildStorageLayout(context);
        String id = String.valueOf(regionId);
        long total = 0L;
        total += dirSize(childOf(layout.bbUserRootDir(), id));
        total += dirSize(childOf(layout.bbUserDeRootDir(), id));
        total += dirSize(childOf(layout.bbExtEmulatedRootDir(), id));
        return total;
    }

    private static File childOf(File root, String name) {
        return root != null ? new File(root, name) : null;
    }

    static long dirSize(File dir) {
        if (dir == null || !dir.exists()) {
            return 0L;
        }
        try {
            if (Files.isSymbolicLink(dir.toPath())) {
                return 0L;
            }
        } catch (Throwable ignored) {
            // If the link check itself fails, fall through and treat it as a
            // plain file/dir; listFiles on a link still terminates because
            // children are checked individually.
        }
        if (dir.isFile()) {
            return dir.length();
        }
        long total = 0L;
        File[] children = dir.listFiles();
        if (children != null) {
            for (File child : children) {
                total += dirSize(child);
            }
        }
        return total;
    }

    static String formatSize(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024.0) {
            return String.format(Locale.US, "%.1f KB", kb);
        }
        double mb = kb / 1024.0;
        if (mb < 1024.0) {
            return String.format(Locale.US, "%.1f MB", mb);
        }
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }
}
