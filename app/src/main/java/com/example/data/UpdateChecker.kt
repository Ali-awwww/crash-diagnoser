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

    /**
     * Outcome of an update check. The old nullable return (`UpdateInfo?`)
     * conflated three different states into one `null` — a failed check
     * (network error, bad response, malformed JSON), an up-to-date app, and
     * the automatic daily check already having run today — so a manual check
     * that failed on the network wrongly reported «أنت على أحدث إصدار».
     * Callers must handle each case explicitly; all four outcomes are
     * covered by the `when` in MainViewModel (verified by review — a
     * statement `when` is not exhaustiveness-checked by the compiler).
     */
    sealed class UpdateCheckResult {
        /** A newer version exists in the showcase; carries its details. */
        data class UpdateAvailable(val info: UpdateInfo) : UpdateCheckResult()

        /** The showcase reports no newer version than the installed one. */
        data object UpToDate : UpdateCheckResult()

        /** The check itself failed: network error, non-2xx response, empty
         * body, missing `apps` array, our repo absent, or an empty or
         * malformed tag. */
        data object Failed : UpdateCheckResult()

        /** Automatic check only: a check already ran today, so the network
         * was not touched. A manual check (`forceManual = true`) never
         * returns this. */
        data object AlreadyCheckedToday : UpdateCheckResult()
    }

    suspend fun checkForUpdate(context: Context, forceManual: Boolean = false): UpdateCheckResult = withContext(Dispatchers.IO) {
        try {
            val today = LocalDate.now().toString()
            if (!forceManual) {
                val lastCheck = PreferencesManager.getLastCheckDate(context)
                if (lastCheck == today) {
                    return@withContext UpdateCheckResult.AlreadyCheckedToday
                }
            }

            val client = OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build()

            val request = Request.Builder()
                .url(UPDATE_API_URL)
                .build()

            // The day is stamped only after a decisive successful outcome
            // (update available or up to date). A failed check must NOT
            // stamp the day, or the automatic check would stay poisoned
            // until tomorrow even though nothing was actually checked.
            val result: UpdateCheckResult = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    UpdateCheckResult.Failed
                } else {
                    val body = response.body?.string() ?: return@use UpdateCheckResult.Failed
                    parseUpdateResult(body, BuildConfig.VERSION_NAME)
                }
            }
            if (result is UpdateCheckResult.UpdateAvailable || result is UpdateCheckResult.UpToDate) {
                PreferencesManager.setLastCheckDate(context, today)
            }
            return@withContext result
        } catch (e: Exception) {
            Log.e(TAG, "Failed to check for updates", e)
            UpdateCheckResult.Failed
        }
    }

    /**
     * Pure decision logic of the update check: a showcase API body plus the
     * installed version, mapped to an [UpdateCheckResult]. No network, no
     * Android context — unit-testable without a device or a server.
     * Returns [UpdateCheckResult.Failed] for malformed JSON, a missing
     * `apps` array, our repo absent from the array, or an empty or
     * malformed tag.
     */
    internal fun parseUpdateResult(body: String, currentVersion: String): UpdateCheckResult {
        try {
            val json = JSONObject(body)
            val appsArray = json.optJSONArray("apps") ?: return UpdateCheckResult.Failed

            var remoteTag = ""
            for (i in 0 until appsArray.length()) {
                val appObj = appsArray.optJSONObject(i) ?: continue
                val repo = appObj.optString("repo", "")
                if (repo.equals(TARGET_REPO, ignoreCase = true)) {
                    remoteTag = appObj.optString("tag", "")
                    break
                }
            }

            if (remoteTag.isEmpty()) return UpdateCheckResult.Failed

            val cleanRemoteVersion = remoteTag.removePrefix("v").removePrefix("V")

            // A malformed tag must never read as "up to date": after the
            // prefix is stripped the remainder has to be a plain dotted
            // numeric version (e.g. "1.0.7"). Anything else — "v" alone,
            // a double prefix ("vv1.0.7"), a leading space, a "-beta"
            // suffix — is a broken check, not an up-to-date app, so it
            // maps to Failed. isNewerVersion itself is untouched: it
            // still coerces non-numeric segments to 0, but the network
            // path can no longer reach it with such input.
            if (!cleanRemoteVersion.matches(Regex("""^\d+(\.\d+)*$"""))) {
                return UpdateCheckResult.Failed
            }

            return if (isNewerVersion(currentVersion, cleanRemoteVersion)) {
                UpdateCheckResult.UpdateAvailable(
                    UpdateInfo(
                        version = cleanRemoteVersion,
                        whatsNew = "تحديث جديد متوفر في المعرض",
                        downloadUrl = "https://apps-showcase.pages.dev"
                    )
                )
            } else {
                UpdateCheckResult.UpToDate
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse update response", e)
            return UpdateCheckResult.Failed
        }
    }

    internal fun isNewerVersion(current: String, remote: String): Boolean {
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
