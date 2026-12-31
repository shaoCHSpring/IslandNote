package com.islandnote

import android.app.*
import android.content.*
import java.time.*

object Scenes {
    private val names=listOf("早晨","上课","午休","晚上")
    private val times=listOf(420,480,720,1080)
    private fun minute(c:Context,i:Int)=c.store().getInt("minute.$i",times[i])
    private fun id(c:Context,i:Int)=c.store().getString("scene.$i","").orEmpty()
    private fun active(c:Context,b:Notebook)=names.indices.filter{id(c,it) in b.notes}
    fun remove(c:Context,key:String){
        for(i in names.indices)if(id(c,i)==key)c.store().edit().remove("scene.$i").apply()
    }
    // One alarm shared with the display window. Manual changes last until the next boundary.
    fun next(c:Context):Long {
        val db=c.store()
        if(!db.getBoolean("scenes",false))return Long.MAX_VALUE
        val b=Notebook(c)
        val z=ZonedDateTime.now()
        val edges=active(c,b).flatMap{i->
            (-1L..1L).map{d->
                val t=z.toLocalDate().plusDays(d).atTime(LocalTime.ofSecondOfDay(minute(c,i)*60L))
                    .atZone(z.zone).toInstant().toEpochMilli()
                t to id(c,i)
            }
        }
        val now=z.toInstant().toEpochMilli()
        val last=edges.filter{it.first<=now}.maxByOrNull{it.first}?:return Long.MAX_VALUE
        if(db.getLong("lastScene",0)!=last.first){
            db.edit().putLong("lastScene",last.first).apply()
            if(last.second!=b.pinned){b.target(last.second);b.pin(true)}
        }
        return edges.filter{it.first>now}.minOf{it.first}
    }
    fun show(a:Activity,b:Notebook){
        val db=a.store()
        val on=db.getBoolean("scenes",false)
        val items=names.mapIndexed{i,s->
            val t=minute(a,i)
            s+"  %02d:%02d  ·  ".format(t/60,t%60)+(if(id(a,i) in b.notes)b.title(id(a,i)).take(12) else "未设置")
        }
        fun sync(){
            db.edit().remove("lastScene").apply()
            PinPlan.sync(a)
            show(a,b)
        }
        a.choices("场景便签\n常驻开启后按时间切换，临时常驻优先。手动切换保留至下一场景。",items+if(on)"关闭自动切换" else "开启自动切换"){i->
            if(i==names.size){
                if(!on && active(a,b).isEmpty())a.tip("请先给场景选择便签")
                else{
                    db.edit().putBoolean("scenes",!on).apply()
                    if(!on && !Prefs.enabled(a))a.tip("已设好场景，打开常驻后生效")
                    sync()
                }
            }else{
                val ids=b.notes
                a.choices(names[i]+" · 选择便签",listOf("清除此场景")+ids.map{b.title(it)}){j->
                    if(j==0){db.edit().remove("scene.$i").apply();sync()}
                    else{
                        val t=minute(a,i)
                        TimePickerDialog(a,{_,h,m->
                            val value=h*60+m
                            if(active(a,b).any{it!=i && minute(a,it)==value})a.tip("与其他场景时间重复，请重新选择")
                            else db.edit().putInt("minute.$i",value).putString("scene.$i",ids[j-1]).apply()
                            sync()
                        },t/60,t%60,true).apply{setTitle(names[i]+"开始时间");show()}
                    }
                }
            }
        }
    }
}
