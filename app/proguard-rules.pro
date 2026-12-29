# Kekalkan struktur Room Database & Entity
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# Kekalkan WorkManager Worker
-keep public class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Kekalkan kelas model & data aplikasi
-keep class com.muzrc.netpulseai.data.** { *; }
-keep class com.muzrc.netpulseai.ai.** { *; }

# Kekalkan Shizuku API, Provider, Server IPC & AIDL UserService
-keep class com.muzrc.netpulseai.shizuku.** { *; }
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
-dontwarn rikka.shizuku.**
-dontwarn moe.shizuku.**

# Coroutines & Kotlin Metadata
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-dontwarn kotlinx.coroutines.**
