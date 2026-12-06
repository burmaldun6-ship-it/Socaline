-keepattributes *Annotation*, InnerClasses, Signature, Exceptions
-keep class com.socaline.app.MainActivity { *; }
-keep class com.socaline.app.SocalineApp { *; }
-keep class com.socaline.app.core.player.PlaybackService { *; }
-keep class com.socaline.app.core.logging.CrashShareActivity { *; }
-keepnames class com.socaline.app.core.soundcloud.models.** { *; }
-keepnames class com.socaline.app.core.lyrics.models.** { *; }
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
-dontwarn androidx.media3.**
-dontwarn coil.**
