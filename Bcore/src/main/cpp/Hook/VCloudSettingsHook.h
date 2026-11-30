#ifndef ANT_VCLOUD_SETTINGS_HOOK_H
#define ANT_VCLOUD_SETTINGS_HOOK_H
#include <jni.h>
class VCloudSettingsHook {
public:
    static void init(JNIEnv *env);
};
#endif
