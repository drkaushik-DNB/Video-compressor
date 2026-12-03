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
        db = Room.databaseBuilder(this, AppDb::class.java, "videocompressor.db")
            .fallbackToDestructiveMigration()
            .build()
    }

    companion object {
        lateinit var instance: App
            private set
    }
}
