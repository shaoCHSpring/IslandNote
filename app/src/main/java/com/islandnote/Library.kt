package com.islandnote

import android.app.*
import android.view.*
import android.widget.*

object Library {
    private class Drag(val parent:View,val index:Int)
    fun handle(row:View,group:View,index:Int, move:(Int,Int)->Unit){
        row.setOnLongClickListener{
            it.startDragAndDrop(null,View.DragShadowBuilder(it),Drag(group,index),0)
        }
        row.setOnDragListener{view,event->
            val item=event.localState as? Drag
            if(item==null || item.parent!==group) false else{
                when(event.action){
                    DragEvent.ACTION_DRAG_ENTERED->view.alpha=.5f
                    DragEvent.ACTION_DRAG_EXITED,DragEvent.ACTION_DRAG_ENDED->view.alpha=1f
                    DragEvent.ACTION_DRAG_LOCATION->{
                        val scroller=generateSequence<View>(group){it.parent as? View}.filterIsInstance<ScrollView>().firstOrNull()
                        if(scroller!=null){
                            val pos=IntArray(2)
                            view.getLocationOnScreen(pos)
                            val y=event.y+pos[1]
                            scroller.getLocationOnScreen(pos)
                            val dy=y-pos[1]
                            val edge=view.context.dp(38)
                            if(dy<edge) scroller.scrollBy(0,-12)
                            if(dy>scroller.height-edge)scroller.scrollBy(0,12)
                        }
                    }
                    DragEvent.ACTION_DROP->{
                        view.alpha=1f
                        if(item.index!=index)view.post{move(item.index,index)}
                    }
                }
                true
            }
        }
    }
    fun show(a:Activity,b:Notebook,cards:(()->Unit)?=null,open:()->Unit){
        val rows=LinearLayout(a).apply{orientation=LinearLayout.VERTICAL}
        var onlyStars=false
        val query=EditText(a).apply{hint="搜索正文、文件夹或标签";setSingleLine();textSize=15f}
        val filter=Button(a).apply{text="筛选";minWidth=0}
        val head=LinearLayout(a).apply{
            setPadding(a.dp(14),a.dp(8),a.dp(14),a.dp(4))
            addView(query,LinearLayout.LayoutParams(0,-2,1f))
            addView(filter,a.dp(68),a.dp(48))
        }
        val panel=LinearLayout(a).apply{orientation=LinearLayout.VERTICAL;addView(head);addView(ScrollView(a).apply{addView(rows)})}
        var folder:String?=null
        var tag:String?=null
        val dlg=AlertDialog.Builder(a).setTitle("全部便签 · 长按拖动")
            .setView(panel)
            .apply { if(cards!=null)setPositiveButton("卡片视图"){_,_->cards()} }
            .setNeutralButton("只看收藏",null).setNegativeButton("关闭",null).show()
        fun draw(){
            rows.removeAllViews()
            val order=b.notes
            order.forEachIndexed{i,id->
                if(onlyStars && !b.flag("star",id))return@forEachIndexed
                val terms=query.text.toString().trim()
                val meta=Organize.label(a,id)
                val body=b.body(id)
                val at=body.indexOf(terms,ignoreCase=true)
                if(at<0 && !meta.contains(terms,true))return@forEachIndexed
                if(folder!=null && folder!=Organize.meta(a,id,"folder"))return@forEachIndexed
                if(tag!=null && tag !in Organize.tags(Organize.meta(a,id,"tags")))return@forEachIndexed
                val line=LinearLayout(a).apply{
                    gravity=Gravity.CENTER_VERTICAL
                    setPadding(a.dp(16),a.dp(4),a.dp(10),a.dp(4))
                    if(id==b.current)setBackgroundColor(0x198479da)
                }
                line.addView(TextView(a).apply{
                    text=(if(b.flag("top",id))"置顶 · " else "")+(if(id==b.pinned)"常驻 · " else "")+b.title(id)+
                        (if(meta.isBlank())"" else "\n"+meta)+
                        (if(terms.isEmpty() || at<0 || b.title(id).contains(terms,true))"" else "\n…"+body.drop(maxOf(0,at-10)).take(46).replace('\n',' '))
                    maxLines=4
                    ellipsize=android.text.TextUtils.TruncateAt.END
                    textSize=16f
                    setTextColor(a.getColor(R.color.ink))
                    minHeight=a.dp(50)
                    gravity=Gravity.CENTER_VERTICAL
                    setOnClickListener{dlg.dismiss();b.select(id);open()}
                    handle(this,rows,i){from,to->
                        if(b.flag("top",order[from])!=b.flag("top",order[to])) a.tip("置顶便签和普通便签分别排序")
                        else {
                            val ids=order.toMutableList()
                            ids.add(to,ids.removeAt(from))
                            b.reorder(ids)
                            draw()
                        }
                    }
                },LinearLayout.LayoutParams(0,-2,1f))
                fun action(label:String,desc:String,click:()->Unit){
                    line.addView(TextView(a).apply{
                        text=label
                        contentDescription=desc
                        textSize=21f
                        gravity=Gravity.CENTER
                        setTextColor(a.getColor(R.color.ink))
                        setOnClickListener{click();draw()}
                    },a.dp(44),a.dp(48))
                }
                action(if(b.flag("top",id))"↓" else "↑",if(b.flag("top",id))"取消置顶" else "置顶"){b.toggle("top",id)}
                action(if(b.flag("star",id))"★" else "☆","收藏切换"){b.toggle("star",id)}
                rows.addView(line)
            }
            if(rows.childCount==0)rows.addView(TextView(a).apply{text="没有匹配的便签";setPadding(50,50,50,50)})
        }
        query.addTextChangedListener(object:android.text.TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){}
            override fun afterTextChanged(s:android.text.Editable?){draw()}
        })
        filter.setOnClickListener{
            val folders=b.notes.map{Organize.meta(a,it,"folder")}.distinct()
            val tags=b.notes.flatMap{Organize.tags(Organize.meta(a,it,"tags"))}.distinct()
            val options=listOf("所有分类")+folders.map{"文件夹 · "+it.ifEmpty{"未分类"}}+tags.map{"#$it"}
            a.choices("按文件夹或标签筛选",options){i->
                folder=folders.getOrNull(i-1)
                tag=tags.getOrNull(i-1-folders.size)
                filter.text=if(i==0)"筛选" else "已筛选"
                dlg.setTitle(if(i==0)"全部便签 · 长按拖动" else options[i])
                draw()
            }
        }
        dlg.getButton(-3).setOnClickListener{
            onlyStars=!onlyStars
            (it as Button).text=if(onlyStars)"查看全部" else "只看收藏"
            draw()
        }
        draw()
    }
}
