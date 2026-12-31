package com.islandnote

import android.app.*
import android.content.*
import android.graphics.*
import android.graphics.drawable.*
import android.view.*
import android.widget.*

object Colors {
    private fun contrast(c:Context,value:Int):Int{
        val night=Color.luminance(c.getColor(R.color.bg))<.5
        val hsv=FloatArray(3)
        Color.colorToHSV(value,hsv)
        var result=value
        while(if(night)Color.luminance(result)<.43 && hsv[1]>0 else Color.luminance(result)>.175 && hsv[2]>0){
            if(night){hsv[2]=1f;hsv[1]=(hsv[1]-.03f).coerceAtLeast(0f)}
            else hsv[2]=(hsv[2]-.02f).coerceAtLeast(0f)
            result=Color.HSVToColor(hsv)
        }
        if(night && Color.luminance(result)<.43)return Color.LTGRAY
        return result
    }
    fun custom(a:Activity):Int?{
        val p=a.store()
        return if(p.contains("customColor") && !p.getBoolean("dynamic",false))contrast(a,p.getInt("customColor",0)) else null
    }
    fun apply(a:Activity,root:View){
        val color=custom(a)?:return
        val tint=android.content.res.ColorStateList.valueOf(color)
        fun visit(v:View){
            if(v.id==R.id.paper)return
            if(v is TextView){
                if(v.id in listOf(R.id.templates,R.id.history,R.id.pin_plan,R.id.toggle_preview))v.setTextColor(color)
                v.compoundDrawableTintList=tint
                if(v.id==R.id.create)v.backgroundTintList=tint
                if(v is Switch){
                    val pair=android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked),intArrayOf()),intArrayOf(color,Color.GRAY))
                    v.thumbTintList=pair
                }
            }
            if(v.id==R.id.arrow && v is ImageView)v.imageTintList=tint
            if(v is ViewGroup)for(i in 0 until v.childCount)visit(v.getChildAt(i))
        }
        visit(root)
    }
    fun choose(a:Activity){
        val panel=LinearLayout(a).apply{orientation=1;setPadding(a.dp(22),a.dp(12),a.dp(22),a.dp(6))}
        val hsv=FloatArray(3)
        Color.colorToHSV(a.store().getInt("customColor",a.getColor(R.color.accent)),hsv)
        val sample=TextView(a).apply{gravity=Gravity.CENTER;setTextColor(a.getColor(R.color.onAccent));textSize=17f}
        panel.addView(sample,-1,a.dp(56))
        fun refresh(){
            val color=contrast(a,Color.HSVToColor(hsv))
            sample.background=GradientDrawable().apply{cornerRadius=a.dp(16).toFloat();setColor(color)}
            sample.text="预览   #%06X".format(color and 0xffffff)
        }
        listOf("色相","饱和度","亮度").forEachIndexed{i,s->
            panel.addView(TextView(a).apply{text=s;setPadding(0,a.dp(10),0,0)})
            panel.addView(SeekBar(a).apply{
                max=if(i==0)359 else 100
                progress=if(i==0)hsv[0].toInt() else (hsv[i]*100).toInt()
                setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                    override fun onStartTrackingTouch(v:SeekBar){}
                    override fun onStopTrackingTouch(v:SeekBar){}
                    override fun onProgressChanged(v:SeekBar,n:Int,user:Boolean){
                        hsv[i]=if(i==0)n.toFloat() else n/100f;refresh()
                    }
                })
            },-1,a.dp(44))
        }
        refresh()
        AlertDialog.Builder(a).setTitle("自定义主题色").setMessage("自动适配深浅模式下的文字对比度。")
            .setView(ScrollView(a).apply{addView(panel)}).setNegativeButton("取消",null)
            .setPositiveButton("应用"){_,_->
                a.store().edit().putBoolean("dynamic",false).putInt("customColor",Color.HSVToColor(hsv)).putInt("tone",0).apply()
                a.recreate()
            }.show()
    }
}
