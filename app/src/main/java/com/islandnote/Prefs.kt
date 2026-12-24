package com.islandnote

import android.content.Context

object Prefs {
    private const val FILE = "note"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun enabled(ctx: Context): Boolean = sp(ctx).getBoolean("enabled", false)

    fun setEnabled(ctx: Context, v: Boolean) {
        sp(ctx).edit().putBoolean("enabled", v).apply()
    }

    /** 用户编辑的便签全文（多行） */
    fun text(ctx: Context): String = sp(ctx).getString("text", "") ?: ""

    fun setText(ctx: Context, t: String) {
        sp(ctx).edit().putString("text", t).apply()
    }
}
