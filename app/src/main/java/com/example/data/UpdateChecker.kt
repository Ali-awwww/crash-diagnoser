package com.example.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object UpdateChecker {
    private const val TAG = "UpdateChecker"
    private const val UPDATE_API_URL = "https://apps-showcase.pages.dev/api/latest"
    private const val PREFS_NAME = "update_prefs"
    private const val KEY_DISMISSED_DATE = "dismissed_date"

    data class UpdateInfo(
        val version: String,
        val whatsNew: String,
        val downloadUrl: String
    )

    suspend fun checkForUpdate(context: Context): UpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val dismissedDate = prefs.getString(KEY_DISMISSED_DATE, "")
            val today = java.time.LocalDate.now().toString()
            if (dismissedDate == today) {
                return@withContext null
            }

            val client = OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .build()

            val request = Request.Builder()
                .url(UPDATE_API_URL)
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.body?.string() ?: return@withContext null
                val json = JSONObject(body)
                val remoteVersion = json.optString("version", "1.0")
                val whatsNew = json.optString("whatsNew", "تحديثات وتحسينات جديدة")
                val downloadUrl = json.optString("downloadUrl", "https://apps-showcase.pages.dev")

                if (remoteVersion != "1.0") {
                    return@withContext UpdateInfo(remoteVersion, whatsNew, downloadUrl)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to check for updates", e)
        }
        return@withContext null
    }

    fun dismissToday(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val today = java.time.LocalDate.now().toString()
        prefs.edit().putString(KEY_DISMISSED_DATE, today).apply()
    }
}
