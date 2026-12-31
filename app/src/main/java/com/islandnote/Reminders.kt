package com.islandnote

import android.app.*
import android.content.*
import android.net.Uri
import android.os.Build
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.Date

object Reminders {
    const val CHANNEL = "note_reminders"
    private fun prefs(c: Context) = c.getSharedPreferences("note", Context.MODE_PRIVATE)
    fun time(c: Context, id: String) = prefs(c).getLong("alarm.$id", 0)
    fun label(at: Long) = SimpleDateFormat("yyyy年M月d日 HH:mm", Locale.CHINA).format(Date(at))
    fun exact(c: Context) = Build.VERSION.SDK_INT < 31 ||
        c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    private fun pending(c: Context, id: String) = PendingIntent.getBroadcast(
        c, 0, Intent(c, ReminderReceiver::class.java).setData(Uri.parse("islandnote://alarm/$id")),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    // 0 = once, -1 = Monday to Friday, positive = interval in calendar days.
    fun interval(c: Context, id: String) = prefs(c).getInt("repeat.$id", 0)
    fun frequency(days: Int) = when (days) {
        0 -> "单次"
        -1 -> "周一至周五"
        1 -> "每天"
        7 -> "每周"
        else -> "每 $days 天"
    }

    fun next(at: Long, days: Int, now: Long): Long {
        require(days == -1 || days > 0)
        val zone = java.time.ZoneId.systemDefault()
        val base = java.time.Instant.ofEpochMilli(at).atZone(zone)
        val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val step = maxOf(days, 1).toLong()
        val delta = (today.toEpochDay() - base.toLocalDate().toEpochDay()).coerceAtLeast(0)
        var date = base.toLocalDate().plusDays(delta / step * step)
        while (true) {
            val time = date.atTime(base.toLocalTime()).atZone(zone).toInstant().toEpochMilli()
            if (time > now && (days != -1 || date.dayOfWeek.value <= 5)) return time
            date = date.plusDays(step)
        }
    }

    fun set(c: Context, id: String, at: Long, days: Int = interval(c, id)): Boolean {
        val precise = Timers.schedule(c, pending(c, id), at)
        prefs(c).edit().putInt("repeat.$id", days).putLong("alarm.$id", at).apply()
        return precise
    }

    private fun later(c:Context,id:String,minutes:Int=0)=PendingIntent.getBroadcast(c,minutes,
        Intent(c,ReminderReceiver::class.java).setAction("com.islandnote.LATER")
            .setData(Uri.parse("islandnote://later/$minutes/$id")),PendingIntent.FLAG_IMMUTABLE)
    fun postpone(c:Context,intent:Intent){
        val id=intent.data?.lastPathSegment?:return
        if(id !in Notebook(c).notes)return
        val minutes=intent.data?.pathSegments?.firstOrNull()?.toIntOrNull()?:return
        if(minutes==0)return resumeLater(c,id)
        if(minutes !in listOf(5,10,30))return
        val at=System.currentTimeMillis()+minutes*60000L
        prefs(c).edit().putLong("later.$id",at).apply()
        Timers.schedule(c,later(c,id),at)
        if(c.store().getBoolean("priority",false))PinPlan.sync(c)
        c.getSystemService(NotificationManager::class.java).cancel(id,42)
        c.tip("$minutes 分钟后再次提醒")
    }
    private fun resumeLater(c:Context,id:String){
        val at=prefs(c).getLong("later.$id",0L)
        if(at<=0)return
        if(at>System.currentTimeMillis()){Timers.schedule(c,later(c,id),at);return}
        prefs(c).edit().remove("later.$id").apply()
        notifyNote(c,id,Notebook(c))
    }
    fun cancel(c: Context, id: String) {
        c.getSystemService(AlarmManager::class.java).cancel(later(c,id))
        prefs(c).edit().remove("later.$id").apply()
        if (time(c, id) > 0) c.getSystemService(AlarmManager::class.java).cancel(pending(c, id))
        prefs(c).edit().remove("alarm.$id").remove("repeat.$id").apply()
        c.getSystemService(NotificationManager::class.java).cancel(id, 42)
    }

    fun restore(c: Context) {
        PinPlan.sync(c)
        Timers.restore(c)
        val book = Notebook(c)
        for (id in book.notes) {
            resumeLater(c,id)
            val at = time(c, id)
            if (at <= 0) continue
            if (at > System.currentTimeMillis()) set(c, id, at) else deliver(c, id)
        }
    }

    fun deliver(c: Context, id: String) {
        val at = time(c, id)
        if (at <= 0 || at > System.currentTimeMillis()) return
        val book = Notebook(c)
        if (id !in book.notes) return
        val days = interval(c, id)
        if (days == 0) prefs(c).edit().remove("alarm.$id").apply()
        else set(c, id, next(at, days, System.currentTimeMillis()), days)
        notifyNote(c,id,book)
    }
    private fun notifyNote(c:Context,id:String,book:Notebook){
        book.target(id)
        val nm = c.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "定时提醒", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(c, 42,
            Intent(c, MainActivity::class.java).setData(Uri.parse("islandnote://reminder/$id")),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val text = book.rendered().trim().ifBlank { "点击查看便签" }
        val n = Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("便签提醒").setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open).setAutoCancel(true).setVisibility(PinPlan.visibility(c))
            .setCategory(Notification.CATEGORY_REMINDER).apply{
                for(m in listOf(5,10,30)){
                    val action=Notification.Action.Builder(null,"$m 分钟后",later(c,id,m))
                    if(Build.VERSION.SDK_INT>=31)action.setAuthenticationRequired(true)
                    addAction(action.build())
                }
            }.build()
        nm.notify(id, 42, n)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            "com.islandnote.LATER"->Reminders.postpone(context,intent)
            PinPlan.EDGE -> PinPlan.sync(context)
            Timers.DAY -> Timers.syncDay(context, true)
            Timers.FINISH -> Timers.finish(context)
            else -> intent.data?.lastPathSegment?.let {
                Timers.syncDay(context)
                Reminders.deliver(context, it)
            }
        }
    }
}
