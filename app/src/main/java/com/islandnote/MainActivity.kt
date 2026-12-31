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

    var pendingExport: android.graphics.Bitmap? = null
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

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        Appearance.configure(this, base)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Appearance.applyPalette(this)
        if (savedInstanceState == null) {CollectionTools.expire(this);Paper.clean(this)}
        pickingFor = savedInstanceState?.getString("pickingFor")
        pendingColor = savedInstanceState?.getInt("pendingColor") ?: 0
        pendingSize = savedInstanceState?.getInt("pendingSize", 19) ?: 19
        CrashLog.install(this)
        setContentView(R.layout.activity_main)
        Personal.layout(this)
        MemoWidget.later(this)
        findViewById<View>(R.id.pin_plan).setOnClickListener{pinOptions()}
        findViewById<View>(R.id.insights).setOnClickListener{Insights.show(this,book){displayNote()}}
        findViewById<View>(R.id.personal).setOnClickListener{Personal.show(this)}
        findViewById<View>(R.id.documents).setOnClickListener{Documents.menu(this,book)}
        for (id in listOf(R.id.appearance, R.id.appearance_shortcut)) {
            findViewById<View>(id).setOnClickListener { keyboard(false); Appearance.show(this) }
        }

        noteEdit = findViewById(R.id.note_edit)
        noteCount = findViewById(R.id.note_count)
        switchEnable = findViewById(R.id.switch_enable)
        textStatus = findViewById(R.id.text_status)
        btnBattery = findViewById(R.id.btn_battery)
        btnAutostart = findViewById(R.id.btn_autostart)
        btnAlarm = findViewById(R.id.btn_alarm)
        btnNotifSettings = findViewById(R.id.btn_notif_settings)

        val page = findViewById<ScrollView>(R.id.page)
        val paper = findViewById<View>(R.id.paper)
        // Reveal the toolbar on compact screens without scrolling a long note past its cursor.
        fun revealEditor() {
            page.post {
                val space = page.height - page.paddingTop - page.paddingBottom
                if (noteEdit.hasFocus() && paper.height <= space) {
                    val shift = paper.bottom - page.scrollY - space
                    if (shift > 0) page.scrollBy(0, shift)
                }
            }
        }
        page.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top < oldBottom - oldTop) revealEditor()
        }
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            page.setOnApplyWindowInsetsListener { view, insets ->
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or
                    WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                val opening = safe.bottom > view.paddingBottom && insets.isVisible(WindowInsets.Type.ime())
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                if (opening) revealEditor()
                insets
            }
        }
        showPreview(savedInstanceState?.getBoolean("preview") == true)
        findViewById<View>(R.id.toggle_preview).setOnClickListener {
            showPreview(findViewById<View>(R.id.preview_panel).visibility != View.VISIBLE)
        }
        findViewById<View>(R.id.expand).setOnClickListener {
            settingsPage()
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
            if(expanded){fullscreen(false);return@setOnClickListener}
            if (book.checklist() && book.body().isNotBlank()) {
                editingTasks = false
                showEditor()
            }
        }
        val fresh=!preferences.contains("order")
        bindNotebook()
        desk=Desk(this,book,{displayNote()},{quickNew(it)},{tools.focusMenu()})
        desk.editor.addOnLayoutChangeListener{_,_,_,_,_,_,_,_,_->resizeEditor()}
        if(savedInstanceState?.getBoolean("expanded")==true)desk.editor.post{fullscreen(true)}
        val home=savedInstanceState?.getInt("desk",-1)?:-1
        if(savedInstanceState?.getBoolean("details")==true)desk.settings() else if(home<0)desk.edit()else desk.show(home)
        if(savedInstanceState==null){
            openFromNotification(intent)
            if(fresh && intent.action==Intent.ACTION_MAIN)Extras.guide(this)
            val motion=preferences.getInt("intro",1)
            if(motion>0 && preferences.getBoolean("motion",true) && android.animation.ValueAnimator.areAnimatorsEnabled()){
                val view=if(home<0)desk.editor else desk.scroll
                view.alpha=.15f
                if(motion==2)view.translationY=dp(24).toFloat()
                if(motion==3){view.scaleX=.94f;view.scaleY=.94f}
                view.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(280).start()
            }
        }

        noteEdit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
                if (!loading) trail.record(editorState(), b + c == 1)
            }
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                paper.invalidate()
                if (loading) return
                val t = s?.toString().orEmpty()
                val changedAvailability = t.isBlank() != book.body().isBlank()
                book.save(t)
                renderNote(t)
                if (changedAvailability && !book.isPinned) Timers.refreshNote(this@MainActivity)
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
        if (requestCode == NoteImage.REQUEST) {
            val image = pendingExport
            pendingExport = null
            if (grantResults.firstOrNull() != PackageManager.PERMISSION_GRANTED) message("未允许保存到相册")
            else if (image != null) NoteImage.save(this, image) else message("请重新导出图片")
            return
        }
        if (requestCode == 103) {
            tools.permissionResult(grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED)
            return
        }
        if (requestCode == 101) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED && requestedId == book.current)
                schedule(requestedTime, requestedInterval)
            else message("未设置提醒，请允许通知后重试")
            return
        }
        if (requestCode != 100) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            switchEnable.isChecked = true
        } else {
            settingsPage()
            Toast.makeText(this, "需允许通知才能常驻，可在通知设置中开启", Toast.LENGTH_LONG).show()
        }
    }

    override fun onResume() {
        super.onResume()
        val previousPin=book.pinned
        if (Prefs.enabled(this) && !PinPlan.check(this)) IslandService.stop(this)
        else if(previousPin!=book.pinned)Timers.refreshNote(this)
        Timers.syncDay(this)
        Timers.finish(this)
        tools.render()
        if (book.body() != noteEdit.text.toString())syncEditor() else renderNote(book.body())
        if(desk.scroll.visibility==View.VISIBLE)desk.show(desk.tab,true)
        refreshReminder()
        refreshDate()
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

    private var expanded=false
    private val hidden=mutableMapOf<View,Int>()
    private var normalHeight=0
    private fun resizeEditor(){
        if(expanded)noteEdit.minHeight=maxOf(dp(160),desk.editor.height-desk.editor.paddingBottom-dp(160))
    }
    private fun fullscreen(on:Boolean){
        if(expanded==on)return
        expanded=on
        val paper=findViewById<View>(R.id.paper)
        val group=paper.parent as LinearLayout
        val more=findViewById<android.widget.ImageButton>(R.id.more)
        more.setImageResource(if(on)R.drawable.ic_return_home else R.drawable.ic_more_dots)
        more.contentDescription=if(on)"退出全屏" else "更多便签操作"
        if(on){
            normalHeight=noteEdit.minHeight
            for(i in 0 until group.childCount){
                val child=group.getChildAt(i)
                if(child!==paper){hidden[child]=child.visibility;child.visibility=View.GONE}
            }
            editingTasks=book.checklist()
            showEditor()
            resizeEditor()
            keyboard(true)
        }else{
            keyboard(false)
            hidden.forEach{(child,state)->child.visibility=state}
            hidden.clear()
            noteEdit.minHeight=normalHeight
            editingTasks=book.checklist() && book.body().isBlank()
            showEditor()
            desk.editor.scrollTo(0,0)
        }
    }
    private lateinit var desk:Desk
    fun settingsPage(){
        keyboard(false)
        desk.settings()
    }
    @Deprecated("Activity back")
    override fun onBackPressed(){
        when{
            expanded->fullscreen(false)
            desk.preferences.visibility==View.VISIBLE->desk.edit()
            desk.scroll.visibility!=View.VISIBLE->super.onBackPressed()
            desk.batching->desk.show()
            else->desk.edit()
        }
    }
    private lateinit var book: Notebook
    private lateinit var pictures:Pictures
    private fun templates()=Organize.templates(this,book){displayNote()}
    private fun quickNew(list:Boolean){
        book.create()
        if(list)book.save("",true)
        displayNote()
        keyboard(true)
    }
    private lateinit var tools: NoteTools
    private val trail = EditTrail()
    private fun editorState() = EditTrail.State(book.body(), book.checklist(), noteEdit.selectionStart)

    private fun moveEdit(redo: Boolean) {
        val state = trail.move(redo, editorState()) ?: return
        loading = true
        try {
            book.save(state.text, state.list, recordHistory = false)
            noteEdit.setText(state.text)
            noteEdit.setSelection(state.cursor.coerceIn(0, state.text.length))
        } finally { loading = false }
        showEditor()
        if (book.isPinned) notifyChange() else Timers.refreshNote(this)
    }
    private var loading = false
    private val colors = intArrayOf(0xffe6dfff.toInt(), 0xffd0efdf.toInt(),
        0xffd6eaff.toInt(), 0xffffdfe6.toInt(), 0xffffedc2.toInt(), 0xfffaf9f5.toInt())

    fun pinOptions()=PinPlan.menu(this,book){refreshPin();updateStatus()}
    private fun bindNotebook() {
        book = Notebook(this)
        pictures=Pictures(this,book){s->
            val old=book.body()
            noteEdit.setSelection(noteEdit.length())
            noteEdit.append((if(old.isEmpty() || old.endsWith('\n'))"" else "\n")+s)
            showEditor()
        }
        findViewById<View>(R.id.templates).setOnClickListener{templates()}
        findViewById<View>(R.id.insert_picture).setOnClickListener{pictures.pick()}
        findViewById<View>(R.id.add_widget).setOnClickListener{
            val manager=android.appwidget.AppWidgetManager.getInstance(this)
            if(!runCatching{manager.isRequestPinAppWidgetSupported && manager.requestPinAppWidget(
                android.content.ComponentName(this,MemoWidget::class.java),null,null)}.getOrDefault(false))
                tip("请长按桌面空白处，选择小组件并添加灵动便签")
        }
        findViewById<View>(R.id.float_memo).setOnClickListener{FloatMemo.show(this)}
        tools = NoteTools(this, book) {
            MemoWidget.later(this)
            showEditor()
            tools.render()
            if (book.isPinned) Timers.refreshNote(this)
        }
        findViewById<View>(R.id.undo).setOnClickListener { moveEdit(false) }
        findViewById<View>(R.id.redo).setOnClickListener { moveEdit(true) }
        findViewById<View>(R.id.add_tile).setOnClickListener { addTile() }
        findViewById<View>(R.id.reminder_status).setOnClickListener { reminderMenu() }
        findViewById<Switch>(R.id.history_enabled).apply {
            isChecked = book.historyEnabled
            setOnCheckedChangeListener { _, enabled -> book.historyEnabled = enabled }
        }
        findViewById<View>(R.id.create).setOnClickListener {
            book.create()
            displayNote()
            keyboard(true)
        }
        findViewById<View>(R.id.open_desk).setOnClickListener { keyboard(false);desk.show(3) }
        findViewById<View>(R.id.library).setOnClickListener {
            keyboard(false)
            desk.openCards()
        }
        findViewById<View>(R.id.remind).setOnClickListener {
            keyboard(false)
            reminderMenu()
        }
        findViewById<View>(R.id.export_image).setOnClickListener {
            keyboard(false)
            NoteImage.preview(this, book, colors[book.color()])
        }
        findViewById<View>(R.id.more).setOnClickListener { anchor ->
            if(expanded){fullscreen(false);return@setOnClickListener}
            PopupMenu(this, anchor).apply {
                menu.add("全屏编辑").setOnMenuItemClickListener{fullscreen(true);true}
                menu.add("手写便签").setOnMenuItemClickListener{Sketch(this@MainActivity).show(book){showEditor()};true}
                menu.add("关联便签").setOnMenuItemClickListener{Extras.links(this@MainActivity,book){displayNote()};true}
                menu.add(if(book.flag("important"))"取消重要标记" else "标为重要").setOnMenuItemClickListener{
                    book.toggle("important");showEditor();if(preferences.getBoolean("priority",false))PinPlan.sync(this@MainActivity) else notifyChange();true
                }
                menu.add("文件夹与标签").setOnMenuItemClickListener{Organize.edit(this@MainActivity,book){showEditor()};true}
                menu.add("添加图片 · 离线识别").setOnMenuItemClickListener{pictures.pick();true}
                menu.add("悬浮速记").setOnMenuItemClickListener{FloatMemo.show(this@MainActivity);true}
                menu.add(if(book.flag("top")) "取消置顶" else "置顶").setOnMenuItemClickListener { book.toggle("top");showEditor();true }
                menu.add(if(book.flag("star")) "取消收藏" else "收藏").setOnMenuItemClickListener { book.toggle("star");showEditor();true }
                menu.add("灵动岛与常驻").setOnMenuItemClickListener { pinOptions();true }
                menu.add("自定义岛上文字").setOnMenuItemClickListener { tools.chip(); true }
                if (book.checklist()) {
                    menu.add(if (book.daily) "每日重置 · 已开启" else "每日重置清单")
                        .setOnMenuItemClickListener { tools.reset(); true }
                    if (trail.canUndo) menu.add("撤销").setOnMenuItemClickListener { moveEdit(false); true }
                    if (trail.canRedo) menu.add("重做").setOnMenuItemClickListener { moveEdit(true); true }
                } else {
                    menu.add(if (book.markdown) "Markdown · 已开启" else "Markdown 预览")
                        .setOnMenuItemClickListener { tools.preview(); true }
                }
                menu.add("复制为新便签").setOnMenuItemClickListener {
                    val text = book.body()
                    val list = book.checklist()
                    val color = book.color()
                    val size = book.size()
                    val paper = book.paper()
                    val photo = book.photo()
                    val markdown = book.markdown
                    val oldId=book.current
                    book.create()
                    for(k in listOf("images","folder","tags"))preferences.edit().putString("$k."+book.current,Organize.meta(this@MainActivity,oldId,k)).apply()
                    book.markdown = markdown
                    book.style(color, size, paper, photo)
                    book.save(text, list, recordHistory = false)
                    Timers.refreshNote(this@MainActivity)
                    displayNote()
                    true
                }
                menu.add("删除此便签").setOnMenuItemClickListener {
                    AlertDialog.Builder(this@MainActivity).setTitle("删除此便签？")
                        .setMessage("移入回收站，保留 30 天。提醒和关联将移除。" +
                            if (book.isPinned) "同时将关闭常驻通知。" else "")
                        .setNegativeButton("取消", null).setPositiveButton("删除") { _, _ ->
                            val pinned = book.isPinned
                            Reminders.cancel(this@MainActivity, book.current)
                            book.delete()
                            Timers.syncDay(this@MainActivity)
                            if (!pinned) Timers.refreshNote(this@MainActivity)
                            Paper.clean(this@MainActivity)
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
            if (!list && book.daily) book.daily = false
            book.save(book.body(), list, recordHistory = false)
            Timers.syncDay(this)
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

    private fun syncEditor(){
        val home=desk.scroll.visibility==View.VISIBLE
        displayNote()
        if(home)desk.show()
    }
    private fun displayNote() {
        if(expanded)fullscreen(false)
        if(::desk.isInitialized)desk.edit()
        trail.clear()
        tools.render()
        Appearance.animate(findViewById(R.id.paper))
        refreshReminder()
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
        pictures.render()
        findViewById<TextView>(R.id.categories).apply{
            text=listOf(Organize.label(this@MainActivity,book.current),
                if(book.until>=0 && book.island=="高考")"目标日期  "+java.time.LocalDate.ofEpochDay(book.until) else ""
            ).filter{it.isNotEmpty()}.joinToString("  ·  ")
            visibility=if(text.isEmpty())View.GONE else View.VISIBLE
            setOnClickListener{Organize.edit(this@MainActivity,book){showEditor()}}
        }
        val list = book.checklist()
        val rows = findViewById<LinearLayout>(R.id.task_rows)
        val checkMode = list && !editingTasks
        val card = findViewById<View>(R.id.paper)
        val photo = book.photo()
        val kind = book.paper()
        val tint = colors[book.color()]
        val density = resources.displayMetrics.density
        fun paint(bitmap: android.graphics.Bitmap?) {
            val image=if(bitmap!=null && store().getBoolean("glass",false)){
                val factor=32f/maxOf(bitmap.width,bitmap.height)
                android.graphics.Bitmap.createScaledBitmap(bitmap,maxOf(1,(bitmap.width*factor).toInt()),maxOf(1,(bitmap.height*factor).toInt()),true)
            }else bitmap
            card.background = Paper(tint, kind, density, density * preferences.getInt("radius",26), image).apply {
                if (kind == 1) rules = { canvas, brush ->
                    if (rows.visibility == View.VISIBLE) {
                        for (i in 0 until rows.childCount) {
                            val row = rows.getChildAt(i) as LinearLayout
                            val item = row.getChildAt(0) as TextView
                            linesFor(item, rows.top + row.top + item.top, rows.top + row.bottom, canvas, brush)
                        }
                    } else linesFor(noteEdit, noteEdit.top, noteEdit.bottom, canvas, brush)
                }
            }
        }
        val cached = Paper.cached(photo)
        paint(cached)
        if (kind == 4 && cached == null && photo.isNotEmpty()) {
            val initial = card.background
            Paper.executor.execute {
                val image = Paper.load(applicationContext, photo)
                runOnUiThread {
                    if (!isDestroyed && card.background === initial) paint(image)
                }
            }
        }
        noteEdit.textSize = book.size().toFloat()
        noteEdit.typeface=Personal.font(this)
        noteEdit.hint = if (list) "每行一项，点右下角 ✓ 完成" else "今天想记住什么？"
        findViewById<TextView>(R.id.mode_label).text = (if(Deadlines.urgent(this,book.current))"重要 · " else "")+(if(book.flag("star")) "★ " else "")+(if(book.flag("top")) "置顶 · " else "")+when {
            list && book.daily -> "每日清单"
            list -> "待办清单"
            book.markdown -> "Markdown"
            else -> "我的便签"
        }
        findViewById<TextView>(R.id.tasks).apply {
            isActivated = list
            text = if (list) "转正文" else "清单"
            contentDescription = if (list) "切换为普通便签" else "转换为待办清单"
        }
        findViewById<TextView>(R.id.library).text = "全部便签 (" + book.notes.size + ")"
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
                    typeface=noteEdit.typeface
                    val clean=line.removePrefix("☑ ").removePrefix("☐ ").removePrefix("• ")
                    text=clean.trimStart()
                    setPaddingRelative(dp(8),0,0,0)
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
                        trail.record(editorState(), false)
                        Appearance.animate(this, true)
                        decorate(done)
                        val old = lines[index].removePrefix("☑ ").removePrefix("☐ ")
                        lines[index] = if (done) "☑ $old" else old
                        val newText = lines.joinToString("\n")
                        loading = true
                        book.save(newText, true, recordHistory = false)
                        noteEdit.setText(newText)
                        loading = false
                        renderNote(newText)
                        notifyChange()
                    }
                }
                val owner=book.current
                Library.handle(box,rows,index){from,to->
                    if(owner==book.current && book.body()==lines.joinToString("\n")){
                        trail.record(editorState(),false)
                        fun level(i:Int)=lines[i].removePrefix("☑ ").removePrefix("☐ ").takeWhile{it==' '}.length/2
                        fun end(i:Int):Int{
                            var k=i+1
                            while(k<lines.size && level(k)>level(i))k++
                            return k
                        }
                        if(level(from)!=level(to)){
                            tip("请拖到同一级任务，子任务会跟随移动")
                            return@handle
                        }
                        val last=end(from)
                        val target=if(to<from)to else end(to)-(last-from)
                        val block=lines.subList(from,last).toList()
                        lines.subList(from,last).clear()
                        lines.addAll(target,block)
                        val changed=lines.joinToString("\n")
                        loading=true
                        book.save(changed,true,recordHistory=false)
                        noteEdit.setText(changed)
                        loading=false
                        showEditor()
                        notifyChange()
                    }
                }
                val depth=line.removePrefix("☑ ").removePrefix("☐ ").takeWhile{it==' '}.length/2
                val row=LinearLayout(rows.context).apply{gravity=android.view.Gravity.CENTER_VERTICAL}
                row.addView(box,LinearLayout.LayoutParams(0,-2,1f).apply{marginStart=dp(minOf(4,depth)*16)})
                val plus=TextView(rows.context).apply{
                    gravity=17;text="＋";textSize=20f;contentDescription="添加子任务"
                    setTextColor(0xff594596.toInt())
                    setOnClickListener{
                        ask("添加子任务"){s->
                            if(s.isNotBlank() && book.current==owner && lines.joinToString("\n")==book.body()){
                                trail.record(editorState(),false)
                                lines.add(index+1,"  ".repeat(depth+1)+s)
                                val raw=lines.joinToString("\n")
                                loading=true;book.save(raw,true);noteEdit.setText(raw);loading=false
                                showEditor();notifyChange()
                            }
                        }
                    }
                }
                if(depth<4)row.addView(plus,dp(44),dp(48))
                rows.addView(row,LinearLayout.LayoutParams(-1,-2))
            }
        }
        renderNote(raw)
    }

    private fun showHistory() {
        val entries = book.history()
        val items = (entries.length() - 1 downTo 0).map { entries.getJSONObject(it) }
        val dialog = AlertDialog.Builder(this).setTitle(if (book.historyEnabled) "历史记录 · " + items.size + "/10" else "历史记录 · 已暂停").setNegativeButton("关闭", null)
            .setPositiveButton("回收站"){_,_->CollectionTools.bin(this,book){displayNote()}}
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
                .setNegativeButton("取消", null).setPositiveButton("清空") { _, _ ->
                    book.clearHistory()
                    Paper.clean(this)
                }.show()
        }.show()
    }

    private var pickingFor: String? = null
    private var pendingColor = 0
    private var pendingSize = 19

    private fun showStyle(imported: String? = null) {
        val density = resources.displayMetrics.density
        fun dp(n: Int) = (density * n).toInt()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }
        var color = if (imported == null) book.color() else pendingColor
        var kind = if (imported == null) book.paper() else 4
        val photo = imported ?: book.photo()
        val target = book.current
        val sample = TextView(this).apply {
            text = book.title(book.current)
            maxLines = 2
            setPadding(dp(16), dp(18), dp(16), dp(18))
            setTextColor(0xff231c38.toInt())
        }
        panel.addView(sample)
        val papers = LinearLayout(this)
        panel.addView(android.widget.HorizontalScrollView(this).apply{addView(papers)})
        val palette = LinearLayout(this)
        val strip = HorizontalScrollView(this)
        strip.addView(palette)
        panel.addView(strip)
        val sizeLabel = TextView(this)
        panel.addView(sizeLabel)
        val slider = SeekBar(this).apply { max = 14; progress = (if (imported == null) book.size() else pendingSize) - 14 }
        panel.addView(slider)
        fun preview() {
            sample.background = Paper(colors[color], kind, density, dp(16).toFloat(), Paper.cached(photo)).apply {
                rules = { canvas, brush -> linesFor(sample, canvas=canvas, brush=brush) }
            }
            Paper.names.indices.forEach { i ->
                papers.getChildAt(i).apply {
                    isActivated = i == kind
                    isSelected = i == kind
                }
            }
            sample.textSize = (slider.progress + 14).toFloat()
            sizeLabel.text = "字号   " + (slider.progress + 14) + " sp"
            for (i in colors.indices) (palette.getChildAt(i) as TextView).text = if (i == color) "✓" else ""
        }
        lateinit var dialog: AlertDialog
        Paper.names.forEachIndexed { index, label ->
            val tab = TextView(this).apply {
                text = label
                textSize = 13f
                minHeight = dp(48)
                gravity = android.view.Gravity.CENTER
                isFocusable = true
                setBackgroundResource(R.drawable.home_action)
                setTextColor(getColor(R.color.ink))
                setOnClickListener {
                    if (index == 4) {
                        pickingFor = target
                        pendingColor = color
                        pendingSize = slider.progress + 14
                        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*")
                            .addCategory(Intent.CATEGORY_OPENABLE)
                        try {
                            startActivityForResult(picker, Paper.PICK)
                            dialog.dismiss()
                        } catch (_: Exception) {
                            message("无法打开系统图片选择器")
                        }
                    } else {
                        kind = index
                        preview()
                    }
                }
            }
            papers.addView(tab, LinearLayout.LayoutParams(dp(62), -2).apply {
                setMargins(dp(1), dp(10), dp(1), dp(4))
            })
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
        dialog = AlertDialog.Builder(this).setTitle("便签样式").setView(ScrollView(this).apply { addView(panel) })
            .setNegativeButton("取消", null).setPositiveButton("应用") { _, _ ->
                if (book.current != target) return@setPositiveButton
                book.style(color, slider.progress + 14, kind, photo)
                showEditor()
                Appearance.animate(findViewById(R.id.paper), true)
            }.show()
        dialog.setOnDismissListener { if (photo.isNotEmpty()) Paper.clean(this) }
    }

    private val preferences by lazy { getSharedPreferences("note", MODE_PRIVATE) }
    private val externalChange = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            "enabled", "pinned", "expire", "inWindow" -> {
                refreshPin()
                updateStatus()
            }
            "body." + book.current -> if (!loading && book.body() != noteEdit.text.toString()) syncEditor()
            "top."+book.current,"star."+book.current -> showEditor()
            "order" -> {
                book.reload()
                findViewById<TextView>(R.id.library).text="全部便签 ("+book.notes.size+")"
            }
            "focus.end","focus.left" -> {tools.render();if(::desk.isInitialized && desk.tab==2 && desk.scroll.visibility==View.VISIBLE)desk.show(2)}

            "midnight" -> {
                tools.render()
                renderNote(book.body())
                refreshDate()
            }
            "later."+book.current,"alarm." + book.current -> refreshReminder()
        }
    }

    override fun onStart() {
        super.onStart()
        book.reload()
        preferences.registerOnSharedPreferenceChangeListener(externalChange)
        findViewById<TextView>(R.id.library).text="全部便签 ("+book.notes.size+")"
        if (book.body() != noteEdit.text.toString()) syncEditor()
    }

    override fun onStop() {
        tools.stopClock()
        trail.boundary()
        preferences.unregisterOnSharedPreferenceChangeListener(externalChange)
        super.onStop()
    }

    private fun message(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun addTile() {
        val help = "下拉控制中心，点编辑，将「灵动便签」拖到常用区域。"
        if (Build.VERSION.SDK_INT < 33) return message(help)
        runCatching {
            getSystemService(android.app.StatusBarManager::class.java).requestAddTileService(
                ComponentName(this, NoteTile::class.java), "灵动便签",
                android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_notification),
                mainExecutor
            ) { result ->
                when (result) {
                    android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> message("磁贴已添加")
                    android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> message("已在控制中心")
                    else -> message(help)
                }
            }
        }.onFailure { message(help) }
    }

    private fun refreshDate() {
        findViewById<TextView>(R.id.date).text = java.time.LocalDate.now().format(
            java.time.format.DateTimeFormatter.ofPattern("M月d日  EEEE", java.util.Locale.CHINA)
        )
    }

    private fun refreshReminder() {
        val regular=Reminders.time(this,book.current)
        val later=preferences.getLong("later."+book.current,0)
        val at=listOf(regular,later).filter{it>0}.minOrNull()?:0L
        findViewById<TextView>(R.id.remind).apply {
            isActivated = at > 0
            text = if (at > 0) "改提醒" else "提醒"
        }
        findViewById<TextView>(R.id.reminder_status).apply {
            visibility = if (at > 0) View.VISIBLE else View.GONE
            if (at > 0) text = (if(at==later)"稍后" else Reminders.frequency(Reminders.interval(context, book.current))) + " · " + Reminders.label(at) + if (Reminders.exact(context)) "" else " · 可能延迟"
        }
    }

    private fun reminderMenu() {
        val regular=Reminders.time(this,book.current)
        val later=preferences.getLong("later."+book.current,0)
        val at=listOf(regular,later).filter{it>0}.minOrNull()?:0L
        val choices = mutableListOf("10 分钟后", "1 小时后", "明天上午 9 点", "自选日期和时间", "重复提醒")
        if (at > 0) choices.add("取消此便签所有提醒")
        AlertDialog.Builder(this)
            .setTitle(if (at > 0) Reminders.label(at) else "定时提醒")
            .setItems(choices.toTypedArray()) { _, index ->
                val now = System.currentTimeMillis()
                val date = java.util.Calendar.getInstance()
                fun pick(days: Int) = android.app.DatePickerDialog(this, { _, year, month, day ->
                    android.app.TimePickerDialog(this, { _, hour, minute ->
                        date.set(year, month, day, hour, minute, 0)
                        date.set(java.util.Calendar.MILLISECOND, 0)
                        val at = date.timeInMillis
                        schedule(if (days == -1) Reminders.next(at, days, at - 1) else at, days)
                    }, date.get(java.util.Calendar.HOUR_OF_DAY), date.get(java.util.Calendar.MINUTE), true).show()
                }, date.get(java.util.Calendar.YEAR), date.get(java.util.Calendar.MONTH),
                    date.get(java.util.Calendar.DATE)).show()
                when (index) {
                    0 -> schedule(now + 600_000L)
                    1 -> schedule(now + 3_600_000L)
                    2 -> {
                        date.add(java.util.Calendar.DATE, 1)
                        date.set(java.util.Calendar.HOUR_OF_DAY, 9)
                        date.set(java.util.Calendar.MINUTE, 0)
                        date.set(java.util.Calendar.SECOND, 0)
                        date.set(java.util.Calendar.MILLISECOND, 0)
                        schedule(date.timeInMillis)
                    }
                    3 -> pick(0)
                    4 -> tools.chooseRepeat { pick(it) }
                    else -> {
                        Reminders.cancel(this, book.current)
                        if(preferences.getBoolean("priority",false))PinPlan.sync(this)
                        message("已取消提醒")
                    }
                }
            }.show()
    }

    private var requestedTime = 0L
    private var requestedId: String? = null

    private var requestedInterval = 0
    private fun schedule(at: Long, days: Int = 0) {
        if (at <= System.currentTimeMillis()) return message("请选择未来的时间")
        if (book.body().isBlank()) return message("请先写下提醒内容")
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) {
            requestedTime = at
            requestedInterval = days
            requestedId = book.current
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
            return
        }
        val nm = getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled() || nm.getNotificationChannel(Reminders.CHANNEL)?.importance ==
            NotificationManager.IMPORTANCE_NONE) {
            AlertDialog.Builder(this).setMessage("请允许「定时提醒」通知后再设置提醒。")
                .setPositiveButton("通知设置") { _, _ -> btnNotifSettings.performClick() }
                .setNegativeButton("取消", null).show()
            return
        }
        val precise = try {
            Reminders.set(this, book.current, at, days)
        } catch (_: Exception) {
            return message("提醒设置失败，请检查系统闹钟权限")
        }
        refreshReminder()
        if(preferences.getBoolean("priority",false))PinPlan.sync(this)
        if (precise) message("已设置提醒 · " + Reminders.label(at))
        else AlertDialog.Builder(this).setTitle("已设置提醒")
            .setMessage("系统可能延迟发送。允许「闹钟和提醒」后可提高准时性。")
            .setPositiveButton("去设置") { _, _ -> btnAlarm.performClick() }
            .setNegativeButton("知道了", null).show()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if(resultCode==RESULT_OK && requestCode==AutoBackup.REQUEST)data?.data?.let{AutoBackup.enable(this,it)}
        if(resultCode==RESULT_OK && requestCode in 810..816) data?.data?.let{Documents.result(this,book,requestCode,it){displayNote()}}
        if(resultCode==RESULT_OK && requestCode==821)data?.data?.let{Transfer.load(this,it)}
        if(resultCode==RESULT_OK && requestCode==822)data?.data?.let{uri->
            Paper.executor.execute{
                val file=runCatching{Paper.import(this,uri)}.getOrNull()
                runOnUiThread{if(!isDestroyed){
                    if(file==null)tip("背景无法读取") else{
                        preferences.edit().putString("wall",file).putBoolean("amoled",false).apply()
                        recreate()
                    }
                }}
            }
        }
        if(requestCode==818 && resultCode==RESULT_OK)data?.data?.let{pictures.receive(it)}
        if (requestCode == Paper.PICK) {
            val target = pickingFor
            pickingFor = null
            val uri = data?.data
            if (book.current != target) return
            if (resultCode != RESULT_OK || uri == null) return showStyle()
            Paper.executor.execute {
                val photo = runCatching { Paper.import(applicationContext, uri) }.getOrNull()
                runOnUiThread {
                    if (!isDestroyed && !isFinishing && book.current == target) {
                        if (photo == null) message("图片无法读取，请换一张重试")
                        showStyle(photo)
                    }
                }
            }
        }

    }

    private fun openFromNotification(source: Intent) {
        when(source.action){
            "com.islandnote.NEW"->return quickNew(false)
            "com.islandnote.LIST"->return quickNew(true)
            "com.islandnote.TEMPLATE"->return templates()
        }
        if(source.action==Intent.ACTION_SEND){ Documents.shared(this,book,source){displayNote()};return }
        if (source.action == "com.islandnote.FOCUS") {desk.show(2);tools.focusMenu()}
        if (source.getBooleanExtra("open_pinned", false)) {desk.edit();openPinned()}
        val uri = source.data ?: return
        if (uri.scheme != "islandnote" || uri.host != "reminder") return
        val id = uri.lastPathSegment ?: return
        if (id in book.notes) {
            book.select(id)
            displayNote()
        }
    }

    override fun onPause() {
        handler.removeCallbacks(pushRunnable)
        if (handlerPending) pushRunnable.run()
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if(intent.action==Intent.ACTION_MAIN && desk.scroll.visibility==View.VISIBLE)desk.edit()
        openFromNotification(intent)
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
        for ((id, available) in listOf(R.id.undo to trail.canUndo, R.id.redo to trail.canRedo)) {
            findViewById<View>(id).apply {
                isEnabled = available
                alpha = if (available) 1f else .35f
            }
        }
        noteCount.text = "${value.codePointCount(0, value.length)} 字"
        val text = book.notificationText(value)
        if (book.checklist() && value.isNotBlank()) noteCount.text = book.payload(value).substringBefore('\n').substringAfterLast(' ') + " 完成"
        findViewById<TextView>(R.id.preview_title).text =
            text.substringBefore('\n').trim().ifBlank { "灵动便签" }
        val body = text.substringAfter('\n', "").trim()
        findViewById<TextView>(R.id.preview_body).text = when {
            text.isEmpty() -> "输入后，第一行会显示为标题"
            body.isNotEmpty() -> body
            else -> "点击查看便签"
        }
    }

    private fun showPreview(open: Boolean) {
        findViewById<View>(R.id.preview_panel).visibility = if (open) View.VISIBLE else View.GONE
        if (open) Appearance.animate(findViewById(R.id.preview_panel))
        findViewById<TextView>(R.id.toggle_preview).apply {
            text = if (open) "收起预览" else "通知预览"
            setCompoundDrawablesRelativeWithIntrinsicBounds(
                R.drawable.ic_note, 0, if (open) R.drawable.ic_up else R.drawable.ic_down, 0
            )
        }
    }


    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("expanded",expanded)
        outState.putInt("desk",if(desk.scroll.visibility==View.VISIBLE)desk.tab else -1)
        outState.putString("pickingFor", pickingFor)
        outState.putInt("pendingColor", pendingColor)
        outState.putInt("pendingSize", pendingSize)
        outState.putBoolean("details", desk.preferences.visibility == View.VISIBLE)
        outState.putBoolean("preview", findViewById<View>(R.id.preview_panel).visibility == View.VISIBLE)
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
            else -> PinPlan.status(this)
        }
        val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val exactOk = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        val mode = if (exactOk) "常驻时每 15 分钟检查服务状态" else "后台检查由系统安排，可能延迟"
        findViewById<TextView>(R.id.diagnostics).text = mode
        fun badge(id: Int, active: Boolean, label: String) {
            findViewById<TextView>(id).apply {
                text = label
                isActivated = active
                setTextColor(getColor(if (active) R.color.ink else R.color.muted))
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
