package com.github.toober77.screenlock

import android.app.Activity
import android.content.Intent

/** github 版：GitHub Releases 更新功能的進入點。 */
object UpdateFeature {
    /**
     * 從桌面圖示開啟且無障礙服務已開啟時呼叫。
     * 只讀本機快取（SharedPreferences），不連網，沒有延遲。
     * @return true 表示已開啟更新提示頁，呼叫端應結束；false 表示照常鎖屏。
     */
    fun handleLauncherOpen(activity: Activity): Boolean {
        if (UpdateManager.pendingPrompt(activity) != null) {
            activity.startActivity(Intent(activity, SettingsActivity::class.java)
                .putExtra(UpdateUi.EXTRA_UPDATE_PROMPT, true))
            return true
        }
        if (LockAccessibilityService.lock()) {
            // 已鎖屏。距上次檢查超過 24 小時才在背景靜默查一次，結果留給下次點圖示時使用。
            UpdateManager.checkInBackgroundIfDue(activity.applicationContext)
            return true
        }
        // 服務在系統設定中是開啟的，但目前無法執行鎖屏：交給呼叫端顯示說明對話框。
        return false
    }
}
