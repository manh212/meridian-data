# Giữ nguyên các điểm vào của gói plugin Meridian (.mpk)
-keep @androidx.annotation.Keep class * { *; }
-keep class com.apk.radio.RadioPlugin { *; }
-keep class com.apk.radio.RadioActivityDelegate { *; }
-keep class com.apk.radio.RadioService { *; }
-keep class com.apk.radio.RecordAlarmReceiver { *; }
-keep class com.apk.radio.RadioQuickCommands { *; }
-keep class com.apk.radio.RadioQuickCommands$* { *; }
-keep class com.apk.radio.RadioAssistantTools { *; }
-keep class com.apk.radio.RadioDiagnostics { *; }

# Không cảnh báo các lớp compileOnly của host Meridian
-dontwarn com.google.android.accessibility.**
-dontwarn com.google.android.libraries.accessibility.**
-dontwarn io.meridian.**

# Giữ các lớp phản xạ của Media3 ExoPlayer (HLS/DASH)
-keep class androidx.media3.exoplayer.hls.HlsMediaSource$Factory { <init>(...); }
-keep class androidx.media3.exoplayer.dash.DashMediaSource$Factory { <init>(...); }
-keep class androidx.media3.exoplayer.source.ProgressiveMediaSource$Factory { <init>(...); }
-keep class androidx.media3.extractor.** { *; }
-dontwarn androidx.media3.**
-dontwarn org.jsoup.**
-dontwarn org.brotli.**
-dontwarn kotlin.**

-repackageclasses com.apk.radio.internal
