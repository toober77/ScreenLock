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

        // 更新相關判斷交給各發行版本的 UpdateFeature（github 版：有新版才開更新提示；play 版：永遠不處理）。
        if (fromLauncherIcon && SettingsActivity.isServiceEnabled(this) &&
            UpdateFeature.handleLauncherOpen(this)) {
            finish()
            overridePendingTransition(0, 0)
            return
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
