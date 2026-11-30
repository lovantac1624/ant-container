package top.niunaijun.blackbox.utils;

import java.io.*;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** File operations for a complete APK set. No Android dependencies, for host-side tests. */
public final class SplitApkUtils {
    private SplitApkUtils() { }

    public static void copyApk(File source, File target) throws IOException {
        requireReadable(new String[]{source.getAbsolutePath()});
        long expected = source.length();
        long copied = 0;
        try (InputStream input = new FileInputStream(source);
             OutputStream output = new FileOutputStream(target)) {
            byte[] buffer = new byte[65536];
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
                copied += count;
            }
        }
        if (copied != expected || source.length() != expected) {
            throw new IOException("APK thay đổi khi đang sao chép. Hãy thử nhập lại.");
        }
    }

    public static void requireReadable(String[] paths) throws IOException {
        if (paths == null || paths.length == 0) throw new IOException("Bộ APK trống.");
        for (String path : paths) {
            if (path == null || !new File(path).isFile() || !new File(path).canRead()) {
                throw new IOException("Không đọc được APK: " + path);
            }
        }
    }

    /** Select one ABI for the whole set, never silently import a 32-bit-only game into ARM64. */
    public static String selectAbi(String[] paths, String[] supportedAbis) throws IOException {
        requireReadable(paths);
        Set<String> available = new HashSet<>();
        for (String path : paths) {
            try (ZipFile zip = new ZipFile(path)) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    String[] parts = entries.nextElement().getName().split("/");
                    if (parts.length == 3 && parts[0].equals("lib") && parts[2].endsWith(".so")) {
                        available.add(parts[1]);
                    }
                }
            }
        }
        if (available.isEmpty()) return null;
        for (String abi : supportedAbis) if (available.contains(abi)) return abi;
        throw new IOException("Bộ APK không có thư viện phù hợp: cần " + Arrays.toString(supportedAbis)
                + ", hiện có " + available);
    }

    public static void extractNativeLibraries(String[] paths, String abi, File output) throws IOException {
        requireReadable(paths);
        if (abi == null) return;
        if (!output.isDirectory() && !output.mkdirs()) throw new IOException("Không tạo được thư mục thư viện.");
        Set<String> copied = new HashSet<>();
        String prefix = "lib/" + abi + "/";
        for (String path : paths) {
            try (ZipFile zip = new ZipFile(path)) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    String name = entry.getName();
                    if (!name.startsWith(prefix) || !name.endsWith(".so") || entry.isDirectory()) continue;
                    String leaf = name.substring(prefix.length());
                    if (leaf.contains("/") || leaf.contains("\\")) throw new IOException("Đường dẫn thư viện không hợp lệ.");
                    if (!copied.add(leaf)) throw new IOException("Thư viện trùng trong bộ APK: " + leaf);
                    try (InputStream input = zip.getInputStream(entry);
                         OutputStream target = new FileOutputStream(new File(output, leaf))) {
                        byte[] buffer = new byte[65536];
                        int count;
                        while ((count = input.read(buffer)) != -1) target.write(buffer, 0, count);
                    }
                }
            }
        }
    }
}
