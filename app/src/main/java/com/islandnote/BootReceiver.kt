package com.islandnote

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 开机 / 应用更新后自启：仅当用户已开启常驻时才拉起服务，并重建自愈看门狗 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED" -> Reminders.restore(context)
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                Reminders.restore(context)
                if (Prefs.enabled(context) && PinPlan.visible(context)) {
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
