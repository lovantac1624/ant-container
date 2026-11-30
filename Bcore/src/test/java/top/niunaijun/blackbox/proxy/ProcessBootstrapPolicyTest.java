package top.niunaijun.blackbox.proxy;

import org.junit.Test;
import static org.junit.Assert.assertThrows;

/** Pure contract tests; see androidTest for provider/manifest integration. */
public class ProcessBootstrapPolicyTest {
    @Test public void callerWithHostUidIsAllowed() {
        ProcessBootstrapPolicy.enforceHostUid(10342, 10342);
    }

    @Test public void foreignUidIsRejected() {
        assertThrows(SecurityException.class,
                () -> ProcessBootstrapPolicy.enforceHostUid(2000, 10342));
    }

    @Test public void rootUidIsNotAutomaticallyTrusted() {
        assertThrows(SecurityException.class,
                () -> ProcessBootstrapPolicy.enforceHostUid(0, 10342));
    }

    @Test public void validBootstrapConfigPasses() {
        ProcessBootstrapPolicy.validateConfig("com.global.antgameru", "com.global.antgameru:p0", 0);
    }

    @Test public void emptyOrInvalidConfigFails() {
        assertThrows(IllegalArgumentException.class,
                () -> ProcessBootstrapPolicy.validateConfig("", "p0", 0));
        assertThrows(IllegalArgumentException.class,
                () -> ProcessBootstrapPolicy.validateConfig("com.example", "  ", 0));
        assertThrows(IllegalArgumentException.class,
                () -> ProcessBootstrapPolicy.validateConfig("com.example", "p0", -1));
        assertThrows(IllegalArgumentException.class,
                () -> ProcessBootstrapPolicy.validateConfig(null, "p0", 0));
    }
}
