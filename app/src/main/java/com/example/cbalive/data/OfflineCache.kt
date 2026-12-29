package com.example.cbalive.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Room
import androidx.room.RoomDatabase

/** 离线缓存：赛前背景卡 + 上次赛程，断网时可看已加载内容 */
@Entity(tableName = "background_cache")
data class BackgroundEntity(
    @PrimaryKey val scheduleId: Long,
    val json: String,
    val cachedAt: Long,
)

@Entity(tableName = "log_cache")
data class LogEntity(
    @PrimaryKey val id: String,
    val scheduleId: Long,
    val json: String,
)

@Dao
interface CacheDao {
    @Query("SELECT * FROM background_cache WHERE scheduleId = :id")
    suspend fun background(id: Long): BackgroundEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveBackground(e: BackgroundEntity)

    @Query("SELECT * FROM log_cache WHERE scheduleId = :id")
    suspend fun logs(id: Long): List<LogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveLogs(logs: List<LogEntity>)

    @Query("DELETE FROM log_cache WHERE scheduleId = :id")
    suspend fun clearLogs(id: Long)

    /** 事务性清空并写入，避免「先清后写」中途被杀导致离线日志整段丢失 */
    @Transaction
    suspend fun replaceLogs(scheduleId: Long, list: List<LogEntity>) {
        clearLogs(scheduleId)
        if (list.isNotEmpty()) saveLogs(list)
    }
}

@Database(entities = [BackgroundEntity::class, LogEntity::class], version = 1)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): CacheDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun get(context: Context): AppDatabase = INSTANCE ?: synchronized(this) {
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "cba_live.db")
                .build()
                .also { INSTANCE = it }
        }
    }
}
