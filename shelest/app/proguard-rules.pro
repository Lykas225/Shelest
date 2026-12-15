# Shelest Release R8/ProGuard Rules

-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,Exceptions

# Keep WebView @JavascriptInterface bridge methods used in Net.kt and VkAudiobooksClient.kt
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class app.audiobooks.NetKt** { *; }
-keep class app.audiobooks.VkAudiobooksClient** { *; }

# Keep Android components explicitly
-keep public class app.audiobooks.MainActivity
-keep public class app.audiobooks.PlaybackService
-keep public class app.audiobooks.ShelestWidgetProvider

# Keep Jsoup parser internals & HTML entity tables
-keep class org.jsoup.** { *; }
-dontwarn org.jsoup.**

# Media3 / OkHttp / Okio / Coil release safety
-dontwarn androidx.media3.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn coil.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.bouncycastle.**
-dontwarn javax.annotation.**
