# -----------------------------------------------------------------------
# Flutter
# -----------------------------------------------------------------------
-keep class io.flutter.** { *; }
-keep class io.flutter.embedding.** { *; }
-dontwarn io.flutter.embedding.**

# -----------------------------------------------------------------------
# Our app - keep every class the Android manifest references by name.
# R8 would otherwise rename or remove these in a release build, causing
# ClassNotFoundException / ActivityNotFoundException crashes at startup.
# -----------------------------------------------------------------------
-keep class com.example.sms_to_sheets.MainActivity        { *; }
-keep class com.example.sms_to_sheets.SmsReceiver         { *; }
-keep class com.example.sms_to_sheets.ScanningService     { *; }
-keep class com.example.sms_to_sheets.SheetsUploadWorker  { *; }
-keep class com.example.sms_to_sheets.SmsParser           { *; }
-keep class com.example.sms_to_sheets.Prefs               { *; }

# -----------------------------------------------------------------------
# WorkManager - worker classes are instantiated by name via reflection
# -----------------------------------------------------------------------
-keep class androidx.work.** { *; }
-keepclassmembers class * extends androidx.work.Worker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keepclassmembers class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# -----------------------------------------------------------------------
# Android components - keep all BroadcastReceivers and Services
# -----------------------------------------------------------------------
-keep public class * extends android.content.BroadcastReceiver
-keep public class * extends android.app.Service

# -----------------------------------------------------------------------
# JSON - used in SheetsUploadWorker for the POST payload
# -----------------------------------------------------------------------
-keep class org.json.** { *; }

# -----------------------------------------------------------------------
# Suppress warnings for classes only present at runtime on the device
# -----------------------------------------------------------------------
-dontwarn android.telephony.**
