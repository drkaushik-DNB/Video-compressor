package com.drkaushik.videocompressor.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

object Status {
    const val PENDING = "PENDING"
    const val RUNNING = "RUNNING"
    const val DONE = "DONE"
    const val FAILED = "FAILED"
    const val SKIPPED = "SKIPPED"
    const val CANCELLED = "CANCELLED"
    const val HELD = "HELD"
}

@Entity(tableName = "jobs")
data class JobEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val batchId: Long,
    val position: Int,
    val uri: String,
    val name: String,
    val relDir: String,
    val size: Long,
    val durMs: Long,
    val w: Int,
    val h: Int,
    val fps: Float,
    val status: String = Status.PENDING,
    val settingsJson: String,
    val presetName: String,
    val outUri: String? = null,
    val outName: String? = null,
    val outSize: Long = 0,
    val outW: Int = 0,
    val outH: Int = 0,
    val error: String? = null,
    val note: String? = null,
    val startedAt: Long = 0,
    val finishedAt: Long = 0,
    val attempts: Int = 0,
    @ColumnInfo(defaultValue = "0") val priority: Int = 0
)

@Entity(tableName = "presets")
data class PresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val json: String
)

@Dao
interface JobDao {
    @Query("SELECT * FROM jobs ORDER BY batchId DESC, position ASC")
    fun all(): Flow<List<JobEntity>>

    @Query("SELECT * FROM jobs")
    suspend fun allNow(): List<JobEntity>

    @Query("SELECT * FROM jobs WHERE status = 'PENDING' ORDER BY priority DESC, batchId ASC, position ASC LIMIT 1")
    suspend fun nextPending(): JobEntity?

    @Query("SELECT * FROM jobs WHERE id = :id")
    suspend fun get(id: Long): JobEntity?

    @Insert
    suspend fun insertAll(list: List<JobEntity>)

    @Update
    suspend fun update(job: JobEntity)

    @Query("UPDATE jobs SET status = 'PENDING' WHERE status = 'RUNNING'")
    suspend fun resetRunning()

    @Query("UPDATE jobs SET status = 'CANCELLED', finishedAt = :now WHERE status IN ('PENDING','HELD')")
    suspend fun cancelPending(now: Long)

    @Query("UPDATE jobs SET status = 'PENDING', error = NULL WHERE status = 'FAILED'")
    suspend fun retryFailed()

    @Query("UPDATE jobs SET status = 'PENDING', error = NULL WHERE id = :id")
    suspend fun retry(id: Long)

    @Query("SELECT COUNT(*) FROM jobs WHERE status = 'PENDING'")
    suspend fun pendingCount(): Int

    @Query("SELECT COUNT(*) FROM jobs WHERE status = 'RUNNING'")
    suspend fun runningCount(): Int

    @Query("DELETE FROM jobs WHERE status IN ('DONE','FAILED','SKIPPED','CANCELLED')")
    suspend fun clearHistory()

    @Query("UPDATE jobs SET status = 'HELD' WHERE id = :id AND status = 'PENDING'")
    suspend fun hold(id: Long)

    @Query("UPDATE jobs SET status = 'PENDING', priority = 0, position = (SELECT IFNULL(MAX(position), 0) + 1 FROM jobs WHERE batchId = :batchId) WHERE id = :id")
    suspend fun resumeHeld(id: Long, batchId: Long)

    @Query("UPDATE jobs SET priority = (SELECT IFNULL(MAX(priority), 0) + 1 FROM jobs) WHERE id = :id")
    suspend fun doNext(id: Long)

    @Query("SELECT COUNT(*) FROM jobs WHERE status = 'HELD'")
    suspend fun heldCount(): Int

    @Query("UPDATE jobs SET outUri = NULL WHERE id = :id")
    suspend fun clearOutput(id: Long)
}

@Dao
interface PresetDao {
    @Query("SELECT * FROM presets ORDER BY name")
    fun all(): Flow<List<PresetEntity>>

    @Insert
    suspend fun insert(p: PresetEntity)

    @Update
    suspend fun update(p: PresetEntity)

    @Query("DELETE FROM presets WHERE id = :id")
    suspend fun delete(id: Long)
}

val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE jobs ADD COLUMN priority INTEGER NOT NULL DEFAULT 0")
    }
}

@Database(entities = [JobEntity::class, PresetEntity::class], version = 2, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun jobs(): JobDao
    abstract fun presets(): PresetDao
}
