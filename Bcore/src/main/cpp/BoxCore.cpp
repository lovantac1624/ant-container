#include "BoxCore.h"
#include "IO.h"
#include "Log.h"
#include "hidden_api.h"
#include "Hook/BaseHook.h"
#include "Hook/BinderHook.h"
#include "Hook/DexFileHook.h"
#include "Hook/EglThrottleHook.h"
#include "Hook/FileSystemHook.h"
#include "Hook/UnixFileSystemHook.h"
#include "Hook/VCloudSettingsHook.h"
#include "Hook/VMClassLoaderHook.h"
#include "JniHook/JniHook.h"
#include "Utils/AntiDetection.h"
#include "Utils/ShadowHookSupport.h"
#include "Utils/VirtualSpoof.h"
#include "antauto/antauto.h"
#include <cerrno>
#include <cstdint>
#include <fcntl.h>
#include <jni.h>
#include <mutex>
#include <pthread.h>
#include <sys/uio.h>
#include <unistd.h>

namespace {

struct {
    JavaVM *vm = nullptr;
    jclass NativeCoreClass = nullptr;
    jmethodID getCallingUidId = nullptr;
    jmethodID redirectPathString = nullptr;
    jmethodID redirectPathFile = nullptr;
    jmethodID loadEmptyDex = nullptr;
    int api_level = 0;
} VMEnv;

pthread_key_t gDetachKey = 0;
std::once_flag gDetachKeyOnce;

void detachThreadOnExit(void *attachedVm) {
    auto *vm = static_cast<JavaVM *>(attachedVm);
    if (vm != nullptr) {
        vm->DetachCurrentThread();
    }
}

void ensureDetachKeyInitialized() {
    std::call_once(gDetachKeyOnce, []() {
        pthread_key_create(&gDetachKey, detachThreadOnExit);
    });
}

JNIEnv *ensureEnvCreated(JNIEnv *hint) {
    if (hint != nullptr) {
        return hint;
    }
    if (!VMEnv.vm) {
        return nullptr;
    }
    JNIEnv *env = nullptr;
    const jint status = VMEnv.vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6);
    if (status == JNI_OK && env != nullptr) {
        return env;
    }
    if (status == JNI_EDETACHED) {
        if (VMEnv.vm->AttachCurrentThread(&env, nullptr) == JNI_OK && env != nullptr) {
            ensureDetachKeyInitialized();
            pthread_setspecific(gDetachKey, VMEnv.vm);
            return env;
        }
    }
    return nullptr;
}

bool safeReadMemory(uintptr_t addr, void *dst, size_t len) noexcept {
    // Primary: process_vm_readv validates page readability in kernel space (including PROT_NONE).
    iovec localIov{dst, len};
    iovec remoteIov{reinterpret_cast<void *>(addr), len};
    const ssize_t n = process_vm_readv(getpid(), &localIov, 1, &remoteIov, 1, 0);
    if (n == static_cast<ssize_t>(len)) {
        return true;
    }
    if (n >= 0 || (errno != ENOSYS && errno != EPERM)) {
        return false;
    }

    // Fallback under seccomp filters blocking process_vm_readv: kernel copy_from_user via pipe().
    int fds[2]{-1, -1};
    if (pipe2(fds, O_CLOEXEC | O_NONBLOCK) != 0) {
        return false;
    }
    const ssize_t written = write(fds[1], reinterpret_cast<const void *>(addr), len);
    bool ok = false;
    if (written == static_cast<ssize_t>(len)) {
        const ssize_t got = read(fds[0], dst, len);
        ok = (got == static_cast<ssize_t>(len));
    }
    close(fds[0]);
    close(fds[1]);
    return ok;
}

void nativeHook(JNIEnv *env) {
    BaseHook::init(env);
    UnixFileSystemHook::init(env);
    FileSystemHook::init();
    VMClassLoaderHook::init(env);
    BinderHook::init(env);
    VCloudSettingsHook::init(env);
    DexFileHook::init(env);
}

void hideXposed(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    ALOGD("set hideXposed");
    VMClassLoaderHook::hideXposed();
    AntiDetection::setEnabled(true);
    FileSystemHook::init();
}

void init(JNIEnv *env, jclass clazz, jint api_level) {
    (void) clazz;
    ALOGD("NativeCore init (api=%d)", api_level);
    VMEnv.api_level = api_level;
    if (VMEnv.NativeCoreClass == nullptr) {
        jclass localCore = env->FindClass(VMCORE_CLASS);
        if (!localCore) {
            ALOGE("NativeCore init: FindClass(%s) failed", VMCORE_CLASS);
            env->ExceptionClear();
            return;
        }
        VMEnv.NativeCoreClass = static_cast<jclass>(env->NewGlobalRef(localCore));
        env->DeleteLocalRef(localCore);
        if (!VMEnv.NativeCoreClass) {
            return;
        }
    }
    VMEnv.getCallingUidId = env->GetStaticMethodID(VMEnv.NativeCoreClass, "getCallingUid", "(I)I");
    VMEnv.redirectPathString = env->GetStaticMethodID(VMEnv.NativeCoreClass, "redirectPath",
                                                      "(Ljava/lang/String;)Ljava/lang/String;");
    VMEnv.redirectPathFile = env->GetStaticMethodID(VMEnv.NativeCoreClass, "redirectPath",
                                                    "(Ljava/io/File;)Ljava/io/File;");
    VMEnv.loadEmptyDex = env->GetStaticMethodID(VMEnv.NativeCoreClass, "loadEmptyDex", "()[J");

    JniHook::InitJniHook(env, api_level);
}

void addIORule(JNIEnv *env, jclass clazz, jstring target_path, jstring relocate_path) {
    (void) clazz;
    if (!target_path || !relocate_path) {
        return;
    }
    const char *target = env->GetStringUTFChars(target_path, nullptr);
    const char *relocate = env->GetStringUTFChars(relocate_path, nullptr);
    if (target && relocate) {
        IO::addRule(target, relocate);
    }
    if (target) {
        env->ReleaseStringUTFChars(target_path, target);
    }
    if (relocate) {
        env->ReleaseStringUTFChars(relocate_path, relocate);
    }
}

void enableIO(JNIEnv *env, jclass clazz) {
    (void) clazz;
    ALOGD("set enableIO");
    IO::init(env);
    nativeHook(env);
}

jboolean disableHiddenApi(JNIEnv *env, jclass clazz) {
    (void) clazz;
    ALOGD("set disableHiddenApi");
    if (!disable_hidden_api(env)) {
        ALOGD("set disableHiddenApi Fail!!!");
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

jboolean disableResourceLoading(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    return disable_resource_loading() ? JNI_TRUE : JNI_FALSE;
}

jboolean enablePropertySpoof(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    return VirtualSpoof::enable() ? JNI_TRUE : JNI_FALSE;
}

jlong getArtMethodPtr(JNIEnv *env, jclass clazz, jobject method) {
    (void) clazz;
    if (method == nullptr) {
        return 0;
    }
    jclass executableClass = env->FindClass("java/lang/reflect/Executable");
    if (!executableClass) {
        env->ExceptionClear();
        executableClass = env->FindClass("java/lang/reflect/AbstractMethod");
        if (!executableClass) {
            env->ExceptionClear();
            return 0;
        }
    }
    jfieldID artMethodField = env->GetFieldID(executableClass, "artMethod", "J");
    env->DeleteLocalRef(executableClass);
    if (!artMethodField) {
        env->ExceptionClear();
        ALOGE("getArtMethodPtr: artMethod field not found");
        return 0;
    }
    return env->GetLongField(method, artMethodField);
}

jint readNativeInt(JNIEnv *env, jclass clazz, jlong address) {
    (void) env;
    (void) clazz;
    if (address <= 0) {
        return 0;
    }
    const auto addr = static_cast<uintptr_t>(address);
    if (addr < 0x10000u || (addr & 0x3u) != 0) {
        return 0;
    }
    jint value = 0;
    if (!safeReadMemory(addr, &value, sizeof(value))) {
        return 0;
    }
    return value;
}

jboolean setBackgroundFpsLimit(JNIEnv *env, jclass clazz, jint fps) {
    (void) env;
    (void) clazz;
    return EglThrottleHook::setTargetFps(static_cast<int32_t>(fps)) ? JNI_TRUE : JNI_FALSE;
}

jboolean isRenderThrottleInstalled(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    return EglThrottleHook::isInstalled() ? JNI_TRUE : JNI_FALSE;
}

JNINativeMethod gMethods[] = {
    {"disableHiddenApi", "()Z", reinterpret_cast<void *>(disableHiddenApi)},
    {"disableResourceLoading", "()Z", reinterpret_cast<void *>(disableResourceLoading)},
    {"enablePropertySpoof", "()Z", reinterpret_cast<void *>(enablePropertySpoof)},
    {"hideXposed", "()V", reinterpret_cast<void *>(hideXposed)},
    {"addIORule", "(Ljava/lang/String;Ljava/lang/String;)V", reinterpret_cast<void *>(addIORule)},
    {"enableIO", "()V", reinterpret_cast<void *>(enableIO)},
    {"init", "(I)V", reinterpret_cast<void *>(init)},
    {"getArtMethodPtr", "(Ljava/lang/reflect/Method;)J", reinterpret_cast<void *>(getArtMethodPtr)},
    {"readNativeInt", "(J)I", reinterpret_cast<void *>(readNativeInt)},
    {"setBackgroundFpsLimit", "(I)Z", reinterpret_cast<void *>(setBackgroundFpsLimit)},
    {"isRenderThrottleInstalled", "()Z", reinterpret_cast<void *>(isRenderThrottleInstalled)},
};

bool registerNativeMethods(JNIEnv *env,
                           const char *className,
                           JNINativeMethod *methods,
                           int numMethods) {
    jclass clazz = env->FindClass(className);
    if (clazz == nullptr) {
        return false;
    }
    const bool ok = env->RegisterNatives(clazz, methods, numMethods) == JNI_OK;
    env->DeleteLocalRef(clazz);
    return ok;
}

} // namespace

int BoxCore::getCallingUid(JNIEnv *env, int orig) {
    env = ensureEnvCreated(env);
    if (!env || !VMEnv.NativeCoreClass || !VMEnv.getCallingUidId) {
        return orig;
    }
    return env->CallStaticIntMethod(VMEnv.NativeCoreClass, VMEnv.getCallingUidId, orig);
}

jstring BoxCore::redirectPathString(JNIEnv *env, jstring path) {
    env = ensureEnvCreated(env);
    if (!env || !VMEnv.NativeCoreClass || !VMEnv.redirectPathString) {
        return path;
    }
    return static_cast<jstring>(
            env->CallStaticObjectMethod(VMEnv.NativeCoreClass, VMEnv.redirectPathString, path));
}

jobject BoxCore::redirectPathFile(JNIEnv *env, jobject path) {
    env = ensureEnvCreated(env);
    if (!env || !VMEnv.NativeCoreClass || !VMEnv.redirectPathFile) {
        return path;
    }
    return env->CallStaticObjectMethod(VMEnv.NativeCoreClass, VMEnv.redirectPathFile, path);
}

jlongArray BoxCore::loadEmptyDex(JNIEnv *env) {
    env = ensureEnvCreated(env);
    if (!env || !VMEnv.NativeCoreClass || !VMEnv.loadEmptyDex) {
        return nullptr;
    }
    return static_cast<jlongArray>(
            env->CallStaticObjectMethod(VMEnv.NativeCoreClass, VMEnv.loadEmptyDex));
}

int BoxCore::getApiLevel() {
    return VMEnv.api_level;
}

JavaVM *BoxCore::getJavaVM() {
    return VMEnv.vm;
}

extern "C" JNIEXPORT jint JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void) reserved;
    JNIEnv *env = nullptr;
    VMEnv.vm = vm;
    if (vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) != JNI_OK || !env) {
        return JNI_EVERSION;
    }
    ShadowHookSupport::ensureInitialized();
    if (!registerNativeMethods(env,
                               VMCORE_CLASS,
                               gMethods,
                               static_cast<int>(sizeof(gMethods) / sizeof(gMethods[0])))) {
        return JNI_ERR;
    }
    // Ant Auto MVP: dang ky native cho GuestAutoAgent (best-effort — that bai
    // thi chi mat chuc nang auto, Kotlin bat UnsatisfiedLinkError va bao loi
    // ro rang thay vi chet ca libblackbox).
    if (!antauto::registerNatives(env)) {
        ALOGE("AntAuto: RegisterNatives failed for GuestAutoAgent");
    }
    return JNI_VERSION_1_6;
}
