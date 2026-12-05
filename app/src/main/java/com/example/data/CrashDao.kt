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

    // v1.0.10 (deferred `notified` wiring): mark a row as notified
    // AFTER its crash notification was actually posted. No Room
    // migration is involved — the `notified` column already exists
    // in the version-1 schema (CrashEntity.kt:20); this is a plain
    // UPDATE on it. No reader yet: the obvious consumer (skip the
    // repeat notification when a row is already notified) would
    // contradict item 304's recorded decision ("notify on every
    // crash"), so that consumer needs Ali's decision — the column
    // is now truthful data waiting for it, not dead data.
    @Query("UPDATE crashes SET notified = 1 WHERE id = :id")
    suspend fun markNotified(id: Long)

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
