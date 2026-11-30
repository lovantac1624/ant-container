package vn.antcontainer;

import java.io.*;

/**
 * Tiện ích quản lý và dọn dẹp các tệp nhật ký chẩn đoán (Diagnostic Logs).
 * 
 * <p>Quy tắc an toàn tệp:
 * <ul>
 *   <li>Chỉ xóa các tệp nhật ký cục bộ nằm trong thư mục log chỉ định (ví dụ process-[id].log, controller.log).</li>
 *   <li>Không bao giờ xóa logcat toàn cục của hệ thống Android.</li>
 *   <li>Sử dụng mốc thời gian đánh dấu (cleared-at marker) để lọc log mới hơn thời điểm xóa.</li>
 * </ul>
 */
final class DiagnosticLogFiles {
    private static final String CUTOFF = "cleared-at";

    static long cutoff(File directory) throws IOException {
        File marker = new File(directory, CUTOFF);
        if (!marker.exists()) return 0;
        try (DataInputStream in = new DataInputStream(new FileInputStream(marker))) {
            return in.readLong();
        }
    }

    static void clear(File directory, long now) throws IOException {
        if (!directory.isDirectory()) throw new IOException("Không tìm thấy thư mục nhật ký.");
        // Keep the boundary: Android's shared logcat buffer must not be cleared globally.
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(new File(directory, CUTOFF)))) {
            out.writeLong(now);
        }
        File[] logs = directory.listFiles(file -> file.isFile() && (
                file.getName().matches("process-[0-9]+\\.log")
                || file.getName().equals("controller.log") || file.getName().equals("engine.log")
                || file.getName().equals("authenticator.log") || file.getName().equals("google-ui.log")));
        if (logs == null) throw new IOException("Không đọc được thư mục nhật ký.");
        for (File log : logs) {
            if (!log.delete() && log.exists()) throw new IOException("Chưa xóa được " + log.getName());
        }
    }
}
