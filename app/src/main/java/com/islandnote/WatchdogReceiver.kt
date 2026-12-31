package com.islandnote

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock

/**
 * 自愈看门狗：定期检查前台服务是否还活着，被系统（HyperOS/MIUI 尤其爱杀后台）清理后自动拉起。
 *
 * 功耗设计：
 *  - 优先用精确闹钟（每 15 分钟一次，唤醒 CPU 不到 50ms，一天约 96 次，耗电可忽略）；
 *  - 拿不到精确闹钟权限时降级为 setInexactRepeating 低功耗轮询（系统批处理、不额外唤醒）；
 *  - 服务正常运行时仅做一次 volatile 判断即返回。
 */
class WatchdogReceiver : BroadcastReceiver() {

    companion object {
        private const val REQUEST_CODE = 7711
        const val INTERVAL_MS = 15 * 60 * 1000L
        private const val CHANNEL_RESCUE = "island_rescue"
        private const val RESCUE_ID = 7722

        /** 排定下一次检查；精确闹钟是一次性的，所以接收器每次触发都会重新调用 */
        fun schedule(ctx: Context) {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val pi = pendingIntent(ctx)
            if (Build.VERSION.SDK_INT >= 31 && am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + INTERVAL_MS,
                    pi
                )
            } else {
                am.setInexactRepeating(
                    AlarmManager.ELAPSED_REALTIME,
                    SystemClock.elapsedRealtime() + INTERVAL_MS,
                    INTERVAL_MS,
                    pi
                )
            }
        }

        fun cancel(ctx: Context) {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.cancel(pendingIntent(ctx))
        }

        private fun pendingIntent(ctx: Context): PendingIntent =
            PendingIntent.getBroadcast(
                ctx, REQUEST_CODE, Intent(ctx, WatchdogReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (!PinPlan.check(context)) return IslandService.stop(context)
        // 精确闹钟模式：先排下一次，再检查
        schedule(context)
        if (IslandService.isRunning) return
        try {
            IslandService.start(context)
        } catch (e: Exception) {
            // Android 12+ 后台启动前台服务受限（如系统刚好在限流）：
            // 退化为一条可点击恢复的通知，不让用户失去胶囊。
            postRescue(context)
        }
    }

    private fun postRescue(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_RESCUE, "服务恢复提醒", NotificationManager.IMPORTANCE_DEFAULT
                )
            )
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        val pi = PendingIntent.getActivity(
            ctx, RESCUE_ID, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(ctx, CHANNEL_RESCUE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("灵动便签需要恢复")
            .setContentText("胶囊被系统暂停，点击立即恢复常驻显示")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        nm.notify(RESCUE_ID, n)
    }
}
