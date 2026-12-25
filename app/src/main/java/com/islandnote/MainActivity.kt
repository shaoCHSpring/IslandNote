package com.islandnote

import android.Manifest
import android.app.NotificationManager
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.app.Activity
import android.app.AlarmManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.app.AlertDialog
import android.graphics.drawable.GradientDrawable
import android.widget.CheckBox
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.SeekBar
import android.widget.Button
import android.widget.EditText
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/**
 * 灵动便签：自由编辑文字，常驻通知栏 / 灵动岛提醒自己。
 * 无需任何"使用情况访问"权限——内容就是你自己写的文字，功耗比时长统计更低。
 */
class MainActivity : Activity() {

    private lateinit var noteEdit: EditText
    private lateinit var noteCount: TextView
    private lateinit var switchEnable: Switch
    private lateinit var textStatus: TextView
    private lateinit var btnBattery: Button
    private lateinit var btnAutostart: Button
    private lateinit var btnAlarm: Button
    private lateinit var btnNotifSettings: Button

    private var switchGuard = false
    private val handler = Handler(Looper.getMainLooper())

    /** 输入防抖：停止输入 800ms 后把新内容同步到常驻通知 / 灵动岛 */
    private var handlerPending = false
    private val pushRunnable = Runnable {
        handlerPending = false
        if (Prefs.enabled(this@MainActivity) && IslandService.isRunning) {
            try {
                IslandService.start(this@MainActivity)
            } catch (_: Exception) {
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        setContentView(R.layout.activity_main)

        noteEdit = findViewById(R.id.note_edit)
        noteCount = findViewById(R.id.note_count)
        switchEnable = findViewById(R.id.switch_enable)
        textStatus = findViewById(R.id.text_status)
        btnBattery = findViewById(R.id.btn_battery)
        btnAutostart = findViewById(R.id.btn_autostart)
        btnAlarm = findViewById(R.id.btn_alarm)
        btnNotifSettings = findViewById(R.id.btn_notif_settings)

        val page = findViewById<View>(R.id.page)
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            page.setOnApplyWindowInsetsListener { view, insets ->
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or
                    WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                insets
            }
        }
        showDetails(savedInstanceState?.getBoolean("details") == true)
        findViewById<View>(R.id.expand).setOnClickListener {
            showDetails(findViewById<View>(R.id.details).visibility != View.VISIBLE)
        }
        findViewById<View>(R.id.list).setOnClickListener {
            val pos = noteEdit.selectionStart.coerceAtLeast(0)
            insert(if (pos == 0 || noteEdit.text[pos - 1] == '\n') "• " else "\n• ")
        }
        findViewById<View>(R.id.clock).setOnClickListener {
            insert(java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm ")) )
        }
        findViewById<View>(R.id.done).setOnClickListener {
            keyboard(false)
            if (book.checklist() && book.body().isNotBlank()) {
                editingTasks = false
                showEditor()
            }
        }
        bindNotebook()
        if (savedInstanceState == null && intent.getBooleanExtra("open_pinned", false)) openPinned()

        noteEdit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (loading) return
                val t = s?.toString().orEmpty()
                book.save(t)
                renderNote(t)
                notifyChange()
            }
        })

        switchEnable.setOnCheckedChangeListener { _, checked ->
            if (switchGuard) return@setOnCheckedChangeListener
            if (checked && Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                switchGuard = true
                switchEnable.isChecked = false
                switchGuard = false
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
                return@setOnCheckedChangeListener
            }
            book.pin(checked)
            if (checked) {
                try {
                    IslandService.start(this)
                } catch (_: Exception) {
                }
            } else {
                IslandService.stop(this)
            }
            updateStatus()
        }

        btnBattery.setOnClickListener { openBatterySettings() }
        btnAutostart.setOnClickListener { openAutostartSettings() }
        btnAlarm.setOnClickListener {
            if (Build.VERSION.SDK_INT >= 31) {
                try {
                    startActivity(
                        Intent(
                            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse("package:$packageName")
                        )
                    )
                } catch (_: Exception) {
                }
            }
        }
        btnNotifSettings.setOnClickListener {
            try {
                startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                )
            } catch (_: Exception) {
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != 100) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            switchEnable.isChecked = true
        } else {
            showDetails(true)
            Toast.makeText(this, "需允许通知才能常驻，可在通知设置中开启", Toast.LENGTH_LONG).show()
        }
    }

    override fun onResume() {
        super.onResume()
        findViewById<TextView>(R.id.date).text = java.time.LocalDate.now().format(
            java.time.format.DateTimeFormatter.ofPattern("M月d日  EEEE", java.util.Locale.CHINA)
        )
        refreshPin()
        // 已开启但服务被系统回收 → 回来时自动拉起（HyperOS 常杀后台）
        if (Prefs.enabled(this) && !IslandService.isRunning) {
            try {
                IslandService.start(this)
            } catch (_: Exception) {
            }
        }
        updateStatus()
    }

    private lateinit var book: Notebook
    private var loading = false
    private val colors = intArrayOf(0xffe6dfff.toInt(), 0xffd0efdf.toInt(),
        0xffd6eaff.toInt(), 0xffffdfe6.toInt(), 0xffffedc2.toInt(), 0xfffaf9f5.toInt())

    private fun bindNotebook() {
        book = Notebook(this)
        findViewById<Switch>(R.id.history_enabled).apply {
            isChecked = book.historyEnabled
            setOnCheckedChangeListener { _, enabled -> book.historyEnabled = enabled }
        }
        findViewById<View>(R.id.create).setOnClickListener {
            book.create()
            displayNote()
            keyboard(true)
        }
        findViewById<View>(R.id.library).setOnClickListener {
            val ids = book.notes.toList()
            val labels = ids.map { (if (it == book.pinned) "常驻 · " else "") + book.title(it) }
            AlertDialog.Builder(this).setTitle("全部便签").setSingleChoiceItems(
                labels.toTypedArray(), ids.indexOf(book.current)
            ) { dialog, i ->
                dialog.dismiss()
                book.select(ids[i])
                displayNote()
            }.setNegativeButton("取消", null).show()
        }
        findViewById<View>(R.id.more).setOnClickListener { anchor ->
            PopupMenu(this, anchor).apply {
                menu.add("复制为新便签").setOnMenuItemClickListener {
                    val text = book.body()
                    val list = book.checklist()
                    val color = book.color()
                    val size = book.size()
                    book.create()
                    book.style(color, size)
                    book.save(text, list, recordHistory = false)
                    displayNote()
                    true
                }
                menu.add("删除此便签").setOnMenuItemClickListener {
                    AlertDialog.Builder(this@MainActivity).setTitle("删除此便签？")
                        .setMessage((if (book.historyEnabled) "非空内容会保留在历史记录中。"
                            else "历史记录已关闭，删除后无法恢复。") +
                            if (book.isPinned) "同时将关闭常驻通知。" else "")
                        .setNegativeButton("取消", null).setPositiveButton("删除") { _, _ ->
                            val pinned = book.isPinned
                            book.delete()
                            if (pinned) IslandService.stop(this@MainActivity)
                            displayNote()
                        }.show()
                    true
                }
                show()
            }
        }
        findViewById<View>(R.id.history).setOnClickListener { showHistory() }
        findViewById<View>(R.id.style_note).setOnClickListener { showStyle() }
        findViewById<View>(R.id.tasks).setOnClickListener {
            val list = !book.checklist()
            book.save(book.body(), list, recordHistory = false)
            displayNote()
            if (list && book.body().isBlank()) keyboard(true)
            notifyChange()
        }
        findViewById<View>(R.id.edit_tasks).setOnClickListener {
            editingTasks = true
            showEditor()
            noteEdit.setSelection(noteEdit.length())
            keyboard(true)
        }
        displayNote()
    }

    private fun keyboard(open: Boolean) {
        val input = getSystemService(InputMethodManager::class.java)
        if (open) {
            noteEdit.requestFocus()
            noteEdit.post { input.showSoftInput(noteEdit, 0) }
        } else {
            input.hideSoftInputFromWindow(noteEdit.windowToken, 0)
            noteEdit.clearFocus()
        }
    }

    private fun notifyChange() {
        if (!book.isPinned) return
        handler.removeCallbacks(pushRunnable)
        if (book.checklist() && !editingTasks) pushRunnable.run()
        else handlerPending = handler.postDelayed(pushRunnable, 800)
    }

    private var editingTasks = false

    private fun displayNote() {
        keyboard(false)
        loading = true
        noteEdit.setText(book.body())
        noteEdit.setSelection(noteEdit.length())
        loading = false
        editingTasks = book.checklist() && book.body().isBlank()
        showEditor()
        refreshPin()
        updateStatus()
    }

    private fun refreshPin() {
        switchGuard = true
        switchEnable.isChecked = book.isPinned
        switchGuard = false
    }

    private fun showEditor() {
        val list = book.checklist()
        val rows = findViewById<LinearLayout>(R.id.task_rows)
        val checkMode = list && !editingTasks
        findViewById<View>(R.id.paper).background.mutate().setTint(colors[book.color()])
        noteEdit.textSize = book.size().toFloat()
        noteEdit.hint = if (list) "每行一项，点右下角 ✓ 完成" else "今天想记住什么？"
        findViewById<TextView>(R.id.tasks).text = if (list) "☑ 清单" else "☐ 清单"
        findViewById<TextView>(R.id.library).text = "全部便签 (" + book.notes.size + ") ▾"
        rows.visibility = if (checkMode) View.VISIBLE else View.GONE
        findViewById<View>(R.id.edit_tasks).visibility = rows.visibility
        noteEdit.visibility = if (checkMode) View.GONE else View.VISIBLE
        findViewById<View>(R.id.tools).visibility = noteEdit.visibility
        rows.removeAllViews()
        val raw = book.body()
        if (checkMode) {
            val lines = raw.lines().toMutableList()
            lines.forEachIndexed { index, line ->
                if (line.isBlank()) return@forEachIndexed
                val box = CheckBox(rows.context).apply {
                    text = line.removePrefix("☑ ").removePrefix("☐ ").removePrefix("• ")
                    textSize = book.size().toFloat()
                    minHeight = (48 * resources.displayMetrics.density).toInt()
                    setPadding((8 * resources.displayMetrics.density).toInt(), 0, 0, 0)
                    isChecked = line.startsWith("☑ ")
                    isSaveEnabled = false
                    fun decorate(done: Boolean) {
                        paint.isStrikeThruText = done
                        setTextColor(if (done) 0xff655d78.toInt() else 0xff231c38.toInt())
                        invalidate()
                    }
                    decorate(isChecked)
                    setOnCheckedChangeListener { _, done ->
                        decorate(done)
                        val old = lines[index].removePrefix("☑ ").removePrefix("☐ ")
                        lines[index] = if (done) "☑ $old" else old
                        val newText = lines.joinToString("\n")
                        book.save(newText, true, recordHistory = false)
                        loading = true
                        noteEdit.setText(newText)
                        loading = false
                        renderNote(newText)
                        notifyChange()
                    }
                }
                rows.addView(box, LinearLayout.LayoutParams(-1, -2))
            }
        }
        renderNote(raw)
    }

    private fun showHistory() {
        val entries = book.history()
        val items = (entries.length() - 1 downTo 0).map { entries.getJSONObject(it) }
        val dialog = AlertDialog.Builder(this).setTitle(if (book.historyEnabled) "历史记录 · " + items.size + "/10" else "历史记录 · 已暂停").setNegativeButton("关闭", null)
        if (items.isEmpty()) {
            dialog.setMessage(if (book.historyEnabled) "每条便签 5 分钟内最多记录一次编辑前的内容。删除时单独保留，共保留最近 10 条。"
                else "已暂停记录。可在「便签与通知设置」中重新开启。").show()
            return
        }
        val format = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA)
        val labels = items.map {
            format.format(java.util.Date(it.getLong("time"))) +
                (if (it.getBoolean("deleted")) " · 已删除" else " · 编辑前") +
                "\n" + it.getString("body").trim().replace('\n', ' ').take(42)
        }
        dialog.setItems(labels.toTypedArray()) { _, index ->
            val entry = items[index]
            AlertDialog.Builder(this).setTitle("历史版本").setMessage(entry.getString("body"))
                .setNegativeButton("取消", null).setPositiveButton("恢复为新便签") { _, _ ->
                    book.create(entry)
                    displayNote()
                }.show()
        }.setNeutralButton("清空历史") { _, _ ->
            AlertDialog.Builder(this).setMessage("永久清空所有历史记录？现有便签会保留。")
                .setNegativeButton("取消", null).setPositiveButton("清空") { _, _ -> book.clearHistory() }.show()
        }.show()
    }

    private fun showStyle() {
        val density = resources.displayMetrics.density
        fun dp(n: Int) = (density * n).toInt()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }
        var color = book.color()
        val sample = TextView(this).apply {
            text = book.title(book.current)
            maxLines = 2
            setPadding(dp(16), dp(18), dp(16), dp(18))
            setTextColor(0xff231c38.toInt())
        }
        panel.addView(sample)
        val palette = LinearLayout(this)
        val strip = HorizontalScrollView(this)
        strip.addView(palette)
        panel.addView(strip)
        val sizeLabel = TextView(this)
        panel.addView(sizeLabel)
        val slider = SeekBar(this).apply { max = 14; progress = book.size() - 14 }
        panel.addView(slider)
        fun preview() {
            sample.background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(this@MainActivity.colors[color])
            }
            sample.textSize = (slider.progress + 14).toFloat()
            sizeLabel.text = "字号   " + (slider.progress + 14) + " sp"
            for (i in colors.indices) (palette.getChildAt(i) as TextView).text = if (i == color) "✓" else ""
        }
        val names = listOf("薰衣紫", "薄荷绿", "天空蓝", "樱花粉", "杏仁黄", "米白")
        colors.forEachIndexed { i, tint ->
            val dot = TextView(this).apply {
                contentDescription = names[i]
                gravity = android.view.Gravity.CENTER
                textSize = 19f
                setTextColor(0xff312945.toInt())
                background = android.graphics.drawable.InsetDrawable(GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(tint)
                }, dp(7))
                isFocusable = true
                setOnClickListener { color = i; preview() }
            }
            palette.addView(dot, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, user: Boolean) = preview()
            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {}
        })
        preview()
        AlertDialog.Builder(this).setTitle("便签样式").setView(ScrollView(this).apply { addView(panel) })
            .setNegativeButton("取消", null).setPositiveButton("应用") { _, _ ->
                book.style(color, slider.progress + 14)
                showEditor()
            }.show()
    }

    override fun onPause() {
        handler.removeCallbacks(pushRunnable)
        if (handlerPending) pushRunnable.run()
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("open_pinned", false)) openPinned()
    }

    private fun openPinned() {
        book.pinned?.let {
            if (it != book.current) {
                book.select(it)
                displayNote()
            }
        }
    }

    private fun insert(value: String) {
        val start = noteEdit.selectionStart.coerceAtLeast(0)
        val end = noteEdit.selectionEnd.coerceAtLeast(0)
        noteEdit.requestFocus()
        noteEdit.text.replace(minOf(start, end), maxOf(start, end), value)
        noteEdit.setSelection(minOf(start, end) + value.length)
        noteEdit.post { getSystemService(InputMethodManager::class.java).showSoftInput(noteEdit, 0) }
    }

    private fun renderNote(value: String) {
        noteCount.text = "${value.codePointCount(0, value.length)} 字"
        val text = book.payload(value).trim()
        if (book.checklist() && text.isNotEmpty()) noteCount.text = text.substringBefore('\n').substringAfterLast(' ') + " 完成"
        findViewById<TextView>(R.id.preview_title).text =
            text.substringBefore('\n').trim().ifBlank { "灵动便签" }
        val body = text.substringAfter('\n', "").trim()
        findViewById<TextView>(R.id.preview_body).text = when {
            text.isEmpty() -> "输入后，第一行会显示为标题"
            body.isNotEmpty() -> body
            else -> "点击查看便签"
        }
    }

    private fun showDetails(open: Boolean) {
        findViewById<View>(R.id.details).visibility = if (open) View.VISIBLE else View.GONE
        findViewById<View>(R.id.arrow).rotation = if (open) 180f else 0f
        findViewById<View>(R.id.expand).contentDescription =
            if (open) "收起便签与通知设置" else "展开便签与通知设置"
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("details", findViewById<View>(R.id.details).visibility == View.VISIBLE)
        super.onSaveInstanceState(outState)
    }

    private fun updateStatus() {
        val enabled = Prefs.enabled(this)
        val nm = getSystemService(NotificationManager::class.java)
        val blocked = !nm.areNotificationsEnabled() ||
            nm.getNotificationChannel(IslandService.CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE
        textStatus.text = when {
            !enabled && blocked && Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ->
                "首次开启需允许通知"
            blocked -> "系统通知已关闭，请在下方设置中允许"
            !enabled -> "开启后，在通知栏查看便签"
            !book.isPinned -> "其他便签已常驻，开启后替换"
            else -> "已开启 · 编辑后自动更新"
        }
        val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val exactOk = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        val mode = if (exactOk) "常驻时每 15 分钟检查服务状态" else "后台检查由系统安排，可能延迟"
        findViewById<TextView>(R.id.diagnostics).text = mode
        fun badge(id: Int, active: Boolean, label: String) {
            findViewById<TextView>(id).apply {
                text = label
                isActivated = active
                setTextColor(if (active) 0xFFD7C9FF.toInt() else 0xFFC1BFCE.toInt())
            }
        }
        val protocol = XiaomiIsland.focusProtocol(this)
        val focus = protocol >= 3 && XiaomiIsland.hasFocusPermission(this)
        badge(R.id.focus_status, focus, when {
            focus -> "已授权"
            protocol >= 3 -> "未授权"
            protocol > 0 -> "仅焦点通知"
            else -> "未检测到"
        })
        val live = !blocked && XiaomiIsland.canPostPromoted(this)
        badge(R.id.live_status, live, when {
            live -> "可用"
            Build.VERSION.SDK_INT < 36 -> "需 Android 16"
            blocked -> "通知未开启"
            else -> "暂不可用"
        })
        val exempt = isBatteryWhitelisted()
        btnBattery.text = if (exempt) "已允许后台运行" else "解除电池优化限制"
        btnBattery.isEnabled = !exempt
        btnBattery.alpha = if (exempt) 0.65f else 1f
        btnAlarm.visibility = if (enabled && !exactOk) View.VISIBLE else View.GONE
        btnAutostart.visibility = if (isMiui()) View.VISIBLE else View.GONE
    }

    private fun isBatteryWhitelisted(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun openBatterySettings() {
        try {
            startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (e: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
            }
        }
    }

    /** MIUI / HyperOS 自启动管理页跳转 */
    private fun openAutostartSettings() {
        var opened = false
        try {
            startActivity(
                Intent().setComponent(
                    ComponentName(
                        "com.miui.securitycenter",
                        "com.miui.permcenter.autostart.AutoStartManagementActivity"
                    )
                )
            )
            opened = true
        } catch (_: Exception) {
        }
        if (!opened) {
            try {
                startActivity(
                    Intent("miui.intent.action.OP_AUTO_START").addCategory(Intent.CATEGORY_DEFAULT)
                )
                opened = true
            } catch (_: Exception) {
            }
        }
        if (!opened) openAppDetails()
    }

    private fun openAppDetails() {
        try {
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (_: Exception) {
        }
    }

    /** MIUI / HyperOS 检测：先看厂商，再读系统属性兜底 */
    private fun isMiui(): Boolean {
        val mfr = Build.MANUFACTURER.lowercase()
        if (mfr.contains("xiaomi") || mfr.contains("redmi")) return true
        return try {
            val c = Class.forName("android.os.SystemProperties")
            val get = c.getMethod("get", String::class.java, String::class.java)
            (get.invoke(null, "ro.miui.ui.version.name", "") as String).isNotBlank()
        } catch (e: Exception) {
            false
        }
    }
}
