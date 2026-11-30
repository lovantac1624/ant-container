#ifndef VIRTUALM_IO_H
#define VIRTUALM_IO_H

#include <cstddef>
#include <jni.h>
#include "BoxCore.h"

class IO {
public:
    static void init(JNIEnv *env);
    static bool hasSharedAssetRules() noexcept;
    // Wait-free, heap-allocation-free rewrite into caller's stack buffer.
    static const char *redirectSharedAssetPath(const char *path,
                                               char *outBuf,
                                               size_t outSize) noexcept;

    static void addRule(const char *targetPath, const char *relocatePath);

    static jstring redirectPath(JNIEnv *env, jstring path);
    static jobject redirectPath(JNIEnv *env, jobject path);
};

#endif // VIRTUALM_IO_H
