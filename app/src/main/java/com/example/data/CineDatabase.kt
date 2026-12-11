package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [VideoProjectEntity::class],
    version = 1,
    exportSchema = false
)
abstract class CineDatabase : RoomDatabase() {
    abstract fun videoProjectDao(): VideoProjectDao

    companion object {
        @Volatile
        private var instance: CineDatabase? = null

        fun getInstance(context: Context): CineDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    CineDatabase::class.java,
                    "cineprompt.db"
                ).build().also { instance = it }
            }
        }
    }
}
