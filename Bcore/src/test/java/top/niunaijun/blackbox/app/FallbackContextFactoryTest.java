package top.niunaijun.blackbox.app;

import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;

import org.junit.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class FallbackContextFactoryTest {

    public static class CustomTestApplication extends Application {
    }

    private static ApplicationInfo appInfo(String pkg, String className) {
        ApplicationInfo info = new ApplicationInfo();
        info.packageName = pkg;
        info.className = className;
        return info;
    }

    @Test
    public void createPackageContext_returnsNullWhenNullAndPassesExpectedFlags() {
        assertNull(FallbackContextFactory.createPackageContext(null, new ContextWrapper(null)));
        assertNull(FallbackContextFactory.createPackageContext(appInfo("com.example", null), null));

        List<Integer> capturedFlags = new ArrayList<>();
        Context base = new ContextWrapper(null) {
            @Override
            public Context createPackageContext(String packageName, int flags) {
                capturedFlags.add(flags);
                return this;
            }
        };

        Context result = FallbackContextFactory.createPackageContext(appInfo("com.example", null), base);
        assertSame(base, result);
        assertEquals(
                Arrays.asList(Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY),
                capturedFlags
        );
    }

    @Test
    public void createMinimalPackageContext_escalatesFlagsBeforeFallingBackToWrapper() {
        List<Integer> attempts = new ArrayList<>();
        Context succeedingContext = new ContextWrapper(null) {
            @Override
            public String getPackageName() {
                return "resolved.pkg";
            }
        };
        Context base = new ContextWrapper(null) {
            @Override
            public Context createPackageContext(String packageName, int flags)
                    throws PackageManager.NameNotFoundException {
                attempts.add(flags);
                if (flags == Context.CONTEXT_IGNORE_SECURITY) {
                    return succeedingContext;
                }
                throw new PackageManager.NameNotFoundException(packageName);
            }
        };

        Context created = FallbackContextFactory.createMinimalPackageContext(appInfo("com.target", null), base);
        assertSame(succeedingContext, created);
        assertEquals(Arrays.asList(0, Context.CONTEXT_IGNORE_SECURITY), attempts);

        // When all 3 flag attempts fail, returns fallback wrapper with target packageName
        List<Integer> failingAttempts = new ArrayList<>();
        Context alwaysFailBase = new ContextWrapper(null) {
            @Override
            public Context createPackageContext(String packageName, int flags)
                    throws PackageManager.NameNotFoundException {
                failingAttempts.add(flags);
                throw new PackageManager.NameNotFoundException(packageName);
            }
        };

        Context fallback = FallbackContextFactory.createMinimalPackageContext(
                appInfo("com.target", null), alwaysFailBase);
        assertEquals(
                Arrays.asList(0, Context.CONTEXT_IGNORE_SECURITY, Context.CONTEXT_INCLUDE_CODE),
                failingAttempts
        );
        assertNotNull(fallback);
        assertEquals("com.target", fallback.getPackageName());
    }

    @Test
    public void createFallbackContext_returnsNullWhenBaseNullAndSurvivesBaseMethodExceptions() {
        assertNull(FallbackContextFactory.createFallbackContext("com.target", null));

        Context brokenBase = new ContextWrapper(null) {
            @Override
            public PackageManager getPackageManager() {
                throw new SecurityException("denied");
            }

            @Override
            public Resources getResources() {
                throw new RuntimeException("resources broken");
            }

            @Override
            public ClassLoader getClassLoader() {
                throw new RuntimeException("classloader broken");
            }

            @Override
            public Context getApplicationContext() {
                throw new RuntimeException("app context broken");
            }
        };

        Context fallback = FallbackContextFactory.createFallbackContext("com.target", brokenBase);
        assertNotNull(fallback);
        assertEquals("com.target", fallback.getPackageName());
        assertNull(fallback.getPackageManager());
        assertSame(ClassLoader.getSystemClassLoader(), fallback.getClassLoader());
        assertSame(fallback, fallback.getApplicationContext());
    }

    @Test
    public void buildCodePath_combinesBaseAndNonEmptySplitDirs() {
        assertNull(FallbackContextFactory.buildCodePath(null));

        ApplicationInfo info = appInfo("com.target", null);
        assertNull(FallbackContextFactory.buildCodePath(info));

        info.sourceDir = "/data/app/base.apk";
        info.splitSourceDirs = new String[]{"/data/app/split1.apk", "", null, "/data/app/split2.apk"};
        assertEquals(
                "/data/app/base.apk" + File.pathSeparator + "/data/app/split1.apk"
                        + File.pathSeparator + "/data/app/split2.apk",
                FallbackContextFactory.buildCodePath(info)
        );
    }

    @Test
    public void getClassLoader_defaultsToSystemClassLoaderWhenNoSourceDir() {
        assertSame(ClassLoader.getSystemClassLoader(), FallbackContextFactory.getClassLoader(null));
        assertSame(ClassLoader.getSystemClassLoader(),
                FallbackContextFactory.getClassLoader(appInfo("com.target", null)));
    }

    @Test
    public void createApplicationWithFallback_loadsValidClassAndWrapsMissingClass() {
        Context base = new ContextWrapper(null);

        Application loaded = FallbackContextFactory.createApplicationWithFallback(
                appInfo("com.target", CustomTestApplication.class.getName()), base);
        assertTrue(loaded instanceof CustomTestApplication);

        Application wrapper = FallbackContextFactory.createApplicationWithFallback(
                appInfo("com.target", "com.nonexistent.MissingApp"), base);
        assertNotNull(wrapper);
        wrapper.onCreate();
    }

    @Test
    public void createMinimalApplication_reportsPackageNameAndSelfAsApplicationContext() {
        Application app = FallbackContextFactory.createMinimalApplication(null, "com.minimal.app");
        assertNotNull(app);
        assertEquals("com.minimal.app", app.getPackageName());
        assertSame(app, app.getApplicationContext());
    }
}
