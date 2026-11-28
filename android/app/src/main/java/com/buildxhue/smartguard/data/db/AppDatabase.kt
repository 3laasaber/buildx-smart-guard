package com.buildxhue.smartguard.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.buildxhue.smartguard.core.analytics.ReadingRow
import kotlinx.coroutines.flow.Flow

/** Locally received readings (BLE, local Wi-Fi, cloud live view, demo). DEMO rows are always labelled. */
@Entity(tableName = "readings", indices = [Index("deviceId", "timestampMs")])
data class ReadingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val deviceId: String,
    val timestampMs: Long,
    val source: String,
    val severity: Int,
    val flags: Int,
    val smokeRaw: Int?,
    val waterPercent: Int?,
    val waterRaw: Int?,
    val temperatureC: Double?,
    val humidityPct: Double?,
    val uptimeSeconds: Long,
    val sequence: Int?,
) {
    fun toRow() = ReadingRow(timestampMs, source, severity, flags, smokeRaw, waterPercent, waterRaw, temperatureC, humidityPct, uptimeSeconds, sequence)
}

/** Events detected locally by the app (BLE / local / demo sessions): alarms, connection lost, etc. */
@Entity(tableName = "events", indices = [Index("timestampMs")])
data class EventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val deviceId: String,
    val timestampMs: Long,
    val type: String,
    val severity: Int,
    val source: String,
    val smokeRaw: Int?,
    val waterPercent: Int?,
    val humidityPct: Double?,
    val temperatureC: Double?,
)

data class BucketRow(
    val bucket: Long,
    val smokeAvg: Double?,
    val smokeMax: Int?,
    val waterAvg: Double?,
    val tempAvg: Double?,
    val humAvg: Double?,
    val severityMax: Int,
)

data class StatsRow(
    val smokeMin: Int?, val smokeMax: Int?, val smokeAvg: Double?,
    val waterMin: Int?, val waterMax: Int?, val waterAvg: Double?,
    val tempMin: Double?, val tempMax: Double?, val tempAvg: Double?,
    val humMin: Double?, val humMax: Double?, val humAvg: Double?,
    val count: Int,
)

@Dao
interface ReadingDao {
    @Insert suspend fun insert(r: ReadingEntity)

    @Query("""SELECT (timestampMs / :bucketMs) * :bucketMs AS bucket, AVG(smokeRaw) AS smokeAvg, MAX(smokeRaw) AS smokeMax,
        AVG(waterPercent) AS waterAvg, AVG(temperatureC) AS tempAvg, AVG(humidityPct) AS humAvg, MAX(severity) AS severityMax
        FROM readings WHERE deviceId = :deviceId AND timestampMs BETWEEN :from AND :to GROUP BY bucket ORDER BY bucket""")
    fun buckets(deviceId: String, from: Long, to: Long, bucketMs: Long): Flow<List<BucketRow>>

    @Query("""SELECT MIN(smokeRaw) AS smokeMin, MAX(smokeRaw) AS smokeMax, AVG(smokeRaw) AS smokeAvg,
        MIN(waterPercent) AS waterMin, MAX(waterPercent) AS waterMax, AVG(waterPercent) AS waterAvg,
        MIN(temperatureC) AS tempMin, MAX(temperatureC) AS tempMax, AVG(temperatureC) AS tempAvg,
        MIN(humidityPct) AS humMin, MAX(humidityPct) AS humMax, AVG(humidityPct) AS humAvg, COUNT(*) AS count
        FROM readings WHERE deviceId = :deviceId AND timestampMs BETWEEN :from AND :to""")
    fun stats(deviceId: String, from: Long, to: Long): Flow<StatsRow>

    @Query("SELECT * FROM readings WHERE deviceId = :deviceId AND timestampMs BETWEEN :from AND :to ORDER BY timestampMs")
    suspend fun range(deviceId: String, from: Long, to: Long): List<ReadingEntity>

    @Query("SELECT * FROM readings ORDER BY timestampMs")
    suspend fun all(): List<ReadingEntity>

    @Query("DELETE FROM readings WHERE timestampMs < :before")
    suspend fun deleteOlderThan(before: Long): Int

    @Query("DELETE FROM readings")
    suspend fun clear()
}

@Dao
interface EventDao {
    @Insert suspend fun insert(e: EventEntity): Long

    @Query("SELECT * FROM events WHERE (:deviceId IS NULL OR deviceId = :deviceId) ORDER BY timestampMs DESC LIMIT :limit")
    fun recent(deviceId: String?, limit: Int = 300): Flow<List<EventEntity>>

    @Query("DELETE FROM events WHERE timestampMs < :before")
    suspend fun deleteOlderThan(before: Long): Int

    @Query("DELETE FROM events")
    suspend fun clear()
}

@Database(entities = [ReadingEntity::class, EventEntity::class], version = 1, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun readingDao(): ReadingDao
    abstract fun eventDao(): EventDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "smartguard.db").build()

        fun inMemory(context: Context): AppDatabase =
            Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    }
}
