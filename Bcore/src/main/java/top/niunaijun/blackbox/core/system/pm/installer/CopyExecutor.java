package top.niunaijun.blackbox.core.system.pm.installer;


import java.io.File;
import java.io.IOException;

import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.core.system.pm.BPackageSettings;
import top.niunaijun.blackbox.entity.pm.InstallOption;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.NativeUtils;
import top.niunaijun.blackbox.utils.SplitApkUtils;
import top.niunaijun.blackbox.BlackBoxCore;


public class CopyExecutor implements Executor {

    @Override
    public int exec(BPackageSettings ps, InstallOption option, int userId) {
        if (option.isFlag(InstallOption.FLAG_SPLIT_APK)) {
            try {
                String[] sourceSplits = ps.pkg.applicationInfo.splitSourceDirs;
                if (sourceSplits == null || sourceSplits.length == 0) throw new IOException("Thiếu split APK.");
                String[] paths = new String[sourceSplits.length + 1];
                paths[0] = ps.pkg.baseCodePath;
                System.arraycopy(sourceSplits, 0, paths, 1, sourceSplits.length);
                String abi = SplitApkUtils.selectAbi(paths, BlackBoxCore.is64Bit()
                        ? android.os.Build.SUPPORTED_64_BIT_ABIS : android.os.Build.SUPPORTED_32_BIT_ABIS);
                SplitApkUtils.extractNativeLibraries(paths, abi, BEnvironment.getAppLibDir(ps.pkg.packageName));
                File base = BEnvironment.getBaseApkDir(ps.pkg.packageName);
                SplitApkUtils.copyApk(new File(paths[0]), base);
                if (!base.setReadOnly()) throw new IOException("Không đặt được quyền APK.");
                String[] installedSplits = new String[sourceSplits.length];
                for (int i = 0; i < sourceSplits.length; i++) {
                    File split = new File(base.getParentFile(), "split_" + i + ".apk");
                    SplitApkUtils.copyApk(new File(sourceSplits[i]), split);
                    if (!split.setReadOnly()) throw new IOException("Không đặt được quyền split APK.");
                    installedSplits[i] = split.getAbsolutePath();
                }
                ps.pkg.baseCodePath = base.getAbsolutePath();
                ps.pkg.applicationInfo.sourceDir = ps.pkg.baseCodePath;
                ps.pkg.applicationInfo.publicSourceDir = ps.pkg.baseCodePath;
                ps.pkg.applicationInfo.splitSourceDirs = installedSplits;
                ps.pkg.applicationInfo.splitPublicSourceDirs = installedSplits.clone();
                return 0;
            } catch (Exception e) {
                e.printStackTrace();
                return -1;
            }
        }
        try {
            if (!option.isFlag(InstallOption.FLAG_SYSTEM)) {
                NativeUtils.copyNativeLib(new File(ps.pkg.baseCodePath), BEnvironment.getAppLibDir(ps.pkg.packageName));
            }
        } catch (Exception e) {
            e.printStackTrace();
            return -1;
        }
        if (option.isFlag(InstallOption.FLAG_STORAGE)) {
            
            File origFile = new File(ps.pkg.baseCodePath);
            File newFile = BEnvironment.getBaseApkDir(ps.pkg.packageName);
            try {
                if (option.isFlag(InstallOption.FLAG_URI_FILE)) {
                    boolean b = FileUtils.renameTo(origFile, newFile);
                    if (!b) {
                        FileUtils.copyFile(origFile, newFile);
                    }
                } else {
                    FileUtils.copyFile(origFile, newFile);
                }
                newFile.setReadOnly();
                
                ps.pkg.baseCodePath = newFile.getAbsolutePath();
            } catch (IOException e) {
                e.printStackTrace();
                return -1;
            }
        } else if (option.isFlag(InstallOption.FLAG_SYSTEM)) {
            
        }
        return 0;
    }
}
