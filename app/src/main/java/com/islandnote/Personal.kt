package com.islandnote

import android.app.*
import android.content.*
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*
import java.io.File

object Personal {
    private val names=listOf("清单","样式","提醒","转图片","倒计时","番茄钟")
    private val ids=listOf(R.id.tasks,R.id.style_note,R.id.remind,R.id.export_image,R.id.countdown,R.id.focus_clock)
    private val colors=listOf(0,R.style.MintTone,R.style.RoseTone,R.style.OceanTone,R.style.AmberTone)
    fun palette(a:Activity){
        val res=colors[a.store().getInt("tone",0)]
        if(res!=0)a.theme.applyStyle(res,true)
    }
    private var cached:Typeface?=null
    fun clear(){cached=null}
    fun font(c:Context):Typeface{
        if(cached==null)cached=runCatching{Typeface.createFromFile(File(c.noBackupFilesDir,"note.font"))}.getOrDefault(Typeface.DEFAULT)
        return cached?:Typeface.DEFAULT
    }
    private fun order(a:Activity)=a.store().getString("home","0,1,2,3,4,5").orEmpty().split(",").mapNotNull{it.toIntOrNull()}.filter{it in names.indices}.distinct()
    fun layout(a:Activity){
        val actions=ids.map{a.findViewById<TextView>(it)}
        val bars=listOf(actions[0].parent as LinearLayout, actions[4].parent as LinearLayout)
        bars.forEach{it.removeAllViews()}
        val order=order(a)
        val split=when(order.size){5->3;else->4}
        (order+(names.indices-order.toSet())).forEachIndexed{i,k->
            val row=if(i<split)0 else 1
            val v=actions[k]
            v.visibility=if(i<order.size)View.VISIBLE else View.GONE
            if(k>=4 && row==0 && minOf(split,order.size)>2){
                val icon=if(k==4) R.drawable.ic_day else R.drawable.ic_timer
                v.setCompoundDrawablesRelativeWithIntrinsicBounds(0,icon,0,0)
                v.setPadding(0,a.dp(10),0,a.dp(10))
                v.minHeight=a.dp(76)
            }
            bars[row].addView(v)
        }
        bars[0].visibility=if(order.isEmpty())View.GONE else View.VISIBLE
        bars[1].visibility=if(order.size<=split)View.GONE else View.VISIBLE
        if(a.store().getBoolean("glass",false)){
            val bg=a.getColor(R.color.bg)
            val night=Color.red(bg)<128
            fun wash(tone:Int)=Color.rgb((Color.red(bg)*4+Color.red(tone))/5,(Color.green(bg)*4+Color.green(tone))/5,(Color.blue(bg)*4+Color.blue(tone))/5)
            val page=a.findViewById<ScrollView>(R.id.page)
            page.background=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(wash(0x9174ed),bg,wash(0x46c9c2)))
            val group=page.getChildAt(0) as LinearLayout
            for(i in group.childCount-2 until group.childCount)group.getChildAt(i).background=GradientDrawable().apply{
                cornerRadius=a.dp(22).toFloat()
                setColor(if(night)0x99272834.toInt() else 0x99ffffff.toInt())
                setStroke(a.dp(1),if(night)0x28ffffff else 0xbbffffff.toInt())
            }
        }
    }
    fun show(a:MainActivity){
        val db=a.store()
        a.choices("个性化",listOf("主题色","自定义字体","毛玻璃效果 · "+if(db.getBoolean("glass",false))"开" else "关",
            "首页快捷功能","桌面小组件样式","通知图标与上岛样式","分享图片水印")){i->
            when(i){
                0->a.choices("主题色 · 将关闭动态取色",listOf("经典紫","松石绿","蔷薇粉","海洋蓝","琥珀橙","自定义主题色")){k->
                    if(k==5)Colors.choose(a) else {
                        db.edit().putBoolean("dynamic",false).remove("customColor").putInt("tone",k).apply()
                        a.recreate()
                    }
                }
                1->a.choices("便签字体",listOf("导入 TTF / OTF","恢复系统字体")){k->
                    if(k==0)Documents.pick(a,815)
                    else {File(a.noBackupFilesDir,"note.font").delete();clear();a.recreate()}
                }
                2->{db.edit().putBoolean("glass",!db.getBoolean("glass",false)).apply();a.recreate()}
                3->customize(a)
                4->a.choices("桌面小组件 · 长按桌面添加",listOf("浅紫便签","墨色卡片","薄荷清单")){v->
                    db.edit().putInt("widget",v).apply();MemoWidget.refresh(a)
                }
                5->a.pinOptions()
                else->a.ask("图片水印 · 留空隐藏",db.getString("watermark","灵动便签").orEmpty(),14){s->db.edit().putString("watermark",s).apply()}
            }
        }
    }
    private fun customize(a:Activity){
        val selected=order(a).toMutableSet()
        val all=(order(a)+(names.indices-selected)).toMutableList()
        val rows=LinearLayout(a).apply{orientation=LinearLayout.VERTICAL}
        fun draw(){
            rows.removeAllViews()
            all.forEachIndexed{i,k->
                val line=LinearLayout(a).apply{gravity=Gravity.CENTER_VERTICAL;setPadding(a.dp(18),0,a.dp(12),0)}
                line.addView(CheckBox(a).apply{
                    text=names[k]
                    isChecked=k in selected
                    setOnCheckedChangeListener{_,checked->if(checked)selected.add(k) else selected.remove(k)}
                },LinearLayout.LayoutParams(0,a.dp(50),1f))
                for(d in listOf(-1,1))line.addView(Button(a).apply{
                    text=if(d<0)"↑" else "↓"
                    isEnabled=i+d in all.indices
                    setOnClickListener{java.util.Collections.swap(all,i,i+d);draw()}
                },a.dp(52),a.dp(48))
                rows.addView(line)
            }
        }
        draw()
        AlertDialog.Builder(a).setTitle("勾选显示 · 箭头排序").setView(ScrollView(a).apply{addView(rows)})
            .setNegativeButton("取消",null).setNeutralButton("重置"){_,_->a.store().edit().remove("home").apply();a.recreate()}
            .setPositiveButton("应用"){_,_->a.store().edit().putString("home",all.filter{it in selected}.joinToString(",")).apply();a.recreate()}.show()
    }
}
