# Optimasi R8 untuk Android
-optimizationpasses 5
-allowaccessmodification

# Jaga komponen dasar Android
-keep public class * extends android.app.Activity
-keep public class * extends android.app.Application
-keep public class * extends android.app.Service
-keep public class * extends android.content.BroadcastReceiver
-keep public class * extends android.content.ContentProvider

# Jaga Custom View kita agar tidak error saat dipanggil di Layout/Code
-keep class com.example.mygamepadclient.JoystickView { *; }

# Jaga library JSON agar tidak rusak saat parsing
-keep class org.json.** { *; }

# Jaga agar log stacktrace tetap berguna saat error (opsional)
-keepattributes SourceFile,LineNumberTable

# Jaga resource yang diakses via refleksi
-keepclassmembers class **.R$* {
    public static <fields>;
}