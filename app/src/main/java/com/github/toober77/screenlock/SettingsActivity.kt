package com.github.toober77.screenlock

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import java.io.File

/**
 * 設定／說明頁：顯示無障礙服務狀態、使用說明，以及手動「檢查更新」。
 * 另外，點桌面圖示時若本機快取已知有新版，LockActivity 會帶 [EXTRA_UPDATE_PROMPT] 開啟本頁顯示更新提示。
 */
class SettingsActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var statusView: TextView
    private lateinit var enableButton: Button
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        statusView = findViewById(R.id.service_status)
        enableButton = findViewById(R.id.enable_service)
        updateStatus = findViewById(R.id.update_status)
        notesView = findViewById(R.id.release_notes)
        checkButton = findViewById(R.id.check_update)
        installButton = findViewById(R.id.download_install)
        laterButton = findViewById(R.id.later_lock)
        progress = findViewById(R.id.progress)

        findViewById<TextView>(R.id.current_version).text =
            getString(R.string.current_version, UpdateManager.currentVersion(this))

        enableButton.setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        checkButton.setOnClickListener { checkUpdate() }
        installButton.setOnClickListener { downloadAndInstall() }
        laterButton.setOnClickListener { laterAndLock() }

        promptMode = intent.getBooleanExtra(EXTRA_UPDATE_PROMPT, false)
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
            UpdateManager.pendingPrompt(this)?.let { showAvailable(it) }
        }
        laterButton.visibility = if (promptMode) View.VISIBLE else View.GONE
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("apkUrl", apkUrl)
        outState.putString("apkName", apkName)
        outState.putString("promptTag", promptTag)
        outState.putString("downloadedApk", downloadedApk?.absolutePath)
        outState.putBoolean("awaiting", awaitingUnknownSources)
        outState.putBoolean("promptMode", promptMode)
        outState.putString("updateStatus", updateStatus.text.toString())
        outState.putString("notes", if (notesView.visibility == View.VISIBLE) notesView.text.toString() else null)
    }

    override fun onResume() {
        super.onResume()
        val on = isServiceEnabled(this)
        statusView.text = getString(if (on) R.string.service_on else R.string.service_off)
        enableButton.visibility = if (on) View.GONE else View.VISIBLE
        if (awaitingUnknownSources && wentToUnknownSources) {
            awaitingUnknownSources = false
            wentToUnknownSources = false
            if (packageManager.canRequestPackageInstalls()) {
                downloadedApk?.let { ApkInstaller.launch(this, it) { s -> updateStatus.text = s } }
            } else {
                updateStatus.text = getString(R.string.unknown_sources_needed)
            }
        }
    }

    override fun onPause() {
        super.onPause()
        if (awaitingUnknownSources) wentToUnknownSources = true
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // 從桌面圖示跳出的更新提示：按返回鍵等同「稍後」，直接鎖屏，不會卡住。
        if (promptMode && !busy) { laterAndLock(); return }
        @Suppress("DEPRECATION") super.onBackPressed()
    }

    private fun laterAndLock() {
        promptTag?.let { UpdateManager.snooze(this, it) }
        LockAccessibilityService.lock()
        finish()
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
        updateStatus.text = getString(R.string.new_version_detail,
            r.tag.removePrefix("v").removePrefix("V"), UpdateManager.currentVersion(this))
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
        updateStatus.text = getString(R.string.checking)
        val app = applicationContext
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
                    updateStatus.text = getString(R.string.check_failed, err ?: "")
                    return@post
                }
                if (!UpdateManager.isNewer(r.tag, UpdateManager.currentVersion(this))) {
                    updateStatus.text = getString(R.string.already_latest, UpdateManager.currentVersion(this))
                    return@post
                }
                if (r.apkUrl == null) {
                    updateStatus.text = getString(R.string.no_apk_asset, r.tag)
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
        updateStatus.text = getString(R.string.downloading, 0)
        val app = applicationContext
        Thread {
            var file: File? = null
            var error: String? = null
            try {
                file = UpdateManager.download(app, url, name) { pct ->
                    main.post {
                        if (!isDestroyed) {
                            progress.isIndeterminate = false
                            progress.progress = pct
                            updateStatus.text = getString(R.string.downloading, pct)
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
                    updateStatus.text = getString(R.string.download_failed, err ?: "")
                    return@post
                }
                downloadedApk = f
                updateStatus.text = getString(R.string.download_done)
                install(f)
            }
        }.start()
    }

    private fun install(file: File) {
        val before = packageManager.canRequestPackageInstalls()
        val launched = ApkInstaller.installOrRequestPermission(this, file) { s -> updateStatus.text = s }
        if (!before && !launched) awaitingUnknownSources = true
    }

    companion object {
        const val EXTRA_UPDATE_PROMPT = "com.github.toober77.screenlock.UPDATE_PROMPT"

        fun isServiceEnabled(context: Context): Boolean {
            if (LockAccessibilityService.instance != null) return true
            val enabled = Settings.Secure.getString(context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            val cn = ComponentName(context, LockAccessibilityService::class.java)
            return enabled.split(':').any {
                it.equals(cn.flattenToString(), true) || it.equals(cn.flattenToShortString(), true)
            }
        }
    }
}
