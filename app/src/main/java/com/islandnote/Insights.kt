package com.islandnote

import android.app.*
import android.content.*
import android.widget.*
import java.time.*
import java.util.UUID

object Insights {
    private fun day()=LocalDate.now()
    private fun habits(c:Context)=c.store().getStringSet("habits",emptySet()).orEmpty().toList().sorted()
    private fun done(c:Context,date:LocalDate)=c.store().getStringSet("checks.$date",emptySet()).orEmpty()
    fun mark(c:Context,id:String,index:String,value:Boolean){
        val db=c.store()
        val key="tasks."+day()
        val set=db.getStringSet(key,emptySet()).orEmpty().toMutableSet()
        if(value)set.add("$id.$index") else set.remove("$id.$index")
        db.edit().putStringSet(key,set).apply()
    }
    fun focus(c:Context,ms:Long){
        val db=c.store()
        val date=day()
        db.edit().putLong("duration.$date",db.getLong("duration.$date",0)+ms)
            .putInt("rounds.$date",db.getInt("rounds.$date",0)+1).apply()
    }
    fun summary(c:Context,date:LocalDate,count:Int=1):String{
        val db=c.store()
        val dates=(0 until count).map{date.minusDays(it.toLong())}
        val tasks=dates.sumOf{db.getStringSet("tasks.$it", emptySet()).orEmpty().size}
        val checks=dates.sumOf{done(c,it).size}
        val minutes=dates.sumOf{db.getLong("duration.$it",0L)}/60000
        val rounds=dates.sumOf{db.getInt("rounds.$it",0)}
        return "完成 $tasks 项    打卡 $checks 次\n专注 $minutes 分钟    $rounds 轮"
    }
    fun show(a:Activity,b:Notebook,open:()->Unit){
        a.choices("今天 · "+day()+"\n"+summary(a,day()),listOf("每日完成情况","习惯打卡","番茄钟统计","日历","四象限管理","近七天总结")){i->
            val date=day()
            when(i){
                1->habitMenu(a)
                3->{
                    val view=CalendarView(a)
                    val detail=TextView(a).apply{setPadding(48,24,48,36);textSize=16f}
                    fun update(d:LocalDate){
                        val ids=b.notes.filter{
                            val t=Reminders.time(a,it)
                            a.store().getLong("until.$it",-1)==d.toEpochDay() ||
                                t>0 && Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).toLocalDate()==d
                        }
                        detail.text="$d\n"+summary(a,d)+if(ids.isEmpty())"" else "\n到期或提醒 · "+ids.joinToString("、"){b.title(it)}
                    }
                    update(date)
                    view.setOnDateChangeListener{_,y,m,d->update(LocalDate.of(y,m+1,d))}
                    val panel=LinearLayout(a).apply{orientation=LinearLayout.VERTICAL;addView(view);addView(detail)}
                    AlertDialog.Builder(a).setView(ScrollView(a).apply{addView(panel)}).setPositiveButton("关闭",null).show()
                }
                4->{
                    val labels=listOf("未分类","重要且紧急","重要不紧急","紧急不重要","不重要不紧急")
                    a.choices("四象限 · 按便签分类",listOf("设置当前便签的象限")+labels.mapIndexed{k,s->
                        s+"  ·  "+b.notes.count{a.store().getInt("quad.$it",0)==k}
                    }){q->
                        if(q==0)a.choices("设置象限",labels){k->a.store().edit().putInt("quad."+b.current,k).apply();a.tip(labels[k])}
                        else{
                            val ids=b.notes.filter{a.store().getInt("quad.$it",0)==q-1}
                            if(ids.isEmpty())a.tip("这个分组还没有便签")
                            else a.choices(labels[q-1],ids.map{b.title(it)}){k->b.select(ids[k]);open()}
                        }
                    }
                }
                else->{
                    val n=if(i==5)7 else 30
                    val lines=(0 until n).map{
                        val d=date.minusDays(it.toLong())
                        d.toString()+"    "+(if(i==2)summary(a,d).substringAfter('\n') else summary(a,d).substringBefore('\n'))
                    }
                    a.choices("近 $n 天\n"+summary(a,date,n),lines){k->
                        val d=date.minusDays(k.toLong())
                        AlertDialog.Builder(a).setTitle(d.toString()).setMessage(summary(a,d)).setPositiveButton("关闭",null).show()
                    }
                }
            }
        }
    }
    private fun habitMenu(a:Activity){
        val db=a.store()
        val entries=habits(a)
        val date=day()
        val ids=done(a,date)
        val labels=entries.map{entry->
            val id=entry.substringBefore(':')
            var d=if(id in ids)date else date.minusDays(1)
            var streak=0
            while(id in done(a,d)){streak++;d=d.minusDays(1)}
            (if(id in ids)"✓  " else "○  ")+entry.substringAfter(':')+"  ·  连续 $streak 天"
        }
        a.choices("习惯 · 点击打卡或撤销",labels+"＋ 添加习惯"+if(entries.isEmpty())emptyList() else listOf("移除习惯")){i->
            when{
                i<entries.size->{
                    val id=entries[i].substringBefore(':')
                    db.edit().putStringSet("checks.$date",if(id in ids)ids-id else ids+id).apply()
                    habitMenu(a)
                }
                i==entries.size->a.ask("新习惯",max=32){s->
                    if(s.isNotBlank())db.edit().putStringSet("habits",(entries+(UUID.randomUUID().toString()+":"+s)).toSet()).apply()
                    habitMenu(a)
                }
                else->a.choices("移除习惯 · 保留以往统计",entries.map{it.substringAfter(':')}){k->
                    db.edit().putStringSet("habits",(entries-entries[k]).toSet()).apply()
                    habitMenu(a)
                }
            }
        }
    }
}
