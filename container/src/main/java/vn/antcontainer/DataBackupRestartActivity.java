package vn.antcontainer;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.widget.Toast;

import java.util.List;

/** Restarts the host from a separate process so preferences reload from disk. */
public final class DataBackupRestartActivity extends Activity {
    private static final String EXTRA_PREVIOUS_PID = "previous_pid";
    private static final String PROCESS_SUFFIX = ":backup_restart";

    static void restart(Activity activity) {
        Intent restart = new Intent(activity, DataBackupRestartActivity.class);
        restart.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        restart.putExtra(EXTRA_PREVIOUS_PID, Process.myPid());
        try {
            activity.startActivity(restart);
        } catch (RuntimeException error) {
            LaunchDiagnostics.failure("Không mở được màn hình khởi động lại", error);
            Toast.makeText(activity, "Đã khôi phục. Hãy mở lại Ant Container.", Toast.LENGTH_LONG).show();
            Process.killProcess(Process.myPid());
        }
    }

    static boolean isRestartProcess(Context context) {
        return (context.getPackageName() + PROCESS_SUFFIX).equals(processName(context));
    }

    static String processName(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return Application.getProcessName();
        }
        ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        List<ActivityManager.RunningAppProcessInfo> processes = manager == null ? null : manager.getRunningAppProcesses();
        if (processes != null) {
            for (ActivityManager.RunningAppProcessInfo process : processes) {
                if (process.pid == Process.myPid()) {
                    return process.processName;
                }
            }
        }
        return null;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        int previous = getIntent().getIntExtra(EXTRA_PREVIOUS_PID, 0);
        if (previous > 0 && previous != Process.myPid() && isPreviousHostRunning(previous)) {
            Process.killProcess(previous);
        }
        waitForHostExit(previous, SystemClock.elapsedRealtime() + 5_000L);
    }

    private boolean isPreviousHostRunning(int pid) {
        ActivityManager manager = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        List<ActivityManager.RunningAppProcessInfo> processes = manager == null ? null : manager.getRunningAppProcesses();
        if (processes != null) {
            for (ActivityManager.RunningAppProcessInfo process : processes) {
                if (process.pid == pid && process.uid == Process.myUid()
                        && getPackageName().equals(process.processName)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void waitForHostExit(int previous, long deadline) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        if (isPreviousHostRunning(previous)) {
            if (SystemClock.elapsedRealtime() < deadline) {
                new Handler(Looper.getMainLooper()).postDelayed(() -> waitForHostExit(previous, deadline), 50);
                return;
            }
            Toast.makeText(this, "Hãy đóng và mở lại Ant Container để nạp dữ liệu đã khôi phục.",
                    Toast.LENGTH_LONG).show();
        } else {
            Intent launch = new Intent(this, MainActivity.class);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(launch);
        }
        finishAndRemoveTask();
    }
}
