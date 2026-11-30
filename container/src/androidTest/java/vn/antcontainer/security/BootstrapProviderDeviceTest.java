package vn.antcontainer.security;

import android.content.ComponentName;
import android.content.ContentProviderClient;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.net.Uri;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertEquals;

/**
 * Connected-device regression (Android 13/14): checks the actual installed package
 * and a same-UID provider lookup. The external-UID denial must ALSO be tested via
 * adb shell or a second signed-differently probe application; this is NOT that test.
 */
@RunWith(AndroidJUnit4.class)
public class BootstrapProviderDeviceTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Test public void installedStubProvidersArePrivate() throws Exception {
        for (int index : new int[]{0, 1, 49}) {
            String name = "top.niunaijun.blackbox.proxy.ProxyContentProvider$P" + index;
            ProviderInfo provider = context.getPackageManager().getProviderInfo(
                    new ComponentName(context.getPackageName(), name), 0);
            assertNotNull(provider);
            assertFalse("Provider must be private: " + name, provider.exported);
            assertEquals(context.getPackageName() + ".proxy_content_provider_" + index,
                    provider.authority);
        }
    }

    @Test public void hostCanResolveItsPrivateProvider() {
        String authority = context.getPackageName() + ".proxy_content_provider_0";
        Uri uri = Uri.parse("content://" + authority);
        try (ContentProviderClient client =
                     context.getContentResolver().acquireUnstableContentProviderClient(uri)) {
            assertNotNull("Host UID should be able to acquire internal provider", client);
        }
    }
}
