#include "VMClassLoaderHook.h"
#include "JniHook/JniHook.h"
#include <atomic>
#include <cstring>

namespace {
std::atomic<bool> gHideXposedClass{false};
} // namespace

HOOK_JNI(jobject, findLoadedClass, JNIEnv *env, jobject obj, jobject class_loader, jstring name) {
    if (name != nullptr && gHideXposedClass.load(std::memory_order_acquire)) {
        const char *nameC = env->GetStringUTFChars(name, nullptr);
        if (nameC != nullptr) {
            const bool blocked =
                    std::strstr(nameC, "de/robv/android/xposed/") != nullptr ||
                    std::strstr(nameC, "me/weishu/epic") != nullptr ||
                    std::strstr(nameC, "me/weishu/exposed") != nullptr ||
                    std::strstr(nameC, "de.robv.android") != nullptr ||
                    std::strstr(nameC, "me.weishu.epic") != nullptr ||
                    std::strstr(nameC, "me.weishu.exposed") != nullptr;
            env->ReleaseStringUTFChars(name, nameC);
            if (blocked) {
                return nullptr;
            }
        }
    }
    return orig_findLoadedClass(env, obj, class_loader, name);
}

void VMClassLoaderHook::init(JNIEnv *env) {
    JniHook::HookJniFun(env,
                        "java/lang/VMClassLoader",
                        "findLoadedClass",
                        "(Ljava/lang/ClassLoader;Ljava/lang/String;)Ljava/lang/Class;",
                        reinterpret_cast<void *>(new_findLoadedClass),
                        reinterpret_cast<void **>(&orig_findLoadedClass),
                        true);
}

void VMClassLoaderHook::hideXposed() {
    gHideXposedClass.store(true, std::memory_order_release);
}
