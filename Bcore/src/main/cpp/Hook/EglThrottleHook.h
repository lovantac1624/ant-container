#ifndef BLACKBOX_EGL_THROTTLE_HOOK_H
#define BLACKBOX_EGL_THROTTLE_HOOK_H

#include <cstdint>

namespace EglThrottleHook {

// Sets the background render FPS cap (0 = unlimited, 1..60 = capped).
// Lazily installs the ShadowHook on libEGL.so!eglSwapBuffers (and libvulkan.so!vkQueuePresentKHR
// if already loaded in the process) on the first positive cap request.
// Returns true if the target cap was applied (or hook was already active).
bool setTargetFps(int32_t fps);

// Returns true if at least one render presentation hook is currently installed.
bool isInstalled();

} // namespace EglThrottleHook

#endif // BLACKBOX_EGL_THROTTLE_HOOK_H
