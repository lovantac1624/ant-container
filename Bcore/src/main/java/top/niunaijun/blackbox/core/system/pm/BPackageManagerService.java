package top.niunaijun.blackbox.core.system.pm;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageParser;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Binder;
import android.os.RemoteException;
import android.text.TextUtils;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.GmsCore;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.core.system.BProcessManagerService;
import top.niunaijun.blackbox.core.system.ISystemService;
import top.niunaijun.blackbox.core.system.ProcessRecord;
import top.niunaijun.blackbox.core.system.user.BUserHandle;
import top.niunaijun.blackbox.core.system.user.BUserInfo;
import top.niunaijun.blackbox.core.system.user.BUserManagerService;
import top.niunaijun.blackbox.entity.pm.InstallOption;
import top.niunaijun.blackbox.entity.pm.InstallResult;
import top.niunaijun.blackbox.entity.pm.InstalledPackage;
import top.niunaijun.blackbox.utils.AbiUtils;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.SplitApkUtils;
import top.niunaijun.blackbox.utils.compat.PackageParserCompat;


import static android.content.pm.PackageManager.MATCH_DIRECT_BOOT_UNAWARE;



public class BPackageManagerService extends IBPackageManagerService.Stub implements ISystemService {
    public static final String TAG = "BPackageManagerService";
    public static BPackageManagerService sService = new BPackageManagerService();
    private final Settings mSettings = new Settings();
    private final ComponentResolver mComponentResolver;
    private static final BUserManagerService sUserManager = BUserManagerService.get();
    private final List<PackageMonitor> mPackageMonitors = new ArrayList<>();

    final Map<String, BPackageSettings> mPackages = mSettings.mPackages;
    // User removal must use the same lock order as installation: install -> user -> packages.
    public final Object mInstallLock = new Object();

    public static BPackageManagerService get() {
        return sService;
    }

    public BPackageManagerService() {
        mComponentResolver = new ComponentResolver();
        IntentFilter filter = new IntentFilter();
        filter.addAction("android.intent.action.PACKAGE_ADDED");
        filter.addAction("android.intent.action.PACKAGE_REMOVED");
        filter.addDataScheme("package");
        BlackBoxCore.getContext()
                .registerReceiver(mPackageChangedHandler, filter);
    }

    private final BroadcastReceiver mPackageChangedHandler = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (!TextUtils.isEmpty(action)) {
                if ("android.intent.action.PACKAGE_ADDED".equals(action) || "android.intent.action.PACKAGE_REMOVED".equals(action)) {
                    mSettings.scanPackage();
                }
            }
        }
    };

    @Override
    public ApplicationInfo getApplicationInfo(String packageName, int flags, int userId) {
        if (Objects.equals(packageName, BlackBoxCore.getHostPkg())) {
            try {
                return BlackBoxCore.getPackageManager().getApplicationInfo(packageName, flags);
            } catch (PackageManager.NameNotFoundException e) {
                e.printStackTrace();
            }
            return null;
        }
        if (!sUserManager.exists(userId)) return null;
        flags = updateFlags(flags, userId);
        
        synchronized (mPackages) {
            
            BPackageSettings ps = mPackages.get(packageName);
            if (ps != null) {
                BPackage p = ps.pkg;
                return PackageManagerCompat.generateApplicationInfo(p, flags, ps.readUserState(userId), userId);
            }
        }
        return null;
    }

    @Override
    public ResolveInfo resolveService(Intent intent, int flags, String resolvedType, int userId) {
        if (!sUserManager.exists(userId)) return null;
        List<ResolveInfo> query = queryIntentServicesInternal(
                intent, resolvedType, flags, userId);
        if (query != null) {
            if (query.size() >= 1) {
                
                
                return query.get(0);
            }
        }
        return null;
    }

    private List<ResolveInfo> queryIntentServicesInternal(Intent intent, String resolvedType, int flags, int userId) {
        ComponentName comp = intent.getComponent();
        if (comp == null) {
            if (intent.getSelector() != null) {
                intent = intent.getSelector();
                comp = intent.getComponent();
            }
        }
        if (comp != null) {
            final List<ResolveInfo> list = new ArrayList<>(1);
            final ServiceInfo si = getServiceInfo(comp, flags, userId);
            if (si != null) {
                
                
                
                
                final ResolveInfo ri = new ResolveInfo();
                ri.serviceInfo = si;
                list.add(ri);
            }
            return list;
        }

        
        synchronized (mPackages) {
            String pkgName = intent.getPackage();
            if (pkgName != null) {
                BPackageSettings bPackageSettings = mPackages.get(pkgName);
                if (bPackageSettings != null) {
                    final BPackage pkg = bPackageSettings.pkg;
                    return mComponentResolver.queryServices(intent, resolvedType, flags, pkg.services,
                            userId);
                }
            } else {
               return mComponentResolver.queryServices(intent, resolvedType, flags, userId);
            }
            return Collections.emptyList();
        }
    }

    @Override
    public ResolveInfo resolveActivity(Intent intent, int flags, String resolvedType, int userId) {
        if (!sUserManager.exists(userId)) return null;
        List<ResolveInfo> resolves = queryIntentActivities(intent, resolvedType, flags, userId);
        return chooseBestActivity(intent, resolvedType, flags, resolves);
    }

    @Override
    public ProviderInfo resolveContentProvider(String authority, int flags, int userId) {
        if (!sUserManager.exists(userId)) return null;
        return mComponentResolver.queryProvider(authority, flags, userId);
    }

    @Override
    public ResolveInfo resolveIntent(Intent intent, String resolvedType, int flags, int userId) {
        if (!sUserManager.exists(userId)) return null;
        List<ResolveInfo> resolves = queryIntentActivities(intent, resolvedType, flags, userId);
        return chooseBestActivity(intent, resolvedType, flags, resolves);
    }

    private ResolveInfo chooseBestActivity(Intent intent, String resolvedType,
                                           int flags, List<ResolveInfo> query) {
        if (query != null) {
            final int N = query.size();
            if (N == 1) {
                return query.get(0);
            } else if (N > 1) {
                
                
                ResolveInfo r0 = query.get(0);
                ResolveInfo r1 = query.get(1);
                
                
                if (r0.priority != r1.priority
                        || r0.preferredOrder != r1.preferredOrder
                        || r0.isDefault != r1.isDefault) {
                    return query.get(0);
                }
            }
        }
        return null;
    }

    private List<ResolveInfo> queryIntentActivities(Intent intent,
                                                    String resolvedType, int flags, int userId) {
        ComponentName comp = intent.getComponent();
        if (comp == null) {
            if (intent.getSelector() != null) {
                intent = intent.getSelector();
                comp = intent.getComponent();
            }
        }

        if (comp != null) {
            final List<ResolveInfo> list = new ArrayList<>(1);
            final ActivityInfo ai = getActivity(comp, flags, userId);
            if (ai != null) {
                
                
                
                
                final ResolveInfo ri = new ResolveInfo();
                ri.activityInfo = ai;
                list.add(ri);
                return list;
            }
        }

        
        synchronized (mPackages) {
            return mComponentResolver.queryActivities(intent, resolvedType, flags, userId);
        }
    }

    @Override
    public List<ResolveInfo> queryIntentServices(
            Intent intent, int flags, int userId) {
        final String resolvedType = intent.resolveTypeIfNeeded(BlackBoxCore.getContext().getContentResolver());
        return this.queryIntentServicesInternal(intent, resolvedType, flags, userId);
    }

    private ActivityInfo getActivity(ComponentName component, int flags,
                                     int userId) {
        flags = updateFlags(flags, userId);
        synchronized (mPackages) {
            BPackage.Activity a = mComponentResolver.getActivity(component);

            if (a != null) {
                BPackageSettings ps = mSettings.mPackages.get(component.getPackageName());
                if (ps == null) return null;
                return PackageManagerCompat.generateActivityInfo(a, flags, ps.readUserState(userId), userId);
            }
        }
        return null;
    }

    @Override
    public PackageInfo getPackageInfo(String packageName, int flags, int userId) {
        if (Objects.equals(packageName, BlackBoxCore.getHostPkg())) {
            try {
                return BlackBoxCore.getPackageManager().getPackageInfo(packageName, flags);
            } catch (PackageManager.NameNotFoundException e) {
                e.printStackTrace();
            }
            return null;
        }
        if (!sUserManager.exists(userId)) return null;

        flags = updateFlags(flags, userId);
        BPackageSettings ps = null;
        
        synchronized (mPackages) {
            
            ps = mPackages.get(packageName);
        }
        if (ps != null) {
            return PackageManagerCompat.generatePackageInfo(ps, flags, ps.readUserState(userId), userId);
        }
        return null;
    }

    private interface ComponentInfoResolver<T> {
        T resolve(BPackageSettings ps, BPackageUserState state);
    }

    private <T> T resolveComponentForUser(ComponentName component, int userId, ComponentInfoResolver<T> resolver) {
        if (!sUserManager.exists(userId) || component == null) return null;
        synchronized (mPackages) {
            BPackageSettings ps = mSettings.mPackages.get(component.getPackageName());
            if (ps == null) return null;
            return resolver.resolve(ps, ps.readUserState(userId));
        }
    }

    @Override
    public ServiceInfo getServiceInfo(ComponentName component, int flags, int userId) {
        return resolveComponentForUser(component, userId, (ps, state) -> {
            BPackage.Service s = mComponentResolver.getService(component);
            return s != null ? PackageManagerCompat.generateServiceInfo(s, flags, state, userId) : null;
        });
    }

    @Override
    public ActivityInfo getReceiverInfo(ComponentName component, int flags, int userId) {
        return resolveComponentForUser(component, userId, (ps, state) -> {
            BPackage.Activity a = mComponentResolver.getReceiver(component);
            return a != null ? PackageManagerCompat.generateActivityInfo(a, flags, state, userId) : null;
        });
    }

    @Override
    public ActivityInfo getActivityInfo(ComponentName component, int flags, int userId) {
        return resolveComponentForUser(component, userId, (ps, state) -> {
            BPackage.Activity a = mComponentResolver.getActivity(component);
            return a != null ? PackageManagerCompat.generateActivityInfo(a, flags, state, userId) : null;
        });
    }

    @Override
    public ProviderInfo getProviderInfo(ComponentName component, int flags, int userId) {
        return resolveComponentForUser(component, userId, (ps, state) -> {
            BPackage.Provider p = mComponentResolver.getProvider(component);
            return p != null ? PackageManagerCompat.generateProviderInfo(p, flags, state, userId) : null;
        });
    }

    @Override
    public List<ApplicationInfo> getInstalledApplications(int flags, int userId) {
        return getInstalledApplicationsListInternal(flags, userId, Binder.getCallingUid());
    }

    @Override
    public List<PackageInfo> getInstalledPackages(int flags, int userId) {
        final int callingUid = Binder.getCallingUid();



        if (!sUserManager.exists(userId)) return Collections.emptyList();

        
        synchronized (mPackages) {
            ArrayList<PackageInfo> list;
            list = new ArrayList<>(mPackages.size());
            for (BPackageSettings ps : mPackages.values()) {






                PackageInfo pi = getPackageInfo(ps.pkg.packageName, flags, userId);
                if (pi != null) {
                    list.add(pi);
                }
            }
            return new ArrayList<>(list);
        }
    }

    private List<ApplicationInfo> getInstalledApplicationsListInternal(int flags, int userId,
                                                                       int callingUid) {
        if (!sUserManager.exists(userId)) return Collections.emptyList();

        
        synchronized (mPackages) {
            ArrayList<ApplicationInfo> list;
            list = new ArrayList<>(mPackages.size());
            Collection<BPackageSettings> packageSettings = mPackages.values();
            for (BPackageSettings ps : packageSettings) {








                ApplicationInfo ai = PackageManagerCompat.generateApplicationInfo(ps.pkg, flags,
                        ps.readUserState(userId), userId);
                if (ai != null) {
                    list.add(ai);
                }
            }
            return list;
        }
    }

    @Override
    public List<ResolveInfo> queryIntentActivities(Intent intent, int flags, String resolvedType, int userId) throws RemoteException {
        if (!sUserManager.exists(userId)) return Collections.emptyList();
        final String pkgName = intent.getPackage();
        ComponentName comp = intent.getComponent();
        if (comp == null) {
            if (intent.getSelector() != null) {
                intent = intent.getSelector();
                comp = intent.getComponent();
            }
        }

        if (comp != null) {
            final List<ResolveInfo> list = new ArrayList<>(1);
            final ActivityInfo ai = getActivityInfo(comp, flags, userId);
            if (ai != null) {
                
                
                
                
                final ResolveInfo ri = new ResolveInfo();
                ri.activityInfo = ai;
                list.add(ri);
            }
            return list;
        }

        
        List<ResolveInfo> result;
        synchronized (mPackages) {
            if (pkgName != null) {
                BPackageSettings bPackageSettings = mPackages.get(pkgName);
                result = null;
                if (bPackageSettings != null) {
                    final BPackage pkg = bPackageSettings.pkg;

                    result = mComponentResolver.queryActivities(
                            intent, resolvedType, flags, pkg.activities, userId);
                }
                if (result == null || result.size() == 0) {
                    
                    
                    if (result == null) {
                        result = new ArrayList<>();
                    }
                }
                return result;
            }
        }
        return Collections.emptyList();
    }

    @Override
    public List<ResolveInfo> queryBroadcastReceivers(Intent intent, int flags, String resolvedType, int userId) throws RemoteException {
        if (!sUserManager.exists(userId)) return Collections.emptyList();

        ComponentName comp = intent.getComponent();
        if (comp == null) {
            if (intent.getSelector() != null) {
                intent = intent.getSelector();
                comp = intent.getComponent();
            }
        }
        if (comp != null) {
            final List<ResolveInfo> list = new ArrayList<>(1);
            final ActivityInfo ai = getReceiverInfo(comp, flags, userId);
            if (ai != null) {
                
                
                
                
                ResolveInfo ri = new ResolveInfo();
                ri.activityInfo = ai;
                list.add(ri);
            }
            return list;
        }

        
        synchronized (mPackages) {
            String pkgName = intent.getPackage();
            BPackageSettings bPackageSettings = mPackages.get(pkgName);
            if (bPackageSettings != null) {
                final BPackage pkg = bPackageSettings.pkg;
                return mComponentResolver.queryReceivers(
                        intent, resolvedType, flags, pkg.receivers, userId);
            } else {
                return mComponentResolver.queryReceivers(intent, resolvedType, flags, userId);
            }
        }
    }

    @Override
    public List<ProviderInfo> queryContentProviders(String processName, int uid, int flags, int userId) throws RemoteException {
        if (!sUserManager.exists(userId)) return Collections.emptyList();

        List<ProviderInfo> providers = new ArrayList<>();
        if (TextUtils.isEmpty(processName))
            return providers;
        providers.addAll(mComponentResolver.queryProviders(processName, null, flags, userId));
        return providers;
    }

    @Override
    public InstallResult installPackageAsUser(String file, InstallOption option, int userId) {
        synchronized (mInstallLock) {
            return installPackageAsUserLocked(file, option, userId);
        }
    }

    @Override
    public void uninstallPackageAsUser(String packageName, int userId) throws RemoteException {
        synchronized (mInstallLock) {
            synchronized (mPackages) {
                BPackageSettings ps = mPackages.get(packageName);
                if (ps == null)
                    return;

                if (!isInstalled(packageName, userId)) {
                    return;
                }
                boolean removeApp = ps.getUserState().size() <= 1;
                BProcessManagerService.get().killPackageAsUser(packageName, userId);
                int i = BPackageInstallerService.get().uninstallPackageAsUser(ps, removeApp, userId);
                if (i < 0) {
                    
                }

                if (removeApp) {
                    mSettings.removePackage(packageName);
                    mComponentResolver.removeAllComponents(ps.pkg);
                } else {
                    ps.removeUser(userId);
                    ps.save();
                }
                onPackageUninstalled(packageName, removeApp, userId);
            }
        }
    }

    @Override
    public void uninstallPackage(String packageName) {
        synchronized (mInstallLock) {
            synchronized (mPackages) {
                BPackageSettings ps = mPackages.get(packageName);
                if (ps == null)
                    return;
                BProcessManagerService.get().killAllByPackageName(packageName);
                    for (Integer userId : ps.getUserIds()) {
                        int i = BPackageInstallerService.get().uninstallPackageAsUser(ps, true, userId);
                        if (i < 0) {
                            continue;
                        }
                        onPackageUninstalled(packageName, true, userId);
                    }
                mSettings.removePackage(packageName);
                mComponentResolver.removeAllComponents(ps.pkg);
            }
        }
    }

    @Override
    public void clearPackage(String packageName, int userId) {
        if (!isInstalled(packageName, userId)) {
            return;
        }
        BProcessManagerService.get().killPackageAsUser(packageName, userId);
        BPackageSettings ps = mPackages.get(packageName);
        if (ps == null)
            return;
        int i = BPackageInstallerService.get().clearPackage(ps, userId);
    }

    @Override
    public void stopPackage(String packageName, int userId) {
        BProcessManagerService.get().killPackageAsUser(packageName, userId);
        top.niunaijun.blackbox.core.system.am.BActivityManagerService.get().onPackageStopped(packageName, userId);
    }

    @Override
    public void deleteUser(int userId) throws RemoteException {
        synchronized (mInstallLock) {
            List<BPackageSettings> snapshot;
            synchronized (mPackages) { snapshot = new ArrayList<>(mPackages.values()); }
            // Uninstalling the last user removes entries from mPackages.
            for (BPackageSettings ps : snapshot) {
                uninstallPackageAsUser(ps.pkg.packageName, userId);
            }
            BProcessManagerService.get().clearUserPolicy(userId);
        }
    }

    @Override
    public boolean isInstalled(String packageName, int userId) {
        if (!sUserManager.exists(userId)) return false;
        synchronized (mPackages) {
            BPackageSettings ps = mPackages.get(packageName);
            if (ps == null)
                return false;
            return ps.getInstalled(userId);
        }
    }

    @Override
    public List<InstalledPackage> getInstalledPackagesAsUser(int userId) {
        if (!sUserManager.exists(userId)) return Collections.emptyList();
        synchronized (mPackages) {
            List<InstalledPackage> installedPackages = new ArrayList<>();
            for (BPackageSettings ps : mPackages.values()) {
                if (ps.getInstalled(userId) && !GmsCore.isGoogleAppOrService(ps.pkg.packageName)) {
                    InstalledPackage installedPackage = new InstalledPackage();
                    installedPackage.userId = userId;
                    installedPackage.packageName = ps.pkg.packageName;
                    installedPackages.add(installedPackage);
                }
            }
            return installedPackages;
        }
    }

    @Override
    public String[] getPackagesForUid(int uid, int userId) throws RemoteException {
        if (!sUserManager.exists(userId)) return new String[]{};
        synchronized (mPackages) {
            List<String> packages = new ArrayList<>();
            for (BPackageSettings ps : mPackages.values()) {
                String packageName = ps.pkg.packageName;
                if (ps.getInstalled(userId) && getAppId(packageName) == uid) {
                    packages.add(packageName);
                }
            }
            if (packages.isEmpty()) {
                ProcessRecord processByPid = BProcessManagerService.get().findProcessByPid(getCallingPid());
                if (processByPid != null) {
                    packages.add(processByPid.getPackageName());
                }
            }
            return packages.toArray(new String[]{});
        }
    }

    @Override
    public int getVirtualUidForPid(int pid, int userId) {
        BProcessManagerService processes = BProcessManagerService.get();
        ProcessRecord requester = processes.findProcessByPid(Binder.getCallingPid());
        ProcessRecord target = processes.findProcessByPid(pid);
        if (requester == null || target == null || requester.userId != userId || target.userId != userId) return -1;
        return target.buid;
    }

    @Override
    public android.os.Bundle getComponentCounts(String packageName, int userId) {
        android.os.Bundle result = new android.os.Bundle();
        synchronized (mPackages) {
            BPackageSettings ps = mPackages.get(packageName);
            boolean installed = ps != null && ps.getInstalled(userId);
            result.putBoolean("installed", installed);
            if (installed) {
                result.putInt("services", ps.pkg.services.size());
                result.putInt("providers", ps.pkg.providers.size());
                result.putInt("activities", ps.pkg.activities.size());
                result.putString("source", ps.pkg.baseCodePath);
                result.putString("version", ps.pkg.mVersionName);
            }
        }
        return result;
    }

    @Override
    public List<ServiceInfo> getServiceInfoPage(String packageName, int flags, int userId, int start, int count) {
        List<ServiceInfo> page = new ArrayList<>();
        if (start < 0 || count <= 0) return page;
        synchronized (mPackages) {
            BPackageSettings ps = mPackages.get(packageName);
            if (ps == null || !ps.getInstalled(userId)) return page;
            int end = start + Math.min(count, 8);
            if (end < start) return page;
            end = Math.min(end, ps.pkg.services.size());
            for (int i = start; i < end; i++) {
                ServiceInfo info = PackageManagerCompat.generateServiceInfo(ps.pkg.services.get(i),
                        flags, ps.readUserState(userId), userId);
                if (info == null) throw new IllegalStateException("Cannot generate service " + i + " for " + packageName);
                page.add(info);
            }
        }
        return page;
    }

    @Override
    public List<ProviderInfo> getProviderInfoPage(String packageName, int flags, int userId, int start, int count) {
        List<ProviderInfo> page = new ArrayList<>();
        if (start < 0 || count <= 0) return page;
        synchronized (mPackages) {
            BPackageSettings ps = mPackages.get(packageName);
            if (ps == null || !ps.getInstalled(userId)) return page;
            int end = start + Math.min(count, 8);
            if (end < start) return page;
            end = Math.min(end, ps.pkg.providers.size());
            for (int i = start; i < end; i++) {
                ProviderInfo info = PackageManagerCompat.generateProviderInfo(ps.pkg.providers.get(i),
                        flags, ps.readUserState(userId), userId);
                if (info == null) throw new IllegalStateException("Cannot generate provider " + i + " for " + packageName);
                page.add(info);
            }
        }
        return page;
    }

    private InstallResult installPackageAsUserLocked(String file, InstallOption option, int userId) {
        long l = System.currentTimeMillis();
        InstallResult result = new InstallResult();
        File apkFile = null;
        try {
            if (!sUserManager.exists(userId)) {
                sUserManager.createUser(userId);
            }
            if (option.isFlag(InstallOption.FLAG_URI_FILE)) {
                apkFile = new File(BEnvironment.getCacheDir(), UUID.randomUUID().toString() + ".apk");
                InputStream inputStream = BlackBoxCore.getContext().getContentResolver().openInputStream(Uri.parse(file));
                FileUtils.copyFile(inputStream, apkFile);
            } else {
                apkFile = new File(file);
            }

            InstallResult reused = reuseGoogleSystemPackage(apkFile, option, userId);
            if (reused != null) return reused;



            boolean splitSet = option.isFlag(InstallOption.FLAG_SPLIT_APK);
            File baseApk = splitSet ? new File(apkFile, "base.apk") : apkFile;
            PackageInfo packageArchiveInfo = BlackBoxCore.getPackageManager().getPackageArchiveInfo(baseApk.getAbsolutePath(), 0);
            if (packageArchiveInfo == null) {
                return result.installError("getPackageArchiveInfo error.Please check whether APK is normal.");
            }

            
            String packageName = packageArchiveInfo.packageName;
            String hostPackageName = BlackBoxCore.getHostPkg();
            if (packageName.equals(hostPackageName)) {
                return result.installError("Cannot clone BlackBox app from within BlackBox. This would create infinite recursion and is not allowed for security reasons.");
            }
            
            
            if (packageName.contains("blackbox") || packageName.contains("niunaijun") || 
                packageName.contains("vspace") || packageName.contains("virtual")) {
                
                Slog.w(TAG, "Installing potentially BlackBox-related app: " + packageName + ". Proceed with caution.");
            }

            // Additional regions share the imported APK snapshot, but keep separate user data.
            // Do not delete/re-copy the shared APK directory while adding a user.
            BPackageSettings existing = mPackages.get(packageName);
            if (splitSet && existing != null && existing.installOption.isFlag(InstallOption.FLAG_SPLIT_APK)) {
                SplitApkUtils.requireReadable(apkPaths(existing.pkg));
                int code = new top.niunaijun.blackbox.core.system.pm.installer.CreateUserExecutor()
                        .exec(existing, existing.installOption, userId);
                if (code != 0) return result.installError("Không tạo được dữ liệu vùng.");
                existing.setInstalled(true, userId);
                existing.save();
                result.packageName = packageName;
                onPackageInstalled(packageName, userId);
                return result;
            }
            boolean support = splitSet || AbiUtils.isSupport(apkFile);
            if (!support) {
                String msg = packageArchiveInfo.applicationInfo.loadLabel(BlackBoxCore.getPackageManager()) + "[" + packageArchiveInfo.packageName + "]";
                return result.installError(packageArchiveInfo.packageName,
                        msg + "\n" + (BlackBoxCore.is64Bit() ? "The box does not support 32-bit Application" : "The box does not support 64-bit Application"));
            }
            PackageParser.Package aPackage;
            if (splitSet) {
                // Parse the cluster so split components, intent filters and dependencies survive.
                // A base-only PackageInfo cannot represent these.
                PackageParser parser = PackageParserCompat.createParser(apkFile);
                aPackage = PackageParserCompat.parsePackage(parser, apkFile, 0);
                if (aPackage == null || aPackage.splitCodePaths == null || aPackage.splitCodePaths.length == 0) {
                    return result.installError("Engine không phân tích được đầy đủ bộ split APK trên Android này.");
                }
                PackageParserCompat.collectCertificates(parser, aPackage, 0);
                aPackage.applicationInfo.sourceDir = aPackage.baseCodePath;
                aPackage.applicationInfo.publicSourceDir = aPackage.baseCodePath;
                aPackage.applicationInfo.splitSourceDirs = aPackage.splitCodePaths.clone();
                aPackage.applicationInfo.splitPublicSourceDirs = aPackage.splitCodePaths.clone();
                aPackage.applicationInfo.splitNames = aPackage.splitNames.clone();
                String[] paths = new String[aPackage.splitCodePaths.length + 1];
                paths[0] = aPackage.baseCodePath;
                System.arraycopy(aPackage.splitCodePaths, 0, paths, 1, aPackage.splitCodePaths.length);
                SplitApkUtils.selectAbi(paths, BlackBoxCore.is64Bit() ? android.os.Build.SUPPORTED_64_BIT_ABIS
                        : android.os.Build.SUPPORTED_32_BIT_ABIS);
            } else {
                aPackage = parserApk(apkFile.getAbsolutePath());
            }
            if (aPackage == null) {
                return result.installError("parser apk error.");
            }
            result.packageName = aPackage.packageName;

            if (option.isFlag(InstallOption.FLAG_SYSTEM)) {
                aPackage.applicationInfo = BlackBoxCore.getPackageManager().getPackageInfo(aPackage.packageName, 0).applicationInfo;
            }
            BPackageSettings bPackageSettings = mSettings.getPackageLPw(aPackage.packageName, aPackage, option);

            
            BProcessManagerService.get().killPackageAsUser(aPackage.packageName, userId);

            int i = BPackageInstallerService.get().installPackageAsUser(bPackageSettings, userId);
            if (i < 0) {
                return result.installError("install apk error.");
            }
            synchronized (mPackages) {
                bPackageSettings.setInstalled(true, userId);
                bPackageSettings.save();
            }
            mComponentResolver.removeAllComponents(bPackageSettings.pkg);
            mComponentResolver.addAllComponents(bPackageSettings.pkg);
            mSettings.scanPackage(aPackage.packageName);
            onPackageInstalled(bPackageSettings.pkg.packageName, userId);
            return result;
        } catch (Throwable t) {
            t.printStackTrace();
            return result.installError("Nhập game thất bại: " + t.getMessage());
        } finally {
            if (apkFile != null && option.isFlag(InstallOption.FLAG_URI_FILE)) {
                FileUtils.deleteDir(apkFile);
            }
            Slog.d(TAG, "install finish: " + (System.currentTimeMillis() - l) + "ms");
        }
    }

    private InstallResult reuseGoogleSystemPackage(File source, InstallOption option, int userId) throws Exception {
        if (!option.isFlag(InstallOption.FLAG_SYSTEM) || option.isFlag(InstallOption.FLAG_URI_FILE)
                || !source.isFile() || !source.canRead()) return null;
        List<BPackageSettings> cached;
        synchronized (mPackages) { cached = new ArrayList<>(mPackages.values()); }
        for (BPackageSettings existing : cached) {
            String name = existing.pkg.packageName;
            if (!name.equals("com.google.android.gms") && !name.equals("com.google.android.gsf")
                    && !name.equals("com.google.android.gsf.login")) continue;
            if (!existing.installOption.isFlag(InstallOption.FLAG_SYSTEM)
                    || !source.getAbsolutePath().equals(existing.pkg.baseCodePath)) continue;
            PackageInfo outside = BlackBoxCore.getPackageManager().getPackageInfo(name, 0);
            if (outside.versionCode != existing.pkg.mVersionCode
                    || !Objects.equals(outside.versionName, existing.pkg.mVersionName)
                    || outside.applicationInfo == null
                    || !source.getAbsolutePath().equals(outside.applicationInfo.sourceDir)
                    || !java.util.Arrays.equals(outside.applicationInfo.splitSourceDirs,
                            existing.pkg.applicationInfo.splitSourceDirs)) return null;
            InstallResult result = new InstallResult();
            result.packageName = name;
            if (existing.getInstalled(userId)) return result;
            int code = new top.niunaijun.blackbox.core.system.pm.installer.CreateUserExecutor()
                    .exec(existing, existing.installOption, userId);
            if (code != 0) return result.installError("Cannot create region Google directories");
            synchronized (mPackages) {
                existing.setInstalled(true, userId);
                if (!existing.save()) {
                    existing.setInstalled(false, userId);
                    return result.installError("Cannot save region Google package state");
                }
            }
            onPackageInstalled(name, userId);
            Slog.i(TAG, "Reused Google package metadata: " + name + "; region=" + userId);
            return result;
        }
        return null;
    }

    private static String[] apkPaths(BPackage pkg) {
        String[] splits = pkg.applicationInfo.splitSourceDirs;
        String[] paths = new String[(splits == null ? 0 : splits.length) + 1];
        paths[0] = pkg.baseCodePath;
        if (splits != null) System.arraycopy(splits, 0, paths, 1, splits.length);
        return paths;
    }

    private PackageParser.Package parserApk(String file) {
        // Android 13 still supports the full parser (also used by our split importer).
        // The synthetic fallback omits components, so it cannot import GMS services on API 33.
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            return parserApkCompat(file);
        }
        try {
            PackageParser parser = PackageParserCompat.createParser(new File(file));
            PackageParser.Package aPackage = PackageParserCompat.parsePackage(parser, new File(file), 0);
            PackageParserCompat.collectCertificates(parser, aPackage, 0);
            return aPackage;
        } catch (Throwable t) {
            t.printStackTrace();
        }
        return null;
    }

    /**
     * API 33+ replacement using pure reflection — avoids all PackageParser
     * inner classes (Activity, Service, etc.) which are also removed in API 34+.
     */
    private PackageParser.Package parserApkCompat(String file) {
        try {
            android.content.pm.PackageInfo pi =
                top.niunaijun.blackbox.utils.compat.PackageParserFix.parseApk(
                    BlackBoxCore.getContext(), file);
            if (pi == null) return null;

            // Instantiate PackageParser.Package via reflection (still exists as stub in API 33/34)
            Class<?> pkgClass = Class.forName("android.content.pm.PackageParser$Package");
            java.lang.reflect.Constructor<?> ctor = pkgClass.getDeclaredConstructor(String.class);
            ctor.setAccessible(true);
            PackageParser.Package pkg = (PackageParser.Package) ctor.newInstance(pi.packageName);

            // applicationInfo
            pkg.applicationInfo = pi.applicationInfo;

            // mSignatures — set via reflection (field may be private)
            android.content.pm.Signature[] sigs =
                top.niunaijun.blackbox.utils.compat.PackageParserFix.getSignatures(pi);
            try {
                java.lang.reflect.Field sigField = pkgClass.getDeclaredField("mSignatures");
                sigField.setAccessible(true);
                sigField.set(pkg, sigs);
            } catch (Exception e) {
                Slog.w(TAG, "mSignatures field not found: " + e.getMessage());
            }

            // requestedPermissions
            if (pi.requestedPermissions != null) {
                for (String perm : pi.requestedPermissions) {
                    pkg.requestedPermissions.add(perm);
                }
            }

            // Components via BPackageManagerService helper using PackageInfo directly
            // We inject them via the BPackage path which accepts PackageInfo on API 33+
            Slog.d(TAG, "parserApkCompat OK: " + pi.packageName + " sigs=" + sigs.length);
            return pkg;
        } catch (Throwable t) {
            Slog.e(TAG, "parserApkCompat failed: " + t.getMessage());
            t.printStackTrace();
            return null;
        }
    }

    static String fixProcessName(String defProcessName, String processName) {
        if (processName == null) {
            return defProcessName;
        }
        return processName;
    }

    
    private int updateFlags(int flags, int userId) {
        if ((flags & (PackageManager.MATCH_DIRECT_BOOT_UNAWARE
                | PackageManager.MATCH_DIRECT_BOOT_AWARE)) != 0) {
            
            
            
        } else {
            
            flags |= PackageManager.MATCH_DIRECT_BOOT_AWARE | MATCH_DIRECT_BOOT_UNAWARE;
        }
        return flags;
    }

    public int getAppId(String packageName) {
        BPackageSettings bPackageSettings = mPackages.get(packageName);
        if (bPackageSettings != null)
            return bPackageSettings.appId;
        return -1;
    }

    Settings getSettings() {
        return mSettings;
    }

    public void addPackageMonitor(PackageMonitor monitor) {
        mPackageMonitors.add(monitor);
    }

    public void removePackageMonitor(PackageMonitor monitor) {
        mPackageMonitors.remove(monitor);
    }

    void onPackageUninstalled(String packageName, boolean isRemove, int userId) {
        for (PackageMonitor packageMonitor : mPackageMonitors) {
            packageMonitor.onPackageUninstalled(packageName, isRemove, userId);
        }
        Slog.d(TAG, "onPackageUninstalled: " + packageName + ", userId: " + userId);
    }

    void onPackageInstalled(String packageName, int userId) {
        for (PackageMonitor packageMonitor : mPackageMonitors) {
            packageMonitor.onPackageInstalled(packageName, userId);
        }
        Slog.d(TAG, "onPackageInstalled: " + packageName + ", userId: " + userId);
    }

    public BPackageSettings getBPackageSetting(String packageName) {
        return mPackages.get(packageName);
    }

    public List<BPackageSettings> getBPackageSettings() {
        return new ArrayList<>(mPackages.values());
    }

    @Override
    public void systemReady() {
        mSettings.scanPackage();
        for (BPackageSettings value : mPackages.values()) {
            mComponentResolver.removeAllComponents(value.pkg);
            mComponentResolver.addAllComponents(value.pkg);
        }
    }
}
