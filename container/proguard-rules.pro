# Ant Auto MVP (Option D): JNI class names phai giu nguyen (native lookup
# theo ten) + router duoc goi tu Java.
-keep class vn.antcontainer.GuestAutoAgent { *; }
-keep class vn.antcontainer.GuestAutoRouter { *; }
-keep class vn.antcontainer.GuestAutoRouter$Client { *; }
-keep class vn.antcontainer.GuestAutoProtocol { *; }
# Kenh antauto qua relay (2026-12-09): GuestAutoRelay duoc goi tu Java
# (WebControlSession) + Daily1021Result truyen qua constructor mac dinh.
-keep class vn.antcontainer.GuestAutoRelay { *; }
-keep class vn.antcontainer.GuestAutoRouter$Daily1021Result { *; }

# Ant Container R8 / ProGuard rules
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# Entry points & reflection targets in vn.antcontainer and com.xepgach
-keep class vn.antcontainer.ContainerApplication { *; }
-keep class vn.antcontainer.MainActivity { *; }
-keep class vn.antcontainer.DiagnosticsExportActivity { *; }
-keep class vn.antcontainer.DiagnosticsLogProvider { *; }
-keep class vn.antcontainer.adb.ShellDisplayProbe { *; }
-keep class vn.antcontainer.adb.ShellVirtualDisplayDaemon { *; }
-keep class vn.antcontainer.adb.ShellVirtualDisplayDaemon$* { *; }
-keep class vn.antcontainer.adb.ShellVirtualDisplayProtocol { *; }
-keep class vn.antcontainer.adb.ShellVirtualDisplayProtocol$* { *; }
-keep class vn.antcontainer.AntAutoClickService { *; }
-keep class vn.antcontainer.AntKeepAliveService { *; }
-keep class vn.antcontainer.FloatingBubbleReceiver { *; }
-keep class vn.antcontainer.WindowBoundsReceiver { *; }
-keep class vn.antcontainer.virtualdisplay.RegionFullscreenActivity { *; }
-keep class vn.antcontainer.virtualdisplay.VirtualDisplayInputActivity { *; }
-keep class com.xepgach.ScreenCaptureService { *; }
-keep class com.xepgach.XepGachLauncherActivity { *; }

# WebRTC (io.github.webrtc-sdk:android): the AAR ships NO consumer ProGuard
# rules (no proguard.txt in the 150.7871.09 AAR), and libjingle_peerconnection_so
# resolves Java classes/members BY NAME at runtime — starting inside JNI_OnLoad,
# where sdk/android/native_api/jni/class_loader.cc looks up
# org.webrtc.WebRtcClassLoader.getClassLoader() to obtain the app class loader.
# WebRtcClassLoader has no Java callers, so without these keeps R8 shrinks it
# away entirely and renames the other org.webrtc / org.jni_zero classes; the
# native FindClass then returns null and the following GetStaticMethodID call
# aborts the whole process (SIGABRT, "JNI DETECTED ERROR: java_class == null")
# on every WebRTC session start in release builds.
-keep class org.webrtc.** { *; }
-keep class org.jni_zero.** { *; }
# org.jni_zero.JniZeroJni is referenced by JniZero.setJniClassLoader but is not
# shipped in the webrtc-sdk AAR (its natives are registered by the main library);
# R8's missing-class check needs this targeted suppression once the keeps above
# stop the class from being shrunk away.
-dontwarn org.jni_zero.JniZeroJni

# Keep @Keep annotated members and JNI native declarations
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep *;
    native <methods>;
}

# AutoMate Kotlinx Serialization, Room & NativeVision
-keep @kotlinx.serialization.Serializable class hieu9779.automate.** { *; }
-keep,includedescriptorclasses class hieu9779.automate.**$$serializer { *; }
-keep class hieu9779.automate.core.domain.model.MacroAction$* { *; }
-keep class hieu9779.automate.core.domain.model.MacroCondition$* { *; }
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class hieu9779.automate.** { *; }
-keep @androidx.room.Dao class hieu9779.automate.** { *; }
-keep class hieu9779.automate.core.detection.NativeVision {
    native <methods>;
}
