package com.islandnote

import android.content.Context
import android.os.Process
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 崩溃自捕获：把未捕获异常写入应用内部 crash.log，
 * 下次打开 App 时展示并支持一键复制，方便把真实堆栈发给开发者定位。
 */
object CrashLog {

    @Volatile
    private var installed = false

    fun install(ctx: Context) {
        if (installed) return
        installed = true
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val sw = StringWriter()
                e.printStackTrace(PrintWriter(sw))
                val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                File(ctx.filesDir, "crash.log").appendText(
                    "\n\n===== $ts =====\nthread: ${t?.name}\n$sw\n"
                )
            } catch (_: Throwable) {
            }
            old?.uncaughtException(t, e)
            // 兜底：无旧处理器时主动结束进程，避免留下无响应的僵尸状态
            Process.killProcess(Process.myPid())
        }
    }

    /** 最近一次崩溃日志（最多返回末尾 2000 字符） */
    fun last(ctx: Context): String? = try {
        val f = File(ctx.filesDir, "crash.log")
        if (f.exists()) f.readText().takeLast(2000) else null
    } catch (_: Exception) {
        null
    }
}
