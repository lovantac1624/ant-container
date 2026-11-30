package vn.antcontainer.adb;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LocalAdbClientSanitizeTest {

    @Test
    public void stripsNewlinesAndControlCharactersToPreventShellBreakout() {
        String malicious = "hello\nrm -rf /sdcard\r\nworld\u0000";
        String sanitized = LocalAdbClient.sanitizeShellInputText(malicious);
        assertFalse(sanitized.contains("\n"));
        assertFalse(sanitized.contains("\r"));
        assertFalse(sanitized.contains("\u0000"));
        assertEquals("hellorm%s-rf%s/sdcardworld", sanitized);
    }

    @Test
    public void escapesSingleQuotesAndSpaces() {
        assertEquals("can'\\''t%sstop", LocalAdbClient.sanitizeShellInputText("can't stop"));
        assertEquals("a%sb", LocalAdbClient.sanitizeShellInputText("a\tb"));
        assertEquals("", LocalAdbClient.sanitizeShellInputText(null));
        assertEquals("", LocalAdbClient.sanitizeShellInputText(""));
    }

    @Test
    public void routesOnlyShortTouchAndKeyInputToInteractiveShell() {
        assertFalse(LocalAdbClient.shouldUseExecStream("input -d 4 tap 300 400"));
        assertFalse(LocalAdbClient.shouldUseExecStream("input -d 4 swipe 100 200 300 400 80"));
        assertFalse(LocalAdbClient.shouldUseExecStream("input -d 4 keyevent 4"));
        assertFalse(LocalAdbClient.shouldUseExecStream("input tap 10 20"));

        assertTrue(LocalAdbClient.shouldUseExecStream(
                "am start -n 'vn.antcontainer.experimental/.MainActivity' --display 4 -f 0x10800000"));
        assertTrue(LocalAdbClient.shouldUseExecStream("settings put global policy_control immersive.status=*"));
        assertTrue(LocalAdbClient.shouldUseExecStream("input -d 4 text 'hello%sworld'"));
        assertTrue(LocalAdbClient.shouldUseExecStream("input tap 1 2\nid"));
        assertTrue(LocalAdbClient.shouldUseExecStream(
                "input -d 4 swipe 1000000000 2000000000 3000000000 4000000000 50000000000000000000000"));
        assertTrue(LocalAdbClient.shouldUseExecStream(""));
        assertTrue(LocalAdbClient.shouldUseExecStream(null));
    }
}
