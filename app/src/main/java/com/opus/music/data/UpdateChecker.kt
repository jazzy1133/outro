package com.opus.music.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.TimeUnit

/** GitHub releases update check. Repo verified in tree: LyricsRepository User-Agent links github.com/jazzy1133/outro. */
object UpdateChecker {
    const val REPO = "jazzy1133/outro"
    data class Release(val tag: String, val version: String, val url: String, val notes: String)
    sealed class Result {
        data class UpdateAvailable(val release: Release) : Result()
        object UpToDate : Result()
        data class Failed(val message: String) : Result()
    }
    /** Parse "v1.4.3", "1.4.3-test", "1.4" -> numeric parts; null if unparseable. */
    fun parseVersion(raw: String?): List<Int>? {
        if (raw.isNullOrBlank()) return null
        val core = raw.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')
        if (core.isBlank()) return null
        val parts = core.split('.').map { it.toIntOrNull() ?: return null }
        return if (parts.isEmpty()) null else parts
    }
    fun isStableTag(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        val v = raw.trim().removePrefix("v")
        // Stable = plain numeric dotted version, no -test/-beta/-rc suffix.
        return v.matches(Regex("""\d+(\.\d+)*"""))
    }
    /** >0 if a newer than b, 0 equal core, <0 older. Unparseable treated as 0/equal-safe. */
    fun compareVersions(a: String?, b: String?): Int {
        val pa = parseVersion(a) ?: return -1
        val pb = parseVersion(b) ?: return 1
        val n = maxOf(pa.size, pb.size)
        for (i in 0 until n) {
            val d = pa.getOrElse(i){0} - pb.getOrElse(i){0}
            if (d != 0) return d
        }
        // Same core: stable beats prerelease/test of same core.
        val aStable = isStableTag(a); val bStable = isStableTag(b)
        return when { aStable && !bStable -> 1; !aStable && bStable -> -1; else -> 0 }
    }
    fun pickLatestStable(releasesJson: String, currentVersion: String): Result {
        return try {
            val arr = JSONArray(releasesJson)
            var best: Release? = null
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optBoolean("draft", false) || o.optBoolean("prerelease", false)) continue
                val tag = o.optString("tag_name")
                if (!isStableTag(tag)) continue
                val rel = Release(tag, tag.removePrefix("v"), o.optString("html_url"), o.optString("body").take(2000))
                if (best == null || compareVersions(rel.version, best!!.version) > 0) best = rel
            }
            val b = best ?: return Result.Failed("No stable release found")
            if (compareVersions(b.version, currentVersion) > 0) Result.UpdateAvailable(b) else Result.UpToDate
        } catch (e: Exception) { Result.Failed("Couldn't read release info") }
    }
    suspend fun check(currentVersion: String): Result = withContext(Dispatchers.IO) {
        try {
            val client = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
            val req = Request.Builder()
                .url("https://api.github.com/repos/$REPO/releases?per_page=20")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Outro/$currentVersion (https://github.com/$REPO)")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext Result.Failed("Update check failed (HTTP ${resp.code})")
                val body = resp.body?.string() ?: return@withContext Result.Failed("Empty response from GitHub")
                pickLatestStable(body, currentVersion)
            }
        } catch (e: Exception) { Result.Failed("Couldn't check for updates — check your connection") }
    }
}
