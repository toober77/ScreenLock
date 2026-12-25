package com.github.toober77.screenlock

import android.app.Activity

/** play 版：不含任何自我更新功能，永遠照常鎖屏。 */
object UpdateFeature {
    /** @return false：不處理，由 LockActivity 照常鎖屏。 */
    @Suppress("UNUSED_PARAMETER")
    fun handleLauncherOpen(activity: Activity): Boolean = false
}
