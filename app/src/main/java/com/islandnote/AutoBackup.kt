package com.islandnote

import android.app.*
import android.app.job.*
import android.content.*
import android.net.Uri
import android.provider.DocumentsContract
import java.time.*
import java.time.format.DateTimeFormatter

object AutoBackup {
    const val REQUEST=845
    const val JOB=2105
    private const val KEY="autoFolder"
    private const val FLAGS=Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    fun menu(a:Activity){
        val p=a.store()
        val tree=p.getString(KEY,null)
        val status=if(tree==null)"未开启" else DocumentsContract.getTreeDocumentId(Uri.parse(tree))+"\n"+p.getString("autoStatus","等待首次备份")
        a.choices("每日自动备份\n$status\n仅选本机文件夹。首次立即备份，此后约每天一次，系统可能延迟。未加密 ZIP 含在用便签和图片，不含回收站、模板、历史、提醒和设置。保留最近 7 份自动备份。",if(tree==null)listOf("选择本机文件夹并开启")else listOf("立即备份","关闭自动备份（保留文件）")){i->
            if(tree==null)runCatching{
                a.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).putExtra(Intent.EXTRA_LOCAL_ONLY,true)
                    .addFlags(FLAGS or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION),REQUEST)
            }.onFailure{a.tip("文件选择器不可用")}
            else if(i==0)runNow(a)
            else{
                a.getSystemService(JobScheduler::class.java).cancel(JOB)
                p.edit().remove(KEY).remove("autoStatus").apply()
                runCatching{a.contentResolver.releasePersistableUriPermission(Uri.parse(tree),FLAGS)}
                a.tip("已关闭自动备份")
            }
        }
    }
    fun enable(a:Activity,tree:Uri){
        if(tree.authority!="com.android.externalstorage.documents" || !DocumentsContract.isTreeUri(tree))
            return a.tip("请选择本机内部存储或存储卡中的文件夹")
        runCatching{
            a.contentResolver.takePersistableUriPermission(tree,FLAGS)
            val job=JobInfo.Builder(JOB,ComponentName(a,BackupJob::class.java))
                .setPeriodic(86400000L,3600000L).setPersisted(true).build()
            check(a.getSystemService(JobScheduler::class.java).schedule(job)==JobScheduler.RESULT_SUCCESS)
            a.store().edit().putLong("autoTime",System.currentTimeMillis()).putString(KEY,tree.toString()).apply()
            runNow(a)
        }.onFailure{
            runCatching{a.contentResolver.releasePersistableUriPermission(tree,FLAGS)}
            a.tip("无法启用，请检查文件夹权限")
        }
    }
    private fun runNow(a:Activity){
        val app=a.applicationContext
        a.tip("正在备份…")
        Paper.executor.execute{
            val result=write(app)
            a.runOnUiThread{app.tip(result)}
        }
    }
    fun write(c:Context):String{
        val db=c.store()
        val folder=db.getString(KEY,null)?:return "备份已关闭"
        val tree=Uri.parse(folder)
        val resolver=c.contentResolver
        val date=LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
        val status=runCatching{
            val data=db.all
            val ids=(data["order"] as? String ?: "first").split(",")
            val parent=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree))
            val name="IslandNote-auto-"+date.replace(":","-")+".zip"
            val file=checkNotNull(DocumentsContract.createDocument(resolver,parent,"application/zip",name))
            try{
                Documents.backup(c,file,ids,data)
                check(db.getString(KEY,null)==folder)
            }catch(e:Exception){
                runCatching{DocumentsContract.deleteDocument(resolver,file)}
                throw e
            }
            val key="autoFiles.$folder"
            val files=db.getString(key,"").orEmpty().lines().filter{it.isNotEmpty()}.toMutableList()
            files.add(file.toString())
            while(files.size>7){
                val uri=Uri.parse(files.first())
                if(runCatching{DocumentsContract.deleteDocument(resolver,uri)}.getOrDefault(false))files.removeAt(0)
                else if(runCatching{resolver.query(uri,arrayOf("document_id"),null,null,null)?.use{it.count==0}}.getOrNull()==true)files.removeAt(0)
                else break
            }
            db.edit().putLong("autoTime",System.currentTimeMillis()).putString(key,files.joinToString("\n")).apply()
            "$date  备份成功"+if(files.size>7)"，旧文件清理失败" else ""
        }.getOrElse{"$date  备份失败，请检查空间、权限及备份大小"}
        if(db.getString(KEY,null)==folder)db.edit().putString("autoStatus",status).apply()
        return status
    }
}

class BackupJob:JobService(){
    @Volatile private var running:JobParameters?=null
    override fun onStartJob(params:JobParameters):Boolean{
        running=params
        Paper.executor.execute{
            if(running===params && System.currentTimeMillis()-store().getLong("autoTime",0) !in 0L..60000L)AutoBackup.write(applicationContext)
            if(running===params)jobFinished(params,false)
        }
        return true
    }
    override fun onStopJob(params:JobParameters):Boolean{running=null;return false}
}
