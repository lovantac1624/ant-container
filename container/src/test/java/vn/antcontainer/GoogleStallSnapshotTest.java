package vn.antcontainer;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GoogleStallSnapshotTest {

    @Test
    public void filtersIdleInfrastructureThreadsAndKeepsBlockedGoogleThreads() {
        Map<Thread, StackTraceElement[]> stacks = new LinkedHashMap<>();

        Thread idleMain = new Thread("main");
        stacks.put(idleMain, new StackTraceElement[]{
                new StackTraceElement("android.os.MessageQueue", "nativePollOnce", "MessageQueue.java", -2),
                new StackTraceElement("android.os.Looper", "loopOnce", "Looper.java", 201)
        });

        Thread idlePool = new Thread("pool-2-thread-1");
        stacks.put(idlePool, new StackTraceElement[]{
                new StackTraceElement("sun.misc.Unsafe", "park", "Unsafe.java", -2),
                new StackTraceElement("java.util.concurrent.ThreadPoolExecutor", "getTask", "ThreadPoolExecutor.java", 1074)
        });

        Thread blockedCheckin = new Thread("AsyncTask #1");
        stacks.put(blockedCheckin, new StackTraceElement[]{
                new StackTraceElement("android.os.BinderProxy", "transactNative", "BinderProxy.java", -2),
                new StackTraceElement("com.google.android.gms.auth.uiflows.addaccount.PreAddAccountChimeraActivity", "runCheckin", "PreAddAccountChimeraActivity.java", 712)
        });

        String out = GoogleStallSnapshot.format(stacks);
        assertFalse(out.contains("nativePollOnce"));
        assertFalse(out.contains("pool-2-thread-1"));
        assertTrue(out.contains("thread=AsyncTask_#1"));
        assertTrue(out.contains("android.os.BinderProxy.transactNative"));
        assertTrue(out.contains("PreAddAccountChimeraActivity.runCheckin:712"));
    }

    @Test
    public void reportsAllIdleCleanlyWhenNoActiveThreadsRemain() {
        Map<Thread, StackTraceElement[]> stacks = new LinkedHashMap<>();
        stacks.put(new Thread("FinalizerDaemon"), new StackTraceElement[]{
                new StackTraceElement("java.lang.Object", "wait", "Object.java", -2)
        });
        assertTrue(GoogleStallSnapshot.format(stacks).contains("All threads idle"));
        assertTrue(GoogleStallSnapshot.format(null).contains("No active/blocked"));
    }
}
