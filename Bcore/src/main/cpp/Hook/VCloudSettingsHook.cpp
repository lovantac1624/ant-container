#include "VCloudSettingsHook.h"
#include "JniHook/JniHook.h"
#include "BoxCore.h"
#include "Log.h"

static jclass nativeCoreClass = nullptr;
static jmethodID onFailure = nullptr;
static bool installed = false;

HOOK_JNI(void, vcloudPropertySet, JNIEnv *env, jclass type, jstring key, jstring value) {
    // Always attempt the original operation. This does not grant system-property permissions.
    orig_vcloudPropertySet(env, type, key, value);
    if (!env->ExceptionCheck()) return;
    jthrowable original = env->ExceptionOccurred();
    env->ExceptionClear();
    jboolean handled = env->CallStaticBooleanMethod(nativeCoreClass, onFailure, key, original);
    if (env->ExceptionCheck()) {
        // A failure in our diagnostic callback must not replace or suppress the original error.
        env->ExceptionClear();
        handled = JNI_FALSE;
    }
    if (!handled) env->Throw(original);
    env->DeleteLocalRef(original);
}

void VCloudSettingsHook::init(JNIEnv *env) {
    if (installed || BoxCore::getApiLevel() != 33) return;
    jclass vendor = env->FindClass("android/provider/VCloudSettings$NameValueCache");
    if (!vendor) { env->ExceptionClear(); return; }
    env->DeleteLocalRef(vendor);
    jclass core = env->FindClass(VMCORE_CLASS);
    if (!core) { env->ExceptionClear(); return; }
    onFailure = env->GetStaticMethodID(core, "onVCloudPropertySetFailure", "(Ljava/lang/String;Ljava/lang/Throwable;)Z");
    if (!onFailure) { env->ExceptionClear(); env->DeleteLocalRef(core); return; }
    nativeCoreClass = static_cast<jclass>(env->NewGlobalRef(core));
    env->DeleteLocalRef(core);
    if (!nativeCoreClass) return; // Preserve a pending allocation failure.
    JniHook::HookJniFun(env, "android/os/SystemProperties", "native_set",
                      "(Ljava/lang/String;Ljava/lang/String;)V", reinterpret_cast<void *>(new_vcloudPropertySet),
                      reinterpret_cast<void **>(&orig_vcloudPropertySet), true);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        env->DeleteGlobalRef(nativeCoreClass);
        nativeCoreClass = nullptr;
        orig_vcloudPropertySet = nullptr;
        ALOGE("VMOS Cloud property hook registration failed; retaining original behavior");
        return;
    }
    installed = orig_vcloudPropertySet != nullptr;
    if (installed) ALOGD("VMOS Cloud property failure compatibility hook installed");
}
