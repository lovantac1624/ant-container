package top.niunaijun.blackbox.utils;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.Base64;
import java.util.Map;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.io.InputStream;
import java.util.function.Supplier;

/** Removes only superseded private Ant Legion bundle copies after a verified upgrade. */
public final class ObsoleteGameBundles {
    private ObsoleteGameBundles() {}
    private static final byte[] RECORD = Base64.getDecoder().decode(
            "AAEAAAD/////AQAAAAAAAAAEAQAAAA1TeXN0ZW0uRG91YmxlAQAAAAdtX3ZhbHVlAAYAAABLo+HBQQs=");

    /** Caller must serialize this maintenance with all game launches; no game may be running. */
    public static long prune(File source, File shared, File startupRecord,
                             Supplier<Map<String, String>> catalogLoader) throws IOException {
        if (catalogLoader == null) return 0;
        if (!directory(source) || !directory(shared) || !regular(startupRecord)
                || startupRecord.length() != RECORD.length) return 0;
        long oldVersion = version(new File(source, "VersionTime.txt"));
        long currentVersion = version(new File(shared, "VersionTime.txt"));
        if (oldVersion < 0 || currentVersion <= oldVersion) return 0;
        byte[] record = Files.readAllBytes(startupRecord.toPath());
        if (record.length != RECORD.length) return 0;
        for (int i = 0; i < record.length; i++) {
            if (i >= 50 && i < 58) continue;
            if (record[i] != RECORD[i]) return 0;
        }
        if (Double.compare(ByteBuffer.wrap(record).order(ByteOrder.LITTLE_ENDIAN).getDouble(50),
                (double) currentVersion) != 0) return 0;
        File[] files = source.listFiles();
        if (files == null) return 0;
        Map<String, String> catalog = null;
        long freed = 0;
        // Retain old catalogs and unknown files. Each replacement must match the
        // current game's catalog checksum before its old private copy is removed.
        for (File file : files) {
            String name = file.getName();
            if (!name.matches("[0-9a-f]{32}\\.assetbundles")
                    && !name.equals("ABAsset")) continue;
            File replacement = new File(shared, name);
            if (!regular(file) || !regular(replacement) || replacement.length() == 0) continue;
            if (catalog == null) {
                catalog = catalogLoader.get();
                if (catalog == null || catalog.isEmpty()) return 0;
            }
            String expected = catalog.get(name);
            if (expected != null && expected.matches("(?i)[0-9a-f]{32}")
                    && expected.equalsIgnoreCase(md5(replacement))) {
                long bytes = file.length();
                if (Files.deleteIfExists(file.toPath())) freed += bytes;
            }
        }
        return freed;
    }

    private static String md5(File file) throws IOException {
        try {
            MessageDigest hash = MessageDigest.getInstance("MD5");
            byte[] buffer = new byte[65536];
            try (InputStream in = Files.newInputStream(file.toPath())) {
                int count;
                while ((count = in.read(buffer)) != -1) hash.update(buffer, 0, count);
            }
            StringBuilder text = new StringBuilder();
            for (byte value : hash.digest()) text.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
            return text.toString();
        } catch (NoSuchAlgorithmException impossible) { throw new IOException(impossible); }
    }

    private static long version(File file) throws IOException {
        if (!regular(file) || file.length() > 64) return -1;
        String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)
                .replace("\uFEFF", "").trim();
        if (!text.matches("[0-9]{1,3}\\.[0-9]{1,4}\\.[0-9]{1,4}")) return -1;
        String[] parts = text.split("\\.");
        return Long.parseLong(parts[0]) * 100000000L + Long.parseLong(parts[1]) * 10000L
                + Long.parseLong(parts[2]);
    }

    private static boolean regular(File file) {
        return Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS);
    }

    private static boolean directory(File file) {
        return Files.isDirectory(file.toPath(), LinkOption.NOFOLLOW_LINKS)
                && !Files.isSymbolicLink(file.toPath());
    }
}
