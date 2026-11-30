#include "JniHook.h"
#include "ArtMethod.h"
#include "Log.h"
#include <cstdint>
#include <jni.h>
#include <string>

namespace {

struct {
    int api_level = 0;
    size_t art_field_size = 0;
    size_t art_field_flags_offset = 0;

    size_t art_method_size = 0;
    size_t art_method_flags_offset = 0;
    size_t art_method_native_index = 0;
    bool initialized = false;

    jclass method_utils_class = nullptr;
    jmethodID get_method_desc_id = nullptr;
    jmethodID get_method_declaring_class_id = nullptr;
    jmethodID get_method_name_id = nullptr;
} HookEnv;

std::string callMethodUtilsString(JNIEnv *env, jmethodID methodId, jobject javaMethod) {
    if (!env || !HookEnv.method_utils_class || !methodId || !javaMethod) {
        return {};
    }
    auto jstr = static_cast<jstring>(
            env->CallStaticObjectMethod(HookEnv.method_utils_class, methodId, javaMethod));
    if (env->ExceptionCheck() || !jstr) {
        env->ExceptionClear();
        return {};
    }
    const char *utf = env->GetStringUTFChars(jstr, nullptr);
    std::string result = utf ? utf : "";
    if (utf) {
        env->ReleaseStringUTFChars(jstr, utf);
    }
    env->DeleteLocalRef(jstr);
    return result;
}

inline uint32_t getAccessFlags(const char *art_method) noexcept {
    return *reinterpret_cast<const uint32_t *>(art_method + HookEnv.art_method_flags_offset);
}

inline bool setAccessFlags(char *art_method, uint32_t flags) noexcept {
    *reinterpret_cast<uint32_t *>(art_method + HookEnv.art_method_flags_offset) = flags;
    return true;
}

inline bool addAccessFlag(char *art_method, uint32_t flag) noexcept {
    const uint32_t old_flag = getAccessFlags(art_method);
    const uint32_t new_flag = old_flag | flag;
    return new_flag != old_flag && setAccessFlags(art_method, new_flag);
}

inline bool clearAccessFlag(char *art_method, uint32_t flag) noexcept {
    const uint32_t old_flag = getAccessFlags(art_method);
    const uint32_t new_flag = old_flag & ~flag;
    return new_flag != old_flag && setAccessFlags(art_method, new_flag);
}

inline bool hasAccessFlag(const char *art_method, uint32_t flag) noexcept {
    if (!art_method) {
        return false;
    }
    return (getAccessFlags(art_method) & flag) == flag;
}

inline bool clearFastNativeFlag(char *art_method) noexcept {
    return HookEnv.api_level < __ANDROID_API_P__ && clearAccessFlag(art_method, kAccFastNative);
}

void *getArtMethod(JNIEnv *env, jclass clazz, jmethodID methodId, bool isStatic) {
    if (!env || !clazz || !methodId) {
        return nullptr;
    }
    if (HookEnv.api_level >= __ANDROID_API_Q__) {
        jclass executable = env->FindClass("java/lang/reflect/Executable");
        if (!executable) {
            env->ExceptionClear();
            return nullptr;
        }
        jfieldID artId = env->GetFieldID(executable, "artMethod", "J");
        env->DeleteLocalRef(executable);
        if (!artId) {
            env->ExceptionClear();
            return nullptr;
        }
        jobject method = env->ToReflectedMethod(clazz, methodId, isStatic ? JNI_TRUE : JNI_FALSE);
        if (!method || env->ExceptionCheck()) {
            env->ExceptionClear();
            if (method) env->DeleteLocalRef(method);
            return nullptr;
        }
        const jlong ptr = env->GetLongField(method, artId);
        env->DeleteLocalRef(method);
        return reinterpret_cast<void *>(static_cast<uintptr_t>(ptr));
    }
    return methodId;
}

void *getArtField(JNIEnv *env, jobject field) {
    if (!env || !field) {
        return nullptr;
    }
    if (HookEnv.api_level >= __ANDROID_API_Q__) {
        jclass fieldClass = env->FindClass("java/lang/reflect/Field");
        if (!fieldClass) {
            env->ExceptionClear();
            return nullptr;
        }
        jmethodID getArtFieldId = env->GetMethodID(fieldClass, "getArtField", "()J");
        env->DeleteLocalRef(fieldClass);
        if (!getArtFieldId) {
            env->ExceptionClear();
            return nullptr;
        }
        const jlong ptr = env->CallLongMethod(field, getArtFieldId);
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            return nullptr;
        }
        return reinterpret_cast<void *>(static_cast<uintptr_t>(ptr));
    }
    return env->FromReflectedField(field);
}

bool checkNativeFlags(void *artMethod) noexcept {
    if (!artMethod) {
        return false;
    }
    auto *method = static_cast<char *>(artMethod);
    if (!hasAccessFlag(method, kAccNative)) {
        ALOGD("JniHook: Method is not native, skipping hook");
        return false;
    }
    clearFastNativeFlag(method);
    return true;
}

__attribute__((section(".mytext"))) JNICALL void native_offset(JNIEnv *env, jclass obj) {
    (void) env;
    (void) obj;
}

__attribute__((section(".mytext"))) JNICALL void native_offset2(JNIEnv *env, jclass obj) {
    (void) env;
    (void) obj;
}

__attribute__((section(".mytext"))) JNICALL void set_method_accessible(
        JNIEnv *env, jclass obj, jclass clazz, jobject method) {
    (void) obj;
    if (!HookEnv.initialized || !clazz || !method) {
        return;
    }
    jmethodID methodId = env->FromReflectedMethod(method);
    auto *art_method = static_cast<char *>(getArtMethod(env, clazz, methodId, false));
    if (!art_method) {
        return;
    }
    addAccessFlag(art_method, kAccPublic);
    if (HookEnv.api_level >= __ANDROID_API_Q__) {
        addAccessFlag(art_method, kAccPublicApi);
    }
}

__attribute__((section(".mytext"))) JNICALL void set_field_accessible(
        JNIEnv *env, jclass obj, jclass clazz, jobject field) {
    (void) obj;
    (void) clazz;
    if (!HookEnv.initialized || !field || HookEnv.art_field_flags_offset == 0) {
        return;
    }
    auto *artField = static_cast<char *>(getArtField(env, field));
    if (!artField) {
        return;
    }
    auto *flagsPtr = reinterpret_cast<uint32_t *>(artField + HookEnv.art_field_flags_offset);
    uint32_t flags = (*flagsPtr) | kAccPublic;
    if (HookEnv.api_level >= __ANDROID_API_Q__) {
        flags |= kAccPublicApi;
    }
    flags &= ~kAccFinal;
    *flagsPtr = flags;
}

bool registerCalibrationNatives(JNIEnv *env) {
    jclass clazz = env->FindClass("top/niunaijun/jnihook/jni/JniHook");
    if (!clazz) {
        env->ExceptionClear();
        ALOGE("JniHook: FindClass(JniHook) failed");
        return false;
    }
    JNINativeMethod gMethods[] = {
        {"nativeOffset", "()V", reinterpret_cast<void *>(native_offset)},
        {"nativeOffset2", "()V", reinterpret_cast<void *>(native_offset2)},
        {"setAccessible", "(Ljava/lang/Class;Ljava/lang/reflect/Method;)V",
         reinterpret_cast<void *>(set_method_accessible)},
        {"setAccessible", "(Ljava/lang/Class;Ljava/lang/reflect/Field;)V",
         reinterpret_cast<void *>(set_field_accessible)},
    };
    const bool ok = env->RegisterNatives(
            clazz, gMethods, static_cast<int>(sizeof(gMethods) / sizeof(gMethods[0]))) == JNI_OK;
    if (!ok) {
        env->ExceptionClear();
        ALOGE("JniHook: RegisterNatives failed for calibration class");
    }
    env->DeleteLocalRef(clazz);
    return ok;
}

} // namespace

void JniHook::HookJniFun(JNIEnv *env,
                         jobject java_method,
                         void *new_fun,
                         void **orig_fun,
                         bool is_static) {
    if (!env || !java_method) {
        return;
    }
    const std::string class_name =
            callMethodUtilsString(env, HookEnv.get_method_declaring_class_id, java_method);
    const std::string method_name =
            callMethodUtilsString(env, HookEnv.get_method_name_id, java_method);
    const std::string sign =
            callMethodUtilsString(env, HookEnv.get_method_desc_id, java_method);
    if (class_name.empty() || method_name.empty() || sign.empty()) {
        return;
    }
    HookJniFun(env, class_name.c_str(), method_name.c_str(), sign.c_str(),
               new_fun, orig_fun, is_static);
}

void JniHook::HookJniFun(JNIEnv *env,
                         const char *class_name,
                         const char *method_name,
                         const char *sign,
                         void *new_fun,
                         void **orig_fun,
                         bool is_static) {
    if (!env || !HookEnv.initialized || HookEnv.art_method_native_index == 0 ||
        !class_name || !method_name || !sign || !new_fun || !orig_fun) {
        return;
    }
    jclass clazz = env->FindClass(class_name);
    if (!clazz) {
        ALOGD("JniHook: FindClass fail: %s.%s", class_name, method_name);
        env->ExceptionClear();
        return;
    }
    jmethodID method = is_static
            ? env->GetStaticMethodID(clazz, method_name, sign)
            : env->GetMethodID(clazz, method_name, sign);
    if (!method) {
        env->ExceptionClear();
        ALOGD("JniHook: GetMethodID fail: %s.%s", class_name, method_name);
        env->DeleteLocalRef(clazz);
        return;
    }

    auto *artMethod = reinterpret_cast<uintptr_t *>(getArtMethod(env, clazz, method, is_static));
    if (!artMethod) {
        env->DeleteLocalRef(clazz);
        return;
    }

    // CriticalNative methods have no JNIEnv/jclass arguments; never bind a standard JNI trampoline.
    if (hasAccessFlag(reinterpret_cast<const char *>(artMethod), kAccCriticalNative)) {
        ALOGE("JniHook: Skipping CriticalNative method %s.%s", class_name, method_name);
        env->DeleteLocalRef(clazz);
        return;
    }
    if (!checkNativeFlags(artMethod)) {
        ALOGD("JniHook: Skipping non-native method %s.%s", class_name, method_name);
        env->DeleteLocalRef(clazz);
        return;
    }

    *orig_fun = reinterpret_cast<void *>(artMethod[HookEnv.art_method_native_index]);
    JNINativeMethod gMethods[] = {{method_name, sign, new_fun}};
    if (env->RegisterNatives(clazz, gMethods, 1) != JNI_OK) {
        env->ExceptionClear();
        ALOGE("JniHook: RegisterNatives failed for %s.%s", class_name, method_name);
        env->DeleteLocalRef(clazz);
        return;
    }

    if (HookEnv.api_level == __ANDROID_API_O__ || HookEnv.api_level == __ANDROID_API_O_MR1__) {
        addAccessFlag(reinterpret_cast<char *>(artMethod), kAccFastNative);
    }
    ALOGD("JniHook: hooked %s.%s", class_name, method_name);
    env->DeleteLocalRef(clazz);
}

void JniHook::InitJniHook(JNIEnv *env, int api_level) {
    if (!env || HookEnv.initialized) {
        return;
    }
    if (!registerCalibrationNatives(env)) {
        return;
    }
    HookEnv.api_level = api_level;

    jclass clazz = env->FindClass("top/niunaijun/jnihook/jni/JniHook");
    if (!clazz) {
        env->ExceptionClear();
        return;
    }
    jmethodID nativeOffsetId = env->GetStaticMethodID(clazz, "nativeOffset", "()V");
    jmethodID nativeOffset2Id = env->GetStaticMethodID(clazz, "nativeOffset2", "()V");
    jfieldID nativeOffsetFieldId = env->GetStaticFieldID(clazz, "NATIVE_OFFSET", "I");
    jfieldID nativeOffsetField2Id = env->GetStaticFieldID(clazz, "NATIVE_OFFSET_2", "I");

    if (!nativeOffsetId || !nativeOffset2Id || !nativeOffsetFieldId || !nativeOffsetField2Id) {
        env->ExceptionClear();
        env->DeleteLocalRef(clazz);
        return;
    }

    jobject reflectedField1 = env->ToReflectedField(clazz, nativeOffsetFieldId, JNI_TRUE);
    jobject reflectedField2 = env->ToReflectedField(clazz, nativeOffsetField2Id, JNI_TRUE);
    void *nativeOffsetField = getArtField(env, reflectedField1);
    void *nativeOffsetField2 = getArtField(env, reflectedField2);
    if (reflectedField1) env->DeleteLocalRef(reflectedField1);
    if (reflectedField2) env->DeleteLocalRef(reflectedField2);

    void *nativeOffset = getArtMethod(env, clazz, nativeOffsetId, true);
    void *nativeOffset2 = getArtMethod(env, clazz, nativeOffset2Id, true);
    env->DeleteLocalRef(clazz);

    if (!nativeOffset || !nativeOffset2 || !nativeOffsetField || !nativeOffsetField2) {
        ALOGE("JniHook: Failed to resolve calibration ArtMethod/ArtField pointers");
        return;
    }

    const auto m1 = reinterpret_cast<uintptr_t>(nativeOffset);
    const auto m2 = reinterpret_cast<uintptr_t>(nativeOffset2);
    const size_t methodBytes = (m2 > m1) ? (m2 - m1) : (m1 - m2);

    const auto f1 = reinterpret_cast<uintptr_t>(nativeOffsetField);
    const auto f2 = reinterpret_cast<uintptr_t>(nativeOffsetField2);
    const size_t fieldBytes = (f2 > f1) ? (f2 - f1) : (f1 - f2);

    if (methodBytes < sizeof(uintptr_t) * 2 || methodBytes > 256) {
        ALOGE("JniHook: Implausible ArtMethod size=%zu", methodBytes);
        return;
    }
    if (fieldBytes < sizeof(uint32_t) * 2 || fieldBytes > 128) {
        ALOGE("JniHook: Implausible ArtField size=%zu", fieldBytes);
        return;
    }
    HookEnv.art_method_size = methodBytes;
    HookEnv.art_field_size = fieldBytes;

    // Bounds-safe scan over pointer slots inside ArtMethod (not raw byte count).
    const size_t ptrSlots = methodBytes / sizeof(uintptr_t);
    auto *artMethod = reinterpret_cast<uintptr_t *>(nativeOffset);
    bool foundNativeEntry = false;
    for (size_t idx = 0; idx < ptrSlots; ++idx) {
        if (reinterpret_cast<void *>(artMethod[idx]) == reinterpret_cast<void *>(native_offset)) {
            HookEnv.art_method_native_index = idx;
            foundNativeEntry = true;
            break;
        }
    }
    if (!foundNativeEntry) {
        ALOGE("JniHook: art_method_native_index not found (methodBytes=%zu)", methodBytes);
        return;
    }

    uint32_t expectedFlags = kAccPublic | kAccStatic | kAccNative | kAccFinal;
    if (api_level >= __ANDROID_API_Q__) {
        expectedFlags |= kAccPublicApi;
    }
    if (api_level >= __ANDROID_API_S__) {
        expectedFlags |= kAccNterpInvokeFastPathFlag;
    }

    const size_t methodWords = methodBytes / sizeof(uint32_t);
    auto *methodStart = reinterpret_cast<const uint32_t *>(nativeOffset);
    bool foundMethodFlags = false;
    for (size_t word = 1; word < methodWords; ++word) {
        if (methodStart[word] == expectedFlags) {
            HookEnv.art_method_flags_offset = word * sizeof(uint32_t);
            foundMethodFlags = true;
            break;
        }
    }
    if (!foundMethodFlags) {
        ALOGD("JniHook: Exact ArtMethod flags match failed, using masked scan (API %d)", api_level);
        const uint32_t mask = 0x0000FFFFu | kAccPublicApi;
        const uint32_t maskedExpected = expectedFlags & mask;
        for (size_t word = 1; word < methodWords; ++word) {
            if ((methodStart[word] & mask) == maskedExpected) {
                HookEnv.art_method_flags_offset = word * sizeof(uint32_t);
                foundMethodFlags = true;
                ALOGD("JniHook: ArtMethod flags found via masked scan at byte offset %zu",
                      HookEnv.art_method_flags_offset);
                break;
            }
        }
    }
    if (!foundMethodFlags) {
        ALOGE("JniHook: art_method_flags_offset not found (API %d)", api_level);
        return;
    }

    uint32_t expectedFieldFlags = kAccPublic | kAccStatic | kAccFinal;
    if (api_level >= __ANDROID_API_Q__) {
        expectedFieldFlags |= kAccPublicApi;
    }
    const size_t fieldWords = fieldBytes / sizeof(uint32_t);
    auto *fieldStart = reinterpret_cast<const uint32_t *>(nativeOffsetField);
    bool foundFieldFlags = false;
    for (size_t word = 1; word < fieldWords; ++word) {
        if (fieldStart[word] == expectedFieldFlags) {
            HookEnv.art_field_flags_offset = word * sizeof(uint32_t);
            foundFieldFlags = true;
            break;
        }
    }
    if (!foundFieldFlags) {
        ALOGE("JniHook: art_field_flags_offset not found");
        return;
    }

    jclass localUtils = env->FindClass("top/niunaijun/jnihook/MethodUtils");
    if (!localUtils) {
        env->ExceptionClear();
        ALOGE("JniHook: FindClass(MethodUtils) failed");
        return;
    }
    HookEnv.method_utils_class = static_cast<jclass>(env->NewGlobalRef(localUtils));
    env->DeleteLocalRef(localUtils);
    if (!HookEnv.method_utils_class) {
        return;
    }
    HookEnv.get_method_desc_id = env->GetStaticMethodID(
            HookEnv.method_utils_class, "getDesc", "(Ljava/lang/reflect/Method;)Ljava/lang/String;");
    HookEnv.get_method_declaring_class_id = env->GetStaticMethodID(
            HookEnv.method_utils_class, "getDeclaringClass",
            "(Ljava/lang/reflect/Method;)Ljava/lang/String;");
    HookEnv.get_method_name_id = env->GetStaticMethodID(
            HookEnv.method_utils_class, "getMethodName",
            "(Ljava/lang/reflect/Method;)Ljava/lang/String;");
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return;
    }

    HookEnv.initialized = true;
    ALOGD("JniHook: initialized (methodBytes=%zu, nativeIdx=%zu, flagsOff=%zu, fieldBytes=%zu, fieldFlagsOff=%zu)",
          HookEnv.art_method_size, HookEnv.art_method_native_index,
          HookEnv.art_method_flags_offset, HookEnv.art_field_size,
          HookEnv.art_field_flags_offset);
}
