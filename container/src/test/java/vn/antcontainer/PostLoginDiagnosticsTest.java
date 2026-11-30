package vn.antcontainer;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PostLoginDiagnosticsTest {

    private enum SamplePlatform {
        GOOGLE_TYPE
    }

    @SuppressWarnings("unused")
    private static final class SampleUserInfo {
        private static final String CONSTANT_TAG = "SHOULD_SKIP";
        private static boolean sInitialized = true;
        private String userId = "1234567890";
        private String email = "secret@gmail.com";
        private String emptyToken = "";
        private String thirdPlatform = "google";
        private SamplePlatform userType = SamplePlatform.GOOGLE_TYPE;
        private boolean logined = true;
        private long uidNum = 987654321L;
        private int zeroCount = 0;
        private Map<String, String> extras = new HashMap<>();

        SampleUserInfo() {
            extras.put("k", "v");
        }
    }

    @Test
    public void loginFlowActivityMatcherRecognizesRiverSdkAndGoogleLoginActivities() {
        assertTrue(PostLoginDiagnostics.isLoginFlowActivity(
                "com.games37.riversdk.core.login.activity.SDKLoginActivity"));
        assertTrue(PostLoginDiagnostics.isLoginFlowActivity(
                "com.games37.riversdk.functions.googleplay.login.GoogleActivity"));
        assertTrue(PostLoginDiagnostics.isLoginFlowActivity(
                "com.google.android.gms.auth.api.signin.internal.SignInHubActivity"));
        assertTrue(PostLoginDiagnostics.isLoginFlowActivity(
                "com.games37.riversdk.core.webveiew.WebViewActivity"));
        assertFalse(PostLoginDiagnostics.isLoginFlowActivity(
                "com.games37.sdk.AtlasPluginDemoActivity"));
        assertFalse(PostLoginDiagnostics.isLoginFlowActivity(null));
    }

    @Test
    public void postLoginProbeGateRequiresGameVirtualDisplayAndRecentLogin() {
        assertTrue(PostLoginDiagnostics.shouldRunPostLoginProbe(true, true, 10_000L, 12_000L));
        assertTrue(PostLoginDiagnostics.shouldRunPostLoginProbe(
                true, true, 10_000L, 10_000L + PostLoginDiagnostics.LOGIN_FLOW_WINDOW_MS));
        assertFalse(PostLoginDiagnostics.shouldRunPostLoginProbe(
                true, true, 10_000L, 10_000L + PostLoginDiagnostics.LOGIN_FLOW_WINDOW_MS + 1L));
        assertFalse(PostLoginDiagnostics.shouldRunPostLoginProbe(false, true, 10_000L, 12_000L));
        assertFalse(PostLoginDiagnostics.shouldRunPostLoginProbe(true, false, 10_000L, 12_000L));
        assertFalse(PostLoginDiagnostics.shouldRunPostLoginProbe(true, true, 0L, 12_000L));
    }

    @Test
    public void safePrefEnumRedactsEmailsAndLongValues() {
        assertEquals("-", PostLoginDiagnostics.safePrefEnum(""));
        assertEquals("-", PostLoginDiagnostics.safePrefEnum(null));
        assertEquals("GOOGLE_TYPE", PostLoginDiagnostics.safePrefEnum("GOOGLE_TYPE"));
        assertEquals("1", PostLoginDiagnostics.safePrefEnum("1"));
        assertEquals("<redacted>", PostLoginDiagnostics.safePrefEnum("user@gmail.com"));
        assertEquals("<redacted>", PostLoginDiagnostics.safePrefEnum("abcdefghijklmnopqrstuvwxyz012345"));
    }

    @Test
    public void extractNonEmptyPrefKeysListsOnlySortedNonEmptyKeysWithoutValues() {
        Map<String, Object> sp = new HashMap<>();
        sp.put("PREF_USERTYPE", "GOOGLE_TYPE");
        sp.put("PREF_AUTOLOGIN_V2", Boolean.TRUE);
        sp.put("PREF_DISABLED_FLAG", Boolean.FALSE);
        sp.put("PREF_EMPTY_TOKEN", "");
        sp.put("PREF_ACCOUNT", "secret@gmail.com");

        String result = PostLoginDiagnostics.extractNonEmptyPrefKeys(sp);
        assertEquals("PREF_ACCOUNT,PREF_AUTOLOGIN_V2,PREF_USERTYPE", result);
        assertFalse(result.contains("secret@gmail.com"));
        assertFalse(result.contains("PREF_DISABLED_FLAG"));
        assertFalse(result.contains("PREF_EMPTY_TOKEN"));
    }

    @Test
    public void summarizeObjectFieldsReportsStructureWithoutLeakingPii() {
        SampleUserInfo info = new SampleUserInfo();
        String summary = PostLoginDiagnostics.summarizeObjectFields(info, SampleUserInfo.class, 24);

        assertTrue(summary.contains("S.sInitialized=true"));
        assertTrue(summary.contains("userId=nonEmpty"));
        assertTrue(summary.contains("email=nonEmpty"));
        assertTrue(summary.contains("thirdPlatform=google"));
        assertTrue(summary.contains("userType=GOOGLE_TYPE"));
        assertTrue(summary.contains("logined=true"));
        assertTrue(summary.contains("uidNum=nonzero"));
        assertTrue(summary.contains("extras=Map(1)"));
        assertFalse(summary.contains("1234567890"));
        assertFalse(summary.contains("secret@gmail.com"));
        assertFalse(summary.contains("987654321"));
        assertFalse(summary.contains("CONSTANT_TAG"));
        assertFalse(summary.contains("emptyToken"));
        assertFalse(summary.contains("zeroCount"));
    }

    @Test
    public void formatGameThreadsPrioritizesUnityMainAndKeepsDeepHttpCallerFrames() {
        Map<Thread, StackTraceElement[]> stacks = new LinkedHashMap<>();

        Thread noiseTouch = new Thread("VDTouchClient-33");
        stacks.put(noiseTouch, new StackTraceElement[] {
                new StackTraceElement("android.net.LocalSocketImpl", "readba_native", null, -2)
        });

        Thread noiseBugly = new Thread("BUGLY_ASYNC_UPLOAD");
        stacks.put(noiseBugly, new StackTraceElement[] {
                new StackTraceElement("libcore.io.Linux", "poll", null, -2)
        });

        Thread noiseDispatcher = new Thread("DefaultDispatcher-worker-1");
        stacks.put(noiseDispatcher, new StackTraceElement[] {
                new StackTraceElement("jdk.internal.misc.Unsafe", "park", null, -2),
                new StackTraceElement("kotlinx.coroutines.scheduling.CoroutineScheduler$Worker", "park", null, 838)
        });

        Thread unityMain = new Thread("UnityMain");
        stacks.put(unityMain, new StackTraceElement[] {
                new StackTraceElement("com.unity3d.player.UnityPlayer", "nativeRender", null, -2)
        });

        StackTraceElement[] deepQueueStack = new StackTraceElement[22];
        for (int i = 0; i < 20; i++) {
            deepQueueStack[i] = new StackTraceElement("com.android.okhttp.HttpLayer" + i, "step", null, i + 1);
        }
        deepQueueStack[20] = new StackTraceElement("com.games37.riversdk.net.LoginTask", "execute", null, 88);
        deepQueueStack[21] = new StackTraceElement("java.lang.Thread", "run", null, 1012);
        Thread queueThread = new Thread("queue-1-1");
        stacks.put(queueThread, deepQueueStack);

        String formatted = PostLoginDiagnostics.formatGameThreads(stacks);
        assertFalse(formatted.contains("VDTouchClient-33"));
        assertFalse(formatted.contains("BUGLY_ASYNC_UPLOAD"));
        assertFalse(formatted.contains("DefaultDispatcher-worker-1"));
        assertTrue(formatted.contains("thread=UnityMain"));
        assertTrue(formatted.contains("thread=queue-1-1"));
        assertTrue("Deep caller frame beyond 14 must be retained",
                formatted.contains("com.games37.riversdk.net.LoginTask.execute:88"));
        assertTrue("UnityMain must be prioritized before queue-1-1",
                formatted.indexOf("thread=UnityMain") < formatted.indexOf("thread=queue-1-1"));
    }

    @Test
    public void processLogcatFilterRemovesNoiseAndRedactsSensitiveFields() {
        List<String> lines = Arrays.asList(
                "11-29 10:37:17.050 E/ActivityThread(45600): Failed to find provider info for vcloudsettings",
                "11-29 10:37:17.060 E/ActivityThread(45600): Failed to find provider info for vcloudsettings",
                "11-29 10:37:17.100 I/Choreographer(45600): Skipped 35 frames",
                "11-29 10:37:17.200 I/AntContainer(45600): PostLogin probe (0ms)",
                "11-29 10:37:17.300 D/SqUtil(45600): onResult status=1 json={\"userId\":\"9988776655\",\"gameToken\":\"TokAbc1234567890XYZ987654\",\"loginAccount\":\"player@gmail.com\"}",
                "11-29 10:37:17.400 I/Unity(45600): SendSDKMessage loginSuccess jwt=eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NSJ9.sig123",
                "11-29 10:37:17.410 I/Unity(45600): SendSDKMessage loginSuccess jwt=eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NSJ9.sig123",
                "11-29 10:37:17.450 W/System.err(45600): java.lang.IllegalStateException: callback missing",
                "11-29 10:37:17.500 W/RiverSDK(45600): switch callback ignored for com.games37.sdk.SqUtil"
        );

        String out = PostLoginDiagnostics.filterAndSanitizeProcessLogcat(lines);
        assertTrue(out.contains("tags=["));
        assertFalse(out.contains("vcloudsettings"));
        assertFalse(out.contains("Skipped 35 frames"));
        assertFalse(out.contains("PostLogin probe (0ms)"));
        assertTrue(out.contains("D/SqUtil:"));
        assertTrue(out.contains("I/Unity:"));
        assertTrue(out.contains("(x2)"));
        assertTrue(out.contains("W/System.err:"));
        assertTrue(out.contains("W/RiverSDK:"));
        assertTrue(out.contains("com.games37.sdk.SqUtil"));
        assertFalse(out.contains("9988776655"));
        assertFalse(out.contains("TokAbc1234567890XYZ987654"));
        assertFalse(out.contains("player@gmail.com"));
        assertFalse(out.contains("eyJhbGciOiJIUzI1NiJ9"));
    }
}
