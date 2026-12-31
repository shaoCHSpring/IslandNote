package com.islandnote

import android.app.*
import android.content.*
import android.graphics.*
import android.net.Uri
import android.view.*
import android.widget.*
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions

class Pictures(val a:Activity,val b:Notebook,val append:(String)->Unit){
    private val row=a.findViewById<LinearLayout>(R.id.images)
    private val panel=a.findViewById<HorizontalScrollView>(R.id.gallery)
    private fun keys(id:String)=a.store().getString("images.$id","").orEmpty().split(",").filter{it.isNotEmpty()}
    fun pick(){
        if(keys(b.current).size>=12)return a.tip("每条便签最多附 12 张图片")
        a.store().edit().putString("imageTarget",b.current).apply()
        a.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"),818)
    }
    fun receive(uri:Uri){
        val id=a.store().getString("imageTarget",null)?:return
        a.store().edit().remove("imageTarget").apply()
        Paper.executor.execute{
            val key=runCatching{Paper.import(a,uri)}.getOrNull()
            a.runOnUiThread{
                if(key==null){if(!a.isDestroyed)a.tip("无法读取图片");return@runOnUiThread}
                if(id in Notebook(a).notes && keys(id).size<12){
                    a.store().edit().putString("images.$id",(keys(id)+key).joinToString(",")).apply()
                    if(!a.isDestroyed && b.current==id){render();a.tip("已添加，点图片可离线识别文字")}
                }
            }
        }
    }
    fun render(){
        val id=b.current
        row.removeAllViews()
        val all=keys(id)
        panel.visibility=if(all.isEmpty())View.GONE else View.VISIBLE
        for(key in all){
            val thumb=ImageView(a).apply{
                scaleType=ImageView.ScaleType.CENTER_CROP
                contentDescription="查看图片或离线识别"
                setPadding(0,0,a.dp(6),0)
            }
            row.addView(thumb,a.dp(86),a.dp(70))
            Paper.executor.execute{
                val bitmap=Paper.load(a,key)?:return@execute
                val small=android.media.ThumbnailUtils.extractThumbnail(bitmap,a.dp(80),a.dp(70))
                a.runOnUiThread{
                    if(a.isDestroyed || thumb.parent!==row)return@runOnUiThread
                    thumb.setImageBitmap(small)
                    thumb.setOnClickListener{preview(id,key)}
                }
            }
        }
    }
    private fun preview(id:String,key:String){
        Paper.executor.execute{
            val image=Paper.load(a,key)?:return@execute
            a.runOnUiThread{
                if(a.isDestroyed || b.current!=id)return@runOnUiThread
                val view=ImageView(a).apply{adjustViewBounds=true;setImageBitmap(image);maxHeight=resources.displayMetrics.heightPixels*2/3}
                AlertDialog.Builder(a).setView(view).setNegativeButton("关闭",null)
                    .setNeutralButton("移除"){_,_->
                        AlertDialog.Builder(a).setMessage("从便签移除此图片？原图不受影响。")
                            .setNegativeButton("取消",null).setPositiveButton("移除"){_,_->
                                a.store().edit().putString("images.$id",(keys(id)-key).joinToString(",")).apply()
                                render();Paper.clean(a)
                            }.show()
                    }.setPositiveButton("离线识别"){_,_->recognize(id,image)}.show()
            }
        }
    }
    private fun recognize(id:String,image:Bitmap){
        val loading=AlertDialog.Builder(a).setMessage("正在本机识别文字…").setNegativeButton("取消",null).show()
        val client=TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        client.process(InputImage.fromBitmap(image,0)).addOnCompleteListener{result->
            client.close()
            if(a.isDestroyed || !loading.isShowing)return@addOnCompleteListener
            loading.dismiss()
            if(b.current!=id)return@addOnCompleteListener
            if(!result.isSuccessful || result.result.text.isBlank()){
                a.tip("没有识别到文字，请换用更清晰的图片")
                return@addOnCompleteListener
            }
            val field=EditText(a).apply{setText(result.result.text);maxLines=10}
            AlertDialog.Builder(a).setTitle("识别结果 · 可校对").setView(field)
                .setNegativeButton("取消",null).setPositiveButton("追加到正文"){_,_->
                    if(id==b.current && field.text.isNotBlank())append(field.text.toString().trim())
                }.show()
        }
    }
}
