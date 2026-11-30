#ifndef BLACKBOX_VIRTUAL_SPOOF_H
#define BLACKBOX_VIRTUAL_SPOOF_H

namespace VirtualSpoof {

// Installs ShadowHook-based property spoofing for both __system_property_read_callback
// (Android 8+) and __system_property_get (legacy). Disabled by default unless explicitly
// requested so real device identity is never corrupted unintentionally.
bool enable();
bool isEnabled() noexcept;

} // namespace VirtualSpoof

#endif // BLACKBOX_VIRTUAL_SPOOF_H
