package com.islandnote

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.widget.RemoteViews

/**
 * 灵动便签常驻服务。
 *
 * 低功耗设计（比"灵动时长"更省电）：
 *  - 内容只在用户编辑文字时变化，服务不做任何定时刷新，没有 TIME_TICK 监听；
 *  - 唯一的心跳是 15 分钟一次的看门狗闹钟（唤醒 CPU <50ms，一天约 96 次）；
 *  - 熄屏后完全不活动；文字来自本地 SharedPreferences，无需任何联网或权限数据。
 */
class IslandService : Service() {

    companion object {
        const val CHANNEL_ID = "note_channel"
        const val NOTIFICATION_ID = 1

        /** 服务是否存活（供看门狗判断；进程被杀后静态值随新进程自动归零） */
        @Volatile
        var isRunning = false

        fun start(ctx: Context) {
            val i = Intent(ctx, IslandService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            WatchdogReceiver.cancel(ctx)
            ctx.stopService(Intent(ctx, IslandService::class.java))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        CrashLog.install(this)
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Prefs.enabled(this)) {
            WatchdogReceiver.cancel(this)
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            WatchdogReceiver.schedule(this)
        } catch (_: Exception) {
        }
        val text = try {
            Prefs.text(this)
        } catch (_: Exception) {
            ""
        }
        try {
            startForeground(NOTIFICATION_ID, buildNotification(text))
        } catch (_: Exception) {
            // 个别 ROM 上自定义 RemoteViews 会构建失败：降级为纯文本通知，保证常驻可见
            try {
                startForeground(NOTIFICATION_ID, buildPlainNotification(text))
            } catch (_: Exception) {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        super.onDestroy()
    }

    private fun ensureChannel() {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                val nm = getSystemService(NotificationManager::class.java)
                // 渠道重要级一旦创建，应用只能降不能升；低级别会沉到「其他通知」栏目。
                val existing = nm.getNotificationChannel(CHANNEL_ID)
                if (existing != null && existing.importance < NotificationManager.IMPORTANCE_DEFAULT) {
                    nm.deleteNotificationChannel(CHANNEL_ID)
                }
                val ch = NotificationChannel(
                    CHANNEL_ID, "灵动便签", NotificationManager.IMPORTANCE_DEFAULT
                )
                ch.description = "常驻显示你写的日程便签"
                ch.setShowBadge(false)
                ch.enableLights(false)
                ch.enableVibration(false)
                ch.setSound(null, null)
                ch.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                nm.createNotificationChannel(ch)
            }
        } catch (_: Exception) {
        }
    }

    /** 便签文本拆行：第一行做标题，其余做正文 */
    private fun lines(text: String): Pair<String, String> {
        val t = text.trim()
        val idx = t.indexOf('\n')
        return if (idx < 0) t to "" else t.substring(0, idx).trim() to t.substring(idx + 1).trim()
    }

    private fun firstNonBlank(text: String): String =
        text.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: ""

    private fun buildNotification(text: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).putExtra("open_pinned", true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val (title, body) = lines(text)
        val b = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setContentIntent(pi)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setShowWhen(false)
            .setColor(Color.rgb(158, 128, 238))
        if (Build.VERSION.SDK_INT >= 36) {
            // Android 16 起：用系统标准样式并请求提升为状态栏「灵动岛」chip。
            // 自定义 RemoteViews 会被系统排除、无法提升，所以这里放弃自绘胶囊。
            buildLiveUpdate(b, title, body)
        } else {
            b.setContentTitle(if (title.isBlank()) "灵动便签" else title)
                .setContentText(if (body.isBlank()) "点击展开查看便签全文" else body)
                .setCustomContentView(buildSmall(text))
                .setCustomBigContentView(buildBig(text))
        }
        if (Build.VERSION.SDK_INT >= 31) {
            b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        attachXiaomiIsland(b, title, body)
        return b.build()
    }

    /**
     * Android 16 Live Updates：持续通知 + 提升请求，目标是让系统在状态栏顶端渲染
     * 「灵动岛 / Live Update」chip。用 extras 字符串键实现，兼容 compileSdk 35。
     */
    private fun buildLiveUpdate(b: Notification.Builder, title: String, body: String) {
        b.setContentTitle(if (title.isBlank()) "灵动便签" else title)
            .setContentText(if (body.isBlank()) "点击查看便签" else body)
        try {
            b.extras.putBoolean("android.requestPromotedOngoing", true)
        } catch (_: Exception) {
        }
    }

    /** 澎湃 OS3「超级岛」接入：设备支持且已获白名单时，把岛参数挂到通知上 */
    private fun attachXiaomiIsland(b: Notification.Builder, title: String, body: String) {
        if (!XiaomiIsland.shouldShowIsland(this)) return
        try {
            val top = body.lineSequence()
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .take(2)
                .map { it.take(12) to "" }
                .toList()
            val extras = Bundle().apply {
                putString(
                    "miui.focus.param",
                    XiaomiIsland.islandParam(title.ifBlank { "灵动便签" }, top)
                )
            }
            b.addExtras(extras)
        } catch (_: Exception) {
        }
    }

    /** 纯文本兜底通知：任何 ROM 都能正常显示的极简版本 */
    private fun buildPlainNotification(text: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).putExtra("open_pinned", true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val (title, body) = lines(text)
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setContentIntent(pi)
            .setContentTitle(if (title.isBlank()) "灵动便签" else title)
            .setContentText(if (body.isBlank()) "点击查看便签" else body)
            .setShowWhen(false)
            .build()
    }

    /** 折叠态：彩点 + 便签第一行（单行截断） */
    private fun buildSmall(text: String): RemoteViews {
        val rv = RemoteViews(packageName, R.layout.view_note_small)
        val first = firstNonBlank(text)
        rv.setTextViewText(R.id.note_text, if (first.isEmpty()) "点击编辑你的日程便签…" else first)
        rv.setImageViewBitmap(R.id.note_dot, dotBitmap(Color.rgb(158, 128, 238)))
        return rv
    }

    /** 展开态：标题（第一行）+ 全文 */
    private fun buildBig(text: String): RemoteViews {
        val rv = RemoteViews(packageName, R.layout.view_note_big)
        val (title, body) = lines(text)
        rv.setTextViewText(R.id.note_title, if (title.isBlank()) "灵动便签" else title)
        rv.setTextViewText(
            R.id.note_full,
            if (body.isBlank()) "点击打开 App 编辑便签内容" else body
        )
        return rv
    }

    /** 生成指定颜色的实心圆形位图，供 RemoteViews 的 ImageView 显示 */
    private fun dotBitmap(color: Int): Bitmap {
        val size = 40
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = color
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        return bmp
    }
}
