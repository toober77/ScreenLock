package com.github.toober77.screenlock

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.TextView

/**
 * 設定／說明頁：顯示無障礙服務狀態與使用說明。
 * 更新相關 UI 與流程（手動「檢查更新」、從桌面圖示開啟的更新提示）交給各發行版本的 [UpdateUi]，
 * github 版有完整實作，play 版為空實作。
 */
class SettingsActivity : Activity() {
    private lateinit var statusView: TextView
    private lateinit var enableButton: Button
    private lateinit var updateUi: UpdateUi

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        statusView = findViewById(R.id.service_status)
        enableButton = findViewById(R.id.enable_service)
        enableButton.setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }

        updateUi = UpdateUi(this)
        updateUi.onCreate(savedInstanceState)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        updateUi.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        val on = isServiceEnabled(this)
        statusView.text = getString(if (on) R.string.service_on else R.string.service_off)
        enableButton.visibility = if (on) View.GONE else View.VISIBLE
        updateUi.onResume()
    }

    override fun onPause() {
        super.onPause()
        updateUi.onPause()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // 從桌面圖示跳出的更新提示：按返回鍵等同「稍後」，直接鎖屏，不會卡住。
        if (updateUi.onBackPressed()) return
        @Suppress("DEPRECATION") super.onBackPressed()
    }

    companion object {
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
