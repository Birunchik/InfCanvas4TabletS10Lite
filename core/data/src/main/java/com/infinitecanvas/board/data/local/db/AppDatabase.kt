package com.infinitecanvas.board.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [FolderEntity::class, BoardEntity::class],
    version = 2,
    exportSchema = true,
)
// Схема v2: добавлен столбец boards.is_pinned. Пересоздание разрушительно —
// осознанное решение (проект — один пользователь): при несовпадении версии БД
// пересоздаётся с нуля, старые доски теряются. Согласовано с владельцем.
// internal: снаружи модуля работают через createBoardDao(), иначе Room снова
// протёк бы в compile classpath потребителей (требование Kotlin к супертипам).
internal abstract class AppDatabase : RoomDatabase() {
    abstract fun boardDao(): BoardDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        // Double-checked locking: @Volatile обязателен, иначе возможен доступ к
        // частично сконструированному instance. Контекст — applicationContext.
        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "infinite_canvas.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build().also { instance = it }
            }
        }
    }
}