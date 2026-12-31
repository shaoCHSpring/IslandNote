package com.islandnote

import android.app.*
import android.content.*
import android.widget.*
import java.time.*

fun Context.store() = getSharedPreferences("note", Context.MODE_PRIVATE)
fun Context.tip(s:String) = Toast.makeText(this,s,Toast.LENGTH_LONG).show()
fun Activity.choices(title:String, labels:List<String>, select:(Int)->Unit) {
    val builder=AlertDialog.Builder(this)
    if(title.contains('\n')){
        val panel=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL
            setPadding(dp(22),dp(18),dp(22),dp(8))
            addView(TextView(context).apply{
                text=title.substringBefore('\n')
                textSize=19f
                setTextColor(context.getColor(R.color.ink))
                setTypeface(null,android.graphics.Typeface.BOLD)
            })
            addView(TextView(context).apply{
                setPadding(dp(14),dp(10),dp(14),dp(10))
                text=title.substringAfter('\n')
                textSize=16f
                setTextColor(context.getColor(R.color.ink))
                setLineSpacing(0f,1.25f)
                setBackgroundResource(R.drawable.bg_home_active)
            },LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(12)})
        }
        builder.setCustomTitle(panel)
    }else builder.setTitle(title)
    builder.setItems(labels.toTypedArray()){_,i-> select(i)}
        .setNegativeButton("返回",null).show()
}
fun Context.dp(n:Int) = (resources.displayMetrics.density*n).toInt()
fun Activity.ask(title:String, original:String="", max:Int=80, save:(String)->Unit) {
    val input=EditText(this).apply {
        setSingleLine()
        filters=arrayOf(android.text.InputFilter.LengthFilter(max))
        setText(original)
        setSelection(length())
    }
    AlertDialog.Builder(this).setTitle(title).setView(android.widget.FrameLayout(this).apply {
            setPadding(dp(22),dp(10),dp(22),dp(6))
            addView(input,-1,-2)
        }).setNegativeButton("取消",null)
        .setPositiveButton("保存"){_,_->save(input.text.toString().trim())}.show()
}

object PinPlan {
    const val EDGE="com.islandnote.PIN_EDGE"
    private fun alarm(c:Context)=PendingIntent.getBroadcast(c,71,Intent(c,ReminderReceiver::class.java)
        .setAction(EDGE),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun hh(n:Int)="%02d:%02d".format(n/60,n%60)
    private fun now()=LocalTime.now().toSecondOfDay()/60
    fun visible(c:Context):Boolean {
        val p=c.store()
        val from=p.getInt("from",0)
        val to=p.getInt("to",0)
        val m=now()
        return if(from<to) m in from until to else m>=from || m<to
    }
    fun status(c:Context):String {
        val p=c.store()
        val expiry=p.getLong("expire",0)
        val range=if(p.contains("from")) hh(p.getInt("from",0))+"–"+hh(p.getInt("to",0)) else ""
        return listOf(if(!visible(c)) "时段外已隐藏" else if(range.isEmpty() && expiry==0L) "已开启 · 编辑后自动更新" else "显示中",
            range,if(expiry>0) Reminders.label(expiry)+" 结束" else "").filter{it.isNotEmpty()}.joinToString(" · ")
    }
    fun cancel(c:Context) = c.getSystemService(AlarmManager::class.java).cancel(alarm(c))
    fun check(c:Context):Boolean {
        val db=c.store()
        if(!Prefs.enabled(c)){ cancel(c);return false }
        val end=db.getLong("expire",0)
        if(end>0 && end<=System.currentTimeMillis()){
            Notebook(c).pin(false)
            cancel(c)
            return false
        }
        var next=if(end>0) end else if(db.getBoolean("scenes",false)) Scenes.next(c) else PinQueue.next(c)
        if(db.contains("from")){
            val z=ZonedDateTime.now()
            for(k in listOf("from","to")){
                val time=LocalTime.ofSecondOfDay(db.getInt(k,0)*60L)
                var edge=z.toLocalDate().atTime(time).atZone(z.zone)
                if(!edge.isAfter(z)) edge=z.toLocalDate().plusDays(1).atTime(time).atZone(z.zone)
                next=minOf(next,edge.toInstant().toEpochMilli())
            }
        }
        if(next!=Long.MAX_VALUE) Timers.schedule(c,alarm(c),next) else cancel(c)
        return visible(c)
    }
    fun sync(c:Context) {
        MemoWidget.later(c)
        if(Prefs.enabled(c))c.store().edit().putBoolean("inWindow",visible(c)).apply()
        if(!check(c)) IslandService.stop(c)
        else runCatching{IslandService.start(c)}.onFailure{WatchdogReceiver.schedule(c)}
    }
    fun menu(a:MainActivity,b:Notebook,refresh:()->Unit) {
        val p=a.store()
        val styles=listOf("文字","图标","清单进度","仅普通通知")
        val icons=listOf("便签","星标","对勾","时钟")
        fun applyChange(){
            sync(a)
            refresh()
        }
        fun timed(){
            applyChange()
            if(!Reminders.exact(a))a.tip("未授权精确闹钟，后台切换可能延迟")
        }
        fun pick(label:String,n:Int,done:(Int)->Unit){
            TimePickerDialog(a,{_,h,m->done(h*60+m)},n/60,n%60,true).apply{setTitle(label);show()}
        }
        val range=if(p.contains("from")) hh(p.getInt("from",0))+"–"+hh(p.getInt("to",0)) else "全天"
        a.choices("灵动岛与常驻", listOf("智能上下岛 · $range","临时常驻此便签",
            "上岛样式 · "+styles[p.getInt("chipStyle",0)],"通知图标 · "+icons[p.getInt("symbol",0)],
            "锁屏隐藏内容 · "+if(p.getBoolean("secret",false)) "开" else "关",
            "番茄钟上岛 · "+if(p.getBoolean("pomIsland",true)) "开" else "关","场景便签","多便签轮播与智能优先级","倒计时进度条 · "+if(p.getBoolean("progressBar",true))"开" else "关")){i->
            when(i){
                0->a.choices("常驻显示时段 · 所有便签",listOf("全天显示","设置每日时段（支持跨夜）")){opt->
                    if(opt==0){p.edit().remove("from").remove("to").apply();applyChange()}
                    else pick("开始显示",p.getInt("from",480)){from->
                        pick("隐藏通知",p.getInt("to",1320)){to->
                            if(from==to) a.tip("开始与结束时间请设为不同时间")
                            else {p.edit().putInt("from",from).putInt("to",to).apply();timed()}
                        }
                    }
                }
                1->{
                    fun set(minutes:Int){
                        if(minutes>0 && !b.isPinned){
                            if(!a.getSystemService(NotificationManager::class.java).areNotificationsEnabled()){
                                a.tip("请先开启常驻通知并允许通知权限，再设置临时时长")
                                return
                            }
                            b.pin(true)
                        }
                        if(!b.isPinned){a.tip("请先开启此便签的常驻通知");return}
                        p.edit().putLong("expire",if(minutes==0) 0L else System.currentTimeMillis()+minutes*60000L).apply()
                        timed()
                    }
                    a.choices("到期仅取消常驻 · 遵循显示时段",listOf("15 分钟","1 小时","3 小时","自定义分钟数","取消限时")){v->
                        if(v==3)a.ask("常驻分钟数（1–10080）","30",5){s->
                            val m=s.toIntOrNull()?:0
                            if(m in 1..10080)set(m) else a.tip("请输入有效分钟数")
                        } else set(listOf(15,60,180,0,0)[v])
                    }
                }
                6->Scenes.show(a,b)
                7->PinQueue.menu(a,b){timed()}
                8->{p.edit().putBoolean("progressBar",!p.getBoolean("progressBar",true)).apply();applyChange()}
                2,3->a.choices(if(i==2)"上岛样式 · 以系统支持为准" else "通知图标",if(i==2) styles else icons){v->
                    p.edit().putInt(if(i==2)"chipStyle" else "symbol",v).apply();applyChange()
                }
                else->{
                    val key=if(i==4)"secret" else "pomIsland"
                    val enabled=!p.getBoolean(key,i==5)
                    p.edit().putBoolean(key,enabled).apply()
                    if(i==4 && enabled) b.notes.forEach{a.getSystemService(NotificationManager::class.java).cancel(it,42)}
                    Timers.restore(a)
                    applyChange()
                    a.tip((if(i==4)"锁屏隐藏内容" else "番茄钟上岛")+if(enabled)"已开启" else "已关闭")
                }
            }
        }
    }
    fun icon(c:Context)=listOf(R.drawable.ic_notification,R.drawable.notify_star,R.drawable.notify_check,R.drawable.notify_time)[c.store().getInt("symbol",0)]
    fun visibility(c:Context)=if(c.store().getBoolean("secret",false)) Notification.VISIBILITY_SECRET else Notification.VISIBILITY_PRIVATE
    fun style(c:Context)=c.store().getInt("chipStyle",0)
    fun chip(c:Context,b:Notebook):String = when(style(c)){
        1,3->""
        2->if(b.checklist()) b.payload().substringBefore('\n').substringAfterLast(' ') else b.days().ifEmpty{b.island}
        else->b.island.ifEmpty{b.days()}
    }
}
