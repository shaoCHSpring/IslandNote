package com.islandnote

import android.app.*
import android.content.*
import android.widget.*
import java.io.File

object Extras{
    fun look(a:Activity){
        val p=a.store()
        fun toggle(key:String,default:Boolean=false){p.edit().putBoolean(key,!p.getBoolean(key,default)).apply();a.recreate()}
        fun label(key:String,default:Boolean=false)=if(p.getBoolean(key,default))"开" else "关"
        a.choices("首页与交互",listOf("纯黑模式 · "+label("amoled"),"自定义首页背景","清除首页背景","便签圆角","小组件透明度",
            "触感反馈 · "+label("buzz",true),"启动动画","首次使用引导")){i->
            when(i){
                0->toggle("amoled")
                1->a.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"),822)
                2->{p.edit().remove("wall").apply();Paper.clean(a);a.recreate()}
                3->a.choices("便签圆角",listOf("直角","轻圆角","标准","大圆角")){k->p.edit().putInt("radius",listOf(0,10,20,30)[k]).apply();a.recreate()}
                4->a.choices("桌面卡片背景透明度",listOf("不透明","25%","50%","75%","完全透明")){k->p.edit().putInt("alpha",k).apply();MemoWidget.refresh(a)}
                5->toggle("buzz",true)
                6->a.choices("启动动画",listOf("关闭","渐显","轻移","缩放")){k->p.edit().putInt("intro",k).apply();a.tip("下次打开时生效")}
                else->guide(a)
            }
        }
    }
    fun storage(a:Activity){
        fun size(f:File)=f.walkTopDown().filter{it.isFile}.sumOf{it.length()}
        fun mb(bytes:Long)="%.2f MB".format(bytes/1048576.0)
        val photos=File(a.noBackupFilesDir,"papers")
        val tmp=File(a.cacheDir,"note-export.png")
        val prefs=File(a.applicationInfo.dataDir,"shared_prefs/note.xml")
        val used=a.store().all.filterKeys{it.startsWith("images.")||it.startsWith("photo.")||it=="wall"}.values.flatMap{it.toString().split(",")}.toSet()
        val hist=a.store().getString("history","").orEmpty()+a.store().all.filterKeys{it.startsWith("template.")}.values.joinToString()
        val unused=photos.listFiles().orEmpty().filter{it.name !in used && !hist.contains(it.name)}.sumOf{it.length()}
        AlertDialog.Builder(a).setTitle("本地存储").setMessage("便签与设置   "+mb(prefs.length())+
            "\n图片与背景   "+mb(size(photos))+"\n导入字体   "+mb(File(a.noBackupFilesDir,"note.font").length())+
            "\n可清理   "+mb(tmp.length()+unused)+"\n\n仅清理分享预览与未引用的图片。")
            .setNegativeButton("关闭",null).setPositiveButton("清理缓存"){_,_->tmp.delete();Paper.clean(a);a.tip("已提交清理，可重新查看占用")}.show()
    }
    fun guide(a:Activity){
        val steps=listOf("点左上角「全部便签」进入卡片视图，长按卡片可多选。侧滑返回主界面。","在清单中点任务旁的 ＋ 添加子任务。点更多菜单可手写、关联便签。","点首页底部的「便签与通知设置」管理通知。使用前请确认锁屏隐私设置。")
        fun step(i:Int){
            AlertDialog.Builder(a).setTitle(listOf("欢迎使用灵动便签","安排今天的任务","让便签随手可见")[i])
                .setMessage(steps[i]).setNegativeButton("跳过",null).setPositiveButton(if(i==2)"开始使用" else "下一步"){_,_->if(i<2)step(i+1)}.show()
        }
        step(0)
    }
    fun changes(a:Activity){
        AlertDialog.Builder(a).setTitle("更新日志").setMessage("2.1  ·  全屏编辑、日历、模板、回收站与本地自动备份。新增轮播、智能常驻、倒计时进度与通知撤销，支持自选主题色、底栏、纸张和分享样式。\n\n2.0.2  ·  全部便签直达卡片，设置独立成页。优化弹窗、横线和更多图标，图片以 JPG 保存到相册，移除岛上滚动。\n\n2.0  ·  卡片首页和底部导航，手写、子任务、关联与批量管理，秒级倒计时，外部文件导入。\n\n1.8  ·  图片、离线识别、悬浮速记与场景便签。\n\n1.7  ·  自定义主题、统计和本地备份。\n\n1.6  ·  番茄钟、重复提醒、Markdown 与撤销重做。").setPositiveButton("知道了",null).show()
    }
    fun links(a:Activity,b:Notebook,open:()->Unit){
        val key="links."+b.current
        val ids=b.notes-b.current
        if(ids.isEmpty())return a.tip("请先创建另一条便签")
        val set=a.store().getStringSet(key,emptySet()).orEmpty().intersect(ids.toSet()).toMutableSet()
        val active=ids.filter{it in set}
        a.choices("关联便签",active.map{"打开 · "+b.title(it)}+"管理关联"){i->
            if(i<active.size){b.select(active[i]);open()}
            else AlertDialog.Builder(a).setTitle("选择关联对象").setMultiChoiceItems(ids.map{b.title(it)}.toTypedArray(),
                BooleanArray(ids.size){ids[it] in set}){_,n,on->if(on)set.add(ids[n])else set.remove(ids[n])}
                .setNegativeButton("取消",null).setPositiveButton("保存"){_,_->a.store().edit().putStringSet(key,set).apply();a.tip("已关联 "+set.size+" 条")}.show()
        }
    }
}
