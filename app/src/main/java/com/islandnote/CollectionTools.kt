package com.islandnote

import android.app.*
import android.content.*
import android.widget.*
import java.time.*
import java.time.format.DateTimeFormatter
import org.json.JSONObject
import java.util.UUID

object CollectionTools {
    private const val DAY=86400000L
    private fun entries(c:Context)=c.store().all.filterKeys{it.startsWith("trash.")}
        .map{it.key.removePrefix("trash.") to it.value as Long}.sortedByDescending{it.second}

    private fun purge(c:Context,id:String){
        val db=c.store()
        if(!db.contains("trash.$id") || id in Notebook(c).notes)return
        val edit=db.edit()
        for(key in "trash body list md chip reset until paper photo color size folder tags images top star quad end start important".split(" "))
            edit.remove("$key.$id")
        edit.apply()
    }
    fun expire(c:Context){
        for((id,t) in entries(c))if(System.currentTimeMillis()-t>=30*DAY)purge(c,id)
    }
    fun bin(a:Activity,b:Notebook,open:()->Unit){
        expire(a)
        val rows=entries(a)
        if(rows.isEmpty())return a.tip("回收站为空，删除的便签保留 30 天")
        a.choices("回收站 · 保留 30 天",rows.map{(id,t)->b.title(id)+"  ·  剩余 "+(30-(System.currentTimeMillis()-t)/DAY).coerceIn(1,30)+" 天"}){i->
            val id=rows[i].first
            AlertDialog.Builder(a).setTitle(b.title(id)).setMessage(b.body(id).take(150)+"\n\n恢复保留附图和样式，不重新开启提醒、关联或常驻。")
                .setPositiveButton("恢复"){_,_->
                    val p=a.store()
                    if(p.contains("trash.$id") && id !in b.notes){
                        p.edit().remove("trash.$id").putString("order",id+","+p.getString("order","first")).apply()
                        b.reload();b.select(id);Timers.syncDay(a);open()
                    }
                }.setNeutralButton("彻底删除"){_,_->
                    AlertDialog.Builder(a).setTitle("从回收站永久删除？").setMessage("此前独立保存的历史记录和备份不受影响。")
                        .setNegativeButton("取消",null).setPositiveButton("永久删除"){_,_->purge(a,id);Paper.clean(a);bin(a,b,open)}.show()
                }.setNegativeButton("取消",null).show()
        }
    }
    fun templates(a:Activity,b:Notebook,open:()->Unit){
        val db=a.store()
        val items=db.all.filterKeys{it.startsWith("template.")}.map{it.key to JSONObject(it.value as String)}
            .sortedBy{it.second.optString("name")}
        a.choices("我的模板",listOf("＋ 将当前便签另存为模板")+items.map{it.second.getString("name")}){i->
            if(i==0){
                if(b.body().isBlank())return@choices a.tip("请先输入模板正文")
                a.ask("模板名称",b.title(b.current),40){name->
                    if(name.isBlank())return@ask
                    val row=JSONObject().put("name",name).put("body",b.body()).put("list",b.checklist())
                        .put("md",b.markdown).put("size",b.size()).put("color",b.color()).put("paper",b.paper()).put("photo",b.photo())
                    db.edit().putString("template."+UUID.randomUUID(),row.toString()).apply()
                    a.tip("已保存模板，包含正文与样式，不含附图、提醒")
                }
            }else{
                val (key,row)=items[i-1]
                AlertDialog.Builder(a).setTitle(row.getString("name")).setMessage(row.getString("body").take(250))
                    .setPositiveButton("新建副本"){_,_->b.create(row);open()}
                    .setNeutralButton("删除模板"){_,_->
                        AlertDialog.Builder(a).setMessage("删除模板？不影响已创建的便签。").setPositiveButton("删除"){_,_->
                            db.edit().remove(key).apply();templates(a,b,open)
                        }.setNegativeButton("取消",null).show()
                    }.setNegativeButton("取消",null).show()
            }
        }
    }
    fun calendar(a:Activity,b:Notebook,open:()->Unit){
        val panel=LinearLayout(a).apply{orientation=1}
        val calendar=CalendarView(a)
        val results=LinearLayout(a).apply{orientation=1;setPadding(a.dp(16),0,a.dp(16),a.dp(12))}
        panel.addView(calendar,-1,-2);panel.addView(results,-1,-2)
        val dialog=AlertDialog.Builder(a).setTitle("日历 · 提醒与截止日")
            .setView(ScrollView(a).apply{addView(panel)}).setNegativeButton("关闭",null).create()
        fun show(day:LocalDate){
            results.removeAllViews()
            val zone=ZoneId.systemDefault()
            val start=day.atStartOfDay(zone).toInstant().toEpochMilli()
            val end=day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val db=a.store()
            val matches=mutableListOf<Pair<String,String>>()
            for(id in b.notes){
                val at=Reminders.time(a,id)
                val days=Reminders.interval(a,id)
                val next=if(at>0 && at<start && days!=0)Reminders.next(at,days,start-1) else at
                val due=Deadlines.time(a,id)
                for((time,title) in listOf(next to "提醒",db.getLong("later.$id",0) to "稍后提醒",due to "截止")){
                    if(time in start until end)matches+=id to (Instant.ofEpochMilli(time).atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm"))+"  "+title)
                }
                if(due==0L && db.getLong("until.$id",-1)==day.toEpochDay())matches+=id to "全天  倒计时"
            }
            results.addView(TextView(a).apply{text="$day   ·   "+if(matches.isEmpty())"暂无安排" else matches.size.toString()+" 项安排"})
            for((id,time) in matches.sortedBy{it.second})results.addView(Button(a,null,0,R.style.IslandButton).apply{
                text=time+"  ·  "+b.title(id)
                setOnClickListener{dialog.dismiss();b.select(id);open()}
            },-1,-2)
        }
        calendar.setOnDateChangeListener{_,y,m,d->show(LocalDate.of(y,m+1,d))}
        show(LocalDate.now());dialog.show()
    }
}
