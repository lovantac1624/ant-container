#ifndef BLACKBOX_SHADOWHOOK_SUPPORT_H
#define BLACKBOX_SHADOWHOOK_SUPPORT_H

namespace ShadowHookSupport {

// Initializes ShadowHook once in UNIQUE mode. Returns true on success.
bool ensureInitialized();

// Hooks a symbol by library and symbol name. Returns true on success.
bool hookSymbol(const char *libName,
                const char *symName,
                void *replacement,
                void **original,
                void **outStub = nullptr);

} // namespace ShadowHookSupport

#endif // BLACKBOX_SHADOWHOOK_SUPPORT_H
