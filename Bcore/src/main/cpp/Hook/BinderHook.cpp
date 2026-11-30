#include "BinderHook.h"
#include "BoxCore.h"
#include "JniHook/JniHook.h"

HOOK_JNI(jint, getCallingUid, JNIEnv *env, jobject obj) {
    const int orig = orig_getCallingUid(env, obj);
    return BoxCore::getCallingUid(env, orig);
}

void BinderHook::init(JNIEnv *env) {
    JniHook::HookJniFun(env,
                        "android/os/Binder",
                        "getCallingUid",
                        "()I",
                        reinterpret_cast<void *>(new_getCallingUid),
                        reinterpret_cast<void **>(&orig_getCallingUid),
                        true);
}
