package com.islandnote

import android.app.*
import android.content.*
import android.graphics.Typeface
import android.net.Uri
import org.json.*
import java.io.*
import java.time.LocalDate
import java.util.UUID
import java.util.zip.*

object Documents {
    private const val LIMIT=2_000_000
    fun menu(a:Activity,b:Notebook){
        a.choices("备份与文件",listOf("备份全部便签（含背景）","从备份恢复为新便签","导入 TXT / Markdown",
            "导出当前便签 · TXT","导出当前便签 · Markdown","本地自动备份")){i->
            if(i==5)return@choices AutoBackup.menu(a)
            if(i==0)AlertDialog.Builder(a).setTitle("导出未加密的本地备份")
                .setMessage("包含所有便签、清单、附图、照片背景和便签样式。请保存在可信位置。历史、提醒、统计及全局设置不包含在内。")
                .setNegativeButton("取消",null).setPositiveButton("选择位置"){_,_->pick(a,810)}.show()
            else pick(a,810+i)
        }
    }
    fun exportSelection(a:Activity,ids:List<String>){
        AlertDialog.Builder(a).setMessage("导出选中的 "+ids.size+" 条便签和附图为未加密 ZIP？")
            .setNegativeButton("取消",null).setPositiveButton("选择位置"){_,_->
                a.store().edit().putString("batchIds",ids.joinToString(",")).apply();pick(a,816)
            }.show()
    }
    fun pick(a:Activity,code:Int){
        val name=when(code){810,816->"IslandNote-"+LocalDate.now()+".zip";813->"Note.txt";814->"Note.md";else->null}
        val intent=Intent(if(name==null)Intent.ACTION_OPEN_DOCUMENT else Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
        intent.type=when(code){810,816->"application/zip";813->"text/plain";814->"text/markdown";else->"*/*"}
        if(name!=null)intent.putExtra(Intent.EXTRA_TITLE,name)
        runCatching{a.startActivityForResult(intent,code)}.onFailure{a.tip("系统文件选择器不可用")}
    }
    fun shared(a:Activity,b:Notebook,source:Intent,open:()->Unit){
        val text=source.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
        if(text.isBlank() || text.length>200000)return a.tip("请选择不超过 20 万字的文本")
        confirm(a,b,text,source.type=="text/markdown",open)
    }
    private fun confirm(a:Activity,b:Notebook,text:String,md:Boolean,open:()->Unit){
        AlertDialog.Builder(a).setTitle("保存为新便签？").setMessage(text.take(300))
            .setNegativeButton("取消",null).setPositiveButton("保存"){_,_->
                b.create();b.save(text);b.markdown=md;open()
            }.show()
    }
    private fun read(input:InputStream,max:Int):ByteArray{
        val bytes=ByteArrayOutputStream()
        val buf=ByteArray(8192)
        while(true){
            val n=input.read(buf)
            if(n<0)break
            require(bytes.size()+n<=max)
            bytes.write(buf,0,n)
        }
        return bytes.toByteArray()
    }
    fun backup(a:Context,uri:Uri,ids:List<String>,data:Map<String,*>){
        val notes=JSONArray()
        val pictures=mutableSetOf<String>()
        for(id in ids){
            val note=JSONObject().put("source",id).put("links",JSONArray((data["links.$id"] as? Set<*>)?.filter{it in ids}.orEmpty()))
            for(k in listOf("body","list","md","size","color","paper","photo","top","star","quad","until","chip","reset","folder","tags","images","important","end","start"))
                note.put(k,data["$k.$id"])
            val photo=note.optString("photo")
            if(photo.isNotEmpty())pictures.add(photo)
            pictures.addAll(note.optString("images").split(",").filter{it.isNotEmpty()})
            notes.put(note)
        }
        val bytes=JSONObject().put("islandNote",1).put("notes",notes).toString().toByteArray()
        require(bytes.size<=LIMIT && ids.size<=3000)
        ZipOutputStream(requireNotNull(a.contentResolver.openOutputStream(uri,"wt"))).use{zip->
            zip.putNextEntry(ZipEntry("notes.json"))
            zip.write(bytes)
            zip.closeEntry()
            for(photo in pictures){
                val file=File(a.noBackupFilesDir,"papers/$photo")
                if(!file.isFile)continue
                zip.putNextEntry(ZipEntry(photo))
                file.inputStream().use{it.copyTo(zip)}
                zip.closeEntry()
            }
        }
    }
    private fun restore(a:Activity,uri:Uri):List<JSONObject>{
        val photos=mutableMapOf<String,String>()
        val items=ZipInputStream(requireNotNull(a.contentResolver.openInputStream(uri))).use{zip->
            require(zip.nextEntry?.name=="notes.json")
            val data=JSONObject(String(read(zip,LIMIT),Charsets.UTF_8))
            require(data.getInt("islandNote")==1)
            val arr=data.getJSONArray("notes")
            require(arr.length() in 1..3000)
            val rows=List(arr.length()){arr.getJSONObject(it)}
            val keys=rows.flatMap{it.optString("images").split(",")+it.optString("photo")}.filter{it.isNotEmpty()}.toSet()
            val dir=File(a.noBackupFilesDir,"papers").apply{mkdirs()}
            while(true){
                val entry=zip.nextEntry?:break
                require(entry.name in keys && entry.name !in photos)
                val bytes=read(zip,8000000)
                val info=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true}
                android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,info)
                require(info.outWidth in 1..3000 && info.outHeight in 1..3000 && info.outMimeType=="image/jpeg")
                val file=File(dir,UUID.randomUUID().toString()+".jpg")
                file.writeBytes(bytes)
                photos[entry.name]=file.name
            }
            rows
        }
        items.forEach{
            it.put("images",it.optString("images").split(",").take(12).mapNotNull{key->photos[key]}.joinToString(","))
            it.put("photo",photos[it.optString("photo")].orEmpty())
            it.put("body",it.optString("body"))
            it.put("color",it.optInt("color").coerceIn(0,5))
            it.put("size",it.optInt("size",19).coerceIn(14,28))
            it.put("paper",it.optInt("paper").coerceIn(0,7))
        }
        return items
    }
    fun result(a:Activity,b:Notebook,code:Int,uri:Uri,open:()->Unit){
        val ids=if(code==816)a.store().getString("batchIds","").orEmpty().split(",").filter{it in b.notes} else b.notes.toList()
        val data=a.store().all
        val body=b.body()
        Paper.executor.execute {
            fun ui(block:()->Unit)=a.runOnUiThread{if(!a.isDestroyed && !a.isFinishing)block()}
            try{
                fun input()=requireNotNull(a.contentResolver.openInputStream(uri))
                when(code){
                    810,816->backup(a,uri,ids,data)
                    811->{
                        val items=restore(a,uri)
                        ui{
                            AlertDialog.Builder(a).setTitle("导入 "+items.size+" 条便签？")
                                .setMessage("保留现有数据，导入为新便签。不会自动开启提醒或常驻。")
                                .setNegativeButton("取消"){_,_->Paper.clean(a)}
                                .setPositiveButton("导入"){_,_->
                                    val e=a.store().edit()
                                    val newIds=items.map{UUID.randomUUID().toString()}
                                    val lookup=items.mapIndexed{i,row->row.optString("source") to newIds[i]}.toMap()
                                    items.forEachIndexed{i,row->
                                        val id=newIds[i]
                                        val links=row.optJSONArray("links")?:JSONArray()
                                        e.putStringSet("links.$id",(0 until links.length()).mapNotNull{lookup[links.optString(it)]}.toSet()-id)
                                        e.putLong("start.$id",row.optLong("start").coerceIn(0L,System.currentTimeMillis()))
                                        e.putLong("end.$id",row.optLong("end").coerceIn(0L,253402300799000L))
                                        for(key in listOf("body","photo","chip","images","folder","tags"))e.putString("$key.$id",row.optString(key))
                                        for(key in listOf("md","list","star","top","important"))e.putBoolean("$key.$id",row.optBoolean(key))
                                        for(key in listOf("color","size","paper"))e.putInt("$key.$id",row.optInt(key))
                                        e.putInt("quad.$id",row.optInt("quad").coerceIn(0,4))
                                        if(row.has("reset") && row.optBoolean("list"))e.putLong("reset.$id",LocalDate.now().toEpochDay())
                                        val day=row.optLong("until",-1)
                                        if(day in 0L..3000000L)e.putLong("until.$id",day)
                                    }
                                    e.putString("current",newIds.first()).putString("order",(newIds+b.notes).joinToString(",")).apply()
                                    Timers.syncDay(a)
                                    MemoWidget.later(a)
                                    a.recreate()
                                }.show()
                        }
                        return@execute
                    }
                    812->{
                        val s=input().use{read(it,LIMIT)}.decodeToString(throwOnInvalidSequence=true).removePrefix("\uFEFF").replace("\r\n","\n")
                        require(s.isNotBlank() && s.length<=200000 && !s.contains('\u0000'))
                        val name=a.contentResolver.query(uri,arrayOf("_display_name"),null,null,null)?.use{if(it.moveToFirst())it.getString(0) else null}
                        ui{confirm(a,b,s,name?.endsWith(".md",true)==true || a.contentResolver.getType(uri)=="text/markdown",open)}
                        return@execute
                    }
                    813,814->requireNotNull(a.contentResolver.openOutputStream(uri,"wt")).use{it.write(body.toByteArray())}
                    815->{
                        val tmp=File(a.noBackupFilesDir,"pending.font")
                        tmp.writeBytes(input().use{read(it,32000000)})
                        require(Typeface.Builder(tmp).build()!=null)
                        check(tmp.renameTo(File(a.noBackupFilesDir,"note.font")))
                        ui{Personal.clear();a.recreate()}
                        return@execute
                    }
                }
                ui{a.tip("导出成功")}
            }catch(e:Exception){
                ui{a.tip("操作失败，请检查文件格式、大小或存储空间")}
            }
        }
    }
}
