package com.islandnote

import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.*

object Appearance {
    private fun prefs(c: Context) = c.getSharedPreferences("note", Context.MODE_PRIVATE)
    private val names = listOf("classic", "mint", "rose", "night")
    private val icons = listOf(R.mipmap.ic_launcher, R.mipmap.ic_launcher_mint,
        R.mipmap.ic_launcher_rose, R.mipmap.ic_launcher_night)

    fun configure(a: Activity, base: Context) {
        val night = when (if(prefs(base).getBoolean("amoled",false))2 else prefs(base).getInt("mode", 0)) {
            1 -> Configuration.UI_MODE_NIGHT_NO
            2 -> Configuration.UI_MODE_NIGHT_YES
            else -> return
        }
        a.applyOverrideConfiguration(Configuration().apply { uiMode = night })
    }

    fun applyPalette(a: Activity) {
        if (Build.VERSION.SDK_INT >= 31 && prefs(a).getBoolean("dynamic", false))
            a.theme.applyStyle(R.style.DynamicPalette, true)
        else Personal.palette(a)
    }

    fun animate(view: View, pulse: Boolean = false) {
        if (!view.isAttachedToWindow || !prefs(view.context).getBoolean("motion", true) ||
            !ValueAnimator.areAnimatorsEnabled()) return
        view.animate().cancel()
        view.alpha = if (pulse) 0.72f else 0.32f
        if (pulse) {
            view.scaleX = 0.97f
            view.scaleY = 0.97f
        } else view.translationY = 8 * view.resources.displayMetrics.density
        view.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(180).start()
    }

    private fun switchIcon(a: Activity, index: Int) {
        val pm = a.packageManager
        fun alias(i: Int) = ComponentName(a.packageName, a.packageName + ".Launcher" + names[i])
        // Enable the new entry first so a launcher is always available on older Android versions.
        for (i in listOf(index) + names.indices.filter { it != index }) {
            val state = if (index == i) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            pm.setComponentEnabledSetting(alias(i), state, PackageManager.DONT_KILL_APP)
        }
    }

    fun show(a: Activity) {
        val db = prefs(a)
        val oldIcon = db.getInt("icon", 0)
        var chosen = oldIcon
        fun dp(n: Int) = (n * a.resources.displayMetrics.density).toInt()
        val panel = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(6), dp(20), dp(8))
        }
        val modes = RadioGroup(a).apply {
            orientation = LinearLayout.VERTICAL
            listOf("跟随系统", "浅色", "深色").forEachIndexed { i, label ->
                addView(RadioButton(a).apply {
                    id = View.generateViewId()
                    text = label
                    minHeight = dp(44)
                    isChecked = i == db.getInt("mode", 0)
                })
            }
        }
        panel.addView(modes)
        fun toggle(label: String, checked: Boolean) = Switch(a).apply {
            text = label
            isChecked = checked
            minHeight = dp(50)
            panel.addView(this)
        }
        val dynamic = toggle("动态取色 · 跟随系统配色", db.getBoolean("dynamic", false))
        if (Build.VERSION.SDK_INT < 31) {
            dynamic.text = "动态取色需 Android 12 及以上"
            dynamic.isEnabled = false
        }
        val motion = toggle("交互动效", db.getBoolean("motion", true))
        panel.addView(TextView(a).apply { text = "桌面图标"; setPadding(0, dp(12), 0, dp(8)) })
        val row = LinearLayout(a)
        val labels = listOf("经典紫", "薄荷绿", "樱花粉", "夜幕蓝")
        fun select(i: Int) {
            chosen = i
            labels.forEachIndexed { k, label ->
                (row.getChildAt(k) as TextView).apply {
                    text = if (i == k) "✓ $label" else label
                    isSelected = k == i
                    alpha = if (i == k) 1f else 0.75f
                }
            }
        }
        icons.forEachIndexed { i, res ->
            row.addView(TextView(a).apply {
                gravity = Gravity.CENTER
                textSize = 12f
                compoundDrawablePadding = dp(6)
                val icon = a.getDrawable(res)!!.mutate()
                icon.setBounds(0, 0, dp(46), dp(46))
                setCompoundDrawables(null, icon, null, null)
                isFocusable = true
                setOnClickListener { select(i); animate(this, true) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        select(chosen)
        panel.addView(row)
        AlertDialog.Builder(a).setTitle("外观与个性化")
            .setView(ScrollView(a).apply { addView(panel) })
            .setNegativeButton("取消", null).setPositiveButton("应用") { _, _ ->
                val mode = modes.indexOfChild(modes.findViewById<View>(modes.checkedRadioButtonId))
                val redraw = mode != db.getInt("mode", 0) || dynamic.isChecked != db.getBoolean("dynamic", false)
                if (chosen != oldIcon) {
                    try {
                        switchIcon(a, chosen)
                        Toast.makeText(a, "桌面图标已切换，部分桌面需要稍候刷新", Toast.LENGTH_LONG).show()
                    } catch (_: RuntimeException) {
                        runCatching { switchIcon(a, oldIcon) }
                        chosen = oldIcon
                        Toast.makeText(a, "桌面图标切换失败", Toast.LENGTH_SHORT).show()
                    }
                }
                db.edit().putInt("mode", mode).putBoolean("dynamic", dynamic.isChecked)
                    .putBoolean("motion", motion.isChecked).putInt("icon", chosen).apply()
                if (redraw) a.recreate()
            }.show()
    }
}
