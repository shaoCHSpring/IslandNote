package com.islandnote

import android.app.*
import android.graphics.*
import android.view.*
import android.widget.*
import java.io.File
import java.util.UUID

class Sketch(val a:Activity):View(a){
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply{strokeWidth=a.dp(3).toFloat();strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND;style=Paint.Style.STROKE;color=0xff26233c.toInt()}
    private val strokes=mutableListOf<Pair<Path,Paint>>()
    override fun onDraw(c:Canvas){
        c.drawColor(Color.WHITE)
        strokes.forEach{c.drawPath(it.first,it.second)}
    }
    override fun onTouchEvent(e:MotionEvent):Boolean{
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->strokes.add(Path().apply{moveTo(e.x,e.y);lineTo(e.x+.1f,e.y)} to Paint(pen))
            MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP->strokes.lastOrNull()?.first?.lineTo(e.x,e.y)
        }
        invalidate();return true
    }
    fun show(b:Notebook,refresh:()->Unit){
        val id=b.current
        val key="images.$id"
        if(a.store().getString(key,"").orEmpty().split(",").count{it.isNotBlank()}>=12)return a.tip("每条便签最多 12 张附图")
        val panel=LinearLayout(a).apply{orientation=1}
        val bar=LinearLayout(a)
        for((i,s) in listOf("墨","蓝","红","粗笔","擦除","撤销").withIndex()){
            bar.addView(Button(a).apply{
                text=s;textSize=13f;minWidth=0;setPadding(0,0,0,0)
                setOnClickListener{
                    when(i){
                        5->{if(strokes.isNotEmpty())strokes.removeAt(strokes.lastIndex);this@Sketch.invalidate()}
                        4->{pen.color=Color.WHITE;pen.strokeWidth=a.dp(22).toFloat()}
                        3->{if(pen.color==Color.WHITE)pen.color=Color.BLACK;pen.strokeWidth=a.dp(8).toFloat()}
                        else->{pen.color=listOf(Color.BLACK,0xff364ec6.toInt(),0xffc43652.toInt())[i];pen.strokeWidth=a.dp(3).toFloat()}
                    }
                }
            },LinearLayout.LayoutParams(0,-2,1f))
        }
        panel.addView(bar);panel.addView(this,-1,a.resources.displayMetrics.heightPixels/2)
        AlertDialog.Builder(a).setTitle("手写便签").setView(panel).setNegativeButton("取消",null)
            .setPositiveButton("保存到便签"){_,_->
                if(strokes.isEmpty())return@setPositiveButton
                val bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
                draw(Canvas(bitmap))
                Paper.executor.execute{
                    val file=File(File(a.noBackupFilesDir,"papers").apply{mkdirs()},UUID.randomUUID().toString()+".jpg")
                    val ok=runCatching{file.outputStream().use{bitmap.compress(Bitmap.CompressFormat.JPEG,95,it)}}.getOrDefault(false)
                    a.runOnUiThread{
                        if(ok && id in Notebook(a).notes){
                            val old=a.store().getString(key,"").orEmpty()
                            a.store().edit().putString(key,listOf(old,file.name).filter{it.isNotEmpty()}.joinToString(",")).apply()
                            if(!a.isDestroyed && id==b.current)refresh()
                        }else a.tip("手写保存失败")
                    }
                }
            }.show()
    }
}
