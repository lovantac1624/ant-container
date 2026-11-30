package top.niunaijun.blackbox.fake.service;

import android.view.WindowManager;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class IWindowSessionProxyTest {

    @Test
    public void fixWindowLayoutParams_rewritesPackageNameAndRespectsFlagSecureOption() {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams();
        lp.packageName = "com.global.antgameru";
        lp.flags = WindowManager.LayoutParams.FLAG_SECURE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;

        Object[] args = new Object[]{ null, lp, 0, 4 };
        IWindowSessionProxy.fixWindowLayoutParams(args, "vn.antcontainer.experimental", true);

        assertEquals("vn.antcontainer.experimental", lp.packageName);
        assertEquals(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, lp.flags);

        lp.packageName = "com.global.antgameru";
        lp.flags = WindowManager.LayoutParams.FLAG_SECURE;
        IWindowSessionProxy.fixWindowLayoutParams(args, "vn.antcontainer.experimental", false);
        assertEquals("vn.antcontainer.experimental", lp.packageName);
        assertEquals(WindowManager.LayoutParams.FLAG_SECURE, lp.flags);
    }

    @Test
    public void fixUserIdArg_rewritesVirtualUserForApi30AndApi31LayoutsWithoutTouchingDisplayId() {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams();

        // API 31+ addToDisplayAsUser(window, attrs, viewVisibility, displayId, userId, ...)
        Object[] api31Args = new Object[]{ null, lp, 0, 4, 4, null };
        IWindowSessionProxy.fixUserIdArg(api31Args, "addToDisplayAsUser", 0, 4);
        assertEquals(4, api31Args[3]); // displayId untouched
        assertEquals(0, api31Args[4]); // userId rewritten to host user 0

        // API 30 addToDisplayAsUser(window, seq, attrs, viewVisibility, displayId, userId, ...)
        Object[] api30Args = new Object[]{ null, 4, lp, 0, 4, 4, null };
        IWindowSessionProxy.fixUserIdArg(api30Args, "addToDisplayAsUser", 0, 4);
        assertEquals(4, api30Args[1]); // seq untouched
        assertEquals(4, api30Args[4]); // displayId untouched
        assertEquals(0, api30Args[5]); // userId rewritten to host user 0

        // Non-AsUser methods remain untouched
        Object[] plainArgs = new Object[]{ null, lp, 0, 4, 4 };
        IWindowSessionProxy.fixUserIdArg(plainArgs, "addToDisplay", 0, 4);
        assertEquals(4, plainArgs[4]);
    }

    @Test
    public void shouldStripFlagSecure_alwaysStripsOnVirtualDisplayEvenWhenConfigDisabled() {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams();
        Object[] vdArgsApi31 = new Object[]{ null, lp, 0, 44, 0, null };
        Object[] vdArgsApi30 = new Object[]{ null, 7, lp, 0, 44, 0, null };
        Object[] defaultDisplayArgs = new Object[]{ null, lp, 0, 0, 0, null };

        assertEquals(44, IWindowSessionProxy.extractDisplayId(vdArgsApi31));
        assertEquals(44, IWindowSessionProxy.extractDisplayId(vdArgsApi30));
        assertEquals(0, IWindowSessionProxy.extractDisplayId(defaultDisplayArgs));

        assertTrue(IWindowSessionProxy.shouldStripFlagSecure(false, vdArgsApi31));
        assertTrue(IWindowSessionProxy.shouldStripFlagSecure(false, vdArgsApi30));
        assertFalse(IWindowSessionProxy.shouldStripFlagSecure(false, defaultDisplayArgs));
        assertTrue(IWindowSessionProxy.shouldStripFlagSecure(true, defaultDisplayArgs));
    }
}
