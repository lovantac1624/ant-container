package top.niunaijun.blackbox.utils;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Bounded SDK logs; caller must have stopped this region before trimming. */
public final class GameLogRetention {
    private static final long FILE_LIMIT = 512 * 1024;
    private static final int FILE_COUNT = 4;

    public static long trim(File directory) throws IOException {
        if (!Files.isDirectory(directory.toPath(), LinkOption.NOFOLLOW_LINKS)) return 0;
        File[] files = directory.listFiles(file -> file.getName().matches("RiverLog_[0-9]{4}_[0-9]{2}_[0-9]{2}\\.log")
                && Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS));
        if (files == null) throw new IOException("Cannot list SDK logs");
        Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());
        long freed = 0;
        for (int i = 0; i < files.length; i++) {
            File file = files[i];
            long size = file.length();
            if (i >= FILE_COUNT) {
                Files.delete(file.toPath());
                freed += size;
            } else if (size > FILE_LIMIT) {
                byte[] tail = new byte[(int) FILE_LIMIT];
                try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
                    input.seek(size - FILE_LIMIT);
                    input.readFully(tail);
                }
                long modified = file.lastModified();
                Path temp = file.toPath().resolveSibling(file.getName() + ".ant-trim");
                Files.write(temp, tail);
                try {
                    Files.move(temp, file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException unsupported) {
                    Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
                file.setLastModified(modified);
                freed += size - FILE_LIMIT;
            }
        }
        return freed;
    }
}
