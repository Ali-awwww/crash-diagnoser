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

    @Query("SELECT * FROM crashes ORDER BY detectedAt DESC LIMIT 1")
    fun getLatestCrash(): Flow<CrashEntity?>

    @Query("SELECT * FROM crashes WHERE id = :id")
    suspend fun getCrashById(id: Long): CrashEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCrash(crash: CrashEntity): Long

    @Query("UPDATE crashes SET repeatCount = repeatCount + 1, detectedAt = :timestamp, rawLog = :rawLog WHERE id = :id")
    suspend fun incrementRepeat(id: Long, timestamp: Long, rawLog: String)

    @Query("SELECT * FROM crashes WHERE packageName = :pkg AND exceptionType = :excType AND detectedAt >= :sinceTime LIMIT 1")
    suspend fun findRecentSimilar(pkg: String, excType: String, sinceTime: Long): CrashEntity?

    @Query("DELETE FROM crashes WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM crashes")
    suspend fun deleteAll()

    @Query("DELETE FROM crashes WHERE id NOT IN (SELECT id FROM crashes ORDER BY detectedAt DESC LIMIT 100)")
    suspend fun trimOldCrashes()
}
