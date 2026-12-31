package com.islandnote

import android.app.*
import android.content.*
import android.graphics.*
import android.graphics.drawable.*
import android.view.*
import android.widget.*
import java.time.LocalDate

class Desk(val a:MainActivity,val book:Notebook,val open:()->Unit,val create:(Boolean)->Unit,val focus:()->Unit){
    val p=a.store()
    val editor=a.findViewById<ScrollView>(R.id.page)
    val scroll=ScrollView(a)
    val preferences=ScrollView(a)
    val body=LinearLayout(a).apply{orientation=1}
    val nav=LinearLayout(a)
    private val titles=listOf("便签","待办","专注","我的")
    val selected=linkedSetOf<String>()
    var tab=0
    var batching=false
    val accent=Colors.custom(a)?:android.util.TypedValue().let{a.theme.resolveAttribute(android.R.attr.colorAccent,it,true);it.data}
    val black=p.getBoolean("amoled",false)
    val ink=if(black)Color.WHITE else a.getColor(R.color.ink)
    val muted=if(black)0xffbfbeca.toInt() else a.getColor(R.color.muted)
    val surface=if(black)0xff151517.toInt() else a.getColor(R.color.panel)
    fun dp(n:Int)=a.dp(n)
    fun shape(color:Int,r:Int=p.getInt("radius",20))=GradientDrawable().apply{cornerRadius=dp(r).toFloat();setColor(color)}
    fun box(parent:LinearLayout,child:View,weight:Float=0f,gap:Int=0){
        parent.addView(child,LinearLayout.LayoutParams(if(weight==0f)-1 else 0,-2,weight).apply{topMargin=dp(gap)})
    }
    fun text(s:String,size:Int=15,color:Int=ink,bold:Boolean=false)=TextView(a).apply{
        text=s;textSize=size.toFloat();setTextColor(color)
        if(bold)setTypeface(null,Typeface.BOLD)
    }
    fun touch(view:View,fn:()->Unit){
        view.isFocusable=true
        view.setOnClickListener{
            if(p.getBoolean("buzz",true))it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            fn()
        }
    }
    fun action(s:String,fn:()->Unit)=text(s,14,if(black)ink else accent,true).apply{
        gravity=Gravity.CENTER;minHeight=dp(46);background=shape(surface,15);touch(this,fn)
    }
    fun row(vararg actions:Pair<String,()->Unit>){
        val line=LinearLayout(a)
        actions.forEachIndexed{i,(s,fn)->
            if(i>0)line.addView(Space(a),dp(8),1)
            box(line,action(s,fn),1f)
        }
        box(body,line,gap=12)
    }
    fun setting(s:String,fn:()->Unit){
        val v=text(s,16).apply{
            gravity=Gravity.CENTER_VERTICAL;minHeight=dp(53);setPadding(dp(16),0,dp(14),0)
            background=shape(surface,14)
            setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,R.drawable.ic_down,0)
        }
        touch(v,fn);box(body,v,gap=7)
    }
    private fun section(s:String){box(body,text(s,13,muted,true),gap=20)}
    init{
        val parent=editor.parent as ViewGroup
        parent.removeView(editor)
        val shell=LinearLayout(a).apply{orientation=1}
        val stage=FrameLayout(a)
        stage.addView(editor,FrameLayout.LayoutParams(-1,-1))
        stage.addView(scroll,FrameLayout.LayoutParams(-1,-1))
        stage.addView(preferences,FrameLayout.LayoutParams(-1,-1))
        val details=editor.findViewById<LinearLayout>(R.id.details)
        (details.parent as ViewGroup).removeView(details)
        details.visibility=View.VISIBLE
        details.background=shape(surface)
        val settingsBody=LinearLayout(a).apply{
            orientation=1
            setPadding(dp(16),dp(12),dp(16),dp(28))
        }
        val back=text("  便签与通知设置",20,ink,true).apply{
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_return_home,0,0,0)
            compoundDrawableTintList=android.content.res.ColorStateList.valueOf(ink)
            gravity=Gravity.CENTER_VERTICAL
            minHeight=dp(56)
            contentDescription="便签与通知设置，返回主界面"
        }
        touch(back){edit()}
        box(settingsBody,back)
        box(settingsBody,details,gap=10)
        preferences.addView(settingsBody)
        preferences.setBackgroundColor(if(black)Color.BLACK else a.getColor(R.color.bg))
        scroll.addView(body)
        body.setPadding(dp(17),dp(14),dp(17),dp(30))
        scroll.setBackgroundColor(if(black)Color.BLACK else a.getColor(R.color.bg))
        val photo=p.getString("wall","").orEmpty()
        if(photo.isNotEmpty() && !black)Paper.executor.execute{
            val bmp=Paper.load(a,photo)?:return@execute
            a.runOnUiThread{
                if(a.isDestroyed)return@runOnUiThread
                fun wallpaper()=LayerDrawable(arrayOf(BitmapDrawable(a.resources,bmp).apply{gravity=Gravity.FILL},
                    ColorDrawable((a.getColor(R.color.bg) and 0xffffff) or 0xbc000000.toInt())))
                scroll.background=wallpaper()
                editor.background=wallpaper()
            }
        }
        nav.setBackgroundColor(if(black)Color.BLACK else surface)
        shell.addView(stage,LinearLayout.LayoutParams(-1,0,1f))
        shell.addView(nav,-1,dp(64))
        parent.addView(shell,-1,-1)
        if(android.os.Build.VERSION.SDK_INT>=30){
            shell.setOnApplyWindowInsetsListener{v,insets->
                val bars=insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left,bars.top,bars.right,bars.bottom)
                val ime=insets.getInsets(WindowInsets.Type.ime()).bottom
                editor.setPadding(0,0,0,maxOf(0,ime-bars.bottom))
                nav.visibility=if(ime>0 || scroll.visibility!=View.VISIBLE)View.GONE else View.VISIBLE
                WindowInsets.CONSUMED
            }
            shell.requestApplyInsets()
        }
        if(black)editor.setBackgroundColor(Color.BLACK)
        val home=text("返回主界面",12,muted).apply{
            gravity=Gravity.CENTER
            setSingleLine()
            setAutoSizeTextTypeUniformWithConfiguration(8,12,1,android.util.TypedValue.COMPLEX_UNIT_SP)
            setCompoundDrawablesRelativeWithIntrinsicBounds(0,R.drawable.ic_return_home,0,0)
            compoundDrawableTintList=android.content.res.ColorStateList.valueOf(muted)
            compoundDrawablePadding=dp(3)
        }
        touch(home){edit()}
        nav.addView(home,LinearLayout.LayoutParams(0,-1,1.18f))
        buildNav()
        Colors.apply(a,editor)
        Colors.apply(a,preferences)
    }

    private fun tabs()=p.getString("tabs","0,1,2,3")!!.split(",").map{it.toInt()}
    private fun customize(){
        val items=tabs().toMutableList()
        val options=items.map{titles[it]+"  ·  调整位置"}+(titles.indices-items.toSet()).map{"显示"+titles[it]}+"恢复默认"
        fun save(){
            p.edit().putString("tabs",items.joinToString(",")).apply()
            buildNav();mark(tab)
        }
        a.choices("底部导航栏 · 返回入口固定",options){index->
            if(index==options.lastIndex){items.clear();items.addAll(titles.indices);save()}
            else if(index>=items.size){items.add((titles.indices-items.toSet())[index-items.size]);save()}
            else{
                val id=items[index]
                a.choices(titles[id],listOf("向左移动","向右移动")+if(id==1||id==2)listOf("隐藏")else emptyList()){op->
                    if(op==2)items.removeAt(index)
                    else java.util.Collections.swap(items,index,(index+if(op==0)-1 else 1).coerceIn(items.indices))
                    save();customize()
                }
            }
        }
    }
    private fun buildNav(){
        if(nav.childCount>1)nav.removeViews(1,nav.childCount-1)
        val icons=listOf(R.drawable.ic_note,R.drawable.ic_home_check,R.drawable.ic_timer,R.drawable.ic_home_tune)
        tabs().forEach{i->
            val s=titles[i]
            val v=text(s,12).apply{
                gravity=Gravity.CENTER
                setCompoundDrawablesRelativeWithIntrinsicBounds(0,icons[i],0,0)
                compoundDrawablePadding=dp(3)
            }
            touch(v){show(i)}
            nav.addView(v,LinearLayout.LayoutParams(0,-1,1f))
        }
    }
    fun settings(){
        editor.visibility=View.GONE
        scroll.visibility=View.GONE
        nav.visibility=View.GONE
        preferences.visibility=View.VISIBLE
        preferences.scrollTo(0,0)
        Appearance.animate(preferences)
    }
    fun edit(){
        preferences.visibility=View.GONE
        selected.clear();batching=false
        scroll.visibility=View.GONE
        nav.visibility=View.GONE
        editor.visibility=View.VISIBLE
        editor.scrollTo(0,0)
        mark(-1)
    }
    fun mark(n:Int){
        for((position,i) in tabs().withIndex()){
            val v=nav.getChildAt(position+1) as TextView
            val color=if(i==n)if(black)0xffc5acff.toInt() else accent else muted
            v.setTextColor(color)
            v.compoundDrawableTintList=android.content.res.ColorStateList.valueOf(color)
            v.background=if(i==n)InsetDrawable(shape((color and 0xffffff) or 0x18000000,18),dp(6),dp(5),dp(6),dp(5)) else null
            v.isSelected=i==n
        }
    }
    fun show(n:Int=tab,keep:Boolean=false){
        if(!keep){selected.clear();batching=false;scroll.scrollTo(0,0)}
        preferences.visibility=View.GONE
        tab=n
        editor.visibility=View.GONE
        nav.visibility=View.VISIBLE
        scroll.visibility=View.VISIBLE
        mark(n)
        body.removeAllViews()
        val head=LinearLayout(a).apply{gravity=Gravity.CENTER_VERTICAL}
        box(head,text(if(!batching)listOf("我的便签","待办清单","专注","我的")[n] else "已选 "+selected.size+" 条",27,ink,true),1f)
        if(n<2){
            val add=text(if(!batching)"＋ 新建" else "取消",15,if(black)Color.BLACK else a.getColor(R.color.onAccent),true).apply{
                background=shape(if(black)0xffcbbeff.toInt() else accent,16);gravity=Gravity.CENTER
            }
            touch(add){if(!batching)create(n==1) else show(n)}
            head.addView(add,dp(86),dp(44))
        }
        box(body,head,gap=4)
        when(n){
            0,1->cards()
            2->{
                val left=Timers.remaining(a)
                val hero=LinearLayout(a).apply{
                    orientation=1;gravity=Gravity.CENTER;background=shape(surface);setPadding(0,dp(24),0,dp(24))
                    addView(this@Desk.text(if(left>0)Timers.title(a) else "番茄钟",16,muted).apply{gravity=Gravity.CENTER})
                    val timer=Chronometer(a).apply{
                        gravity=Gravity.CENTER;textSize=46f;setTextColor(ink)
                        if(Timers.end(a)>0 && left>0){
                            isCountDown=true;base=android.os.SystemClock.elapsedRealtime()+left
                            setOnChronometerTickListener{if(Timers.remaining(a)==0L){stop();text="00:00"}}
                            start()
                        }else text=if(left>0)Timers.clock(left) else "25:00"
                    }
                    addView(timer)
                    addView(this@Desk.text(if(left>0)"点按管理计时" else "点按开始专注",15,muted).apply{gravity=Gravity.CENTER})
                }
                touch(hero,focus);box(body,hero,gap=22)
                section("今日记录")
                box(body,text(Insights.summary(a,LocalDate.now()),18).apply{setLineSpacing(0f,1.35f)},gap=8)
                setting("效率与统计"){Insights.show(a,book,open)}
            }
            else->{
                section("外观与操作")
                setting("主题、图标与动效"){Appearance.show(a)}
                setting("自定义底部导航栏"){customize()}
                setting("首页与交互"){Extras.look(a)}
                setting("字体、配色与桌面组件"){Personal.show(a)}
                setting("灵动岛与常驻"){a.pinOptions()}
                setting("全部设置与权限"){edit();a.settingsPage()}
                section("本地数据")
                setting("导入其他应用的便签"){Transfer.pick(a)}
                setting("回收站"){CollectionTools.bin(a,book,open)}
                setting("备份与文件"){Documents.menu(a,book)}
                setting("存储空间与缓存"){Extras.storage(a)}
                section("灵动便签  2.1")
                setting("更新日志"){Extras.changes(a)}
                setting("使用引导"){Extras.guide(a)}
            }
        }
    }
    private var grid = true
    fun openCards(){
        grid = true
        show(0)
    }
    fun cards(){
        val ids=book.notes.filter{tab==0 || p.getBoolean("list.$it",false)}
        if(!batching){
            row("搜索与分类" to {Library.show(a,book,open=open)}, "模板" to {Organize.templates(a,book,open)},
                (if(grid)"列表" else "瀑布流") to {grid = !grid;show()})
            val sub=LinearLayout(a).apply{gravity=Gravity.CENTER_VERTICAL}
            box(sub,text("共 "+ids.size+" 条",13,muted),1f)
            val calendar=text("日历",14,accent,true).apply{gravity=Gravity.CENTER}
            touch(calendar){CollectionTools.calendar(a,book,open)}
            sub.addView(calendar,dp(56),dp(46))
            val bulk=text("批量管理",14,muted,true).apply{gravity=Gravity.CENTER}
            touch(bulk){if(ids.isNotEmpty()){batching=true;show(tab,true)}}
            sub.addView(bulk,dp(80),dp(46))
            box(body,sub)
        }else{
            if(selected.isEmpty())row("全选" to {selected.addAll(ids);show(tab,true)}) else row("全选" to {selected.addAll(ids);show(tab,true)},"移动" to {
                a.ask("移到文件夹 · 留空移出"){s->
                    val e=p.edit();selected.forEach{e.putString("folder.$it",s.take(40))};e.apply();show()
                }
            },"导出" to {Documents.exportSelection(a,selected.toList())},"删除" to {remove()})
        }
        val columns=LinearLayout(a)
        val left=LinearLayout(a).apply{orientation=1}
        val right=LinearLayout(a).apply{orientation=1}
        box(columns,left,1f)
        if(grid && ids.size>1){columns.addView(Space(a),dp(10),1);box(columns,right,1f)}
        box(body,columns)
        var l=0;var r=0
        val colors=intArrayOf(0xffede6ff.toInt(),0xffd8f5ea.toInt(),0xffdeedff.toInt(),0xffffe1e9.toInt(),0xffffefcb.toInt(),0xfffffaf1.toInt())
        val dark=black || Color.red(a.getColor(R.color.bg))<128
        if(ids.isEmpty())box(body,text("这里还没有待办。点右上角新建清单。",15,muted),gap=24)
        for(id in ids){
            val raw=book.body(id)
            val list=p.getBoolean("list.$id",false)
            val tint=colors[p.getInt("color.$id",0).coerceIn(0,5)]
            val card=LinearLayout(a).apply{
                orientation=1
                setPadding(dp(14),dp(14),dp(14),dp(14))
                background=shape(if(dark)surface else tint).apply{
                    if(id in selected)setStroke(dp(3),accent)
                    else if(Deadlines.urgent(a,id))setStroke(dp(2),0xffeb7945.toInt())
                }
            }
            val flag=listOfNotNull(if(id in selected)"✓ 已选" else null,if(book.flag("top",id))"置顶" else null,
                if(book.flag("star",id))"★" else null,if(id==book.pinned)"常驻" else null,if(book.flag("important",id))"重要" else if(Deadlines.urgent(a,id))"即将到期" else null).joinToString(" · ")
            if(flag.isNotBlank())box(card,text(flag,12,if(Deadlines.urgent(a,id))if(dark)0xffffab81.toInt() else 0xff9b3519.toInt() else muted,true))
            box(card,text((if(list)if(raw.trimStart().startsWith("☑ "))"☑ " else "☐ " else "")+book.title(id).removePrefix("# ").removePrefix("☐ "),17,ink,true).apply{maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END},gap=4)
            val image=Organize.meta(a,id,"images").substringBefore(',')
            if(image.isNotEmpty()){
                val thumb=ImageView(a).apply{scaleType=ImageView.ScaleType.CENTER_CROP}
                card.addView(thumb,-1,dp(96))
                Paper.executor.execute{
                    if(a.isDestroyed)return@execute
                    val bmp=Paper.load(a,image)?:return@execute
                    val small=android.media.ThumbnailUtils.extractThumbnail(bmp,360,210)
                    a.runOnUiThread{if(!a.isDestroyed)thumb.setImageBitmap(small)}
                }
            }
            val preview=if(list)raw.lines().drop(1).take(5).joinToString("\n"){if(it.startsWith("☑ "))it else "☐ "+it}.take(165) else raw.trim().substringAfter('\n',"").take(165)
            if(preview.isNotBlank())box(card,text(preview,14,if(dark)muted else 0xff494358.toInt()).apply{
                maxLines=if(grid)6 else 3;ellipsize=android.text.TextUtils.TruncateAt.END;setLineSpacing(0f,1.16f)
            },gap=7)
            val meta=Organize.label(a,id)
            val info=if(list)raw.lines().count{it.startsWith("☑ ")}.toString()+"/"+raw.lines().count{it.isNotBlank()}+" 完成" else ""
            val desc=listOf(info,meta,Deadlines.label(a,id)).filter{it.isNotBlank()}.joinToString(" · ")
            if(desc.isNotEmpty())box(card,text(desc,12,muted).apply{maxLines=3},gap=10)
            touch(card){
                if(!batching){book.select(id);open()}
                else {if(!selected.add(id))selected.remove(id);show(tab,true)}
            }
            card.setOnLongClickListener{batching=true;selected.add(id);show(tab,true);true}
            val h=72+minOf(6,preview.length/9+preview.count{it=='\n'})*20+(if(image.isEmpty())0 else 96)+(if(desc.isEmpty())0 else 24)
            if(!grid || l<=r){box(left,card,gap=10);l+=h}else{box(right,card,gap=10);r+=h}
        }
    }
    fun remove(){
        val ids=selected.toList()
        AlertDialog.Builder(a).setTitle("删除 "+ids.size+" 条便签？").setMessage("移入回收站，保留 30 天。提醒和关联将移除。")
            .setNegativeButton("取消",null).setPositiveButton("删除"){_,_->
                val old=book.current
                ids.forEach{id->if(id in book.notes){book.select(id);Reminders.cancel(a,id);book.delete()}}
                if(old in book.notes)book.select(old)
                Paper.clean(a);PinPlan.sync(a);Timers.syncDay(a)
                open();show()
            }.show()
    }
}
