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
