#include "Utils/VirtualSpoof.h"
#include "Utils/ShadowHookSupport.h"
#include "Log.h"
#include <atomic>
#include <cstring>
#include <mutex>
#include <sys/system_properties.h>

namespace VirtualSpoof {

namespace {

struct SpoofedProp {
    const char *key;
    const char *value;
};

// Coherent, internally consistent Google Pixel 8 (shiba) / Tensor G3 profile
// used ONLY when property spoofing is explicitly enabled.
constexpr SpoofedProp kSpoofedProps[] = {
    {"ro.kernel.qemu", "0"},
    {"ro.boot.qemu", "0"},
    {"ro.kernel.android.qemud", ""},
    {"ro.build.type", "user"},
    {"ro.build.tags", "release-keys"},
    {"ro.debuggable", "0"},
    {"ro.secure", "1"},
    {nullptr, nullptr}
};

using PropGetFn = int (*)(const char *, char *);
using PropReadCallbackFn = void (*)(const prop_info *,
                                    void (*)(void *, const char *, const char *, uint32_t),
                                    void *);

PropGetFn gOrigPropGet = nullptr;
PropReadCallbackFn gOrigPropReadCallback = nullptr;
std::atomic<bool> gEnabled{false};
std::mutex gInstallMutex;
bool gHookInstalled = false;

const char *lookupSpoofedValue(const char *name) noexcept {
    if (!name || name[0] == '\0') {
        return nullptr;
    }
    for (size_t i = 0; kSpoofedProps[i].key != nullptr; ++i) {
        if (std::strcmp(name, kSpoofedProps[i].key) == 0) {
            return kSpoofedProps[i].value;
        }
    }
    return nullptr;
}

int hookedSystemPropertyGet(const char *name, char *value) {
    if (!name || !value) {
        return 0;
    }
    if (gEnabled.load(std::memory_order_acquire)) {
        if (const char *spoofed = lookupSpoofedValue(name)) {
            const size_t len = strlcpy(value, spoofed, PROP_VALUE_MAX);
            return static_cast<int>(len < PROP_VALUE_MAX ? len : (PROP_VALUE_MAX - 1));
        }
    }
    if (gOrigPropGet) {
        return gOrigPropGet(name, value);
    }
    value[0] = '\0';
    return 0;
}

struct ReadCallbackContext {
    void (*userCallback)(void *, const char *, const char *, uint32_t);
    void *userCookie;
};

void filteringPropCallback(void *cookie, const char *name, const char *value, uint32_t serial) {
    auto *ctx = static_cast<ReadCallbackContext *>(cookie);
    if (!ctx || !ctx->userCallback) {
        return;
    }
    if (gEnabled.load(std::memory_order_acquire)) {
        if (const char *spoofed = lookupSpoofedValue(name)) {
            ctx->userCallback(ctx->userCookie, name, spoofed, serial);
            return;
        }
    }
    ctx->userCallback(ctx->userCookie, name, value, serial);
}

void hookedSystemPropertyReadCallback(
        const prop_info *pi,
        void (*callback)(void *, const char *, const char *, uint32_t),
        void *cookie) {
    if (!gOrigPropReadCallback) {
        return;
    }
    if (!pi || !callback || !gEnabled.load(std::memory_order_acquire)) {
        gOrigPropReadCallback(pi, callback, cookie);
        return;
    }
    ReadCallbackContext ctx{callback, cookie};
    gOrigPropReadCallback(pi, filteringPropCallback, &ctx);
}

} // namespace

bool enable() {
    std::lock_guard<std::mutex> lock(gInstallMutex);
    if (!gHookInstalled) {
        bool okCallback = ShadowHookSupport::hookSymbol(
                "libc.so",
                "__system_property_read_callback",
                reinterpret_cast<void *>(hookedSystemPropertyReadCallback),
                reinterpret_cast<void **>(&gOrigPropReadCallback));
        bool okGet = ShadowHookSupport::hookSymbol(
                "libc.so",
                "__system_property_get",
                reinterpret_cast<void *>(hookedSystemPropertyGet),
                reinterpret_cast<void **>(&gOrigPropGet));
        gHookInstalled = okCallback || okGet;
        if (!gHookInstalled) {
            ALOGE("VirtualSpoof: failed to install libc property hooks");
            return false;
        }
        ALOGD("VirtualSpoof: hooks installed (read_callback=%d, get=%d)",
              okCallback ? 1 : 0, okGet ? 1 : 0);
    }
    gEnabled.store(true, std::memory_order_release);
    return true;
}

bool isEnabled() noexcept {
    return gEnabled.load(std::memory_order_acquire);
}

} // namespace VirtualSpoof
