package com.islandnote

import android.app.*
import android.content.*
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.Settings
import android.view.*
import android.widget.*

class FloatMemo:Service(){
    companion object{
        fun show(a:Activity){
            if(Settings.canDrawOverlays(a))a.startForegroundService(Intent(a,FloatMemo::class.java))
            else AlertDialog.Builder(a).setTitle("悬浮速记").setMessage("需要允许显示在其他应用上层。授权后再次点击悬浮速记即可使用，关闭悬浮窗后服务会停止。")
                .setNegativeButton("取消",null).setPositiveButton("去授权"){_,_->
                    runCatching{a.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+a.packageName)))}
                        .onFailure{a.tip("请在系统设置中开启悬浮窗权限")}
                }.show()
        }
    }
    private val wm by lazy{getSystemService(WindowManager::class.java)}
    private lateinit var panel:LinearLayout
    private val dismiss=object:BroadcastReceiver(){
        override fun onReceive(c:Context,i:Intent){stopSelf()}
    }
    override fun onBind(i:Intent?)=null
    override fun onStartCommand(i:Intent?,flags:Int,startId:Int):Int{
        if(!Settings.canDrawOverlays(this) || i?.action=="close"){stopSelf();return START_NOT_STICKY}
        if(::panel.isInitialized)return START_NOT_STICKY
        val nm=getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("floatMemo","悬浮速记",NotificationManager.IMPORTANCE_LOW))
        val close=PendingIntent.getService(this,210,Intent(this,FloatMemo::class.java).setAction("close"),PendingIntent.FLAG_IMMUTABLE)
        startForeground(210,Notification.Builder(this,"floatMemo").setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("悬浮速记").setContentText("点按关闭悬浮窗").setContentIntent(close).setOngoing(true).build())
        val theme=ContextThemeWrapper(this,android.R.style.Theme_Material_Light)
        val params=WindowManager.LayoutParams(minOf(dp(292),resources.displayMetrics.widthPixels-dp(20)),-2,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT).apply{
            gravity=Gravity.TOP or Gravity.START;x=dp(14);y=dp(64)
            softInputMode=WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        }
        panel=LinearLayout(theme).apply{
            orientation=LinearLayout.VERTICAL
            background=GradientDrawable().apply{cornerRadius=dp(20).toFloat();setColor(0xfff3efff.toInt())}
            elevation=dp(10).toFloat()
            setPadding(dp(12),dp(5),dp(12),dp(8))
        }
        val input=EditText(theme).apply{
            minLines=2;maxLines=6;hint="随手记下…";textSize=16f
            setText(store().getString("floatingDraft",""))
            setSelection(length())
        }
        val save=Button(theme).apply{
            text="保存为新便签"
            setOnClickListener{
                if(input.text.isBlank())return@setOnClickListener
                val b=Notebook(this@FloatMemo)
                val before=b.current
                b.create()
                b.save(input.text.toString())
                b.select(before)
                Timers.refreshNote(this@FloatMemo)
                input.setText("")
                tip("已保存到全部便签")
                stopSelf()
            }
        }
        val bar=LinearLayout(theme)
        var dx=0;var dy=0
        bar.addView(TextView(theme).apply{
            text="⠿  悬浮速记";textSize=16f;gravity=Gravity.CENTER_VERTICAL
            setOnTouchListener{_,ev->
                when(ev.actionMasked){
                    MotionEvent.ACTION_DOWN->{dx=params.x-ev.rawX.toInt();dy=params.y-ev.rawY.toInt()}
                    MotionEvent.ACTION_MOVE->{
                        params.x=(ev.rawX.toInt()+dx).coerceIn(0,maxOf(0,resources.displayMetrics.widthPixels-panel.width))
                        params.y=(ev.rawY.toInt()+dy).coerceIn(0,maxOf(0,resources.displayMetrics.heightPixels-panel.height))
                        wm.updateViewLayout(panel,params)
                    }
                };true
            }
        },LinearLayout.LayoutParams(0,dp(44),1f))
        fun button(label:String,action:(TextView)->Unit){
            bar.addView(TextView(theme).apply{text=label;textSize=22f;gravity=Gravity.CENTER;setOnClickListener{action(this)}},dp(44),dp(44))
        }
        button("−"){v->
            val shrink=input.visibility==View.VISIBLE
            input.visibility=if(shrink)View.GONE else View.VISIBLE
            save.visibility=input.visibility
            v.text=if(shrink)"+" else "−"
            params.flags=WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or (if(shrink) WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE else 0)
            wm.updateViewLayout(panel,params)
        }
        button("×"){stopSelf()}
        panel.addView(bar);panel.addView(input);panel.addView(save)
        registerReceiver(dismiss,IntentFilter(Intent.ACTION_SCREEN_OFF))
        runCatching{wm.addView(panel,params)}.onFailure{stopSelf()}
        return START_NOT_STICKY
    }
    override fun onDestroy(){
        if(::panel.isInitialized){
            val draft=(panel.getChildAt(1) as EditText).text.toString()
            store().edit().putString("floatingDraft",draft).apply()
            runCatching{unregisterReceiver(dismiss)}
            runCatching{wm.removeView(panel)}
        }
        super.onDestroy()
    }
}
