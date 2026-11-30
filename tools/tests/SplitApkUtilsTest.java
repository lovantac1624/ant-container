import top.niunaijun.blackbox.utils.SplitApkUtils;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Run with javac/java; uses tiny synthetic APK ZIPs, no Android runtime required. */
public class SplitApkUtilsTest {
    private static File root;
    private static int checks;
    private static void check(boolean ok) { checks++; if (!ok) throw new AssertionError(); }
    private interface Action { void run() throws Exception; }
    private static void fails(Action action) throws Exception {
        checks++;
        try { action.run(); } catch (IOException expected) { return; }
        throw new AssertionError("Expected import failure");
    }
    private static String apk(String name, String... entries) throws Exception {
        File file = new File(root, name);
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(file))) {
            for (String entry : entries) {
                zip.putNextEntry(new ZipEntry(entry));
                zip.write(entry.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return file.getAbsolutePath();
    }
    public static void main(String[] args) throws Exception {
        root = Files.createTempDirectory("split-apk-test-").toFile();
        try {
            String base = apk("base.apk", "classes.dex", "assets/game.dat");
            String arm64 = apk("arm64.apk", "lib/arm64-v8a/libgame.so");
            String arm32 = apk("arm32.apk", "lib/armeabi-v7a/libgame.so");
            String resources = apk("resources.apk", "res/raw/level.dat");
            File copy = new File(root, "copied.apk");
            SplitApkUtils.copyApk(new File(arm64), copy);
            check(Arrays.equals(Files.readAllBytes(Path.of(arm64)), Files.readAllBytes(copy.toPath())));
            String[] paths = {base, resources, arm32, arm64};
            check("arm64-v8a".equals(SplitApkUtils.selectAbi(paths, new String[]{"arm64-v8a"})));
            File libs = new File(root, "libs");
            SplitApkUtils.extractNativeLibraries(paths, "arm64-v8a", libs);
            check(Files.readString(new File(libs, "libgame.so").toPath()).equals("lib/arm64-v8a/libgame.so"));
            check(Objects.requireNonNull(libs.list()).length == 1);
            check(SplitApkUtils.selectAbi(new String[]{base, resources}, new String[]{"arm64-v8a"}) == null);
            fails(() -> SplitApkUtils.selectAbi(new String[]{base, arm32}, new String[]{"arm64-v8a"}));
            fails(() -> SplitApkUtils.selectAbi(new String[]{base, new File(root, "missing.apk").getPath()}, new String[]{"arm64-v8a"}));
            String bad = apk("bad.apk", "lib/arm64-v8a/../../outside.so");
            fails(() -> SplitApkUtils.extractNativeLibraries(new String[]{bad}, "arm64-v8a", new File(root, "badlibs")));
            String duplicate = apk("duplicate.apk", "lib/arm64-v8a/libgame.so");
            fails(() -> SplitApkUtils.extractNativeLibraries(new String[]{arm64, duplicate}, "arm64-v8a", new File(root, "duplibs")));
            String corrupt = new File(root, "corrupt.apk").getPath();
            Files.writeString(Path.of(corrupt), "not a zip");
            fails(() -> SplitApkUtils.selectAbi(new String[]{corrupt}, new String[]{"arm64-v8a"}));
            System.out.println("PASS: " + checks + " split APK checks");
        } finally {
            try (java.util.stream.Stream<Path> files = Files.walk(root.toPath())) {
                for (Path file : (Iterable<Path>) files.sorted(Comparator.reverseOrder())::iterator) Files.delete(file);
            }
        }
    }
}
