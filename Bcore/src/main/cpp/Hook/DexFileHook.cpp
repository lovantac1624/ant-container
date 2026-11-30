#include "DexFileHook.h"
#include "BoxCore.h"
#include "JniHook/JniHook.h"
#include "Log.h"
#include <cstring>
#include <sys/stat.h>

HOOK_JNI(jobject, openDexFileNative, JNIEnv *env, jobject obj,
         jstring sourceName, jstring outputName, jint flags, jobject loader, jobject elements) {
    if (sourceName != nullptr) {
        const char *sourceNameC = env->GetStringUTFChars(sourceName, nullptr);
        if (sourceNameC != nullptr) {
            ALOGD("openDexFileNative: %s", sourceNameC);
            if (std::strstr(sourceNameC, "/blackbox/") != nullptr) {
                DexFileHook::setFileReadonly(sourceNameC);
            }
            env->ReleaseStringUTFChars(sourceName, sourceNameC);
        }
    }
    return orig_openDexFileNative(env, obj, sourceName, outputName, flags, loader, elements);
}

void DexFileHook::init(JNIEnv *env) {
    if (BoxCore::getApiLevel() >= __ANDROID_API_U__) {
        JniHook::HookJniFun(
                env,
                "dalvik/system/DexFile",
                "openDexFileNative",
                "(Ljava/lang/String;Ljava/lang/String;ILjava/lang/ClassLoader;[Ldalvik/system/DexPathList$Element;)Ljava/lang/Object;",
                reinterpret_cast<void *>(new_openDexFileNative),
                reinterpret_cast<void **>(&orig_openDexFileNative),
                true);
    }
}

void DexFileHook::setFileReadonly(const char *filePath) {
    if (!filePath || filePath[0] == '\0') {
        return;
    }
    struct stat fileStat{};
    if (stat(filePath, &fileStat) != 0) {
        return;
    }
    if ((fileStat.st_mode & S_IWUSR) != 0) {
        if (chmod(filePath, S_IRUSR) != 0) {
            ALOGD("DexFileHook::setFileReadonly failed for %s", filePath);
        }
    }
}
