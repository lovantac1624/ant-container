#include "hidden_api.h"
#include "Log.h"
#include <xdl.h>
#include <cstdlib>
#include <jni.h>
#include <sys/system_properties.h>

namespace {

struct XdlHandle {
    void *handle = nullptr;
    explicit XdlHandle(const char *libName, int flags = XDL_DEFAULT)
        : handle(xdl_open(libName, flags)) {}
    ~XdlHandle() {
        if (handle) {
            xdl_close(handle);
        }
    }
    XdlHandle(const XdlHandle &) = delete;
    XdlHandle &operator=(const XdlHandle &) = delete;
    explicit operator bool() const noexcept { return handle != nullptr; }
};

void *resolveArtSymbol(void *artHandle, const char *name) {
    if (!artHandle || !name) {
        return nullptr;
    }
    if (void *sym = xdl_sym(artHandle, name, nullptr)) {
        return sym;
    }
    return xdl_dsym(artHandle, name, nullptr);
}

} // namespace

bool disable_hidden_api(JNIEnv *env) {
    if (!env) {
        return false;
    }
    char version_str[PROP_VALUE_MAX] = {};
    if (__system_property_get("ro.build.version.sdk", version_str) <= 0) {
        ALOGE("HiddenAPI: Failed to obtain SDK int");
        return false;
    }
    const long android_version = std::strtol(version_str, nullptr, 10);
    if (android_version < 29) {
        ALOGD("HiddenAPI: Android SDK %ld < 29, no bypass needed", android_version);
        return true;
    }

    jclass stringClass = env->FindClass("java/lang/String");
    if (!stringClass) {
        env->ExceptionClear();
        ALOGE("HiddenAPI: Failed to find java/lang/String");
        return false;
    }
    jstring wildcard = env->NewStringUTF("L");
    jobjectArray args = wildcard ? env->NewObjectArray(1, stringClass, wildcard) : nullptr;
    if (wildcard) {
        env->DeleteLocalRef(wildcard);
    }
    if (!args) {
        env->ExceptionClear();
        env->DeleteLocalRef(stringClass);
        return false;
    }

    bool succeeded = false;
    {
        XdlHandle art("libart.so", XDL_DEFAULT);
        if (art) {
            constexpr const char *kSymbolNames[] = {
                "_ZN3artL32VMRuntime_setHiddenApiExemptionsEP7_JNIEnvP7_jclassP13_jobjectArray",
                "_ZN3art9VMRuntime22setHiddenApiExemptionsEP7_JNIEnvP7_jclassP13_jobjectArray",
                nullptr
            };
            void *addr = nullptr;
            for (size_t i = 0; kSymbolNames[i] != nullptr; ++i) {
                addr = resolveArtSymbol(art.handle, kSymbolNames[i]);
                if (addr) {
                    ALOGD("HiddenAPI: Found symbol %s at %p", kSymbolNames[i], addr);
                    break;
                }
            }
            if (addr) {
                auto func = reinterpret_cast<void (*)(JNIEnv *, jclass, jobjectArray)>(addr);
                func(env, stringClass, args);
                if (!env->ExceptionCheck()) {
                    ALOGD("HiddenAPI: Disabled hidden API restrictions via xDL libart symbol");
                    succeeded = true;
                } else {
                    env->ExceptionClear();
                }
            }
        } else {
            ALOGE("HiddenAPI: xdl_open(libart.so) failed");
        }
    }

    if (!succeeded) {
        // Fallback (API 37+ / stripped libart): JNI lookup on VMRuntime under soft policy.
        ALOGD("HiddenAPI: Trying JNI VMRuntime fallback (SDK %ld)", android_version);
        jclass vmRuntimeClass = env->FindClass("dalvik/system/VMRuntime");
        if (vmRuntimeClass) {
            jmethodID getRuntimeId = env->GetStaticMethodID(
                    vmRuntimeClass, "getRuntime", "()Ldalvik/system/VMRuntime;");
            if (getRuntimeId) {
                jobject vmRuntime = env->CallStaticObjectMethod(vmRuntimeClass, getRuntimeId);
                if (vmRuntime && !env->ExceptionCheck()) {
                    jmethodID setExemptionsId = env->GetMethodID(
                            vmRuntimeClass, "setHiddenApiExemptions", "([Ljava/lang/String;)V");
                    if (setExemptionsId) {
                        env->CallVoidMethod(vmRuntime, setExemptionsId, args);
                        if (!env->ExceptionCheck()) {
                            ALOGD("HiddenAPI: Disabled via JNI VMRuntime fallback");
                            succeeded = true;
                        } else {
                            env->ExceptionClear();
                        }
                    } else {
                        env->ExceptionClear();
                    }
                } else {
                    env->ExceptionClear();
                }
                if (vmRuntime) {
                    env->DeleteLocalRef(vmRuntime);
                }
            } else {
                env->ExceptionClear();
            }
            env->DeleteLocalRef(vmRuntimeClass);
        } else {
            env->ExceptionClear();
        }
    }

    env->DeleteLocalRef(args);
    env->DeleteLocalRef(stringClass);

    if (!succeeded) {
        ALOGE("HiddenAPI: Native bypass unavailable on SDK %ld; Java HiddenApiBypass/soft policy remains active",
              android_version);
    }
    return succeeded;
}

bool disable_resource_loading() {
    // Resource loading isolation is handled at the Java framework layer
    // (ApkAssetsProxy / ResourcesManagerProxy). Do not pretend a native hook was installed.
    ALOGD("ResourceLoading: Native hook not installed (handled in Java proxy layer)");
    return false;
}
