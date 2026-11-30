package top.niunaijun.blackbox.utils;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Deduplicates only known game media, retaining different complete resource sets. */
public final class SharedCustomResources {
    private SharedCustomResources() {}

    public static File prepare(File source, File store, File marker) throws IOException {
        return prepare(source, store, marker, false);
    }

    public static synchronized File prepare(File source, File store, File marker, boolean il2cpp) throws IOException {
        Path root = source.toPath();
        List<Path> files = collect(root, il2cpp);
        if (files == null) {
            Files.deleteIfExists(marker.toPath());
            return null; // Unknown contents stay private.
        }
        if (files.isEmpty()) {
            File selected = selected(store, marker);
            if (selected != null) return selected;
            selected = selected(store, new File(store, ".default"));
            if (selected != null) write(marker, selected.getName());
            return selected;
        }
        String hash = digest(root, files);
        Path target = store.toPath().resolve(hash);
        Files.createDirectories(store.toPath());
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            List<Path> existing = collect(target, il2cpp);
            if (existing == null || !hash.equals(digest(target, existing))) {
                throw new IOException("Shared resource set changed; original files retained");
            }
            // Both complete trees have been compared before removing any duplicate.
            removeKnownTree(root);
        } else {
            // Same external volume: rename retains the complete original on failure.
            Files.move(root, target);
        }
        write(marker, hash);
        write(new File(store, ".default"), hash);
        return target.toFile();
    }

    public static File selected(File store, File marker) {
        try {
            if (!marker.isFile() || marker.length() != 64) return null;
            String hash = new String(Files.readAllBytes(marker.toPath()), StandardCharsets.US_ASCII);
            if (!hash.matches("[0-9a-f]{64}")) return null;
            Path target = store.toPath().resolve(hash);
            return Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS) ? target.toFile() : null;
        } catch (IOException error) {
            Slog.d("SharedCustomResources", "Unable to inspect cached asset store: " + error.getMessage());
            return null;
        }
    }

    private static List<Path> collect(Path root, boolean il2cpp) throws IOException {
        List<Path> files = new ArrayList<>();
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return files;
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) return null;
        try (java.util.stream.Stream<Path> walk = Files.walk(root)) {
            for (Iterator<Path> it = walk.iterator(); it.hasNext();) {
                Path path = it.next();
                if (Files.isSymbolicLink(path)) return null;
                if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) continue;
                if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) return null;
                String relative = root.relativize(path).toString().replace(File.separatorChar, '/');
                boolean allowed = il2cpp
                        ? relative.equals("Metadata/global-metadata.dat")
                            || relative.equals("Resources/mscorlib.dll-resources.dat") || relative.equals("unity.ver")
                        : relative.equals("OpenPlot.mp4") || relative.matches(
                            "Audio/GeneratedSoundBanks/Android/(?:[A-Za-z0-9_.-]+\\.(bnk|wem|json)"
                            + "|Media/[0-9]+\\.wem|(?:PlatformInfo|PluginInfo|SoundbanksInfo)\\.xml)");
                if (!allowed) return null;
                files.add(path);
            }
        }
        files.sort(Comparator.comparing(path -> root.relativize(path).toString()));
        return files;
    }

    private static String digest(Path root, List<Path> files) throws IOException {
        try {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[65536];
            for (Path path : files) {
                String relative = root.relativize(path).toString().replace(File.separatorChar, '/');
                hash.update(relative.getBytes(StandardCharsets.UTF_8));
                hash.update((byte) 0);
                hash.update(java.nio.ByteBuffer.allocate(8).putLong(Files.size(path)).array());
                try (InputStream in = Files.newInputStream(path)) {
                    int n;
                    while ((n = in.read(buffer)) != -1) hash.update(buffer, 0, n);
                }
            }
            StringBuilder out = new StringBuilder();
            for (byte b : hash.digest()) out.append(String.format(Locale.ROOT, "%02x", b & 255));
            return out.toString();
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new IOException(impossible); }
    }

    private static void removeKnownTree(Path root) throws IOException {
        try (java.util.stream.Stream<Path> walk = Files.walk(root)) {
            Path[] paths = walk.sorted(Comparator.reverseOrder()).toArray(Path[]::new);
            for (Path path : paths) Files.delete(path);
        }
    }

    private static void write(File marker, String hash) throws IOException {
        Files.createDirectories(marker.getParentFile().toPath());
        Path temp = marker.toPath().resolveSibling(marker.getName() + ".tmp");
        Files.write(temp, hash.getBytes(StandardCharsets.US_ASCII));
        try {
            Files.move(temp, marker.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(temp, marker.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
