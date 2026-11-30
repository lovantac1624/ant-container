#include "Utils/ShadowHookSupport.h"
#include "Log.h"
#include <mutex>
#include <shadowhook.h>

namespace ShadowHookSupport {

bool ensureInitialized() {
    static std::once_flag initOnce;
    static bool initialized = false;
    std::call_once(initOnce, []() {
        const int rc = shadowhook_init(SHADOWHOOK_MODE_UNIQUE, false);
        if (rc == SHADOWHOOK_ERRNO_OK) {
            initialized = true;
            ALOGD("ShadowHook %s initialized (UNIQUE mode)", shadowhook_get_version());
        } else {
            const int err = shadowhook_get_errno();
            ALOGE("ShadowHook init failed: rc=%d errno=%d (%s)",
                  rc, err, shadowhook_to_errmsg(err));
        }
    });
    return initialized;
}

bool hookSymbol(const char *libName,
                const char *symName,
                void *replacement,
                void **original,
                void **outStub) {
    if (!libName || !symName || !replacement || !original) {
        return false;
    }
    if (!ensureInitialized()) {
        return false;
    }
    void *stub = shadowhook_hook_sym_name(libName, symName, replacement, original);
    if (!stub) {
        const int err = shadowhook_get_errno();
        ALOGE("ShadowHook failed for %s!%s: errno=%d (%s)",
              libName, symName, err, shadowhook_to_errmsg(err));
        return false;
    }
    if (outStub) {
        *outStub = stub;
    }
    return true;
}

} // namespace ShadowHookSupport
