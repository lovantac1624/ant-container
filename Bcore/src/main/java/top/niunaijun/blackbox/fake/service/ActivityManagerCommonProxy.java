package top.niunaijun.blackbox.fake.service;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.IBinder;

import java.io.File;
import java.lang.reflect.Method;
import java.util.List;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.fake.provider.FileProviderHandler;
import top.niunaijun.blackbox.utils.ComponentUtils;
import top.niunaijun.blackbox.utils.MethodParameterUtils;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.compat.BuildCompat;
import top.niunaijun.blackbox.utils.compat.GamePackages;
import top.niunaijun.blackbox.utils.compat.StartActivityCompat;

import static android.content.pm.PackageManager.GET_META_DATA;


public class ActivityManagerCommonProxy {
    public static final String TAG = "CommonStub";

    @ProxyMethod("startActivity")
    public static class StartActivity extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceFirstAppPkg(args);
            Intent intent = getIntent(args);
            Slog.d(TAG, "Hook in : " + intent);
            assert intent != null;
            
            
            if (intent.getParcelableExtra("_B_|_target_") != null) {
                return method.invoke(who, args);
            }
            boolean googleTrace = top.niunaijun.blackbox.utils.compat.GoogleConnectivityCompat.applies(
                    BlackBoxCore.getHostPkg(), BActivityThread.getAppPackageName());
            if (googleTrace) {
                BActivityThread.reportBindDiagnostic("Google Activity launch requested: region=" + BActivityThread.getUserId()
                        + "; component=" + intent.getComponent() + "; package=" + intent.getPackage()
                        + "; expectsResult=" + (StartActivityCompat.getResultTo(args) != null
                        && StartActivityCompat.getRequestCode(args) >= 0));
            }
            if (ComponentUtils.isRequestInstall(intent)) {
                File file = FileProviderHandler.convertFile(BActivityThread.getApplication(), intent.getData());
                
                
                if (file != null && file.exists()) {
                    try {
                        PackageInfo packageInfo = BlackBoxCore.getPackageManager().getPackageArchiveInfo(file.getAbsolutePath(), 0);
                        if (packageInfo != null) {
                            String packageName = packageInfo.packageName;
                            String hostPackageName = BlackBoxCore.getHostPkg();
                            if (packageName.equals(hostPackageName)) {
                                Slog.w(TAG, "Blocked attempt to install BlackBox app from within BlackBox: " + packageName);
                                
                                return 0;
                            }
                        }
                    } catch (Exception e) {
                        Slog.w(TAG, "Could not verify if this is BlackBox app: " + e.getMessage());
                    }
                }
                
                if (BlackBoxCore.get().requestInstallPackage(file, BActivityThread.getUserId())) {
                    return 0;
                }
                intent.setData(FileProviderHandler.convertFileUri(BActivityThread.getApplication(), intent.getData()));
                return method.invoke(who, args);
            }
            String dataString = intent.getDataString();
            if (dataString != null && dataString.equals("package:" + BActivityThread.getAppPackageName())) {
                intent.setData(Uri.parse("package:" + BlackBoxCore.getHostPkg()));
            }

            // Keep the Google sign-in UI in the same region as the game. The real Android
            // activity sees the container as its caller and rejects the game's configuration.
            boolean regionalGoogleSignIn = GamePackages.isAntLegion(BActivityThread.getAppPackageName())
                    && "com.google.android.gms".equals(intent.getPackage())
                    && "com.google.android.gms.auth.GOOGLE_SIGN_IN".equals(intent.getAction())
                    && intent.getComponent() == null;
            if (regionalGoogleSignIn) {
                intent.setComponent(new ComponentName("com.google.android.gms",
                        "com.google.android.gms.auth.api.signin.ui.SignInActivity"));
            }

            ResolveInfo resolveInfo = BlackBoxCore.getBPackageManager().resolveActivity(
                    intent,
                    GET_META_DATA,
                    StartActivityCompat.getResolvedType(args),
                    BActivityThread.getUserId());
            if (resolveInfo == null) {
                String origPackage = intent.getPackage();
                if (intent.getPackage() == null && intent.getComponent() == null) {
                    intent.setPackage(BActivityThread.getAppPackageName());
                } else {
                    origPackage = intent.getPackage();
                }
                resolveInfo = BlackBoxCore.getBPackageManager().resolveActivity(
                        intent,
                        GET_META_DATA,
                        StartActivityCompat.getResolvedType(args),
                        BActivityThread.getUserId());
                if (resolveInfo == null) {
                    intent.setPackage(origPackage);
                    if (regionalGoogleSignIn) {
                        BActivityThread.reportBindDiagnostic("Google SignIn Activity unavailable in region "
                                + BActivityThread.getUserId());
                        throw new android.content.ActivityNotFoundException("Google SignIn Activity unavailable in region");
                    }
                    if (googleTrace) BActivityThread.reportBindDiagnostic("Google Activity launch routed to Android: component="
                            + intent.getComponent() + "; package=" + intent.getPackage());
                    return method.invoke(who, args);
                }
            }


            intent.setExtrasClassLoader(who.getClass().getClassLoader());
            intent.setComponent(new ComponentName(resolveInfo.activityInfo.packageName, resolveInfo.activityInfo.name));
            int launchResult = BlackBoxCore.getBActivityManager().startActivityAms(BActivityThread.getUserId(),
                    StartActivityCompat.getIntent(args),
                    StartActivityCompat.getResolvedType(args),
                    StartActivityCompat.getResultTo(args),
                    StartActivityCompat.getResultWho(args),
                    StartActivityCompat.getRequestCode(args),
                    StartActivityCompat.getFlags(args),
                    StartActivityCompat.getOptions(args));
            if (googleTrace || regionalGoogleSignIn) {
                BActivityThread.reportBindDiagnostic("Google Activity launch routed to region: region=" + BActivityThread.getUserId()
                        + "; component=" + intent.getComponent() + "; launchResult=" + launchResult);
                return launchResult;
            }
            return 0;
        }

        private Intent getIntent(Object[] args) {
            int index;
            if (BuildCompat.isR()) {
                index = 3;
            } else {
                index = 2;
            }
            if (args[index] instanceof Intent) {
                return (Intent) args[index];
            }
            for (Object arg : args) {
                if (arg instanceof Intent) {
                    return (Intent) arg;
                }
            }
            return null;
        }
    }

    @ProxyMethod("startActivities")
    public static class StartActivities extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            int index = getIntents();
            Intent[] intents = (Intent[]) args[index++];
            String[] resolvedTypes = (String[]) args[index++];
            IBinder resultTo = (IBinder) args[index++];
            Bundle options = (Bundle) args[index];
            
            if (!ComponentUtils.isSelf(intents)) {
                return method.invoke(who, args);
            }

            for (Intent intent : intents) {
                intent.setExtrasClassLoader(who.getClass().getClassLoader());
            }
            return BlackBoxCore.getBActivityManager().startActivities(BActivityThread.getUserId(),
                    intents, resolvedTypes, resultTo, options);
        }

        public int getIntents() {
            if (BuildCompat.isR()) {
                return 3;
            }
            return 2;
        }
    }

    @ProxyMethod("startIntentSenderForResult")
    public static class StartIntentSenderForResult extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("activityResumed")
    public static class ActivityResumed extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            BlackBoxCore.getBActivityManager().onActivityResumed((IBinder) args[0]);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("activityDestroyed")
    public static class ActivityDestroyed extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            BlackBoxCore.getBActivityManager().onActivityDestroyed((IBinder) args[0]);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("finishActivity")
    public static class FinishActivity extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            BlackBoxCore.getBActivityManager().onFinishActivity((IBinder) args[0]);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getAppTasks")
    public static class GetAppTasks extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceFirstAppPkg(args);
            return method.invoke(who, args);
        }
    }

    public static String resolveGuestCaller(int userId) {
        try {
            List<android.content.pm.PackageInfo> installed = BlackBoxCore.getBPackageManager().getInstalledPackages(0, userId);
            if (installed != null) {
                for (android.content.pm.PackageInfo info : installed) {
                    if (info != null && info.packageName != null) {
                        String pkg = info.packageName;
                        if (!pkg.equals(BlackBoxCore.getHostPkg()) && !pkg.startsWith("com.google.android.")) {
                            return pkg;
                        }
                    }
                }
            }
        } catch (Throwable error) {
            Slog.d(TAG, "Unable to extract package name from args: " + error.getMessage());
        }
        return null;
    }

    @ProxyMethod("getCallingPackage")
    public static class getCallingPackage extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            String caller = BlackBoxCore.getBActivityManager().getCallingPackage((IBinder) args[0], BActivityThread.getUserId());
            if (caller == null || BlackBoxCore.getHostPkg().equals(caller)) {
                if (top.niunaijun.blackbox.utils.compat.GoogleConnectivityCompat.applies(
                        BlackBoxCore.getHostPkg(), BActivityThread.getAppPackageName())) {
                    String guest = resolveGuestCaller(BActivityThread.getUserId());
                    if (guest != null) caller = guest;
                }
            }
            if (top.niunaijun.blackbox.utils.compat.GoogleConnectivityCompat.applies(
                    BlackBoxCore.getHostPkg(), BActivityThread.getAppPackageName())) {
                BActivityThread.reportBindDiagnostic("Google Activity caller: method=getCallingPackage; package=" + caller);
            }
            return caller;
        }
    }

    @ProxyMethod("getLaunchedFromPackage")
    public static class GetLaunchedFromPackage extends MethodHook {
        @Override protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (top.niunaijun.blackbox.utils.compat.GoogleConnectivityCompat.applies(
                    BlackBoxCore.getHostPkg(), BActivityThread.getAppPackageName())) {
                String caller = BlackBoxCore.getBActivityManager().getCallingPackage((IBinder) args[0], BActivityThread.getUserId());
                if (caller == null || BlackBoxCore.getHostPkg().equals(caller)) {
                    caller = resolveGuestCaller(BActivityThread.getUserId());
                }
                BActivityThread.reportBindDiagnostic("Google Activity caller: method=getLaunchedFromPackage; package=" + caller);
                if (caller != null && !BlackBoxCore.getHostPkg().equals(caller)) return caller;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getLaunchedFromUid")
    public static class GetLaunchedFromUid extends MethodHook {
        @Override protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (top.niunaijun.blackbox.utils.compat.GoogleConnectivityCompat.applies(
                    BlackBoxCore.getHostPkg(), BActivityThread.getAppPackageName())) {
                String caller = BlackBoxCore.getBActivityManager().getCallingPackage((IBinder) args[0], BActivityThread.getUserId());
                if (caller == null || BlackBoxCore.getHostPkg().equals(caller)) {
                    caller = resolveGuestCaller(BActivityThread.getUserId());
                }
                if (caller != null && !BlackBoxCore.getHostPkg().equals(caller)) {
                    android.content.pm.ApplicationInfo info = BlackBoxCore.getBPackageManager()
                            .getApplicationInfo(caller, 0, BActivityThread.getUserId());
                    if (info != null) return info.uid;
                }
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getCallingActivity")
    public static class getCallingActivity extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            ComponentName caller = BlackBoxCore.getBActivityManager().getCallingActivity((IBinder) args[0], BActivityThread.getUserId());
            if (caller == null || BlackBoxCore.getHostPkg().equals(caller.getPackageName())) {
                if (top.niunaijun.blackbox.utils.compat.GoogleConnectivityCompat.applies(
                        BlackBoxCore.getHostPkg(), BActivityThread.getAppPackageName())) {
                    String guest = resolveGuestCaller(BActivityThread.getUserId());
                    if (guest != null) {
                        return new ComponentName(guest, "com.google.android.gms.auth.api.signin.internal.SignInHubActivity");
                    }
                }
            }
            return caller;
        }
    }
}
