#include "FileSystemHook.h"
#include "IO.h"
#include "Log.h"
#include "Utils/AntiDetection.h"
#include "Utils/ShadowHookSupport.h"
#include <atomic>
#include <cerrno>
#include <fcntl.h>
#include <limits.h>
#include <mutex>
#include <sys/stat.h>
#include <unistd.h>

namespace {

int (*gOrigOpenAt)(int, const char *, int, mode_t) = nullptr;
int (*gOrigFstatAt)(int, const char *, struct stat *, int) = nullptr;
int (*gOrigFaccessAt)(int, const char *, int, int) = nullptr;
int (*gOrigMkdirAt)(int, const char *, mode_t) = nullptr;
int (*gOrigRenameAt)(int, const char *, int, const char *) = nullptr;
int (*gOrigRenameAt2)(int, const char *, int, const char *, unsigned int) = nullptr;
int (*gOrigUnlinkAt)(int, const char *, int) = nullptr;
ssize_t (*gOrigReadlinkAt)(int, const char *, char *, size_t) = nullptr;

std::mutex gInstallMutex;
std::atomic<bool> gInstalled{false};

int hookOpenAt(int dirfd, const char *path, int flags, mode_t mode) {
    if (AntiDetection::shouldBlockPath(path)) {
        errno = ENOENT;
        return -1;
    }
    char buf[PATH_MAX];
    const char *effective = IO::redirectSharedAssetPath(path, buf, sizeof(buf));
    return gOrigOpenAt(dirfd, effective, flags, mode);
}

int hookFstatAt(int dirfd, const char *path, struct stat *info, int flags) {
    if (AntiDetection::shouldBlockPath(path)) {
        errno = ENOENT;
        return -1;
    }
    char buf[PATH_MAX];
    const char *effective = IO::redirectSharedAssetPath(path, buf, sizeof(buf));
    return gOrigFstatAt(dirfd, effective, info, flags);
}

int hookFaccessAt(int dirfd, const char *path, int mode, int flags) {
    if (AntiDetection::shouldBlockPath(path)) {
        errno = ENOENT;
        return -1;
    }
    char buf[PATH_MAX];
    const char *effective = IO::redirectSharedAssetPath(path, buf, sizeof(buf));
    return gOrigFaccessAt(dirfd, effective, mode, flags);
}

int hookMkdirAt(int dirfd, const char *path, mode_t mode) {
    if (AntiDetection::shouldBlockPath(path)) {
        errno = ENOENT;
        return -1;
    }
    char buf[PATH_MAX];
    const char *effective = IO::redirectSharedAssetPath(path, buf, sizeof(buf));
    return gOrigMkdirAt(dirfd, effective, mode);
}

int hookRenameAt(int fromDir, const char *from, int toDir, const char *to) {
    if (AntiDetection::shouldBlockPath(from) || AntiDetection::shouldBlockPath(to)) {
        errno = ENOENT;
        return -1;
    }
    char fromBuf[PATH_MAX];
    char toBuf[PATH_MAX];
    const char *effFrom = IO::redirectSharedAssetPath(from, fromBuf, sizeof(fromBuf));
    const char *effTo = IO::redirectSharedAssetPath(to, toBuf, sizeof(toBuf));
    return gOrigRenameAt(fromDir, effFrom, toDir, effTo);
}

int hookRenameAt2(int fromDir, const char *from, int toDir, const char *to, unsigned int flags) {
    if (AntiDetection::shouldBlockPath(from) || AntiDetection::shouldBlockPath(to)) {
        errno = ENOENT;
        return -1;
    }
    char fromBuf[PATH_MAX];
    char toBuf[PATH_MAX];
    const char *effFrom = IO::redirectSharedAssetPath(from, fromBuf, sizeof(fromBuf));
    const char *effTo = IO::redirectSharedAssetPath(to, toBuf, sizeof(toBuf));
    return gOrigRenameAt2(fromDir, effFrom, toDir, effTo, flags);
}

int hookUnlinkAt(int dirfd, const char *path, int flags) {
    if (AntiDetection::shouldBlockPath(path)) {
        errno = ENOENT;
        return -1;
    }
    char buf[PATH_MAX];
    const char *effective = IO::redirectSharedAssetPath(path, buf, sizeof(buf));
    return gOrigUnlinkAt(dirfd, effective, flags);
}

ssize_t hookReadlinkAt(int dirfd, const char *path, char *out, size_t outSize) {
    if (AntiDetection::shouldBlockPath(path)) {
        errno = ENOENT;
        return -1;
    }
    char buf[PATH_MAX];
    const char *effective = IO::redirectSharedAssetPath(path, buf, sizeof(buf));
    return gOrigReadlinkAt(dirfd, effective, out, outSize);
}

void tryHook(const char *symName, void *replacement, void **original) {
    if (ShadowHookSupport::hookSymbol("libc.so", symName, replacement, original)) {
        ALOGD("FileSystemHook: hooked libc.so!%s via ShadowHook", symName);
    }
}

} // namespace

void FileSystemHook::init() {
    if (gInstalled.load(std::memory_order_acquire)) {
        return;
    }
    if (!IO::hasSharedAssetRules() && !AntiDetection::isEnabled()) {
        return;
    }
    std::lock_guard<std::mutex> lock(gInstallMutex);
    if (gInstalled.load(std::memory_order_relaxed)) {
        return;
    }
    if (!ShadowHookSupport::ensureInitialized()) {
        return;
    }
    tryHook("__openat", reinterpret_cast<void *>(hookOpenAt), reinterpret_cast<void **>(&gOrigOpenAt));
    tryHook("fstatat", reinterpret_cast<void *>(hookFstatAt), reinterpret_cast<void **>(&gOrigFstatAt));
    tryHook("faccessat", reinterpret_cast<void *>(hookFaccessAt), reinterpret_cast<void **>(&gOrigFaccessAt));
    tryHook("mkdirat", reinterpret_cast<void *>(hookMkdirAt), reinterpret_cast<void **>(&gOrigMkdirAt));
    tryHook("renameat", reinterpret_cast<void *>(hookRenameAt), reinterpret_cast<void **>(&gOrigRenameAt));
    tryHook("renameat2", reinterpret_cast<void *>(hookRenameAt2), reinterpret_cast<void **>(&gOrigRenameAt2));
    tryHook("unlinkat", reinterpret_cast<void *>(hookUnlinkAt), reinterpret_cast<void **>(&gOrigUnlinkAt));
    tryHook("readlinkat", reinterpret_cast<void *>(hookReadlinkAt), reinterpret_cast<void **>(&gOrigReadlinkAt));
    gInstalled.store(true, std::memory_order_release);
}
