#include "Utils/AntiDetection.h"
#include "Utils/NativePathRouter.h"
#include "Log.h"
#include <atomic>

namespace AntiDetection {

namespace {
std::atomic<bool> gEnabled{false};
} // namespace

void setEnabled(bool enabled) noexcept {
    gEnabled.store(enabled, std::memory_order_release);
    ALOGD("AntiDetection: path filtering %s", enabled ? "enabled" : "disabled");
}

bool isEnabled() noexcept {
    return gEnabled.load(std::memory_order_acquire);
}

bool shouldBlockPath(const char *path) noexcept {
    if (!gEnabled.load(std::memory_order_acquire)) {
        return false;
    }
    return NativePathRouter::isBlockedDetectionPath(path);
}

} // namespace AntiDetection
