package vn.antcontainer;

import android.view.View;

import org.junit.Test;

import java.lang.reflect.Method;

import static org.junit.Assert.assertFalse;

public class RiverSdkLoginHookTest {

    private static final class TrackingLoginView extends View {
        boolean visibilityChanged;

        TrackingLoginView() {
            super(null);
        }

        @Override
        public Object getTag() {
            return "GlobalLoginContentView";
        }

        @Override
        public void setVisibility(int visibility) {
            visibilityChanged = true;
        }
    }

    @Test
    public void nativeFiveIconLoginUiIsPreserved() throws Exception {
        assertFalse("FORCE_EMAIL_LOGIN_UI must be false so Gmail/Facebook buttons stay visible",
                RiverSdkLoginHook.FORCE_EMAIL_LOGIN_UI);

        TrackingLoginView loginContentView = new TrackingLoginView();
        Method checkMethod = RiverSdkLoginHook.class.getDeclaredMethod("checkAndTransformViews", View.class);
        checkMethod.setAccessible(true);
        checkMethod.invoke(null, loginContentView);

        assertFalse("GlobalLoginContentView must not be hidden", loginContentView.visibilityChanged);
    }
}
