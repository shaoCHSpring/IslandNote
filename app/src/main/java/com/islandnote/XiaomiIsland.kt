package com.islandnote

import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import org.json.JSONObject

/**
 * 小米澎湃 OS「超级岛 / 灵动胶囊」（官方称"焦点通知"）的接入与能力探测。
 *
 * 超级岛展示取决于系统支持和厂商授权。未获授权时保留普通通知。
 */
object XiaomiIsland {

    /** 焦点通知 / 超级岛协议版本：1=OS1 焦点通知、2=OS2 焦点通知、3=OS3 支持岛；0=非澎湃OS或不支持 */
    fun focusProtocol(ctx: Context): Int = try {
        Settings.System.getInt(ctx.contentResolver, "notification_focus_protocol", 0)
    } catch (_: Exception) {
        0
    }

    /** 当前应用是否已被授予焦点通知权限（需厂商白名单，未注册的包通常返回 false） */
    fun hasFocusPermission(ctx: Context): Boolean = try {
        val uri = Uri.parse("content://miui.statusbar.notification.public")
        val extras = Bundle().apply { putString("package", ctx.packageName) }
        val bundle = ctx.contentResolver.call(uri, "canShowFocus", null, extras)
        bundle?.getBoolean("canShowFocus", false) ?: false
    } catch (_: Exception) {
        false
    }

    /** 岛能力是否可用（OS3 且已获白名单授权） */
    fun shouldShowIsland(ctx: Context): Boolean = focusProtocol(ctx) >= 3 && hasFocusPermission(ctx)

    /**
     * Android 16 起系统是否允许把持续通知提升为 Live Update（状态栏灵动岛 chip）。
     * 用反射调用 NotificationManager.canPostPromotedNotifications()，避免升 compileSdk。
     */
    fun canPostPromoted(ctx: Context): Boolean = try {
        if (Build.VERSION.SDK_INT < 36) {
            false
        } else {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            val m = nm.javaClass.getMethod("canPostPromotedNotifications")
            (m.invoke(nm) as? Boolean) ?: false
        }
    } catch (_: Exception) {
        false
    }



    /**
     * 构建 miui.focus.param 岛参数（OS3 超级岛）。尽力按官方规范，具体字段以小米
     * 《超级岛模板库》为准，未获白名单前系统不会解析此参数。
     */
    fun islandParam(total: String, top: List<Pair<String, String>>): String {
        val bigArea = JSONObject()
        val textInfo = JSONObject()
            .put("frontTitle", "今日")
            .put("title", total)
            .put("content", "使用时长")
            .put("useHighLight", true)
        bigArea.put("imageTextInfoLeft", JSONObject().put("type", 1).put("textInfo", textInfo))

        val paramIsland = JSONObject()
            .put("islandProperty", 1)
            .put("bigIslandArea", bigArea)
            .put("smallIslandArea", JSONObject().put("type", 1).put("textInfo",
                JSONObject().put("title", total).put("content", "使用时长")))

        val topText = top.take(2).joinToString("  ") { "${it.first} ${it.second}" }
        val baseInfo = JSONObject()
            .put("title", "今日使用时长")
            .put("content", if (topText.isBlank()) "共 $total" else topText)
            .put("colorTitle", "#6ECBFF")
            .put("type", 2)

        val paramV2 = JSONObject()
            .put("protocol", 1)
            .put("business", "screen_time")
            .put("enableFloat", false)
            .put("updatable", true)
            .put("ticker", "今日使用时长 $total")
            .put("aodTitle", "今日使用时长 $total")
            .put("param_island", paramIsland)
            .put("baseInfo", baseInfo)

        return JSONObject().put("param_v2", paramV2).toString()
    }
}
