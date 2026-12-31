package com.islandnote

import android.app.*
import android.content.*

object PinQueue {
    fun menu(a:Activity,b:Notebook,done:()->Unit){
        val p=a.store()
        val minutes=p.getInt("rotateMinutes",0)
        val smart=p.getBoolean("priority",false)
        val ids=b.notes.filter{b.body(it).isNotBlank()}
        val chosen=p.getStringSet("rotateIds",emptySet()).orEmpty().intersect(ids.toSet()).toMutableSet()
        val options=listOf("选择便签 · 已选 "+chosen.size+" 条","多便签轮播 · "+if(minutes>0)"每 $minutes 分钟" else "关",
            "智能常驻优先级 · "+if(smart)"开" else "关")
        fun update(){
            p.edit().remove("rotationAt").apply()
            done()
            if(!Prefs.enabled(a))a.tip("已保存，开启常驻后生效")
            menu(a,b,done)
        }
        a.choices("轮播与优先级\n仅显示所选便签。临时常驻和场景模式优先。智能模式优先显示一小时内最早到期的事项，其次是标为重要的便签。",options){i->
            if(i==0){
                if(ids.isEmpty())return@choices a.tip("请先添加非空便签")
                AlertDialog.Builder(a).setTitle("允许展示在通知与岛上")
                    .setMultiChoiceItems(ids.mapIndexed{n,id->(n+1).toString()+" · "+b.title(id)+if(id==b.current)"（当前）" else ""}.toTypedArray(),BooleanArray(ids.size){ids[it] in chosen}){_,index,on->
                        if(on)chosen.add(ids[index])else chosen.remove(ids[index])
                    }.setPositiveButton("保存"){_,_->
                        val e=p.edit().putStringSet("rotateIds",chosen.toSet())
                        if(chosen.size<2)e.putInt("rotateMinutes",0).putBoolean("priority",false)
                        e.apply();update()
                    }.setNegativeButton("取消",null).show()
            }else if(chosen.size<2 && !(i==1 && minutes>0 || i==2 && smart))a.tip("请先选择至少两条便签")
            else if(i==1){
                val values=listOf(0,1,5,15,30,60)
                a.choices("轮播间隔",values.map{if(it==0)"关闭" else "$it 分钟"}){n->
                    p.edit().putInt("rotateMinutes",values[n]).apply();update()
                }
            }else{p.edit().putBoolean("priority",!smart).apply();update()}
        }
    }

    fun next(c:Context):Long{
        val db=c.store()
        val period=db.getInt("rotateMinutes",0)*60000L
        val smart=db.getBoolean("priority",false)
        if(period==0L && !smart)return Long.MAX_VALUE
        val b=Notebook(c)
        val pool=db.getStringSet("rotateIds",emptySet()).orEmpty()
        val ids=b.notes.filter{it in pool && b.body(it).isNotBlank()}
        if(ids.isEmpty())return Long.MAX_VALUE
        val now=System.currentTimeMillis()
        var next=Long.MAX_VALUE
        val times=mutableMapOf<String,Long>()
        for(id in ids)if(smart){
            if(b.flag("list",id) && b.body(id).lines().all{it.isBlank()||it.startsWith("☑ ")})continue
            val t=listOf(Deadlines.time(c,id),Reminders.time(c,id),db.getLong("later.$id",0)).filter{it>now}.minOrNull()
            if(t!=null)next=minOf(next,if(t-now>3600000)t-3600000 else t)
            if(t!=null && t-now<=3600000)times[id]=t
            else if(Deadlines.urgent(c,id))times[id]=Long.MAX_VALUE
        }
        val best=times.values.minOrNull()
        val queue=if(best==null)ids else ids.filter{times[it]==best}
        val index=queue.indexOf(b.pinned)
        var target=if(index<0)queue.first() else queue[index]
        if(period>0 && queue.size>1){
            var edge=db.getLong("rotationAt",0)
            if(edge<=now || index<0 || edge>now+period){
                if(edge in 1..now && index>=0)target=queue[(index+1)%queue.size]
                edge=now+period
                db.edit().putLong("rotationAt",edge).apply()
            }
            next=minOf(next,edge)
        }
        if(target!=b.pinned){b.target(target);b.pin(true)}
        return next
    }
}
