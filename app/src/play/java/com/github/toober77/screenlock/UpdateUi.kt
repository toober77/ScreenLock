package com.github.toober77.screenlock

import android.os.Bundle

/** play 版：設定頁沒有更新區塊，全部為空實作。 */
@Suppress("UNUSED_PARAMETER")
class UpdateUi(private val activity: SettingsActivity) {
    fun onCreate(savedInstanceState: Bundle?) {}
    fun onSaveInstanceState(outState: Bundle) {}
    fun onResume() {}
    fun onPause() {}
    /** @return false：不攔截返回鍵。 */
    fun onBackPressed(): Boolean = false
}
