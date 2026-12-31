package com.islandnote

import android.app.*
import android.content.*
import android.net.Uri
import android.text.Html
import org.json.*
import java.io.*
import java.util.zip.ZipInputStream

object Transfer{
    fun pick(a:Activity){
        AlertDialog.Builder(a).setTitle("导入其他应用的文件").setMessage("支持 TXT、Markdown、HTML、Google Keep JSON，以及包含这些文件的 ZIP。只导入文字与清单，忽略媒体、回收站与重复内容。")
            .setNegativeButton("取消",null).setPositiveButton("选择文件"){_,_->
                a.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),821)
            }.show()
    }
    data class Entry(val text:String,val list:Boolean=false,val md:Boolean=false,val title:String="")
    fun load(a:Activity,uri:Uri){
        Paper.executor.execute{
            try{
                val rows=linkedMapOf<String,Entry>()
                var budget=8000000
                fun read(s:InputStream):String{
                    val buffer=ByteArrayOutputStream()
                    val chunk=ByteArray(8192)
                    while(true){
                        val n=s.read(chunk)
                        if(n<0)break
                        budget-=n
                        require(budget>=0 && buffer.size()+n<=2000000)
                        buffer.write(chunk,0,n)
                    }
                    return buffer.toByteArray().decodeToString(throwOnInvalidSequence=true).removePrefix("\uFEFF").replace("\r\n","\n")
                }
                fun parse(name:String,source:String){
                    val type=name.substringAfterLast('.').lowercase()
                    var value=source
                    var list=false
                    when(type){
                        "html","htm"->value=Html.fromHtml(source.replace(Regex("(?is)<(style|script)\\b.*?</\\1>"),""),Html.FROM_HTML_MODE_LEGACY).toString()
                        "json"->{
                            val obj=runCatching{JSONObject(source)}.getOrNull()?:return
                            if(obj.optBoolean("isTrashed"))return
                            val tasks=obj.optJSONArray("listContent")
                            list=tasks!=null
                            val content=if(tasks==null)obj.optString("textContent",obj.optString("content",obj.optString("text")))
                                else (0 until tasks.length()).joinToString("\n"){i->
                                    val task=tasks.getJSONObject(i)
                                    (if(task.optBoolean("isChecked"))"☑ " else "")+task.optString("text")
                                }
                            if(content.isBlank() && !obj.has("textContent"))return
                            val title=obj.optString("title").trim()
                            value=if(list || title.isEmpty())content else "$title\n$content"
                            if(value.isNotBlank())rows[value]=Entry(value,list,false,title)
                            return
                        }
                        "txt","md","markdown"->Unit
                        else->return
                    }
                    value=value.trim()
                    if(value.isNotEmpty() && !value.contains('\u0000'))rows[value]=Entry(value,list,type=="md"||type=="markdown")
                }
                val name=a.contentResolver.query(uri,arrayOf("_display_name"),null,null,null)?.use{if(it.moveToFirst())it.getString(0) else null}.orEmpty()
                requireNotNull(a.contentResolver.openInputStream(uri)).use{stream->
                    if(name.endsWith(".zip",true)){
                        val files=mutableMapOf<String,String>()
                        ZipInputStream(stream).use{zip->
                            var count=0
                            while(true){
                                val entry=zip.nextEntry?:break
                                require(++count<=5000)
                                val path=entry.name
                                if(!entry.isDirectory && path.substringAfterLast('.').lowercase() in listOf("txt","md","markdown","htm","html","json"))
                                    files[path]=read(zip)
                            }
                        }
                        files.forEach{(path,s)->if(!path.endsWith(".html",true)||path.dropLast(5)+".json" !in files)parse(path,s)}
                    }else parse(name,read(stream))
                }
                require(rows.size<=1000 && rows.values.sumOf{it.text.length}<=1500000)
                a.runOnUiThread{
                    if(a.isDestroyed)return@runOnUiThread
                    val b=Notebook(a)
                    val seen=b.notes.map{b.body(it)}.toSet()
                    val add=rows.values.filter{it.text !in seen}
                    if(add.isEmpty()){a.tip("未找到新的可导入文字");return@runOnUiThread}
                    AlertDialog.Builder(a).setTitle("导入 "+add.size+" 条便签？")
                        .setMessage(add.take(4).joinToString("\n"){it.text.take(40)}+"\n\n原有便签不会被覆盖。")
                        .setNegativeButton("取消",null).setPositiveButton("导入"){_,_->
                            val edit=a.store().edit()
                            val ids=add.map{
                                val id=java.util.UUID.randomUUID().toString()
                                edit.putString("body.$id",it.text).putBoolean("list.$id",it.list).putBoolean("md.$id",it.md)
                                    .putString("folder.$id","外部导入").putString("tags.$id",if(it.list)it.title.take(40) else "")
                                id
                            }
                            edit.putString("order",(ids+Notebook(a).notes).joinToString(",")).putString("current",ids.first()).apply()
                            MemoWidget.later(a);Timers.refreshNote(a);a.recreate()
                        }.show()
                }
            }catch(e:Exception){a.runOnUiThread{a.tip("请检查格式与大小，使用 UTF-8 文本或支持的 ZIP 文件")}}
        }
    }
}
