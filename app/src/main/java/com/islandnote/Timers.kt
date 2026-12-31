package com.islandnote

import android.app.*
import android.content.*
import android.os.Build
import java.time.*


object Timers {
    const val DAY = "com.islandnote.DAY"
    const val FINISH = "com.islandnote.FINISH"
    private fun db(c: Context) = c.getSharedPreferences("note", Context.MODE_PRIVATE)
    private fun alarm(c: Context, action: String) = PendingIntent.getBroadcast(
        c, 60, Intent(c, ReminderReceiver::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun schedule(c: Context, pi: PendingIntent, at: Long): Boolean {
        val am = c.getSystemService(AlarmManager::class.java)
        if (Reminders.exact(c)) {
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                return true
            } catch (_: SecurityException) { /* permission changed */ }
        }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        return false
    }

    fun syncDay(c: Context, force: Boolean = false) {
        val day = LocalDate.now()
        val prefs = db(c)
        val book = Notebook(c)
        var needed = false
        var refresh = false
        for (id in book.notes) {
            book.target(id)
            if (book.daily || book.until >= 0) {
                needed = true
                val changed = book.resetDue(day.toEpochDay())
                if (book.isPinned && (changed || book.until >= 0)) refresh = true
            }
        }
        val next = day.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val before = prefs.getLong("midnight", 0L)
        if (force || before != next && needed) MemoWidget.later(c)
        if (refresh && (force || before != next)) refreshNote(c)
        if (needed) {
            if (force || before != next) {
                schedule(c, alarm(c, DAY), next)
                prefs.edit().putLong("midnight", next).apply()
            }
        } else if (before != 0L) {
            c.getSystemService(AlarmManager::class.java).cancel(alarm(c, DAY))
            prefs.edit().remove("midnight").apply()
        }
    }

    fun refreshNote(c: Context) {
        if (Prefs.enabled(c)) runCatching { IslandService.start(c) }
    }

    fun end(c: Context) = db(c).getLong("focus.end", 0L)
    fun paused(c: Context) = db(c).getLong("focus.left", 0L)
    fun isBreak(c: Context) = db(c).getBoolean("focus.break", false)
    fun remaining(c: Context) = if (paused(c) > 0) paused(c) else (end(c) - System.currentTimeMillis()).coerceAtLeast(0)
    fun title(c: Context) = if (isBreak(c)) "休息" else "专注"
    fun start(c: Context, ms: Long, rest: Boolean) {
        val until = System.currentTimeMillis() + ms
        schedule(c, alarm(c, FINISH), until)
        if(paused(c)==0L)db(c).edit().putLong("focus.total",ms).apply()
        db(c).edit().putLong("focus.end", until).remove("focus.left").putBoolean("focus.break", rest).apply()
        post(c, false)
    }

    fun pause(c: Context) {
        val left = remaining(c)
        if (left <= 0) return finish(c)
        c.getSystemService(AlarmManager::class.java).cancel(alarm(c, FINISH))
        db(c).edit().putLong("focus.left", left).remove("focus.end").apply()
        post(c, false)
    }

    fun stop(c: Context) {
        c.getSystemService(AlarmManager::class.java).cancel(alarm(c, FINISH))
        db(c).edit().remove("focus.end").remove("focus.left").apply()
        c.getSystemService(NotificationManager::class.java).cancel(61)
    }

    fun finish(c: Context) {
        if (end(c) == 0L || end(c) > System.currentTimeMillis()) return
        db(c).edit().remove("focus.end").remove("focus.left").apply()
        if(!isBreak(c))Insights.focus(c,db(c).getLong("focus.total",0))
        post(c, true)
    }

    fun restore(c: Context) {
        syncDay(c, true)
        if (end(c) > 0 && remaining(c) <= 0) return finish(c)
        if (end(c) > 0) schedule(c, alarm(c, FINISH), end(c))
        if (end(c) > 0 || paused(c) > 0) post(c, false)
    }

    private fun post(c: Context, finished: Boolean) {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return
        val channel = if (finished) Reminders.CHANNEL else "focus_clock"
        nm.createNotificationChannel(if (finished)
            NotificationChannel(channel, "定时提醒", NotificationManager.IMPORTANCE_HIGH)
            else NotificationChannel(channel, "番茄钟", NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null) })
        val pi = PendingIntent.getActivity(c, 61, Intent(c, MainActivity::class.java).setAction("com.islandnote.FOCUS"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val b = Notification.Builder(c, channel).setSmallIcon(R.drawable.notify_time)
            .setContentTitle("番茄钟 · " + title(c) + when {
                finished -> "结束"
                paused(c) > 0 -> "已暂停"
                else -> "中"
            }).setOngoing(!finished).setAutoCancel(finished).setContentIntent(pi)
            .setCategory(Notification.CATEGORY_STOPWATCH)
        if (finished) {
            nm.cancel(61)
            b.setContentText(if (isBreak(c)) "休息结束，准备下一轮" else "完成一轮专注，休息一下吧")
        } else if (paused(c) > 0) {
            b.setShowWhen(false).setContentText("剩余 " + clock(remaining(c)) + " · 点击继续")
        } else {
            b.setWhen(end(c)).setUsesChronometer(true).setChronometerCountDown(true).setShowWhen(true)
                .setContentText("点击暂停或结束")
            if(c.store().getBoolean("pomIsland",true)){
                if (Build.VERSION.SDK_INT >= 36) b.extras.putBoolean("android.requestPromotedOngoing", true)
                if(XiaomiIsland.shouldShowIsland(c)){
                    val until=java.time.Instant.ofEpochMilli(end(c)).atZone(ZoneId.systemDefault()).toLocalTime()
                    val label=title(c)+" · "+until.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))+" 结束"
                    b.extras.putString("miui.focus.param", XiaomiIsland.islandParam(label,emptyList(),"番茄钟"))
                }
            }
        }
        nm.notify(61, b.build())
    }

    fun clock(ms: Long): String {
        val seconds = (ms + 999) / 1000
        return "%02d:%02d".format(seconds / 60, seconds % 60)
    }
}
