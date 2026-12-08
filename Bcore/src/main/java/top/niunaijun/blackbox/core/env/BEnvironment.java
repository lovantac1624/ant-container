package top.niunaijun.blackbox.core.env;

import java.io.DataInputStream;
import top.niunaijun.blackbox.utils.Slog;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Pattern;

import android.system.ErrnoException;
import android.system.Os;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.compat.GamePackages;

public class BEnvironment {
    private static final File sVirtualRoot = new File(BlackBoxCore.getContext().getCacheDir().getParent(), "blackbox");
    private static final File sExternalVirtualRoot = BlackBoxCore.getContext().getExternalFilesDir("blackbox");

    private static final Pattern OBB_NAME = Pattern
            .compile("(main|patch)\\.[0-9]+\\.(" + Pattern.quote(GamePackages.REGIONAL)
                    + "|" + Pattern.quote(GamePackages.GLOBAL) + ")\\.obb");

    private static boolean isSharedAssetsPackage(String packageName) {
        return GamePackages.isAntLegion(packageName);
    }

    public static File JUNIT_JAR = new File(getCacheDir(), "junit.apk");
    public static File EMPTY_JAR = new File(getCacheDir(), "empty.apk");

    public static void load() {
        FileUtils.mkdirs(sVirtualRoot);
        FileUtils.mkdirs(sExternalVirtualRoot);
        FileUtils.mkdirs(getSystemDir());
        FileUtils.mkdirs(getCacheDir());
        FileUtils.mkdirs(getProcDir());
    }

    public static File getVirtualRoot() {
        return sVirtualRoot;
    }

    public static File getExternalVirtualRoot() {
        return sExternalVirtualRoot;
    }

    public static File getSystemDir() {
        return new File(sVirtualRoot, "system");
    }

    public static File getProcDir() {
        return new File(sVirtualRoot, "proc");
    }

    public static File getCacheDir() {
        return new File(sVirtualRoot, "cache");
    }

    public static File getUserInfoConf() {
        return new File(getSystemDir(), "user.conf");
    }

    public static File getAccountsConf() {
        return new File(getSystemDir(), "accounts.conf");
    }

    public static File getUidConf() {
        return new File(getSystemDir(), "uid.conf");
    }

    public static File getSharedUserConf() {
        return new File(getSystemDir(), "shared-user.conf");
    }

    public static File getXPModuleConf() {
        return new File(getSystemDir(), "xposed-module.conf");
    }

    public static File getFakeLocationConf() {
        return new File(getSystemDir(), "fake-location.conf");
    }

    public static File getPackageConf(String packageName) {
        return new File(getAppDir(packageName), "package.conf");
    }

    public static File getExternalUserDir(int userId) {
        return new File(sExternalVirtualRoot, String.format(Locale.CHINA, "storage/emulated/%d/", userId));
    }

    public static File getUserDir(int userId) {
        return new File(sVirtualRoot, String.format(Locale.CHINA, "data/user/%d", userId));
    }

    public static void ensureUserDirectories(String packageName, int userId) {
        if (packageName == null || packageName.isEmpty()
                || packageName.equals(BlackBoxCore.getHostPkg())) {
            return;
        }
        try {
            // Repair and ensure internal storage directories exist as genuine, writable
            // directories.
            // If v0.51 created any symlinks (which break Play Core / canonical path
            // checks), remove them.
            repairDirectory(getDataDir(packageName, userId));
            repairDirectory(getDataFilesDir(packageName, userId));
            repairDirectory(getDataCacheDir(packageName, userId));
            repairDirectory(getDataDatabasesDir(packageName, userId));
            repairDirectory(getDeDataDir(packageName, userId));

            // Repair and ensure external storage directories exist as genuine, writable
            // directories.
            repairDirectory(getExternalDataDir(packageName, userId));
            repairDirectory(getExternalDataFilesDir(packageName, userId));
            repairDirectory(getExternalDataCacheDir(packageName, userId));
            repairDirectory(getExternalObbDir(packageName, userId));

        } catch (Throwable t) {
            top.niunaijun.blackbox.utils.Slog.e("BEnvironment", "Failed to ensureUserDirectories: " + t.getMessage(),
                    t);
        }
    }

    private static void repairDirectory(File dir) {
        if (dir == null)
            return;
        try {
            // If dir is a symlink, remove the symlink so a normal directory can be created
            try {
                if (java.nio.file.Files.isSymbolicLink(dir.toPath())) {
                    java.nio.file.Files.delete(dir.toPath());
                }
            } catch (Throwable error) {
                Slog.w("BEnvironment", "Unable to unlink directory path " + dir, error);
            }
            if (!dir.exists()) {
                FileUtils.mkdirs(dir);
            }
            if (!dir.isDirectory()) {
                dir.delete();
                FileUtils.mkdirs(dir);
            }
            dir.setReadable(true, false);
            dir.setWritable(true, false);
            dir.setExecutable(true, false);
        } catch (Throwable error) {
            Slog.w("BEnvironment", "Unable to prepare world-accessible directory " + dir, error);
        }
    }

    public static File getDeUserDir(int userId) {
        return new File(sVirtualRoot, String.format(Locale.CHINA, "data/user_de/%d", userId));
    }

    public static File getExternalObbDir(String packageName, int userId) {
        return new File(getExternalUserDir(userId), String.format(Locale.CHINA, "Android/obb/%s", packageName));
    }

    public static File getExternalSharedObbDir(String packageName) {
        if (sExternalVirtualRoot == null || !isSharedAssetsPackage(packageName)) {
            return null;
        }
        return new File(sExternalVirtualRoot, "storage/emulated/shared/Android/obb/" + packageName);
    }

    public static File getSharedBundleDir(String packageName) {
        if (sExternalVirtualRoot == null || !isSharedAssetsPackage(packageName)) {
            return null;
        }
        return new File(sExternalVirtualRoot, "storage/emulated/shared/Android/data/" + packageName + "/files/ABAsset");
    }

    private static final Pattern BUNDLE_NAME = Pattern.compile("[0-9a-f]{32}\\.assetbundles");

    public static File getSharedCustomResourceDir(String packageName, int userId) {
        return getSharedResourceDir(packageName, userId, false);
    }

    public static File getSharedIl2CppDir(String packageName, int userId) {
        return getSharedResourceDir(packageName, userId, true);
    }

    private static File getSharedResourceDir(String packageName, int userId, boolean il2cpp) {
        File bundles = getSharedBundleDir(packageName);
        if (bundles == null)
            return null;
        File store = new File(bundles.getParentFile(), il2cpp ? "Il2CppResourceSets" : "CustomResourceSets");
        File marker = new File(getDataDir(packageName, userId),
                il2cpp ? ".ant-il2cpp-resources" : ".ant-custom-resources");
        File selected = top.niunaijun.blackbox.utils.SharedCustomResources.selected(store, marker);
        File source = new File(getExternalDataFilesDir(packageName, userId), il2cpp ? "il2cpp" : "CustomDatas");
        if (selected == null && !source.exists()) {
            try {
                if (isRealExternalDirectory(source) && isRealExternalDirectory(store)) {
                    selected = top.niunaijun.blackbox.utils.SharedCustomResources.prepare(source, store, marker,
                            il2cpp);
                }
            } catch (IOException error) {
                top.niunaijun.blackbox.utils.Slog.w("BEnvironment", "Default resource selection failed");
            }
        }
        return selected;
    }

    /** Call only after this region's game has stopped. */
    public static void trimRegionLogs(String packageName, int userId) {
        if (!isSharedAssetsPackage(packageName))
            return;
        File logs = new File(getExternalDataFilesDir(packageName, userId), "river_logs");
        try {
            if (!isRealExternalDirectory(logs))
                return;
            long freed = top.niunaijun.blackbox.utils.GameLogRetention.trim(logs);
            if (freed > 0)
                top.niunaijun.blackbox.utils.Slog.i("BEnvironment",
                        "Game log cleanup: region=" + userId + "; bytes=" + freed);
        } catch (IOException error) {
            top.niunaijun.blackbox.utils.Slog.w("BEnvironment",
                    "Game log cleanup failed: " + error.getClass().getSimpleName());
        }
    }

    // The controller serializes migration with game launches and region deletion.
    public static int migrateRegionAssets(String packageName, int userId) {
        File bundles = getSharedBundleDir(packageName);
        if (bundles == null) {
            return 0;
        }
        File source = new File(getExternalDataFilesDir(packageName, userId), "CustomDatas");
        File resourceStore = new File(bundles.getParentFile(), "CustomResourceSets");
        try {
            if (!isRealExternalDirectory(source) || !isRealExternalDirectory(resourceStore)) {
                throw new IOException("Custom resource path is redirected");
            }
            File shared = top.niunaijun.blackbox.utils.SharedCustomResources.prepare(source, resourceStore,
                    new File(getDataDir(packageName, userId), ".ant-custom-resources"));
            if (shared != null)
                top.niunaijun.blackbox.utils.Slog.i("BEnvironment",
                        "Custom resources ready: region=" + userId + "; set=" + shared.getName());
            File metadata = new File(getExternalDataFilesDir(packageName, userId), "il2cpp");
            File metadataStore = new File(bundles.getParentFile(), "Il2CppResourceSets");
            if (!isRealExternalDirectory(metadata) || !isRealExternalDirectory(metadataStore)) {
                throw new IOException("Metadata resource path is redirected");
            }
            top.niunaijun.blackbox.utils.SharedCustomResources.prepare(metadata, metadataStore,
                    new File(getDataDir(packageName, userId), ".ant-il2cpp-resources"), true);
            trimRegionLogs(packageName, userId);
        } catch (IOException error) {
            throw new IllegalStateException("Cannot prepare shared game media; retry before launch", error);
        }
        File privateBundles = new File(getExternalDataFilesDir(packageName, userId), "ABAsset");
        int migrated = migrateAssets(getExternalObbDir(packageName, userId), getExternalSharedObbDir(packageName),
                false)
                + migrateAssets(privateBundles, bundles, true);
        try {
            if (isRealExternalDirectory(privateBundles) && isRealExternalDirectory(bundles)) {
                long freed = top.niunaijun.blackbox.utils.ObsoleteGameBundles.prune(privateBundles, bundles,
                        new File(getExternalDataFilesDir(packageName, userId), "local/LastGameVersion.bin"),
                        () -> sharedBundleChecksums(bundles));
                if (freed > 0)
                    top.niunaijun.blackbox.utils.Slog.i("BEnvironment",
                            "Obsolete bundle cleanup: region=" + userId + "; bytes=" + freed);
            }
        } catch (IOException error) {
            top.niunaijun.blackbox.utils.Slog.w("BEnvironment", "Obsolete bundle cleanup skipped");
        }
        return migrated;
    }

    private static java.util.Map<String, String> sharedBundleChecksums(File shared) {
        java.util.Map<String, String> result = new java.util.HashMap<>();
        File manifest = new File(shared, "Version.txt");
        try {
            if (!Files.isRegularFile(manifest.toPath(), LinkOption.NOFOLLOW_LINKS)
                    || manifest.length() > 8 * 1024 * 1024)
                return result;
            String json = new String(Files.readAllBytes(manifest.toPath()), java.nio.charset.StandardCharsets.UTF_8);
            if (json.startsWith("\uFEFF"))
                json = json.substring(1);
            org.json.JSONArray entries = new org.json.JSONObject(json).getJSONArray("abList");
            for (int i = 0; i < entries.length(); i++) {
                org.json.JSONObject item = entries.getJSONObject(i);
                String name = item.getString("guidName");
                String checksum = item.getString("md5");
                if ((BUNDLE_NAME.matcher(name).matches() || "ABAsset".equals(name))
                        && checksum.matches("(?i)[0-9a-f]{32}"))
                    result.put(name, checksum);
            }
        } catch (Exception invalid) {
            result.clear();
        }
        return result;
    }

    private static int migrateAssets(File source, File shared, boolean bundles) {
        File[] files = source.listFiles();
        if (files == null || files.length == 0) {
            return 0;
        }

        int migrated = 0;
        try {
            if (!isRealExternalDirectory(source) || !isRealExternalDirectory(shared)) {
                return 0;
            }
            FileUtils.mkdirs(shared);
            byte[] sourceBuffer = new byte[65536];
            byte[] sharedBuffer = new byte[sourceBuffer.length];
            for (File file : files) {
                String name = file.getName();
                boolean payload = (bundles ? BUNDLE_NAME : OBB_NAME).matcher(name).matches();
                boolean manifest = bundles && ("ABAsset".equals(name) || "Version.txt".equals(name)
                        || "PackageVersion.txt".equals(name) || "VersionTime.txt".equals(name));
                if ((!payload && !manifest) || !Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)
                        || file.length() == 0) {
                    continue;
                }
                File destination = new File(shared, name);
                try {
                    if (!Files.exists(destination.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                        // Keep the original on failure. Both paths are on the same volume.
                        Os.rename(file.getAbsolutePath(), destination.getAbsolutePath());
                        migrated++;
                    } else if (Files.isRegularFile(destination.toPath(), LinkOption.NOFOLLOW_LINKS)
                            && sameContents(file, destination, sourceBuffer, sharedBuffer)
                            && file.delete()) {
                        migrated++;
                    }
                } catch (IOException | ErrnoException e) {
                    top.niunaijun.blackbox.utils.Slog.w("BEnvironment",
                            "Shared asset migration failed: " + e.getClass().getSimpleName());
                }
            }
        } catch (IOException e) {
            top.niunaijun.blackbox.utils.Slog.w("BEnvironment", "Cannot resolve shared asset storage");
        }
        return migrated;
    }

    private static boolean sameContents(File source, File shared, byte[] sourceBuffer, byte[] sharedBuffer)
            throws IOException {
        long remaining = source.length();
        if (remaining != shared.length()) {
            return false;
        }
        try (DataInputStream a = new DataInputStream(new FileInputStream(source));
                DataInputStream b = new DataInputStream(new FileInputStream(shared))) {
            while (remaining > 0) {
                int count = (int) Math.min(remaining, sourceBuffer.length);
                a.readFully(sourceBuffer, 0, count);
                b.readFully(sharedBuffer, 0, count);
                if (count == sourceBuffer.length) {
                    if (!Arrays.equals(sourceBuffer, sharedBuffer))
                        return false;
                } else {
                    for (int i = 0; i < count; i++) {
                        if (sourceBuffer[i] != sharedBuffer[i])
                            return false;
                    }
                }
                remaining -= count;
            }
            return a.read() == -1 && b.read() == -1;
        }
    }

    private static boolean isRealExternalDirectory(File directory) throws IOException {
        File relative = sExternalVirtualRoot.getAbsoluteFile().toPath()
                .relativize(directory.getAbsoluteFile().toPath()).toFile();
        return directory.getCanonicalFile()
                .equals(new File(sExternalVirtualRoot.getCanonicalFile(), relative.getPath()));
    }

    public static File getDeDataDir(String packageName, int userId) {
        return new File(sVirtualRoot, String.format(Locale.CHINA, "data/user_de/%d/%s", userId, packageName));
    }

    public static File getExternalDataDir(String packageName, int userId) {
        return new File(getExternalUserDir(userId), String.format(Locale.CHINA, "Android/data/%s", packageName));
    }

    public static File getDataDir(String packageName, int userId) {
        return new File(sVirtualRoot, String.format(Locale.CHINA, "data/user/%d/%s", userId, packageName));
    }

    public static File getProcDir(int pid) {
        File file = new File(getProcDir(), String.format(Locale.CHINA, "%d", pid));
        FileUtils.mkdirs(file);
        return file;
    }

    public static File getExternalDataFilesDir(String packageName, int userId) {
        return new File(getExternalDataDir(packageName, userId), "files");
    }

    public static File getDataFilesDir(String packageName, int userId) {
        return new File(getDataDir(packageName, userId), "files");
    }

    public static File getExternalDataCacheDir(String packageName, int userId) {
        return new File(getExternalDataDir(packageName, userId), "cache");
    }

    public static File getDataCacheDir(String packageName, int userId) {
        return new File(getDataDir(packageName, userId), "cache");
    }

    public static File getDataLibDir(String packageName, int userId) {
        return new File(getDataDir(packageName, userId), "lib");
    }

    public static File getDataDatabasesDir(String packageName, int userId) {
        return new File(getDataDir(packageName, userId), "databases");
    }

    public static File getAppRootDir() {
        return getAppDir("");
    }

    public static File getAppDir(String packageName) {
        return new File(sVirtualRoot, "data/app/" + packageName);
    }

    public static File getBaseApkDir(String packageName) {
        return new File(sVirtualRoot, "data/app/" + packageName + "/base.apk");
    }

    public static File getAppLibDir(String packageName) {
        return new File(getAppDir(packageName), "lib");
    }

    public static File getXSharedPreferences(String packageName, String prefFileName) {
        return new File(BEnvironment.getDataDir(packageName, BlackBoxCore.getUserId()),
                "shared_prefs/" + prefFileName + ".xml");
    }
}
