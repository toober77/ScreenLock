package com.github.toober77.screenlock

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.provider.Settings

class LockActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 只有從桌面圖示開啟（ACTION_MAIN + CATEGORY_LAUNCHER）才考慮更新提示。
        // 小工具另外帶 EXTRA_SKIP_UPDATE_PROMPT；快速設定磚塊只在服務未開時才會開啟本頁，且不是 MAIN/LAUNCHER。
        val fromLauncherIcon = intent?.action == Intent.ACTION_MAIN &&
            intent?.hasCategory(Intent.CATEGORY_LAUNCHER) == true &&
            intent?.getBooleanExtra(EXTRA_SKIP_UPDATE_PROMPT, false) != true

        if (fromLauncherIcon && SettingsActivity.isServiceEnabled(this)) {
            // 只讀本機快取（SharedPreferences），不連網，沒有延遲。
            if (UpdateManager.pendingPrompt(this) != null) {
                startActivity(Intent(this, SettingsActivity::class.java)
                    .putExtra(SettingsActivity.EXTRA_UPDATE_PROMPT, true))
                finish()
                overridePendingTransition(0, 0)
                return
            }
            if (LockAccessibilityService.lock()) {
                // 已鎖屏。距上次檢查超過 24 小時才在背景靜默查一次，結果留給下次點圖示時使用。
                UpdateManager.checkInBackgroundIfDue(applicationContext)
                finish()
                overridePendingTransition(0, 0)
                return
            }
            // 服務在系統設定中是開啟的，但目前無法執行鎖屏：往下顯示說明對話框。
        }

        if (LockAccessibilityService.lock()) {
            finish()
            overridePendingTransition(0, 0)
            return
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
            .setTitle(R.string.dialog_title)
            .setMessage(R.string.dialog_message)
            .setPositiveButton(R.string.go_settings) { _, _ ->
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                finish()
            }
            .setNeutralButton(R.string.shortcut_settings) { _, _ ->
                startActivity(Intent(this, SettingsActivity::class.java))
                finish()
            }
            .setNegativeButton(R.string.cancel) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    companion object {
        const val EXTRA_SKIP_UPDATE_PROMPT = "com.github.toober77.screenlock.SKIP_UPDATE_PROMPT"
    }
}
