package top.niunaijun.blackbox.core.system;

import java.io.File;
import top.niunaijun.blackbox.utils.Slog;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** PID alone is not an identity: require the UID and Linux start-time ticks too. */
public final class ProcessFingerprint {
    public final int pid, uid;
    public final long started;
    public ProcessFingerprint(int pid, int uid, long started) { this.pid=pid; this.uid=uid; this.started=started; }
    public boolean same(ProcessFingerprint other) {
        return other != null && pid==other.pid && uid==other.uid && started==other.started;
    }
    public static ProcessFingerprint read(int pid) { return read(new File("/proc"), pid); }
    public static ProcessFingerprint read(File root, int pid) {
        if (pid <= 0) return null;
        try {
            File dir = new File(root, String.valueOf(pid));
            byte[] stat = Files.readAllBytes(new File(dir,"stat").toPath());
            byte[] status = Files.readAllBytes(new File(dir,"status").toPath());
            if (stat.length > 65536 || status.length > 65536) return null;
            return parse(pid, new String(stat,StandardCharsets.UTF_8),new String(status,StandardCharsets.UTF_8));
        } catch (Exception unreadable) { return null; }
    }
    static ProcessFingerprint parse(int pid, String stat, String status) {
        try {
            int first = stat.indexOf(' '), end = stat.lastIndexOf(')');
            if (first <= 0 || end <= first || Integer.parseInt(stat.substring(0,first)) != pid) return null;
            String[] fields = stat.substring(end+1).trim().split("\\s+");
            long start = Long.parseLong(fields[19]);
            for (String line : status.split("\n")) {
                if (line.startsWith("Uid:")) {
                    int uid = Integer.parseInt(line.substring(4).trim().split("\\s+")[0]);
                    return start > 0 && uid >= 0 ? new ProcessFingerprint(pid,uid,start) : null;
                }
            }
        } catch (RuntimeException malformed) {
            Slog.d("ProcessFingerprint", "Malformed proc entry: " + malformed.getMessage());
        }
        return null;
    }
}
