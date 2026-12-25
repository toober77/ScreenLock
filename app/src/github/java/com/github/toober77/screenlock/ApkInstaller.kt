package com.github.toober77.screenlock

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import java.io.File

/** 透過自訂的 UpdateFileProvider 喚起系統安裝畫面；未允許安裝未知應用程式時先引導開啟。 */
object ApkInstaller {
    /** @return true 表示已開啟安裝畫面；false 表示已帶去「允許未知來源」設定或失敗。 */
    fun installOrRequestPermission(activity: Activity, file: File, onStatus: (String) -> Unit): Boolean {
        if (!activity.packageManager.canRequestPackageInstalls()) {
            onStatus(activity.getString(R.string.unknown_sources_needed))
            try {
                activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${activity.packageName}")))
            } catch (e: Exception) {
                onStatus(activity.getString(R.string.unknown_sources_open_failed))
            }
            return false
        }
        return launch(activity, file, onStatus)
    }

    fun launch(activity: Activity, file: File, onStatus: (String) -> Unit): Boolean {
        val uri = Uri.Builder().scheme("content").authority("${activity.packageName}.fileprovider")
            .appendPath(file.name).build()
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            activity.startActivity(intent)
            true
        } catch (e: Exception) {
            onStatus(activity.getString(R.string.install_open_failed))
            false
        }
    }
}
