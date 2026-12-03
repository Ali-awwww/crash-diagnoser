package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "crashes")
data class CrashEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val packageName: String,
    val appLabel: String,
    val detectedAt: Long,
    val signal: String, // FATAL_EXC | HAS_DIED | NATIVE | ANR
    val exceptionType: String,
    val exceptionMessage: String,
    val diagnosisKey: Int,
    val confidence: String, // مؤكد | محتمل | —
    val repeatCount: Int = 1,
    val rawLog: String,
    val notified: Boolean = false
)
