package com.islandnote

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 开机 / 应用更新后自启：仅当用户已开启常驻时才拉起服务，并重建自愈看门狗 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                if (Prefs.enabled(context)) {
                    try {
                        IslandService.start(context)
                    } catch (_: Exception) {
                    }
                    WatchdogReceiver.schedule(context)
                }
            }
        }
    }
}
