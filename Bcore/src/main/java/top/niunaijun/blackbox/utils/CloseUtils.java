package top.niunaijun.blackbox.utils;

import java.io.Closeable;
import java.io.IOException;

public class CloseUtils {
    public static void close(Closeable... closeables) {
        if (closeables == null) {
            return;
        }
        for (Closeable closeable : closeables) {
            if (closeable != null) {
                try {
                    closeable.close();
                } catch (IOException e) {
                    Slog.d("CloseUtils", "Close error: " + e.getMessage());
                }
            }
        }
    }
}
