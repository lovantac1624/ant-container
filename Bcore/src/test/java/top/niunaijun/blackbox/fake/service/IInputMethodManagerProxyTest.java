package top.niunaijun.blackbox.fake.service;

import android.text.InputType;
import android.view.inputmethod.EditorInfo;

import org.junit.Test;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class IInputMethodManagerProxyTest {

    private interface FakeIImm {}

    @SuppressWarnings("unused")
    private static final class FakeImmHolder {
        private FakeIImm mService;
    }

    @SuppressWarnings("unused")
    private static final class FakeApi34Invoker {
        private static final FakeIImm CONSTANT_IGNORED = new FakeIImm() {};
        private static volatile boolean sIsAvailable = true;
        private static volatile FakeIImm sServiceCache;
    }

    @SuppressWarnings("unused")
    private static final class FakeApi33Invoker {
        private static FakeIImm sService;
    }

    @Test
    public void hideSoftInputMethodsNeverTriggerShowNotification() {
        assertFalse(IInputMethodManagerProxy.shouldNotifyShowMethod("hideSoftInputFromWindow"));
        assertFalse(IInputMethodManagerProxy.shouldNotifyShowMethod("hideSoftInputFromInputMethod"));
        assertFalse(IInputMethodManagerProxy.shouldNotifyShowMethod("hideMySoftInput"));
        assertFalse(IInputMethodManagerProxy.shouldNotifyShowMethod("hideSoftInput"));
        assertFalse(IInputMethodManagerProxy.shouldNotifyShowMethod(null));
        assertFalse(IInputMethodManagerProxy.shouldNotifyShowMethod(""));
    }

    @Test
    public void showAndToggleSoftInputMethodsTriggerNotification() {
        assertTrue(IInputMethodManagerProxy.shouldNotifyShowMethod("showSoftInput"));
        assertTrue(IInputMethodManagerProxy.shouldNotifyShowMethod("showSoftInputUnchecked"));
        assertTrue(IInputMethodManagerProxy.shouldNotifyShowMethod("toggleSoftInput"));
    }

    @Test
    public void startInputAndFocusMethodsMatchExpectedNames() {
        assertTrue(IInputMethodManagerProxy.shouldNotifyStartInputMethod("startInputOrWindowGainedFocus"));
        assertTrue(IInputMethodManagerProxy.shouldNotifyStartInputMethod("startInput"));
        assertFalse(IInputMethodManagerProxy.shouldNotifyStartInputMethod("hideSoftInputFromWindow"));
        assertFalse(IInputMethodManagerProxy.shouldNotifyStartInputMethod(null));
    }

    @Test
    public void hideSoftInputMethodsTriggerHideNotification() {
        assertTrue(IInputMethodManagerProxy.shouldNotifyHideMethod("hideSoftInputFromWindow"));
        assertTrue(IInputMethodManagerProxy.shouldNotifyHideMethod("hideSoftInputFromInputMethod"));
        assertTrue(IInputMethodManagerProxy.shouldNotifyHideMethod("hideMySoftInput"));
        assertTrue(IInputMethodManagerProxy.shouldNotifyHideMethod("hideSoftInput"));
        assertFalse(IInputMethodManagerProxy.shouldNotifyHideMethod("showSoftInput"));
        assertFalse(IInputMethodManagerProxy.shouldNotifyHideMethod(null));
        assertFalse(IInputMethodManagerProxy.shouldNotifyHideMethod(""));
    }

    @Test
    public void globalInvokerHookFindsAndReplacesApi34ServiceCacheField() {
        FakeIImm proxy = new FakeIImm() {};
        FakeIImm other = new FakeIImm() {};
        FakeApi34Invoker.sServiceCache = null;

        Field field = IInputMethodManagerProxy.findServiceCacheField(FakeApi34Invoker.class, proxy.getClass());
        assertNotNull(field);
        assertEquals("sServiceCache", field.getName());

        assertTrue(IInputMethodManagerProxy.hookGlobalInvokerClass(FakeApi34Invoker.class, proxy));
        assertSame(proxy, FakeApi34Invoker.sServiceCache);
        assertFalse(IInputMethodManagerProxy.isGlobalInvokerBadEnv(FakeApi34Invoker.class, proxy));

        FakeApi34Invoker.sServiceCache = other;
        assertTrue(IInputMethodManagerProxy.isGlobalInvokerBadEnv(FakeApi34Invoker.class, proxy));
    }

    @Test
    public void globalInvokerHookSupportsLegacySServiceField() {
        FakeIImm proxy = new FakeIImm() {};
        FakeApi33Invoker.sService = null;

        assertTrue(IInputMethodManagerProxy.hookGlobalInvokerClass(FakeApi33Invoker.class, proxy));
        assertSame(proxy, FakeApi33Invoker.sService);
        assertFalse(IInputMethodManagerProxy.isGlobalInvokerBadEnv(FakeApi33Invoker.class, proxy));
    }

    @Test
    public void sanitizeImmArgs_rewritesEditorInfoPackageAndPreservesFields() {
        EditorInfo ei = new EditorInfo();
        ei.packageName = "com.global.antgameru";
        ei.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS;
        ei.imeOptions = EditorInfo.IME_ACTION_DONE;
        ei.fieldId = 42;

        // Bitmask flags 1 and 2 in startInputOrWindowGainedFocus MUST NOT be altered as userId
        Object[] args = new Object[]{ 1, null, null, 2, 16, 0, ei, null, null, 34, 0 };
        IInputMethodManagerProxy.sanitizeImmArgs(
                "startInputOrWindowGainedFocus",
                args,
                "vn.antcontainer.experimental",
                0,
                1,
                "com.global.antgameru"::equals);

        assertEquals("vn.antcontainer.experimental", ei.packageName);
        assertEquals(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, ei.inputType);
        assertEquals(EditorInfo.IME_ACTION_DONE, ei.imeOptions);
        assertEquals(42, ei.fieldId);
        assertEquals(1, args[0]);
        assertEquals(2, args[3]);
    }

    @Test
    public void sanitizeImmArgs_rewritesVirtualPkgAndQueryUserIdWithoutTouchingGboardImeId() {
        String gboardId = "com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME";
        Object[] subtypeArgs = new Object[]{ gboardId, true, 5 };
        IInputMethodManagerProxy.sanitizeImmArgs(
                "getEnabledInputMethodSubtypeList",
                subtypeArgs,
                "vn.antcontainer.experimental",
                0,
                5,
                "com.global.antgameru"::equals);
        assertEquals(gboardId, subtypeArgs[0]);
        assertEquals(0, subtypeArgs[2]);

        Object[] listAsUserArgs = new Object[]{ 5, 1 };
        IInputMethodManagerProxy.sanitizeImmArgs(
                "getInputMethodListAsUser",
                listAsUserArgs,
                "vn.antcontainer.experimental",
                0,
                5,
                "com.global.antgameru"::equals);
        assertEquals(0, listAsUserArgs[0]);
        assertEquals(1, listAsUserArgs[1]);

        Object[] pkgArgs = new Object[]{ "com.global.antgameru", gboardId };
        IInputMethodManagerProxy.sanitizeImmArgs(
                "someCall",
                pkgArgs,
                "vn.antcontainer.experimental",
                0,
                5,
                "com.global.antgameru"::equals);
        assertEquals("vn.antcontainer.experimental", pkgArgs[0]);
        assertEquals(gboardId, pkgArgs[1]);
    }

    @Test
    public void hookImmInstanceMap_replacesServiceInAllMapEntries() throws Exception {
        FakeIImm proxy = new FakeIImm() {};
        FakeImmHolder d0 = new FakeImmHolder();
        FakeImmHolder d4 = new FakeImmHolder();
        Map<Integer, FakeImmHolder> map = new HashMap<>();
        map.put(0, d0);
        map.put(4, d4);

        Field field = FakeImmHolder.class.getDeclaredField("mService");
        field.setAccessible(true);
        int hooked = IInputMethodManagerProxy.hookImmInstanceMap(map, field, proxy);

        assertEquals(2, hooked);
        assertSame(proxy, d0.mService);
        assertSame(proxy, d4.mService);
    }
}
