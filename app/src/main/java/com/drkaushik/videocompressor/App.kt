package com.drkaushik.videocompressor

import android.app.Application
import androidx.room.Room
import com.drkaushik.videocompressor.data.AppDb

class App : Application() {
    lateinit var db: AppDb
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            CrashLog.save(this, "Thread: ${t.name}", e)
            prev?.uncaughtException(t, e)
        }
        db = Room.databaseBuilder(this, AppDb::class.java, "videocompressor.db")
            .addMigrations(com.drkaushik.videocompressor.data.MIGRATION_1_2)
            .fallbackToDestructiveMigration()
            .build()
    }

    companion object {
        lateinit var instance: App
            private set
    }
}

object CrashLog {
    private fun file(ctx: android.content.Context) = java.io.File(ctx.filesDir, "crash.txt")
    fun save(ctx: android.content.Context, where: String, e: Throwable) {
        try {
            val sw = java.io.StringWriter(); e.printStackTrace(java.io.PrintWriter(sw))
            file(ctx).writeText("Video Compressor ${try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName } catch (_: Exception) { "" }} crash\n${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}, Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})\n$where\n\n" + sw.toString().take(6000))
        } catch (_: Exception) {}
    }
    fun take(ctx: android.content.Context): String? {
        val f = file(ctx); if (!f.exists()) return null
        return try { f.readText() } catch (_: Exception) { null } finally { f.delete() }
    }
}
