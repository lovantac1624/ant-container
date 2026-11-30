#include "EglThrottleHook.h"
#include "../Log.h"
#include "../Utils/ShadowHookSupport.h"
#include <atomic>
#include <cstdint>
#include <ctime>
#include <dlfcn.h>
#include <mutex>

namespace {

using EglSwapBuffersFn = uint32_t (*)(void *, void *);
using VkQueuePresentFn = int32_t (*)(void *, const void *);

constexpr int64_t kNsPerSec = 1000000000LL;
constexpr int64_t kSleepChunkNs = 20000000LL; // 20ms chunk so restoring a window wakes immediately
constexpr int32_t kMaxCappedFps = 60;

std::mutex gInstallMutex;
std::atomic<bool> gEglInstalled{false};
std::atomic<bool> gVulkanInstalled{false};
std::atomic<int64_t> gTargetIntervalNs{0};

EglSwapBuffersFn gOrigEglSwapBuffers = nullptr;
VkQueuePresentFn gOrigVkQueuePresent = nullptr;

inline int64_t monotonicNowNs() noexcept {
    timespec ts{};
    if (clock_gettime(CLOCK_MONOTONIC, &ts) != 0) {
        return 0;
    }
    return (static_cast<int64_t>(ts.tv_sec) * kNsPerSec) + static_cast<int64_t>(ts.tv_nsec);
}

inline void paceCurrentRenderThread() noexcept {
    int64_t intervalNs = gTargetIntervalNs.load(std::memory_order_relaxed);
    if (intervalNs <= 0) {
        return;
    }

    thread_local int64_t tLastPresentNs = 0;
    const int64_t nowNs = monotonicNowNs();
    if (nowNs <= 0) {
        return;
    }
    if (tLastPresentNs == 0 || nowNs - tLastPresentNs >= intervalNs || nowNs < tLastPresentNs) {
        tLastPresentNs = nowNs;
        return;
    }

    const int64_t deadlineNs = tLastPresentNs + intervalNs;
    while (true) {
        intervalNs = gTargetIntervalNs.load(std::memory_order_relaxed);
        if (intervalNs <= 0) {
            // Window restored or XepGach started: abort remaining wait immediately.
            tLastPresentNs = monotonicNowNs();
            return;
        }
        const int64_t curNs = monotonicNowNs();
        const int64_t remainingNs = deadlineNs - curNs;
        if (remainingNs <= 0) {
            tLastPresentNs = curNs;
            return;
        }
        const int64_t sliceNs = (remainingNs > kSleepChunkNs) ? kSleepChunkNs : remainingNs;
        timespec req{};
        req.tv_sec = static_cast<time_t>(sliceNs / kNsPerSec);
        req.tv_nsec = static_cast<long>(sliceNs % kNsPerSec);
        nanosleep(&req, nullptr);
    }
}

uint32_t hookEglSwapBuffers(void *display, void *surface) {
    EglSwapBuffersFn orig = gOrigEglSwapBuffers;
    const uint32_t result = orig ? orig(display, surface) : 0u;
    paceCurrentRenderThread();
    return result;
}

int32_t hookVkQueuePresentKHR(void *queue, const void *presentInfo) {
    VkQueuePresentFn orig = gOrigVkQueuePresent;
    const int32_t result = orig ? orig(queue, presentInfo) : 0;
    paceCurrentRenderThread();
    return result;
}

bool ensureHooksInstalledLocked() {
    if (!gEglInstalled.load(std::memory_order_acquire)) {
        void *orig = nullptr;
        if (ShadowHookSupport::hookSymbol("libEGL.so",
                                          "eglSwapBuffers",
                                          reinterpret_cast<void *>(hookEglSwapBuffers),
                                          &orig)) {
            gOrigEglSwapBuffers = reinterpret_cast<EglSwapBuffersFn>(orig);
            gEglInstalled.store(true, std::memory_order_release);
            ALOGD("EglThrottleHook: hooked libEGL.so!eglSwapBuffers");
        } else {
            ALOGE("EglThrottleHook: failed to hook libEGL.so!eglSwapBuffers");
        }
    }

    // Hook Vulkan only if the process actually loaded libvulkan.so.
    if (!gVulkanInstalled.load(std::memory_order_acquire)) {
        void *vkHandle = dlopen("libvulkan.so", RTLD_NOLOAD);
        if (vkHandle != nullptr) {
            dlclose(vkHandle);
            void *origVk = nullptr;
            if (ShadowHookSupport::hookSymbol("libvulkan.so",
                                              "vkQueuePresentKHR",
                                              reinterpret_cast<void *>(hookVkQueuePresentKHR),
                                              &origVk)) {
                gOrigVkQueuePresent = reinterpret_cast<VkQueuePresentFn>(origVk);
                gVulkanInstalled.store(true, std::memory_order_release);
                ALOGD("EglThrottleHook: hooked libvulkan.so!vkQueuePresentKHR");
            }
        }
    }

    return gEglInstalled.load(std::memory_order_acquire)
            || gVulkanInstalled.load(std::memory_order_acquire);
}

} // namespace

namespace EglThrottleHook {

bool setTargetFps(int32_t fps) {
    if (fps <= 0) {
        gTargetIntervalNs.store(0, std::memory_order_relaxed);
        return true;
    }
    const int32_t clamped = (fps > kMaxCappedFps) ? kMaxCappedFps : fps;
    {
        std::lock_guard<std::mutex> lock(gInstallMutex);
        if (!ensureHooksInstalledLocked()) {
            gTargetIntervalNs.store(0, std::memory_order_relaxed);
            return false;
        }
    }
    gTargetIntervalNs.store(kNsPerSec / static_cast<int64_t>(clamped), std::memory_order_relaxed);
    return true;
}

bool isInstalled() {
    return gEglInstalled.load(std::memory_order_acquire)
            || gVulkanInstalled.load(std::memory_order_acquire);
}

} // namespace EglThrottleHook
