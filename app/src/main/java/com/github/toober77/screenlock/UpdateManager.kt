package com.github.toober77.screenlock

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** GitHub Releases 查詢、版本比較、下載，以及本機快取的更新狀態。所有網路動作都由呼叫端放到背景執行緒。 */
object UpdateManager {
    private const val PREFS = "updates"
    private const val KEY_LATEST = "latest_version"
    private const val KEY_NOTES = "latest_notes"
    private const val KEY_APK_URL = "latest_apk_url"
    private const val KEY_APK_NAME = "latest_apk_name"
    private const val KEY_LAST_CHECK = "last_check_ms"
    private const val KEY_SNOOZE_VERSION = "snooze_version"
    private const val KEY_SNOOZE_UNTIL = "snooze_until_ms"
    const val DAY_MS = 24L * 60 * 60 * 1000
    private const val LATEST_URL = "https://api.github.com/repos/toober77/ScreenLock/releases/latest"

    data class ReleaseInfo(val tag: String, val notes: String, val apkUrl: String?, val apkName: String?)

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun currentVersion(c: Context): String = try {
        c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: "0"
    } catch (e: Exception) { "0" }

    /** 遠端版本是否比目前版本新（去掉開頭 v，逐段數字比較）。 */
    fun isNewer(remote: String, local: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").removePrefix("V")
            .substringBefore('-').substringBefore('+')
            .split('.').map { it.takeWhile { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }
        val a = parts(remote)
        val b = parts(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    fun cachedLatest(c: Context): ReleaseInfo? {
        val p = prefs(c)
        val tag = p.getString(KEY_LATEST, null) ?: return null
        return ReleaseInfo(tag, p.getString(KEY_NOTES, "") ?: "",
            p.getString(KEY_APK_URL, null), p.getString(KEY_APK_NAME, null))
    }

    private fun saveLatest(c: Context, r: ReleaseInfo) {
        prefs(c).edit()
            .putString(KEY_LATEST, r.tag)
            .putString(KEY_NOTES, r.notes)
            .putString(KEY_APK_URL, r.apkUrl)
            .putString(KEY_APK_NAME, r.apkName)
            .apply()
    }

    /** 只讀本機快取，不連網：有比目前版本新、且有 APK、且沒有被「稍後」延後 24 小時的版本時回傳。 */
    fun pendingPrompt(c: Context): ReleaseInfo? {
        val r = cachedLatest(c) ?: return null
        if (!isNewer(r.tag, currentVersion(c))) return null
        if (r.apkUrl == null) return null
        val p = prefs(c)
        if (p.getString(KEY_SNOOZE_VERSION, null) == r.tag &&
            System.currentTimeMillis() < p.getLong(KEY_SNOOZE_UNTIL, 0L)) return null
        return r
    }

    fun snooze(c: Context, tag: String) {
        prefs(c).edit().putString(KEY_SNOOZE_VERSION, tag)
            .putLong(KEY_SNOOZE_UNTIL, System.currentTimeMillis() + DAY_MS).apply()
    }

    fun clearSnooze(c: Context) {
        prefs(c).edit().remove(KEY_SNOOZE_VERSION).remove(KEY_SNOOZE_UNTIL).apply()
    }

    fun isCheckDue(c: Context): Boolean {
        val last = prefs(c).getLong(KEY_LAST_CHECK, 0L)
        val now = System.currentTimeMillis()
        return last == 0L || now - last >= DAY_MS || now < last
    }

    @Volatile private var checking = false

    /** 背景靜默檢查：距上次檢查超過 24 小時才查，失敗安靜略過。 */
    fun checkInBackgroundIfDue(context: Context) {
        val app = context.applicationContext
        if (!isCheckDue(app) || checking) return
        checking = true
        Thread {
            try {
                prefs(app).edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
                val r = fetchLatest()
                saveLatest(app, r)
            } catch (e: Exception) {
                // 靜默略過
            } finally {
                checking = false
            }
        }.start()
    }

    /** 手動檢查：立即查詢並更新快取；若有新版，清除「稍後」的延後。 */
    fun checkNow(c: Context): ReleaseInfo {
        val r = fetchLatest()
        prefs(c).edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
        saveLatest(c, r)
        if (isNewer(r.tag, currentVersion(c))) clearSnooze(c)
        return r
    }

    fun fetchLatest(): ReleaseInfo {
        val conn = openFollowing(LATEST_URL, "application/vnd.github+json")
        try {
            val code = conn.responseCode
            if (code != 200) throw IOException("HTTP $code")
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(text)
            val tag = json.getString("tag_name")
            val notes = json.optString("body", "").let { if (it == "null") "" else it }
            var url: String? = null
            var name: String? = null
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    val n = a.optString("name")
                    if (n.endsWith(".apk", ignoreCase = true)) {
                        url = a.optString("browser_download_url").ifEmpty { null }
                        name = n
                        break
                    }
                }
            }
            return ReleaseInfo(tag, notes, url, name)
        } finally {
            conn.disconnect()
        }
    }

    fun sanitize(name: String): String {
        val s = name.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_")
        return if (s.endsWith(".apk", true) && s.length > 4) s else "ScreenLock-update.apk"
    }

    fun download(c: Context, url: String, name: String, onProgress: (Int) -> Unit): File {
        val conn = openFollowing(url, "application/octet-stream")
        try {
            val code = conn.responseCode
            if (code != 200) throw IOException("HTTP $code")
            val total = conn.contentLengthLong
            val dir = File(c.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val safe = sanitize(name)
            val tmp = File(dir, "$safe.part")
            val out = File(dir, safe)
            var read = 0L
            var lastPct = -1
            conn.inputStream.use { input ->
                tmp.outputStream().use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        read += n
                        if (total > 0) {
                            val pct = (read * 100 / total).toInt()
                            if (pct != lastPct) { lastPct = pct; onProgress(pct) }
                        }
                    }
                }
            }
            if (total > 0 && read != total) { tmp.delete(); throw IOException("incomplete") }
            if (!tmp.renameTo(out)) { tmp.delete(); throw IOException("rename failed") }
            return out
        } finally {
            conn.disconnect()
        }
    }

    /** 開啟連線並手動跟隨轉址（只允許 https 的 GitHub 網域）。 */
    private fun openFollowing(start: String, accept: String): HttpURLConnection {
        var current = start
        repeat(6) {
            val u = URL(current)
            val host = u.host.lowercase()
            if (u.protocol != "https" || !(host == "github.com" || host.endsWith(".github.com") || host.endsWith(".githubusercontent.com"))) {
                throw IOException("unexpected host")
            }
            val c = u.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15000
            c.readTimeout = 30000
            c.setRequestProperty("Accept", accept)
            c.setRequestProperty("User-Agent", "ScreenLock-Android")
            c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location")
                c.disconnect()
                if (loc == null) throw IOException("redirect without location")
                current = URL(u, loc).toString()
            } else {
                return c
            }
        }
        throw IOException("too many redirects")
    }
}
