package com.islandnote

import android.app.*
import android.content.*
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.EditText
import android.widget.Toast

private const val INPUT = "append"

fun Notification.Builder.noteActions(c: Context): Notification.Builder {
    val book = Notebook(c)
    val id = book.pinned ?: return this
    if (!book.targetPinned(id)) return this
    val canSwitch = book.notes.any { it != id && book.body(it).isNotBlank() }
    val hasTask = book.firstTask() != null
    fun shortcut(name: String, label: String) {
        val pi = PendingIntent.getBroadcast(c, 33,
            Intent(c, AppendReceiver::class.java).setAction(name).setData(Uri.parse("islandnote://action/$id")),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val button = Notification.Action.Builder(null, label, pi)
        if (Build.VERSION.SDK_INT >= 31) button.setAuthenticationRequired(true)
        addAction(button.build())
    }
    val data = Uri.parse("islandnote://quick/$id")
    val edit = PendingIntent.getActivity(c, 31, Intent(c, QuickEditActivity::class.java).setData(data),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    val append = PendingIntent.getBroadcast(c, 32, Intent(c, AppendReceiver::class.java).setData(data),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
    val input = RemoteInput.Builder(INPUT).setLabel("追加一行").build()
    val action = Notification.Action.Builder(null, "追加", append).addRemoteInput(input)
    if (Build.VERSION.SDK_INT >= 31) action.setAuthenticationRequired(true)
    if (hasTask) shortcut("complete", "完成下一项")
    if(c.store().getString("undoOwner",null)==id && book.checklist()){
        shortcut("undoComplete","撤销完成")
        if(!hasTask && canSwitch)shortcut("next","下一条")
    }else if (canSwitch) {
        if (!hasTask) shortcut("previous", "上一条")
        shortcut("next", "下一条")
    } else addAction(action.build())
    addAction(Notification.Action.Builder(null, "快速编辑", edit).build())
    return this
}

class AppendReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (context.getSystemService(KeyguardManager::class.java).isDeviceLocked) return
        Timers.syncDay(context)
        val book = Notebook(context)
        val id = intent.data?.lastPathSegment ?: return
        if (!book.targetPinned(id)) return
        when (intent.action) {
            "previous" -> book.switchPin(-1)
            "next" -> book.switchPin(1)
            "complete" -> {
                val old=book.body()
                book.completeNext()
                if(old!=book.body())context.store().edit().putString("undoOwner",id).putString("undoBody",old).apply()
            }
            "undoComplete" -> {
                val db=context.store()
                if(db.getString("undoOwner",null)==id && book.checklist()){
                    val old=db.getString("undoBody",null)?:return
                    book.save(old,true,recordHistory=false)
                }
            }
            else -> {
                val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(INPUT)?.toString()?.trim()
                if (text.isNullOrBlank()) return
                val old = book.body()
                book.save(old + (if (old.isEmpty() || old.endsWith('\n')) "" else "\n") + text)
            }
        }
        runCatching { IslandService.start(context) }
    }
}

class QuickEditActivity : Activity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        Appearance.configure(this, base)
    }
    private lateinit var original: String
    private lateinit var field: EditText
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Appearance.applyPalette(this)
        val id = intent.data?.lastPathSegment ?: return finish()
        val book = Notebook(this)
        if (!book.targetPinned(id)) return finish()
        original = state?.getString("original") ?: book.body()
        field = EditText(this).apply {
            setText(state?.getString("draft") ?: original)
            minLines = 3
            maxLines = 9
            hint = "输入便签内容"
            setSelection(length())
        }
        val padding = (20 * resources.displayMetrics.density).toInt()
        val panel = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(padding, 0, padding, 0)
            addView(field)
        }
        val shortcuts = android.widget.LinearLayout(this)
        fun option(label: String, run: (Notebook) -> Unit) {
            shortcuts.addView(android.widget.Button(this).apply {
                text = label
                textSize = 13f
                minWidth = 0
                setPadding(0, 0, 0, 0)
                setOnClickListener {
                    if (field.text.toString() != original) {
                        Toast.makeText(context, "请先保存修改", Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    val latest = Notebook(context)
                    if (latest.targetPinned(id) && latest.body() == original) {
                        run(latest)
                        IslandService.start(context)
                    }
                    finish()
                }
            }, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
        }
        if (book.notes.any { it != id && book.body(it).isNotBlank() }) {
            option("上一条") { it.switchPin(-1) }
            option("下一条") { it.switchPin(1) }
        }
        if (book.firstTask() != null) option("完成下一项") { it.completeNext() }
        if (shortcuts.childCount > 0) panel.addView(shortcuts)
        val dialog = AlertDialog.Builder(this).setTitle(if (book.checklist()) "快速编辑 · 每行一项" else "快速编辑")
            .setNeutralButton("末尾换行", null)
            .setView(panel).setNegativeButton("取消", null).setPositiveButton("保存") { _, _ ->
                val latest = Notebook(this)
                val draft = field.text.toString()
                if (!latest.targetPinned(id) || latest.body() != original) {
                    latest.create()
                    latest.save(draft)
                    Toast.makeText(this, "原便签已变化，草稿已另存为新便签", Toast.LENGTH_LONG).show()
                } else {
                    latest.save(draft)
                    IslandService.start(this)
                }
            }.setOnDismissListener { finish() }.show()
        dialog.window?.setBackgroundDrawable(getDrawable(R.drawable.bg_panel))
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            if (field.length() > 0 && !field.text.endsWith('\n')) field.append("\n")
            field.setSelection(field.length())
            field.requestFocus()
            getSystemService(android.view.inputmethod.InputMethodManager::class.java).showSoftInput(field, 0)
        }
        field.requestFocus()
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (::field.isInitialized) {
            outState.putString("original", original)
            outState.putString("draft", field.text.toString())
        }
        super.onSaveInstanceState(outState)
    }
}

class NoteTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }
    private fun refresh() {
        val active = Prefs.enabled(this)
        qsTile?.apply {
            label = "灵动便签"
            state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            if (Build.VERSION.SDK_INT >= 29) subtitle = if (active) "常驻中" else "已关闭"
            updateTile()
        }
    }
    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun { toggle() } else toggle()
    }
    private fun toggle() {
        val book = Notebook(this)
        val enable = !Prefs.enabled(this)
        val nm = getSystemService(NotificationManager::class.java)
        if (enable && (!nm.areNotificationsEnabled() ||
            nm.getNotificationChannel(IslandService.CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE)) {
            Toast.makeText(this, "请先在灵动便签中允许通知", Toast.LENGTH_LONG).show()
            return
        }
        if (enable) book.targetLastPinned()
        book.pin(enable)
        if (enable) {
            try {
                IslandService.start(this)
            } catch (_: Exception) {
                book.pin(false)
                Toast.makeText(this, "请打开灵动便签开启常驻", Toast.LENGTH_LONG).show()
            }
        } else IslandService.stop(this)
        refresh()
    }
}
