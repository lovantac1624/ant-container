package vn.antcontainer;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ContainerApplicationActivityFilterTest {

    @Test
    public void realGameActivitiesAreRecognized() {
        assertTrue(ContainerApplication.isGameActivityName(
                "com.global.antgameru", "com.games37.sdk.AtlasPluginDemoActivity"));
        assertTrue(ContainerApplication.isGameActivityName(
                "com.global.antgameru", "com.games37.riversdk.core.login.activity.SDKLoginActivity"));
        assertTrue(ContainerApplication.isGameActivityName(
                "com.global.antgameru", "com.games37.riversdk.core.webveiew.WebViewActivity"));
    }

    @Test
    public void googleAuthAndAddAccountActivitiesAreNeverClassifiedAsGameActivities() {
        assertFalse(ContainerApplication.isGameActivityName(
                "com.google.android.gms", "com.google.android.gms.common.account.AccountPickerActivity"));
        assertFalse(ContainerApplication.isGameActivityName(
                "com.google.android.gms", "com.google.android.gms.auth.uiflows.common.UnpackingRedirectActivity"));
        assertFalse(ContainerApplication.isGameActivityName(
                "com.google.android.gms", "com.google.android.gms.auth.uiflows.addaccount.AccountIntroActivity"));
        assertFalse(ContainerApplication.isGameActivityName(
                "com.google.android.gms", "com.google.android.gms.auth.uiflows.addaccount.WrapperControlledActivity"));
        assertFalse(ContainerApplication.isGameActivityName(
                "com.google.android.gms", "com.google.android.gms.auth.uiflows.addaccount.PreAddAccountActivity"));
        assertFalse(ContainerApplication.isGameActivityName(
                "com.google.android.gms", "com.google.android.gms.auth.uiflows.minutemaid.MinuteMaidActivity"));
        assertFalse(ContainerApplication.isGameActivityName(
                "com.global.antgameru", "com.google.android.gms.auth.api.signin.internal.SignInHubActivity"));
        assertFalse(ContainerApplication.isGameActivityName(
                "com.global.antgameru", "com.games37.riversdk.functions.googleplay.login.GoogleActivity"));
        assertFalse(ContainerApplication.isGameActivityName(
                "vn.antcontainer.experimental", "top.niunaijun.blackbox.proxy.ProxyPendingActivity$P2"));
        assertFalse(ContainerApplication.isGameActivityName(null, null));
    }
}
