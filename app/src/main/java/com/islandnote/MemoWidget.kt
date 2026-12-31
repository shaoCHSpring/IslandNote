package com.islandnote

import android.app.*
import android.appwidget.*
import android.content.*
import android.net.Uri
import android.os.*
import android.widget.RemoteViews

class MemoWidget:AppWidgetProvider(){
    override fun onReceive(c:Context,i:Intent){
        if(i.action!="com.islandnote.TICK")return super.onReceive(c,i)
        if(c.getSystemService(KeyguardManager::class.java).isDeviceLocked || c.store().getBoolean("secret",false))return
        Timers.syncDay(c)
        val b=Notebook(c)
        val id=b.pinned?:b.current
        if(id!=i.data?.lastPathSegment || (b.pinned!=null && !PinPlan.visible(c)))return refresh(c)
        b.target(id)
        val lines=b.body().lines().toMutableList()
        val index=i.getIntExtra("line",-1)
        if(!b.checklist() || index !in lines.indices || lines[index]!=i.getStringExtra("old"))return refresh(c)
        val old=lines[index]
        lines[index]=if(old.startsWith("☑ "))old.drop(2) else "☑ "+old.removePrefix("☐ ")
        b.save(lines.joinToString("\n"),true,recordHistory=false)
        if(b.isPinned)Timers.refreshNote(c)
        refresh(c)
    }
    override fun onUpdate(c:Context,m:AppWidgetManager,ids:IntArray)=refresh(c)
    companion object{
        private val handler=Handler(Looper.getMainLooper())
        private var pending:Runnable?=null
        fun later(c:Context){
            val app=c.applicationContext
            pending?.let{handler.removeCallbacks(it)}
            pending=Runnable{refresh(app)}.also{handler.postDelayed(it,500)}
        }
        fun refresh(c:Context){
            val manager=AppWidgetManager.getInstance(c)?:return
            val ids=manager.getAppWidgetIds(ComponentName(c,MemoWidget::class.java))
            if(ids.isEmpty())return
            val b=Notebook(c)
            val hidden=c.store().getBoolean("secret",false) || (b.pinned!=null && !PinPlan.visible(c))
            b.pinned?.let{b.targetPinned(it)}
            val theme=c.store().getInt("widget",0)
            val views=RemoteViews(c.packageName,R.layout.widget_card)
            val opacity=255*(4-c.store().getInt("alpha",0))/4
            val base=listOf(0xede6ff,0x20212b,0xd8f5eb)[theme]
            if(opacity==255)views.setInt(R.id.card_root,"setBackgroundResource",listOf(R.drawable.widget_lilac,R.drawable.widget_dark,R.drawable.widget_mint)[theme])
            else views.setInt(R.id.card_root,"setBackgroundColor",base or (opacity shl 24))
            views.setTextColor(R.id.card_label,listOf(0xff594697,0xffcbbaff,0xff136752)[theme].toInt())
            views.setTextColor(R.id.card_body,if(theme==1)0xfffafafa.toInt() else 0xff262335.toInt())
            views.setTextViewText(R.id.card_label,if(hidden)"灵动便签" else b.island.ifEmpty{b.days().ifEmpty{"灵动便签"}})
            views.setTextViewText(R.id.card_body,if(hidden)"点按打开便签" else b.rendered().take(700).ifBlank{"轻触记录想法"})
            val tasks=if(!hidden && b.checklist())b.body().lines().withIndex().filter{it.value.isNotBlank()}.take(3) else emptyList()
            views.setViewVisibility(R.id.card_body,if(tasks.isEmpty())0 else 8)
            listOf(R.id.widget_line0,R.id.widget_line1,R.id.widget_line2).forEachIndexed{k,line->
                val item=tasks.getOrNull(k)
                views.setViewVisibility(line,if(item==null)8 else 0)
                if(item!=null){
                    val text=item.value
                    views.setTextViewText(line,if(text.startsWith("☑ "))text.take(100) else "☐ "+text.removePrefix("☐ ").take(100))
                    views.setTextColor(line,if(theme==1)0xfffafafa.toInt() else 0xff262335.toInt())
                    val action=Intent(c,MemoWidget::class.java).setAction("com.islandnote.TICK")
                        .setData(Uri.parse("islandnote://tick/"+item.index+"/"+b.current))
                        .putExtra("line",item.index).putExtra("old",text.take(10000))
                    views.setOnClickPendingIntent(line,PendingIntent.getBroadcast(c,k,action,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                }
            }
            val intent=Intent(c,MainActivity::class.java).setData(Uri.parse("islandnote://reminder/"+b.current))
            views.setOnClickPendingIntent(R.id.card_root,PendingIntent.getActivity(c,85,intent,PendingIntent.FLAG_IMMUTABLE))
            manager.updateAppWidget(ids,views)
        }
    }
}
