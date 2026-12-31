package com.islandnote

import android.content.ContentValues
import android.provider.MediaStore
import android.os.Build
import android.os.Environment
import android.app.AlertDialog
import android.content.Intent
import android.graphics.*
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.widget.ImageView
import android.widget.Toast
import java.io.File


object NoteImage {
    const val REQUEST = 412

    fun preview(a: MainActivity, book: Notebook, color: Int) {
        val value = book.rendered().trim()
        if (value.isEmpty()) {
            Toast.makeText(a, "请先写一点内容", Toast.LENGTH_SHORT).show()
            return
        }
        val ink = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface=Personal.font(a)
            this.color = 0xff28203e.toInt()
            textSize = book.size() * 2.65f
        }
        val layout = StaticLayout.Builder.obtain(value, 0, value.length, ink, 900)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(14f, 1.08f).build()
        val height = maxOf(630, layout.height + 370)
        if (height > 6000) {
            Toast.makeText(a, "内容过长，请拆分为多条便签后导出", Toast.LENGTH_LONG).show()
            return
        }
        val image = Bitmap.createBitmap(1080, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        val preview = ImageView(a).apply {
            setImageBitmap(image)
            adjustViewBounds = true
            maxHeight = a.resources.displayMetrics.heightPixels * 9 / 20
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        val labels = listOf("极简", "手账", "渐变", "柔光", "原样","薄荷","晚霞","拍立得","电影字幕","杂志")
        val tabs = android.widget.LinearLayout(a)
        val density = a.resources.displayMetrics.density
        val panel = android.widget.LinearLayout(a).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding((12 * density).toInt(), (12 * density).toInt(), (12 * density).toInt(), 0)
            addView(preview, android.widget.LinearLayout.LayoutParams(-1, -2))
            addView(android.widget.HorizontalScrollView(a).apply{addView(tabs)}, android.widget.LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = (12 * density).toInt()
            })
        }
        val paper = book.paper()
        val photo = book.photo()
        var background = Paper.cached(photo)
        fun render(index: Int) {
            val h = height.toFloat()
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            canvas.drawColor(Color.WHITE)
            when (index) {
                0 -> {
                    canvas.drawColor(0xfffaf9f5.toInt())
                    paint.color = 0xff8465d1.toInt()
                    canvas.drawRoundRect(90f, 67f, 105f, 123f, 7f, 7f, paint)
                }
                1 -> {
                    canvas.drawColor(0xffffefcc.toInt())
                    paint.color = 0xff465874.toInt()
                    for (x in 100..1000 step 80) canvas.drawCircle(x.toFloat(), 44f, 11f, paint)
                    paint.color = 0x38556e93
                    paint.strokeWidth = 2f
                    paint.color = 0x88b85856.toInt()
                    canvas.drawLine(63f, 90f, 63f, h - 32f, paint)
                }
                2 -> Paper(color, 3, 3f, 0f).apply { setBounds(0, 0, 1080, height); draw(canvas) }
                3 -> {
                    paint.shader = LinearGradient(0f, 0f, 1080f, h, 0xff7766be.toInt(),
                        0xfff4c8ca.toInt(), Shader.TileMode.CLAMP)
                    canvas.drawRect(0f, 0f, 1080f, h, paint)
                    paint.shader = RadialGradient(876f, 122f, 370f, 0xfffbe8ff.toInt(), 0x00fbe8ff, Shader.TileMode.CLAMP)
                    canvas.drawRect(0f, 0f, 1080f, h, paint)
                    paint.shader = null
                    paint.color = 0xbaffffff.toInt()
                    canvas.drawRoundRect(38f, 38f, 1042f, h - 38f, 48f, 48f, paint)
                    paint.color = Color.WHITE
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 3f
                    canvas.drawRoundRect(38f, 38f, 1042f, h - 38f, 48f, 48f, paint)
                    paint.style = Paint.Style.FILL
                }
                5,6 -> {
                    val colors=if(index==5)intArrayOf(0xffd4f3e3.toInt(),0xfffbfbe5.toInt())else intArrayOf(0xffffdfda.toInt(),0xffe6ddff.toInt())
                    paint.shader=LinearGradient(0f,0f,1080f,h,colors,null,Shader.TileMode.CLAMP)
                    canvas.drawRect(0f,0f,1080f,h,paint);paint.shader=null
                    paint.color=0x70ffffff;canvas.drawCircle(1020f,h-80f,180f,paint)
                    canvas.drawCircle(790f,h,110f,paint)
                }
                7 -> {
                    canvas.drawColor(0xffdccfc0.toInt())
                    paint.color=Color.WHITE
                    canvas.drawRect(32f,28f,1048f,h-28f,paint)
                    paint.color=color
                    canvas.drawRect(62f,175f,1018f,h-114f,paint)
                    paint.color=0x88f5d995.toInt()
                    canvas.save();canvas.rotate(-5f,540f,42f)
                    canvas.drawRect(413f,10f,667f,68f,paint);canvas.restore()
                }
                8 -> {
                    canvas.drawColor(0xff0b0c12.toInt())
                    paint.shader=LinearGradient(0f,150f,1080f,h,0xff344054.toInt(),0xff161522.toInt(),Shader.TileMode.CLAMP)
                    canvas.drawRect(0f,150f,1080f,h-108f,paint);paint.shader=null
                    paint.color=0xfff5ce73.toInt()
                    canvas.drawRect(474f,h-64f,606f,h-59f,paint)
                }
                9 -> {
                    canvas.drawColor(0xfffaf6ef.toInt())
                    paint.color=0xffc64e32.toInt()
                    canvas.drawRect(0f,0f,32f,h,paint)
                    canvas.drawRect(90f,46f,990f,54f,paint)
                    paint.textSize=42f;paint.isFakeBoldText=true
                    canvas.drawText("N° 01",90f,h-56f,paint)
                    canvas.drawRect(260f,h-74f,990f,h-69f,paint)
                }
                else -> Paper(color, if(paper == 1) 0 else paper, 3f, 0f, background).apply {
                    setBounds(0, 0, 1080, height)
                    draw(canvas)
                }
            }
            ink.color=if(index==8)0xffffe6a6.toInt() else 0xff28203e.toInt()
            paint.color = when(index){8->Color.WHITE;9->0xff882e1f.toInt();else->0xff57477a.toInt()}
            paint.textSize = 38f
            paint.isFakeBoldText = true
            canvas.drawText(a.store().getString("watermark","灵动便签").orEmpty(), if (index == 0) 130f else 90f, 115f, paint)
            paint.isFakeBoldText = false
            paint.textAlign = Paint.Align.RIGHT
            paint.textSize = 32f
            canvas.drawText(java.time.LocalDate.now().toString(), 990f, 115f, paint)
            if (index !in listOf(1,7,8)) {
                paint.alpha = 70
                paint.strokeWidth = 3f
                canvas.drawLine(90f, 165f, 990f, 165f, paint)
            }
            canvas.save()
            val top = 222f
            if (index == 1 || (index == 4 && paper == 1)) {
                paint.color = if (index == 1) 0x38556e93 else 0x22493d72
                paint.strokeWidth = 2f
                val gap = if (layout.lineCount > 1) (layout.getLineBaseline(1) - layout.getLineBaseline(0)).toFloat()
                    else ink.fontSpacing * 1.08f + 14f
                var y = 0f
                for (i in 0 until layout.lineCount) {
                    y = top + layout.getLineBaseline(i) + ink.fontMetrics.descent + 3f
                    canvas.drawLine(0f, y, 1080f, y, paint)
                }
                while (gap > 0 && y + gap < h - 32f) {
                    y += gap
                    canvas.drawLine(0f, y, 1080f, y, paint)
                }
            }
            canvas.translate(90f, top)
            if(index==8){
                val cinematic=StaticLayout.Builder.obtain(value,0,value.length,ink,900)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER).setLineSpacing(14f,1.08f).build()
                cinematic.draw(canvas)
            }else layout.draw(canvas)
            canvas.restore()
            preview.invalidate()
            Appearance.animate(preview, true)
            labels.indices.forEach {
                tabs.getChildAt(it).isActivated = it == index
                tabs.getChildAt(it).isSelected = it == index
            }
        }
        labels.forEachIndexed { i, title ->
            val tab = android.widget.TextView(a).apply {
                text = title
                textSize = 13f
                setTextColor(a.getColor(R.color.ink))
                gravity = android.view.Gravity.CENTER
                minHeight = (48 * density).toInt()
                isFocusable = true
                setBackgroundResource(R.drawable.home_action)
                setOnClickListener {
                    if (i == 4 && paper == 4 && background == null) {
                        Paper.executor.execute {
                            val loaded = Paper.load(a.applicationContext, photo)
                            a.runOnUiThread {
                                if (a.isDestroyed || !preview.isAttachedToWindow) return@runOnUiThread
                                if (loaded == null) {
                                    Toast.makeText(a, "照片不可用，请重新选择背景", Toast.LENGTH_LONG).show()
                                } else {
                                    background = loaded
                                    render(i)
                                }
                            }
                        }
                    } else render(i)
                }
            }
            tabs.addView(tab, android.widget.LinearLayout.LayoutParams(a.dp(60), -2).apply {
                setMargins(density.toInt(), 0, density.toInt(), 0)
            })
        }
        render(0)
        AlertDialog.Builder(a).setTitle("分享模板").setView(android.widget.ScrollView(a).apply { addView(panel) })
            .setNegativeButton("取消", null).setPositiveButton("保存到相册") { _, _ ->
                val write = android.Manifest.permission.WRITE_EXTERNAL_STORAGE
                if (Build.VERSION.SDK_INT < 29 && a.checkSelfPermission(write) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    a.pendingExport = image
                    a.requestPermissions(arrayOf(write), REQUEST)
                } else save(a, image)
            }.show()
    }

    fun save(a: MainActivity, image: Bitmap) {
        val resolver = a.contentResolver
        Paper.executor.execute {
            val result = runCatching {
                val name = "灵动便签-" + System.currentTimeMillis() + ".jpg"
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    if (Build.VERSION.SDK_INT >= 29) {
                        put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/灵动便签/")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    } else {
                        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "灵动便签")
                        check(dir.mkdirs() || dir.isDirectory)
                        put(MediaStore.Images.Media.DATA, File(dir, name).absolutePath)
                    }
                }
                val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
                try {
                    checkNotNull(resolver.openOutputStream(uri)).use {
                        check(image.compress(Bitmap.CompressFormat.JPEG, 95, it))
                    }
                    if (Build.VERSION.SDK_INT >= 29) {
                        values.clear()
                        values.put(MediaStore.Images.Media.IS_PENDING, 0)
                        check(resolver.update(uri, values, null, null) > 0)
                    }
                    uri
                } catch (error: Exception) {
                    resolver.delete(uri, null, null)
                    throw error
                }
            }
            a.runOnUiThread {
                if (a.isDestroyed || a.isFinishing) return@runOnUiThread
                val uri = result.getOrNull()
                if (uri == null) {
                    Toast.makeText(a, "保存失败，请检查相册权限和剩余空间", Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                AlertDialog.Builder(a).setTitle("已保存到相册").setMessage("灵动便签 · JPG 图片")
                    .setNegativeButton("完成", null).setPositiveButton("分享") { _, _ ->
                        val share = Intent(Intent.ACTION_SEND).setType("image/jpeg")
                            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        a.startActivity(Intent.createChooser(share, "分享便签"))
                    }.show()
            }
        }
    }
}
