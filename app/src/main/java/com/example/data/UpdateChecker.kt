package com.example.data

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.time.LocalDate
import java.util.concurrent.TimeUnit

object UpdateChecker {
    private const val TAG = "UpdateChecker"
    private const val UPDATE_API_URL = "https://apps-showcase.pages.dev/api/latest"
    private const val TARGET_REPO = "crash-diagnoser"

    data class UpdateInfo(
        val version: String,
        val whatsNew: String,
        val downloadUrl: String
    )

    suspend fun checkForUpdate(context: Context, forceManual: Boolean = false): UpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val today = LocalDate.now().toString()
            if (!forceManual) {
                val lastCheck = PreferencesManager.getLastCheckDate(context)
                if (lastCheck == today) {
                    return@withContext null
                }
            }

            PreferencesManager.setLastCheckDate(context, today)

            val client = OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build()

            val request = Request.Builder()
                .url(UPDATE_API_URL)
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.body?.string() ?: return@withContext null
                val json = JSONObject(body)
                val appsArray = json.optJSONArray("apps") ?: return@withContext null

                var remoteTag = ""
                for (i in 0 until appsArray.length()) {
                    val appObj = appsArray.optJSONObject(i) ?: continue
                    val repo = appObj.optString("repo", "")
                    if (repo.equals(TARGET_REPO, ignoreCase = true)) {
                        remoteTag = appObj.optString("tag", "")
                        break
                    }
                }

                if (remoteTag.isEmpty()) return@withContext null

                val cleanRemoteVersion = remoteTag.removePrefix("v").removePrefix("V")
                val currentVersion = BuildConfig.VERSION_NAME

                if (isNewerVersion(currentVersion, cleanRemoteVersion)) {
                    return@withContext UpdateInfo(
                        version = cleanRemoteVersion,
                        whatsNew = "تحديث جديد متوفر في المعرض",
                        downloadUrl = "https://apps-showcase.pages.dev"
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to check for updates", e)
        }
        return@withContext null
    }

    private fun isNewerVersion(current: String, remote: String): Boolean {
        try {
            val currParts = current.split(".").map { it.toIntOrNull() ?: 0 }
            val remoteParts = remote.split(".").map { it.toIntOrNull() ?: 0 }
            val maxLength = maxOf(currParts.size, remoteParts.size)
            for (i in 0 until maxLength) {
                val c = currParts.getOrElse(i) { 0 }
                val r = remoteParts.getOrElse(i) { 0 }
                if (r > c) return true
                if (r < c) return false
            }
        } catch (e: Exception) {
            return remote > current
        }
        return false
    }
}
