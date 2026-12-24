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
    private val pushRunnable = Runnable {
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
            getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(noteEdit.windowToken, 0)
            noteEdit.clearFocus()
        }
        noteEdit.setText(Prefs.text(this))
        noteEdit.setSelection(noteEdit.length())
        renderNote(noteEdit.text.toString())

        noteEdit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val t = s?.toString() ?: ""
                Prefs.setText(this@MainActivity, t)
                renderNote(t)
                handler.removeCallbacks(pushRunnable)
                if (Prefs.enabled(this@MainActivity)) handler.postDelayed(pushRunnable, 800)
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
            Prefs.setEnabled(this, checked)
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
        switchGuard = true
        switchEnable.isChecked = Prefs.enabled(this)
        switchGuard = false
        // 已开启但服务被系统回收 → 回来时自动拉起（HyperOS 常杀后台）
        if (Prefs.enabled(this) && !IslandService.isRunning) {
            try {
                IslandService.start(this)
            } catch (_: Exception) {
            }
        }
        updateStatus()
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
        val text = value.trim()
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
            if (open) "收起通知与后台设置" else "展开通知与后台设置"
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
