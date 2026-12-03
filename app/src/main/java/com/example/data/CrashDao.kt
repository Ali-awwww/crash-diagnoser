package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CrashDao {
    @Query("SELECT * FROM crashes ORDER BY detectedAt DESC")
    fun getAllCrashes(): Flow<List<CrashEntity>>

    @Query("SELECT * FROM crashes WHERE id = :id")
    suspend fun getCrashById(id: Long): CrashEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCrash(crash: CrashEntity): Long

    @Query("UPDATE crashes SET repeatCount = repeatCount + 1, detectedAt = :timestamp, rawLog = :rawLog WHERE id = :id")
    suspend fun incrementRepeat(id: Long, timestamp: Long, rawLog: String)

    // 339 (v1.0.9): every recent row of the same package + type,
    // newest first — the service matches on the full signature
    // (package + type + first two `at ` frames), so it must see all
    // candidates, not just the first: the newest same-type row may
    // be a DIFFERENT crash while an older row is the same one
    // repeating. Replaces findRecentSimilar (v1.0.8, LIMIT 1).
    @Query("SELECT * FROM crashes WHERE packageName = :pkg AND exceptionType = :excType AND detectedAt >= :sinceTime ORDER BY detectedAt DESC")
    suspend fun findRecentByPackageAndType(pkg: String, excType: String, sinceTime: Long): List<CrashEntity>

    @Query("DELETE FROM crashes WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM crashes")
    suspend fun deleteAll()

    @Query("DELETE FROM crashes WHERE id NOT IN (SELECT id FROM crashes ORDER BY detectedAt DESC LIMIT 100)")
    suspend fun trimOldCrashes()
}
