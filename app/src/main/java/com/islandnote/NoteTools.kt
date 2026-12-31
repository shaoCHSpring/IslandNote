package com.islandnote

import android.Manifest
import android.app.*
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.text.InputFilter
import android.view.View
import android.widget.*
import java.time.LocalDate

class NoteTools(private val a: Activity, private val book: Notebook, private val refresh: () -> Unit) {
    private val clock = a.findViewById<Chronometer>(R.id.focus_clock)
    private var pending: (() -> Unit)? = null
    private fun message(text: String) = Toast.makeText(a, text, Toast.LENGTH_LONG).show()

    init {
        a.findViewById<View>(R.id.countdown).setOnClickListener { Deadlines.choose(a,book,refresh) }
        clock.setOnClickListener { focusMenu() }
        clock.setOnChronometerTickListener {
            if (Timers.end(a) > 0 && Timers.remaining(a) <= 0) {
                it.stop()
                Timers.finish(a)
                render()
            }
        }
    }

    private val counter=a.findViewById<TextView>(R.id.countdown)
    private val tick=object:Runnable{
        override fun run(){
            val end=Deadlines.time(a,book.current)
            if(end==0L)return
            counter.text=Deadlines.clock(end)
            if(end>System.currentTimeMillis())counter.postDelayed(this,500)
        }
    }
    fun stopClock(){clock.stop();counter.removeCallbacks(tick)}
    fun render() {
        a.findViewById<TextView>(R.id.countdown).apply {
            text = book.days().ifEmpty { "倒计时" }
            isActivated = book.until >= 0
        }
        counter.removeCallbacks(tick);tick.run()
        clock.stop()
        val left = Timers.remaining(a)
        clock.isActivated = left > 0
        if (Timers.end(a) > 0 && left > 0) {
            clock.format = Timers.title(a) + "  %s"
            clock.isCountDown = true
            clock.base = SystemClock.elapsedRealtime() + left
            clock.start()
        } else {
            clock.text = if (left > 0) "暂停  " + Timers.clock(left) else "番茄钟"
        }
    }

    fun chip() {
        val input = EditText(a).apply {
            setSingleLine()
            hint = "例如：今日计划"
            filters = arrayOf(InputFilter.LengthFilter(16))
            setText(book.island)
            setSelection(length())
        }
        AlertDialog.Builder(a).setTitle("自定义岛上文字")
            .setMessage("仅用于这条便签。留空恢复默认，建议不超过 6 个字。实际长度与展示由系统决定。")
            .setView(android.widget.FrameLayout(a).apply {
                setPadding(a.dp(22),a.dp(6),a.dp(22),a.dp(6))
                addView(input,-1,-2)
            }).setNegativeButton("取消", null)
            .setPositiveButton("保存") { _, _ ->
                book.island = input.text.toString()
                refresh()
            }.show()
    }

    fun reset() {
        val enabled = book.daily
        AlertDialog.Builder(a).setTitle("每日重置清单")
            .setMessage(if (enabled) "关闭后保留当前勾选状态。" else
                "从明天起，每天零点重置本清单的勾选状态，保留文字。若系统延迟执行，打开应用时会补做。")
            .setNegativeButton("取消", null)
            .setPositiveButton(if (enabled) "关闭重置" else "开启重置") { _, _ ->
                book.daily = !enabled
                Timers.syncDay(a)
                refresh()
            }.show()
    }

    fun preview() {
        if (book.body().isBlank()) {
            message("先写下正文，可使用 # 标题、**加粗**、> 引用、- 列表")
            return
        }
        val pad = (20 * a.resources.displayMetrics.density).toInt()
        val text = TextView(a).apply {
            text = Formatting.render(book.body())
            setTextColor(a.getColor(R.color.ink))
            setTextIsSelectable(true)
            setPadding(pad, pad, pad, pad)
            setLineSpacing(5f, 1.1f)
            textSize = book.size().toFloat()
        }
        AlertDialog.Builder(a).setTitle("Markdown 预览")
            .setView(ScrollView(a).apply { addView(text) })
            .setNegativeButton("返回编辑", null)
            .setPositiveButton(if (book.markdown) "关闭格式" else "应用到通知和图片") { _, _ ->
                book.markdown = !book.markdown
                refresh()
            }.show()
    }

    fun chooseRepeat(onChoice: (Int) -> Unit) {
        AlertDialog.Builder(a).setTitle("重复提醒")
            .setItems(arrayOf("每天", "每周", "周一至周五", "自定义间隔")) { _, index ->
                if (index == 3) number("每隔多少天提醒", 2, 365, onChoice)
                else onChoice(intArrayOf(1, 7, -1)[index])
            }.show()
    }

    private fun number(title: String, value: Int, max: Int, chosen: (Int) -> Unit) {
        val input = NumberPicker(a).apply {
            minValue = 1
            maxValue = max
            this.value = value
            wrapSelectorWheel = false
        }
        AlertDialog.Builder(a).setTitle(title).setView(input)
            .setPositiveButton("确定") { _, _ -> input.clearFocus(); chosen(input.value) }
            .setNegativeButton("取消", null).show()
    }

    fun permissionResult(ok: Boolean) {
        val block = pending
        pending = null
        if (ok && block != null) block() else message("请允许通知后再启动番茄钟")
    }

    private fun start(ms: Long, rest: Boolean) {
        if (Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) {
            pending = { start(ms, rest) }
            a.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 103)
            return
        }
        val nm = a.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled() || listOf("focus_clock", Reminders.CHANNEL).any {
                nm.getNotificationChannel(it)?.importance == NotificationManager.IMPORTANCE_NONE }) {
            message("请先允许番茄钟和定时提醒通知")
            return
        }
        Timers.start(a, ms, rest)
        render()
        if (!Reminders.exact(a)) message("未授权精确闹钟，后台结束提醒可能延迟")
    }

    fun focusMenu() {
        Timers.finish(a)
        val left = Timers.remaining(a)
        if (left == 0L) {
            AlertDialog.Builder(a).setTitle("番茄钟")
                .setItems(arrayOf("专注 25 分钟", "休息 5 分钟", "长休息 15 分钟", "自定义专注时长")) { _, i ->
                    if (i == 3) number("专注分钟数", 25, 180) { start(it * 60000L, false) }
                    else start(longArrayOf(25, 5, 15)[i] * 60000L, i != 0)
                }.show()
        } else {
            val paused = Timers.paused(a) > 0
            AlertDialog.Builder(a).setTitle(Timers.title(a) + if (paused) "已暂停 · " + Timers.clock(left) else "计时中")
                .setNegativeButton("返回", null)
                .setPositiveButton(if (paused) "继续" else "暂停") { _, _ ->
                    if (paused) start(left, Timers.isBreak(a)) else Timers.pause(a)
                    render()
                }.setNeutralButton("结束") { _, _ -> Timers.stop(a); render() }.show()
        }
    }
}
