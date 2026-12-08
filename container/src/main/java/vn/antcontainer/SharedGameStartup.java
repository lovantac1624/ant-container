package vn.antcontainer;

import android.util.AtomicFile;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Pattern;

import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.utils.compat.GamePackages;

final class SharedGameStartup {
    static final String PACKAGE_NAME = "com.global.antgameru";

    static boolean isSupportedPackage(String packageName) {
        return GamePackages.isAntLegion(packageName);
    }
    static final long VERIFIED_APK_VERSION = 199;
    private static final Pattern BUNDLE_NAME = Pattern.compile("[0-9a-f]{32}\\.assetbundles");
    // Ant Legion 7.1.199 stores the resource version as a .NET serialized System.Double.
    private static final String VERSION_RECORD = "AAEAAAD/////AQAAAAAAAAAEAQAAAA1TeXN0ZW0uRG91YmxlAQAAAAdtX3ZhbHVlAAYAAABLo+HBQQs=";
    private static final int VERSION_VALUE_OFFSET = 50;
    private static final String UNITY_VERSION = "2022.3.62f1";
    private static final String UNITY_PREF =
            "<map><string name=\"currUnityVersion\">" + UNITY_VERSION + "</string></map>";

    private SharedGameStartup() {}

    static boolean prepare(String packageName, int region, boolean requireReady) throws Exception {
        if (!isSupportedPackage(packageName)) return false;
        File shared = BEnvironment.getSharedBundleDir(packageName);
        if (shared == null) return false;
        File prefs = new File(BEnvironment.getDataDir(packageName, region),
                "shared_prefs/" + packageName + ".v2.playerprefs.xml");
        File marker = new File(BEnvironment.getExternalDataFilesDir(packageName, region),
                "local/LastGameVersion.bin");
        boolean initialized = prefs.exists() || marker.exists();
        if (initialized && !requireReady) {
            LaunchDiagnostics.record("Shared assets already initialized for region " + region);
            return true;
        }
        if (!hasPackagedBundles(shared)) {
            LaunchDiagnostics.record("Shared asset bootstrap skipped: packaged cache incomplete");
            return false;
        }

        File versionFile = new File(shared, "VersionTime.txt");
        if (!versionFile.isFile() || versionFile.length() > 64) {
            LaunchDiagnostics.record("Shared asset bootstrap skipped: version record unavailable");
            return false;
        }
        String version = readText(versionFile).trim();
        if (!version.matches("[0-9]{1,3}\\.[0-9]{1,4}\\.[0-9]{1,4}")) return false;
        String[] parts = version.split("\\.");
        double value = Long.parseLong(parts[0]) * 100000000L
                + Long.parseLong(parts[1]) * 10000L + Long.parseLong(parts[2]);
        if (initialized) {
            // Existing regions keep their own preferences. Verify their startup metadata
            // before letting a second game process open the shared cache.
            return marker.length() == 59 && prefs.isFile()
                    && readText(prefs).contains("name=\"currUnityVersion\">" + UNITY_VERSION + "</string>");
        }
        byte[] versionRecord = Base64.decode(VERSION_RECORD, Base64.DEFAULT);
        ByteBuffer.wrap(versionRecord).order(ByteOrder.LITTLE_ENDIAN).putDouble(VERSION_VALUE_OFFSET, value);

        write(marker, versionRecord);
        try {
            write(prefs, UNITY_PREF.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            new AtomicFile(marker).delete();
            throw e;
        }
        return true;
    }

    private static boolean hasPackagedBundles(File shared) throws Exception {
        File manifest = new File(shared, "PackageVersion.txt");
        if (!manifest.isFile() || manifest.length() > 2 * 1024 * 1024
                || new File(shared, "ABAsset").length() == 0
                || new File(shared, "Version.txt").length() == 0) return false;
        JSONArray entries = new JSONObject(readText(manifest)).getJSONArray("data");
        if (entries.length() == 0) return false;
        int available = 0;
        for (int i = 0; i < entries.length(); i++) {
            String name = entries.getJSONObject(i).getString("guidName");
            // The catalog lists the Unity manifest bundle itself alongside the hashed bundles.
            if (!"ABAsset".equals(name) && !BUNDLE_NAME.matcher(name).matches()) return false;
            if (new File(shared, name).length() > 0) available++;
        }
        LaunchDiagnostics.record("Shared bundle coverage: " + available + "/" + entries.length());
        // A live patch can replace packaged bundles with newer names.
        return available * 100L >= entries.length() * 95L;
    }

    private static String readText(File file) throws IOException {
        String value = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        return value.startsWith("\uFEFF") ? value.substring(1) : value;
    }

    private static void write(File file, byte[] bytes) throws IOException {
        Files.createDirectories(file.getParentFile().toPath());
        AtomicFile target = new AtomicFile(file);
        FileOutputStream stream = target.startWrite();
        try {
            stream.write(bytes);
            target.finishWrite(stream);
        } catch (IOException e) {
            target.failWrite(stream);
            throw e;
        }
    }
}
