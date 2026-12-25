-keep class com.khumam.gbaduo.emu.NativeCore { *; }
-keep class com.khumam.gbaduo.emu.NativeDisc { *; }
-keep class com.khumam.gbaduo.debug.StudioMemory { *; }
-keep class com.khumam.gbaduo.emu.RewindNative { *; }
-keep class com.khumam.gbaduo.cheats.CheatNative { *; }
-keep class com.khumam.gbaduo.n64.HfrNative { *; }
# Plus local builder runner calls these annotated methods from its pinned page.
-keepclassmembers class com.khumam.gbaduo.companion.builder.** {
    @android.webkit.JavascriptInterface <methods>;
}

# achievements.c finds this class and its @JvmStatic callbacks (serverCall, onLogin,
# onGameLoad, onEvent, onIndicator, onSetCompleted) by name over JNI.
-keep class com.khumam.gbaduo.achievements.RetroAchievements {
    public static <methods>;
}
