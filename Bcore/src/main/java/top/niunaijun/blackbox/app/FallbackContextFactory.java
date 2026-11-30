package top.niunaijun.blackbox.app;

import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;

import java.io.File;
import java.lang.reflect.Method;

import dalvik.system.PathClassLoader;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Builds fallback {@link Context} and {@link Application} instances when standard
 * LoadedApk / ActivityThread instantiation is unavailable or throws security restrictions.
 */
final class FallbackContextFactory {
    private static final String TAG = "BActivityThread";

    private FallbackContextFactory() {
    }

    static Context createPackageContext(ApplicationInfo info) {
        return createPackageContext(info, BlackBoxCore.getContext());
    }

    static Context createPackageContext(ApplicationInfo info, Context baseContext) {
        if (baseContext == null || info == null) {
            Slog.w(TAG, "createPackageContext unavailable for " + (info != null ? info.packageName : "null"));
            return null;
        }
        try {
            return baseContext.createPackageContext(info.packageName,
                    Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY);
        } catch (Exception e) {
            Slog.w(TAG, "createPackageContext failed for " + info.packageName, e);
            return null;
        }
    }

    static Context createMinimalPackageContext(ApplicationInfo info) {
        return createMinimalPackageContext(info, BlackBoxCore.getContext());
    }

    static Context createMinimalPackageContext(ApplicationInfo info, Context baseContext) {
        String packageName = info != null ? info.packageName : null;
        int[] flagAttempts = {
                0,
                Context.CONTEXT_IGNORE_SECURITY,
                Context.CONTEXT_INCLUDE_CODE
        };
        try {
            if (baseContext != null && packageName != null) {
                for (int flags : flagAttempts) {
                    try {
                        Context packageContext = baseContext.createPackageContext(packageName, flags);
                        if (packageContext != null) {
                            Slog.d(TAG, "Created package context (flags=" + flags + ") for " + packageName);
                            return packageContext;
                        }
                    } catch (Exception e) {
                        Slog.w(TAG, "createPackageContext(flags=" + flags + ") failed for "
                                + packageName + ": " + e.getMessage());
                    }
                }
            }
        } catch (Exception e) {
            Slog.e(TAG, "Failed to create minimal package context for " + packageName + ": " + e.getMessage());
        }
        Slog.w(TAG, "Using base context wrapper as fallback for " + packageName);
        return createFallbackContext(packageName, baseContext);
    }

    static Context createFallbackContext(String packageName) {
        return createFallbackContext(packageName, BlackBoxCore.getContext());
    }

    static Context createFallbackContext(String packageName, Context baseContext) {
        try {
            if (baseContext == null) {
                Slog.e(TAG, "Base context is null, cannot create fallback context");
                return null;
            }
            return new ContextWrapper(baseContext) {
                @Override
                public String getPackageName() {
                    return packageName;
                }

                @Override
                public PackageManager getPackageManager() {
                    try {
                        return baseContext.getPackageManager();
                    } catch (Exception e) {
                        Slog.w(TAG, "Error getting package manager from base context: " + e.getMessage());
                        return null;
                    }
                }

                @Override
                public Resources getResources() {
                    try {
                        return baseContext.getResources();
                    } catch (Exception e) {
                        Slog.w(TAG, "Error getting resources from base context: " + e.getMessage());
                        try {
                            return Resources.getSystem();
                        } catch (Exception e2) {
                            Slog.e(TAG, "Error getting system resources: " + e2.getMessage());
                            return null;
                        }
                    }
                }

                @Override
                public ClassLoader getClassLoader() {
                    try {
                        return baseContext.getClassLoader();
                    } catch (Exception e) {
                        Slog.w(TAG, "Error getting class loader from base context: " + e.getMessage());
                        try {
                            return ClassLoader.getSystemClassLoader();
                        } catch (Exception e2) {
                            Slog.e(TAG, "Error getting system class loader: " + e2.getMessage());
                            return null;
                        }
                    }
                }

                @Override
                public Context getApplicationContext() {
                    try {
                        return baseContext.getApplicationContext();
                    } catch (Exception e) {
                        Slog.w(TAG, "Error getting application context from base context: " + e.getMessage());
                        return this;
                    }
                }
            };
        } catch (Exception e) {
            Slog.e(TAG, "Failed to create fallback context for " + packageName + ": " + e.getMessage());
            return null;
        }
    }

    static Application createApplicationWithFallback(ApplicationInfo appInfo) {
        return createApplicationWithFallback(appInfo, BlackBoxCore.getContext());
    }

    static Application createApplicationWithFallback(ApplicationInfo appInfo, Context baseContext) {
        String className = appInfo != null ? appInfo.className : null;
        try {
            Application application = createApplication(appInfo, baseContext);
            if (application != null) {
                Slog.d(TAG, "Application created successfully: " + className);
                return application;
            }
        } catch (Exception e) {
            Slog.w(TAG, "Failed to create application normally: " + e.getMessage());
        }

        try {
            Slog.d(TAG, "Attempting fallback application creation");
            ClassLoader classLoader = getClassLoader(appInfo);
            if (classLoader == null) {
                Slog.w(TAG, "ClassLoader is null, using system class loader");
                classLoader = ClassLoader.getSystemClassLoader();
            }
            Class<?> appClass = classLoader.loadClass(className);
            Application application = (Application) appClass.newInstance();
            ensureApplicationBaseContext(application, appInfo, baseContext);
            Slog.d(TAG, "Fallback application creation successful");
            return application;
        } catch (Exception e) {
            Slog.e(TAG, "Fallback application creation failed: " + e.getMessage());
            try {
                Slog.d(TAG, "Creating minimal application wrapper");
                Application wrapper = new Application() {
                    @Override
                    public void onCreate() {
                        super.onCreate();
                        Slog.d(TAG, "Minimal application wrapper onCreate called");
                    }
                };
                ensureApplicationBaseContext(wrapper, appInfo, baseContext);
                return wrapper;
            } catch (Exception wrapperException) {
                Slog.e(TAG, "Failed to create minimal application wrapper", wrapperException);
                return null;
            }
        }
    }

    static Application createMinimalApplication(Context packageContext, String packageName) {
        try {
            Slog.d(TAG, "Creating minimal application for " + packageName);
            Application app = new Application() {
                @Override
                public void onCreate() {
                    super.onCreate();
                    Slog.d(TAG, "Minimal application onCreate called for " + packageName);
                }

                @Override
                public String getPackageName() {
                    return packageName;
                }

                @Override
                public Context getApplicationContext() {
                    return this;
                }
            };
            attachBaseContextIfPresent(app, packageContext, packageName);
            Slog.d(TAG, "Minimal application created successfully for " + packageName);
            return app;
        } catch (Exception e) {
            Slog.e(TAG, "Error creating minimal application for " + packageName, e);
            return null;
        }
    }

    static String buildCodePath(ApplicationInfo appInfo) {
        if (appInfo == null || appInfo.sourceDir == null) {
            return null;
        }
        StringBuilder codePath = new StringBuilder(appInfo.sourceDir);
        if (appInfo.splitSourceDirs != null) {
            for (String split : appInfo.splitSourceDirs) {
                if (split != null && !split.isEmpty()) {
                    codePath.append(File.pathSeparator).append(split);
                }
            }
        }
        return codePath.toString();
    }

    static ClassLoader getClassLoader(ApplicationInfo appInfo) {
        try {
            String codePath = buildCodePath(appInfo);
            if (codePath != null) {
                return new PathClassLoader(codePath, appInfo.nativeLibraryDir,
                        ClassLoader.getSystemClassLoader());
            }
            return ClassLoader.getSystemClassLoader();
        } catch (Exception e) {
            Slog.w(TAG, "Error getting class loader: " + e.getMessage());
            return ClassLoader.getSystemClassLoader();
        }
    }

    private static Application createApplication(ApplicationInfo appInfo, Context baseContext) {
        if (appInfo == null || appInfo.className == null) {
            return null;
        }
        try {
            ClassLoader classLoader = getClassLoader(appInfo);
            Class<?> appClass = classLoader.loadClass(appInfo.className);
            Application application = (Application) appClass.newInstance();
            ensureApplicationBaseContext(application, appInfo, baseContext);
            return application;
        } catch (Exception e) {
            Slog.e(TAG, "Error creating application: " + e.getMessage());
            return null;
        }
    }

    private static void ensureApplicationBaseContext(Application application, ApplicationInfo appInfo, Context baseContext) {
        String className = appInfo != null ? appInfo.className : "null";
        try {
            if (application.getBaseContext() != null) {
                Slog.d(TAG, "Application already has base context: " + className);
                return;
            }
            Context packageContext = createPackageContext(appInfo, baseContext);
            if (packageContext == null && appInfo != null) {
                Slog.w(TAG, "Could not create package context for application: " + className + ", using fallback");
                packageContext = createFallbackContext(appInfo.packageName, baseContext);
            }
            if (packageContext == null) {
                Slog.e(TAG, "Failed to create any context for application: " + className);
                return;
            }
            attachBaseContextIfPresent(application, packageContext, className);
        } catch (Exception e) {
            Slog.e(TAG, "Error ensuring application base context: " + e.getMessage());
        }
    }

    private static void attachBaseContextIfPresent(Application app, Context packageContext, String label) {
        if (packageContext == null) {
            Slog.w(TAG, "Package context is null, cannot attach base context for " + label);
            return;
        }
        try {
            Method attachBaseContext = Application.class.getDeclaredMethod("attachBaseContext", Context.class);
            attachBaseContext.setAccessible(true);
            attachBaseContext.invoke(app, packageContext);
            Slog.d(TAG, "Successfully attached base context for " + label);
        } catch (Exception e) {
            Slog.w(TAG, "Could not attach base context for " + label + ": " + e.getMessage());
        }
    }
}
