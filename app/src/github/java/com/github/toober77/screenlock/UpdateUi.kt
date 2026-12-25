package com.github.toober77.screenlock

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import java.io.File

/**
 * github 版設定頁的更新區塊：手動「檢查更新」、下載並安裝，
 * 以及點桌面圖示時若本機快取已知有新版，LockActivity 會帶 [EXTRA_UPDATE_PROMPT] 開啟設定頁顯示更新提示。
 */
class UpdateUi(private val activity: SettingsActivity) {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var updateStatus: TextView
    private lateinit var notesView: TextView
    private lateinit var checkButton: Button
    private lateinit var installButton: Button
    private lateinit var laterButton: Button
    private lateinit var progress: ProgressBar

    private var apkUrl: String? = null
    private var apkName: String? = null
    private var promptTag: String? = null
    private var downloadedApk: File? = null
    private var busy = false
    private var promptMode = false
    /** 使用者被帶去開「允許未知來源」，回來後若已允許就自動繼續安裝。 */
    private var awaitingUnknownSources = false
    private var wentToUnknownSources = false

    private val isDestroyed get() = activity.isDestroyed

    fun onCreate(savedInstanceState: Bundle?) {
        updateStatus = activity.findViewById(R.id.update_status)
        notesView = activity.findViewById(R.id.release_notes)
        checkButton = activity.findViewById(R.id.check_update)
        installButton = activity.findViewById(R.id.download_install)
        laterButton = activity.findViewById(R.id.later_lock)
        progress = activity.findViewById(R.id.progress)

        activity.findViewById<TextView>(R.id.current_version).text =
            activity.getString(R.string.current_version, UpdateManager.currentVersion(activity))

        checkButton.setOnClickListener { checkUpdate() }
        installButton.setOnClickListener { downloadAndInstall() }
        laterButton.setOnClickListener { laterAndLock() }

        promptMode = activity.intent.getBooleanExtra(EXTRA_UPDATE_PROMPT, false)
        if (savedInstanceState != null) {
            apkUrl = savedInstanceState.getString("apkUrl")
            apkName = savedInstanceState.getString("apkName")
            promptTag = savedInstanceState.getString("promptTag")
            savedInstanceState.getString("downloadedApk")?.let { downloadedApk = File(it) }
            awaitingUnknownSources = savedInstanceState.getBoolean("awaiting")
            promptMode = savedInstanceState.getBoolean("promptMode")
            updateStatus.text = savedInstanceState.getString("updateStatus") ?: ""
            val notes = savedInstanceState.getString("notes")
            if (!notes.isNullOrEmpty()) showNotes(notes)
            if (apkUrl != null) installButton.visibility = View.VISIBLE
        } else if (promptMode) {
            UpdateManager.pendingPrompt(activity)?.let { showAvailable(it) }
        }
        laterButton.visibility = if (promptMode) View.VISIBLE else View.GONE
    }

    fun onSaveInstanceState(outState: Bundle) {
        outState.putString("apkUrl", apkUrl)
        outState.putString("apkName", apkName)
        outState.putString("promptTag", promptTag)
        outState.putString("downloadedApk", downloadedApk?.absolutePath)
        outState.putBoolean("awaiting", awaitingUnknownSources)
        outState.putBoolean("promptMode", promptMode)
        outState.putString("updateStatus", updateStatus.text.toString())
        outState.putString("notes", if (notesView.visibility == View.VISIBLE) notesView.text.toString() else null)
    }

    fun onResume() {
        if (awaitingUnknownSources && wentToUnknownSources) {
            awaitingUnknownSources = false
            wentToUnknownSources = false
            if (activity.packageManager.canRequestPackageInstalls()) {
                downloadedApk?.let { ApkInstaller.launch(activity, it) { s -> updateStatus.text = s } }
            } else {
                updateStatus.text = activity.getString(R.string.unknown_sources_needed)
            }
        }
    }

    fun onPause() {
        if (awaitingUnknownSources) wentToUnknownSources = true
    }

    /** @return true 表示已處理返回鍵（等同「稍後」並鎖屏）。 */
    fun onBackPressed(): Boolean {
        if (promptMode && !busy) { laterAndLock(); return true }
        return false
    }

    private fun laterAndLock() {
        promptTag?.let { UpdateManager.snooze(activity, it) }
        LockAccessibilityService.lock()
        activity.finish()
    }

    private fun showNotes(notes: String) {
        val n = notes.trim()
        if (n.isEmpty()) { notesView.visibility = View.GONE; return }
        notesView.text = if (n.length > 400) n.substring(0, 400) + "…" else n
        notesView.visibility = View.VISIBLE
    }

    private fun showAvailable(r: UpdateManager.ReleaseInfo) {
        apkUrl = r.apkUrl
        apkName = r.apkName
        promptTag = r.tag
        updateStatus.text = activity.getString(R.string.new_version_detail,
            r.tag.removePrefix("v").removePrefix("V"), UpdateManager.currentVersion(activity))
        showNotes(r.notes)
        installButton.visibility = View.VISIBLE
    }

    // ---------- 手動檢查更新 ----------

    private fun checkUpdate() {
        if (busy) return
        busy = true
        checkButton.isEnabled = false
        installButton.visibility = View.GONE
        notesView.visibility = View.GONE
        apkUrl = null
        downloadedApk = null
        updateStatus.text = activity.getString(R.string.checking)
        val app = activity.applicationContext
        Thread {
            var result: UpdateManager.ReleaseInfo? = null
            var error: String? = null
            try {
                result = UpdateManager.checkNow(app)
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            }
            val r = result
            val err = error
            main.post {
                if (isDestroyed) return@post
                busy = false
                checkButton.isEnabled = true
                if (r == null) {
                    updateStatus.text = activity.getString(R.string.check_failed, err ?: "")
                    return@post
                }
                if (!UpdateManager.isNewer(r.tag, UpdateManager.currentVersion(activity))) {
                    updateStatus.text = activity.getString(R.string.already_latest, UpdateManager.currentVersion(activity))
                    return@post
                }
                if (r.apkUrl == null) {
                    updateStatus.text = activity.getString(R.string.no_apk_asset, r.tag)
                    return@post
                }
                showAvailable(r)
            }
        }.start()
    }

    // ---------- 下載與安裝 ----------

    private fun downloadAndInstall() {
        if (busy) return
        val existing = downloadedApk
        if (existing != null && existing.exists()) {
            install(existing)
            return
        }
        val url = apkUrl ?: return
        val name = apkName ?: "ScreenLock-update.apk"
        busy = true
        checkButton.isEnabled = false
        installButton.isEnabled = false
        laterButton.isEnabled = false
        progress.visibility = View.VISIBLE
        progress.isIndeterminate = true
        updateStatus.text = activity.getString(R.string.downloading, 0)
        val app = activity.applicationContext
        Thread {
            var file: File? = null
            var error: String? = null
            try {
                file = UpdateManager.download(app, url, name) { pct ->
                    main.post {
                        if (!isDestroyed) {
                            progress.isIndeterminate = false
                            progress.progress = pct
                            updateStatus.text = activity.getString(R.string.downloading, pct)
                        }
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            }
            val f = file
            val err = error
            main.post {
                if (isDestroyed) return@post
                busy = false
                checkButton.isEnabled = true
                installButton.isEnabled = true
                laterButton.isEnabled = true
                progress.visibility = View.GONE
                if (f == null) {
                    updateStatus.text = activity.getString(R.string.download_failed, err ?: "")
                    return@post
                }
                downloadedApk = f
                updateStatus.text = activity.getString(R.string.download_done)
                install(f)
            }
        }.start()
    }

    private fun install(file: File) {
        val before = activity.packageManager.canRequestPackageInstalls()
        val launched = ApkInstaller.installOrRequestPermission(activity, file) { s -> updateStatus.text = s }
        if (!before && !launched) awaitingUnknownSources = true
    }

    companion object {
        const val EXTRA_UPDATE_PROMPT = "com.github.toober77.screenlock.UPDATE_PROMPT"
    }
}
