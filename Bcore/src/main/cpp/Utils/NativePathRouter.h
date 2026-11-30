#ifndef BLACKBOX_NATIVE_PATH_ROUTER_H
#define BLACKBOX_NATIVE_PATH_ROUTER_H

#include <cstddef>
#include <string>
#include <vector>

namespace NativePathRouter {

struct RouteRule {
    std::string targetPrefix;
    std::string relocatePrefix;
    bool sharedAsset = false;
};

// Pure, heap-allocation-free path rewrite into caller-provided buffer.
// Returns outBuf when redirected, or original path when no rule matches or buffer is too small.
const char *rewriteSharedAssetPath(const std::vector<RouteRule> &rules,
                                   const char *path,
                                   char *outBuf,
                                   size_t outSize) noexcept;

// Checks whether a filesystem path matches known root/emulator/framework detection artifacts.
bool isBlockedDetectionPath(const char *path) noexcept;

} // namespace NativePathRouter

#endif // BLACKBOX_NATIVE_PATH_ROUTER_H
