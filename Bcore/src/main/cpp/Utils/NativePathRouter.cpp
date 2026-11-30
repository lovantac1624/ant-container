#include "Utils/NativePathRouter.h"
#include <cstring>

namespace NativePathRouter {

namespace {

constexpr const char *kBlockedFiles[] = {
    "/system/xbin/su",
    "/system/bin/su",
    "/sbin/su",
    "/system/app/Superuser.apk",
    "/system/app/SuperSU.apk",
    "/system/etc/init.d/99SuperSUDaemon",
    "/system/xbin/daemonsu",
    "/system/xbin/sugote",
    "/system/bin/sugote-mksh",
    "/system/xbin/sugote-mksh",
    "/data/local/xbin/su",
    "/data/local/bin/su",
    "/data/local/tmp/su",
    "/system/bin/magisk",
    "/system/xbin/magisk",
    "/sbin/magisk",
    "/data/adb/magisk",
    "/data/adb/ksu",
    "/data/adb/ap",
    "/data/virtual",
    "/data/data/com.benny.openlauncher",
    "/data/data/io.va.exposed",
    "/data/data/com.lody.virtual",
    "/data/data/com.excelliance.dualaid",
    "/data/data/com.lbe.parallel",
    "/data/data/com.dual.dualspace",
    "/data/data/com.ludashi.superboost",
    "/data/data/top.niunaijun.blackboxa",
    "/dev/vboxguest",
    "/dev/vboxuser",
    "/dev/qemu_pipe",
    "/dev/goldfish_pipe",
    "/dev/socket/qemud",
    "/dev/socket/baseband_genyd",
    "/dev/socket/genyd",
    "/system/lib/libc_malloc_debug_qemu.so",
    "/sys/qemu_trace",
    "/system/bin/qemu-props",
    "/system/bin/nox-prop",
    "/sys/module/goldfish_audio",
    "/sys/module/goldfish_sync",
    "/proc/tty/drivers/goldfish",
    "/dev/goldfish_events",
    "/system/lib/libdroid4x.so",
    "/system/bin/windroyed",
    "/system/lib/libnoxspeedup.so",
    "/system/lib/libmemu.so",
    "/system/lib/libbluelog.so",
    "/system/xposed.prop",
    "/system/framework/XposedBridge.jar",
    "/data/data/de.robv.android.xposed.installer",
    "/data/data/org.meowcat.edxposed.manager",
    "/data/data/top.canyie.dreamland.manager",
    nullptr
};

constexpr const char *kBlockedPackages[] = {
    "com.noshufou.android.su",
    "com.noshufou.android.su.elite",
    "eu.chainfire.supersu",
    "com.koushikdutta.superuser",
    "com.thirdparty.superuser",
    "com.yellowes.su",
    "com.koushikdutta.rommanager",
    "com.koushikdutta.rommanager.license",
    "com.dimonvideo.luckypatcher",
    "com.chelpus.lackypatch",
    "com.ramdroid.appquarantine",
    "com.ramdroid.appquarantinepro",
    "com.devadvance.rootcloak",
    "com.devadvance.rootcloakplus",
    "de.robv.android.xposed.installer",
    "com.saurik.substrate",
    "com.zachspong.temprootremovejb",
    "com.amphoras.hidemyroot",
    "com.amphoras.hidemyrootadfree",
    "com.formyhm.hiderootPremium",
    "com.formyhm.hideroot",
    "me.phh.superuser",
    "eu.chainfire.supersu.pro",
    "com.kingouser.com",
    "com.topjohnwu.magisk",
    "com.lody.virtual",
    "io.va.exposed",
    "com.benny.openlauncher",
    nullptr
};

bool isSafeNonDetectionPath(const char *path) noexcept {
    if (!path) return false;
    // Allow normal kernel network inspection; do NOT blanket-exempt /dev/socket/
    // because emulator sockets like /dev/socket/qemud live there.
    return std::strstr(path, "/proc/net/") != nullptr;
}

} // namespace

const char *rewriteSharedAssetPath(const std::vector<RouteRule> &rules,
                                   const char *path,
                                   char *outBuf,
                                   size_t outSize) noexcept {
    if (!path || path[0] != '/' || !outBuf || outSize == 0) {
        return path;
    }
    const size_t pathLen = std::strlen(path);
    for (const auto &rule : rules) {
        if (!rule.sharedAsset || rule.targetPrefix.empty()) {
            continue;
        }
        const size_t targetLen = rule.targetPrefix.size();
        if (pathLen < targetLen) {
            continue;
        }
        if (std::memcmp(path, rule.targetPrefix.data(), targetLen) == 0 &&
            (path[targetLen] == '/' || path[targetLen] == '\0')) {
            const size_t suffixLen = pathLen - targetLen;
            const size_t relocateLen = rule.relocatePrefix.size();
            if (relocateLen + suffixLen + 1 > outSize) {
                return path;
            }
            std::memcpy(outBuf, rule.relocatePrefix.data(), relocateLen);
            std::memcpy(outBuf + relocateLen, path + targetLen, suffixLen);
            outBuf[relocateLen + suffixLen] = '\0';
            return outBuf;
        }
    }
    return path;
}

bool isBlockedDetectionPath(const char *path) noexcept {
    if (!path || path[0] == '\0' || isSafeNonDetectionPath(path)) {
        return false;
    }
    for (size_t i = 0; kBlockedFiles[i] != nullptr; ++i) {
        if (std::strstr(path, kBlockedFiles[i]) != nullptr) {
            return true;
        }
    }
    for (size_t i = 0; kBlockedPackages[i] != nullptr; ++i) {
        if (std::strstr(path, kBlockedPackages[i]) != nullptr) {
            return true;
        }
    }
    return false;
}

} // namespace NativePathRouter
