package top.niunaijun.blackbox.proxy;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.proxy.record.ProxyPendingRecord;
import top.niunaijun.blackbox.utils.Slog;

public class ProxyPendingActivity extends Activity {
    public static final String TAG = "ProxyPendingActivity";
    public static final String ACTION_PENDING_RESULT = "vn.antcontainer.ACTION_PENDING_RESULT";
    private static final int REQUEST_CODE_FORWARD = 1001;

    private BroadcastReceiver mResultReceiver;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mTimeoutRunnable = () -> {
        Slog.w(TAG, "ProxyPendingActivity timed out waiting for result");
        deliverResultAndFinish(Activity.RESULT_CANCELED, null);
    };
    private String mTargetClassName;
    private boolean mFinished = false;

    private synchronized void deliverResultAndFinish(int resultCode, Intent data) {
        if (mFinished)
            return;
        mFinished = true;
        mHandler.removeCallbacks(mTimeoutRunnable);
        if (mResultReceiver != null) {
            try {
                unregisterReceiver(mResultReceiver);
            } catch (Throwable error) {
                Slog.d(TAG, "unregisterReceiver skipped: " + error.getMessage());
            }
            mResultReceiver = null;
        }
        Slog.d(TAG, "ProxyPendingActivity deliverResultAndFinish: resultCode=" + resultCode + "; data=" + data);
        setResult(resultCode, data);
        finish();
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        super.onCreate(savedInstanceState);
        ProxyPendingRecord pendingActivityRecord = ProxyPendingRecord.create(getIntent());
        Slog.d(TAG, "ProxyPendingActivity onCreate: " + pendingActivityRecord);
        if (pendingActivityRecord == null || pendingActivityRecord.mTarget == null) {
            finish();
            return;
        }

        pendingActivityRecord.mTarget.setExtrasClassLoader(BlackBoxCore.getApplication().getClassLoader());
        if (pendingActivityRecord.mTarget.getComponent() != null) {
            mTargetClassName = pendingActivityRecord.mTarget.getComponent().getClassName();
        }

        // Fix 0.46: Listen for result via intra-app broadcast.
        // ProxyPendingActivity runs in the host process (e.g. :p2) while the target
        // (e.g. SignInActivity)
        // runs in the GMS/app process (e.g. :p5). Cross-task/process onActivityResult
        // does not reach
        // ProxyPendingActivity because BlackBox manages activities virtually. When the
        // target activity
        // finishes, it broadcasts ACTION_PENDING_RESULT which we receive here and
        // deliver to the caller.
        mResultReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null)
                    return;
                intent.setExtrasClassLoader(BlackBoxCore.getApplication().getClassLoader());
                Intent actual = intent;
                if (intent.hasExtra("_B_|_target_")) {
                    Intent inner = intent.getParcelableExtra("_B_|_target_");
                    if (inner != null) {
                        inner.setExtrasClassLoader(BlackBoxCore.getApplication().getClassLoader());
                        actual = inner;
                    }
                }
                String className = actual.getStringExtra("className");
                if (mTargetClassName != null && className != null && !mTargetClassName.equals(className)) {
                    Slog.d(TAG, "Ignoring result from " + className + ", waiting for " + mTargetClassName);
                    return;
                }
                int resultCode = actual.getIntExtra("resultCode", Activity.RESULT_CANCELED);
                Intent resultData = actual.getParcelableExtra("resultData");
                if (resultData != null) {
                    resultData.setExtrasClassLoader(BlackBoxCore.getApplication().getClassLoader());
                }
                Slog.d(TAG, "ProxyPendingActivity received broadcast result: resultCode=" + resultCode + "; className="
                        + className);
                deliverResultAndFinish(resultCode, resultData);
            }
        };

        try {
            IntentFilter filter = new IntentFilter(ACTION_PENDING_RESULT);
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(mResultReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(mResultReceiver, filter);
            }
            mHandler.postDelayed(mTimeoutRunnable, 60000);
        } catch (Throwable t) {
            Slog.w(TAG, "Failed to register broadcast receiver", t);
        }

        try {
            // Strip NEW_TASK so the activity can return result to this proxy activity
            pendingActivityRecord.mTarget
                    .setFlags(pendingActivityRecord.mTarget.getFlags() & ~Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivityForResult(pendingActivityRecord.mTarget, REQUEST_CODE_FORWARD);
        } catch (Throwable t) {
            Slog.w(TAG, "startActivityForResult failed, falling back to NEW_TASK", t);
            pendingActivityRecord.mTarget.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(pendingActivityRecord.mTarget);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_CODE_FORWARD) {
            Slog.d(TAG, "ProxyPendingActivity forward result: resultCode=" + resultCode + "; data=" + data);
            deliverResultAndFinish(resultCode, data);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mHandler.removeCallbacks(mTimeoutRunnable);
        if (mResultReceiver != null) {
            try {
                unregisterReceiver(mResultReceiver);
            } catch (Throwable error) {
                Slog.d(TAG, "unregisterReceiver skipped: " + error.getMessage());
            }
            mResultReceiver = null;
        }
    }

    public static class P0 extends ProxyPendingActivity {

    }

    public static class P1 extends ProxyPendingActivity {

    }

    public static class P2 extends ProxyPendingActivity {

    }

    public static class P3 extends ProxyPendingActivity {

    }

    public static class P4 extends ProxyPendingActivity {

    }

    public static class P5 extends ProxyPendingActivity {

    }

    public static class P6 extends ProxyPendingActivity {

    }

    public static class P7 extends ProxyPendingActivity {

    }

    public static class P8 extends ProxyPendingActivity {

    }

    public static class P9 extends ProxyPendingActivity {

    }

    public static class P10 extends ProxyPendingActivity {

    }

    public static class P11 extends ProxyPendingActivity {

    }

    public static class P12 extends ProxyPendingActivity {

    }

    public static class P13 extends ProxyPendingActivity {

    }

    public static class P14 extends ProxyPendingActivity {

    }

    public static class P15 extends ProxyPendingActivity {

    }

    public static class P16 extends ProxyPendingActivity {

    }

    public static class P17 extends ProxyPendingActivity {

    }

    public static class P18 extends ProxyPendingActivity {

    }

    public static class P19 extends ProxyPendingActivity {

    }

    public static class P20 extends ProxyPendingActivity {

    }

    public static class P21 extends ProxyPendingActivity {

    }

    public static class P22 extends ProxyPendingActivity {

    }

    public static class P23 extends ProxyPendingActivity {

    }

    public static class P24 extends ProxyPendingActivity {

    }

    public static class P25 extends ProxyPendingActivity {

    }

    public static class P26 extends ProxyPendingActivity {

    }

    public static class P27 extends ProxyPendingActivity {

    }

    public static class P28 extends ProxyPendingActivity {

    }

    public static class P29 extends ProxyPendingActivity {

    }

    public static class P30 extends ProxyPendingActivity {

    }

    public static class P31 extends ProxyPendingActivity {

    }

    public static class P32 extends ProxyPendingActivity {

    }

    public static class P33 extends ProxyPendingActivity {

    }

    public static class P34 extends ProxyPendingActivity {

    }

    public static class P35 extends ProxyPendingActivity {

    }

    public static class P36 extends ProxyPendingActivity {

    }

    public static class P37 extends ProxyPendingActivity {

    }

    public static class P38 extends ProxyPendingActivity {

    }

    public static class P39 extends ProxyPendingActivity {

    }

    public static class P40 extends ProxyPendingActivity {

    }

    public static class P41 extends ProxyPendingActivity {

    }

    public static class P42 extends ProxyPendingActivity {

    }

    public static class P43 extends ProxyPendingActivity {

    }

    public static class P44 extends ProxyPendingActivity {

    }

    public static class P45 extends ProxyPendingActivity {

    }

    public static class P46 extends ProxyPendingActivity {

    }

    public static class P47 extends ProxyPendingActivity {

    }

    public static class P48 extends ProxyPendingActivity {

    }

    public static class P49 extends ProxyPendingActivity {

    }
}
