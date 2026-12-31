package com.islandnote

import android.app.*
import android.content.*
import android.widget.*
import java.time.*
import java.time.format.DateTimeFormatter

object Deadlines {
    fun time(c:Context,id:String)=c.store().getLong("end.$id",0L)
    fun urgent(c:Context,id:String):Boolean{
        val now=System.currentTimeMillis()
        val p=c.store()
        val day=p.getLong("until.$id",-1)
        return p.getBoolean("important.$id",false) || listOf(time(c,id),Reminders.time(c,id),p.getLong("later.$id",0))
            .any{it-now in 1L..3600000L} || (time(c,id)==0L && day==LocalDate.now().toEpochDay())
    }
    fun label(c:Context,id:String):String{
        val end=time(c,id)
        if(end>0)return if(end<=System.currentTimeMillis())"已到期" else
            Instant.ofEpochMilli(end).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("M月d日 HH:mm:ss"))
        val day=c.store().getLong("until.$id",-1)
        return if(day<0)"" else LocalDate.ofEpochDay(day).toString()
    }
    fun clock(end:Long):String{
        val s=(end-System.currentTimeMillis()+999)/1000
        if(s<=0)return "已到期"
        return (if(s>=86400)(s/86400).toString()+"天 " else "")+"%02d:%02d:%02d".format(s/3600%24,s/60%60,s%60)
    }
    fun choose(a:Activity,b:Notebook,done:()->Unit){
        val today=LocalDate.now()
        val initial=if(b.until>=today.toEpochDay())LocalDate.ofEpochDay(b.until) else today
        fun save(day:Long,end:Long){
            b.until=day
            a.store().edit().putLong("end."+b.current,end).putLong("start."+b.current,System.currentTimeMillis()).apply()
            if(Prefs.enabled(a))PinPlan.sync(a)
            Timers.syncDay(a);MemoWidget.later(a);done()
        }
        a.choices(label(a,b.current).ifBlank{"倒计时"},listOf("按日期","精确到秒")+if(b.until>=0)listOf("移除倒计时") else emptyList()){i->
            if(i==2)save(-1,0)
            else DatePickerDialog(a,{_,y,m,d->
                val date=LocalDate.of(y,m+1,d)
                if(i==0)save(date.toEpochDay(),0)
                else{
                    val t=LocalTime.now().plusMinutes(5)
                    val panel=LinearLayout(a).apply{gravity=17;setPadding(a.dp(12),0,a.dp(12),0)}
                    fun column(label:String,limit:Int,initial:Int):NumberPicker{
                        val wheel=NumberPicker(a).apply{
                            maxValue=limit
                            value=initial
                            setFormatter{"%02d".format(it)}
                        }
                        val group=LinearLayout(a).apply{
                            orientation=1;gravity=17
                            addView(TextView(a).apply{text=label})
                            addView(wheel)
                        }
                        panel.addView(group,LinearLayout.LayoutParams(0,-2,1f))
                        return wheel
                    }
                    val hours=column("时",23,t.hour)
                    val minutes=column("分",59,t.minute)
                    val seconds=column("秒",59,0)
                    AlertDialog.Builder(a).setTitle(date.toString()).setView(ScrollView(a).apply{addView(panel)})
                        .setNegativeButton("取消",null).setPositiveButton("确定"){_,_->
                            hours.clearFocus();minutes.clearFocus();seconds.clearFocus()
                            val end=date.atTime(hours.value,minutes.value,seconds.value).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                            if(end<=System.currentTimeMillis())a.tip("请选择未来的时间")else save(date.toEpochDay(),end)
                        }.show()
                }
            },initial.year,initial.monthValue-1,initial.dayOfMonth).apply{datePicker.minDate=System.currentTimeMillis();show()}
        }
    }
}
