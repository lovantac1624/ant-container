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

    /**
     * Deletes the contents of every cache / code_cache directory inside the
     * region's three roots and returns the freed bytes. Game data and account
     * data are never touched; caches are recreated by the apps on next use.
     * Symlinked directories are never entered, so the shared game assets
     * linked into the region cannot be wiped through one region.
     */
    static long cleanCacheBytes(Context context, int regionId) {
        // Defense in depth: callers already refuse running regions, but
        // the delete itself must never race a live game or a backup.
        if (DataBackupManager.areRegionsSuspended()
                || vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow.isRunning(regionId)) {
            return 0L;
        }
        DataBackupArchive.StorageLayout layout = DataBackupManager.buildStorageLayout(context);
        String id = String.valueOf(regionId);
        long freed = 0L;
        freed += cleanCacheIn(childOf(layout.bbUserRootDir(), id));
        freed += cleanCacheIn(childOf(layout.bbUserDeRootDir(), id));
        freed += cleanCacheIn(childOf(layout.bbExtEmulatedRootDir(), id));
        return freed;
    }

    private static long cleanCacheIn(File dir) {
        if (dir == null || !dir.isDirectory() || isSymlink(dir)) {
            return 0L;
        }
        File[] children = dir.listFiles();
        if (children == null) {
            return 0L;
        }
        long freed = 0L;
        for (File child : children) {
            if (!child.isDirectory() || isSymlink(child)) {
                continue;
            }
            String name = child.getName();
            if (name.equals("cache") || name.equals("code_cache")) {
                freed += deleteContents(child);
            } else {
                freed += cleanCacheIn(child);
            }
        }
        return freed;
    }

    private static long deleteContents(File dir) {
        File[] children = dir.listFiles();
        if (children == null) {
            return 0L;
        }
        long freed = 0L;
        for (File child : children) {
            if (isSymlink(child)) {
                continue;
            }
            if (child.isDirectory()) {
                freed += deleteContents(child);
                child.delete();
            } else if (child.isFile()) {
                long len = child.length();
                if (child.delete()) {
                    freed += len;
                }
            }
        }
        return freed;
    }

    static boolean isSymlink(File file) {
        try {
            return Files.isSymbolicLink(file.toPath());
        } catch (Throwable ignored) {
            return false;
        }
    }

    static long dirSize(File dir) {
        if (dir == null || !dir.exists()) {
            return 0L;
        }
        if (isSymlink(dir)) {
            return 0L;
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
