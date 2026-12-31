package com.islandnote

import android.app.*
import android.content.*
import android.widget.*
import java.time.*

object Organize {
    fun meta(c:Context,id:String,key:String)=c.store().getString("$key.$id","").orEmpty()
    fun tags(s:String)=s.split(' ', ',', '，','、','#','\n').map{it.trim()}.filter{it.isNotBlank()}.distinct()
    fun label(c:Context,id:String)= (listOf(meta(c,id,"folder"))+tags(meta(c,id,"tags")).map{"#$it"}).filter{it.isNotEmpty()}.joinToString("  ")
    fun edit(a:Activity,b:Notebook,refresh:()->Unit){
        val id=b.current
        val folders=b.notes.map{meta(a,it,"folder")}.filter{it.isNotEmpty()}.distinct()
        val panel=LinearLayout(a).apply{orientation=LinearLayout.VERTICAL;setPadding(a.dp(18),a.dp(8),a.dp(18),0)}
        val folder=AutoCompleteTextView(a).apply{
            hint="文件夹 · 可输入新名称"
            setSingleLine()
            setAdapter(ArrayAdapter(a,android.R.layout.simple_dropdown_item_1line,folders))
            setText(meta(a,id,"folder"),false)
            setOnClickListener{showDropDown()}
        }
        val tags=EditText(a).apply{hint="多个标签用空格或逗号分隔";setSingleLine();setText(meta(a,id,"tags"))}
        panel.addView(folder);panel.addView(tags)
        AlertDialog.Builder(a).setTitle("文件夹与标签").setView(panel).setNegativeButton("取消",null)
            .setPositiveButton("保存"){_,_->
                a.store().edit().putString("folder.$id",folder.text.toString().trim().take(40))
                    .putString("tags.$id",Organize.tags(tags.text.toString()).take(20).joinToString(" "){it.take(32)}).apply()
                refresh()
            }.show()
    }
    fun templates(a:Activity,b:Notebook,open:()->Unit){
        val presets=listOf("高考倒计时","今日学习计划","购物清单","日记","课堂笔记","旅行准备")
        a.choices("从模板新建",presets+"我的模板 · 保存与使用"){i->
            if(i==presets.size)return@choices CollectionTools.templates(a,b,open)
            if(i==0){
                val today=LocalDate.now()
                var date=LocalDate.of(today.year,6,7)
                if(date<today)date=date.plusYears(1)
                DatePickerDialog(a,{_,y,m,d->
                    val target=LocalDate.of(y,m+1,d)
                    b.create()
                    b.save("高考倒计时\n今天也向目标迈进一步。")
                    b.island="高考"
                    b.until=target.toEpochDay()
                    Timers.syncDay(a)
                    open()
                    a.tip("开启常驻后可以在通知里查看倒计时")
                },date.year,date.monthValue-1,date.dayOfMonth).apply{
                    setTitle("请按当地考试安排确认日期")
                    datePicker.minDate=System.currentTimeMillis()
                    show()
                }
            }else{
                val text=listOf("","复习昨天的知识点\n完成作业\n整理错题\n预习明天的课程","水果\n蔬菜\n日用品",
                    "# "+LocalDate.now()+"\n\n**今天发生的事**\n\n**明天的期待**\n",
                    "# 课堂笔记\n\n## 重点\n- \n\n## 疑问\n- \n\n## 课后复习\n",
                    "证件\n充电器\n换洗衣物\n洗漱用品")[i]
                b.create()
                b.save(text,i in listOf(1,2,5))
                b.markdown=i==3||i==4
                open()
            }
        }
    }
}
