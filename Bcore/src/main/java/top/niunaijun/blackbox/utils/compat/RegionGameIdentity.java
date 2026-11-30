package top.niunaijun.blackbox.utils.compat;

import android.content.Context;
import top.niunaijun.blackbox.utils.Slog;
import android.content.SharedPreferences;
import android.os.Bundle;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.UUID;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;

/**
 * A persistent, game-only identity for device-keyed login caches in virtual
 * regions.
 */
public final class RegionGameIdentity {
    private static volatile String identity;
    private static volatile int regionId = -1;
    private static volatile boolean newIdentity;

    private RegionGameIdentity() {
    }

    public static void prepare(Context context, String pkg, int region) {
        if (!applies(pkg, region))
            return;
        // Preferences are process-cached. Serialize the initial read AND commit
        // across the game and its push process, before either loads this store.
        String saved;
        boolean created;
        try (RandomAccessFile file = new RandomAccessFile(new File(context.getFilesDir(),
                ".ant-region-identity.lock"), "rw");
                FileLock lock = acquireLock(file)) {
            SharedPreferences prefs = context.getSharedPreferences("ant_container_identity", Context.MODE_PRIVATE);
            saved = prefs.getString("android_id", null);
            created = saved == null || !saved.matches("[0-9a-f]{16}");
            if (created) {
                saved = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
                if (!prefs.edit().putString("android_id", saved).commit()) {
                    throw new IllegalStateException("Cannot persist region game identity");
                }
            }
        } catch (IOException error) {
            throw new IllegalStateException("Cannot lock region game identity", error);
        }
        identity = saved;
        regionId = region;
        newIdentity = created;
        // A host/bootstrap read may already have cached the physical ID in this
        // process. Clear only the Secure settings value cache, never device settings.
        try {
            Field f = Class.forName("android.provider.Settings$Secure").getDeclaredField("sNameValueCache");
            f.setAccessible(true);
            Object cache = f.get(null);
            if (cache != null) {
                Field values = cache.getClass().getDeclaredField("mValues");
                values.setAccessible(true);
                synchronized (cache) {
                    Object map = values.get(cache);
                    if (map instanceof Map)
                        ((Map<?, ?>) map).clear();
                }
            }
        } catch (ReflectiveOperationException | RuntimeException error) {
            // The caller verifies Settings.Secure actually returns the scoped ID;
            // otherwise it keeps the safe local-login fallback enabled.
            Slog.d("RegionGameIdentity", "Scoped cache reset skipped: " + error.getMessage());
        }
    }

    private static FileLock acquireLock(RandomAccessFile file) throws IOException {
        long deadline = System.nanoTime() + 2_000_000_000L;
        do {
            try {
                FileLock lock = file.getChannel().tryLock();
                if (lock != null)
                    return lock;
            } catch (OverlappingFileLockException busy) {
                // Another thread in this process is preparing the same region.
                Slog.d("RegionGameIdentity", "Region identity lock busy: " + busy.getMessage());
            }
            try {
                Thread.sleep(10);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("Region identity lock interrupted", interrupted);
            }
        } while (System.nanoTime() < deadline);
        throw new IOException("Region identity lock timed out");
    }

    public static boolean applies(String pkg, int region) {
        return region > 0 && "com.global.antgameru".equals(pkg);
    }

    public static boolean matches(String pkg, int region, String actual) {
        return applies(pkg, region) && regionId == region && identity != null && identity.equals(actual);
    }

    public static boolean isNewIdentity() {
        return newIdentity;
    }

    /**
     * Recognize the Settings provider call, never writes, queries, or other keys.
     */
    public static Bundle intercept(String pkg, int region, String method, Object[] args) {
        if (!applies(pkg, region) || regionId != region || identity == null
                || !"call".equals(method) || args == null)
            return null;
        for (int i = 0; i + 1 < args.length; i++) {
            if ("GET_secure".equals(args[i]) && "android_id".equals(args[i + 1])) {
                Bundle result = new Bundle();
                result.putString("value", identity);
                return result;
            }
        }
        return null;
    }
}
