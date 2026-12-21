# Mora Launcher v1.77 R8 keep rules.
# Entry point manifest (Activity/Service) + JNI Rust: nama
# class/method native harus persis, simbol JNI di .so memakai
# Java_com_mora_launcher_NativeCore_*.
-keep class com.mora.launcher.MainActivity { *; }
-keep class com.mora.launcher.DotService { *; }
-keep class com.mora.launcher.BubbleService { *; }
-keep class com.mora.launcher.NativeCore { *; }
-keepclassmembers class com.mora.launcher.NativeCore {
    native <methods>;
}
# Reflection framework Android saja (setFrameRate dll), bukan
# class sendiri; tidak ada Class.forName di kode launcher.
-dontwarn com.mora.launcher.**
