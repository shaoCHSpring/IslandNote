package com.islandnote

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

/** Shared paper renderer, used both by the editor and by exported cards. */
class Paper(
    private val tint: Int,
    private val kind: Int,
    private val unit: Float,
    private val radius: Float,
    private val photo: Bitmap? = null
) : Drawable() {
    var rules: ((Canvas, Paint) -> Unit)? = null

    fun linesFor(view: android.widget.TextView, offset: Int = 0, bottom: Int = view.height,
                 canvas: Canvas, brush: Paint) {
        val layout = view.layout ?: return
        val start = offset + view.baseline - layout.getLineBaseline(0) - view.scrollY
        val clearance = view.paint.fontMetrics.descent + unit
        var y = 0f
        for (i in 0 until layout.lineCount) {
            y = start + layout.getLineBaseline(i) + clearance
            if (y >= bottom) return
            if (y >= offset) canvas.drawLine(0f, y, box.width(), y, brush)
        }
        val gap = if (layout.lineCount > 1) layout.getLineBaseline(1) - layout.getLineBaseline(0) else view.lineHeight
        while (gap > 0 && y + gap < bottom - unit * 5) {
            y += gap
            canvas.drawLine(0f, y, box.width(), y, brush)
        }
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shape = Path()
    private val box = RectF()
    private val imageBox = RectF()
    private var gradient: Shader? = null
    private var photoShade: Shader? = null

    override fun onBoundsChange(bounds: Rect) {
        box.set(bounds)
        shape.reset()
        shape.addRoundRect(box, radius, radius, Path.Direction.CW)
        if (kind == 3) gradient = LinearGradient(0f, 0f, box.width(), box.height(),
            intArrayOf(tint, 0xfffef0de.toInt(), 0xffccddff.toInt()), null, Shader.TileMode.CLAMP)
        photo?.let {
            if (radius > 0 && box.height() > 140 * unit) {
                val edge = 50 * unit / box.height()
                val clear = tint and 0x00ffffff
                val veil = clear or 0xdd000000.toInt()
                photoShade = LinearGradient(0f, 0f, 0f, box.height(),
                    intArrayOf(veil, veil, clear, clear, veil, veil),
                    floatArrayOf(0f, edge * .75f, edge * 1.33f, 1 - edge * 1.33f, 1 - edge * .75f, 1f),
                    Shader.TileMode.CLAMP)
            }
            val scale = maxOf(box.width() / it.width, box.height() / it.height)
            val w = it.width * scale / 2
            val h = it.height * scale / 2
            imageBox.set(box.centerX() - w, box.centerY() - h, box.centerX() + w, box.centerY() + h)
        }
    }

    override fun draw(canvas: Canvas) {
        paint.color = tint
        paint.shader = gradient
        canvas.drawRoundRect(box, radius, radius, paint)
        paint.shader = null
        if (kind == 0 || kind == 3) return
        val save = canvas.save()
        canvas.clipPath(shape)
        if (kind in 5..7) {
            if(kind==7){
                paint.color=0x44574879
                val step=unit*16
                var y=step
                while(y<box.height()){
                    var x=step
                    while(x<box.width()){canvas.drawCircle(x,y,unit*.92f,paint);x+=step}
                    y+=step
                }
            }else{
                canvas.drawColor(if(kind==5)0xffe8c894.toInt() else 0x60ffffff)
                paint.shader=if(kind==5)kraft else frost
                canvas.drawRect(box,paint)
                paint.shader=null
            }
        } else if (kind == 4 && photo != null) {
            paint.alpha = 88
            canvas.drawBitmap(photo, null, imageBox, paint)
            paint.alpha = 255
            photoShade?.let {
                paint.shader = it
                canvas.drawRect(box, paint)
                paint.shader = null
            }
        } else if (kind == 1 || kind == 2) {
            paint.color = 0x22493d72
            paint.strokeWidth = unit * 0.65f
            val gap = unit * (if (kind == 1) 30 else 20)
            var y = gap
            if (kind == 1 && rules != null) rules?.invoke(canvas, paint) else while (y < box.height()) {
                canvas.drawLine(0f, y, box.width(), y, paint)
                y += gap
            }
            if (kind == 2) {
                var x = gap
                while (x < box.width()) {
                    canvas.drawLine(x, 0f, x, box.height(), paint)
                    x += gap
                }
            }
        }
        canvas.restoreToCount(save)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
    @Deprecated("Drawable opacity") override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        const val PICK = 503
        private fun grain(paper:Boolean):BitmapShader{
            val bmp=Bitmap.createBitmap(256,256,Bitmap.Config.ARGB_8888)
            val c=Canvas(bmp)
            val r=java.util.Random(21L)
            val pen=Paint(Paint.ANTI_ALIAS_FLAG)
            repeat(24000){
                val x=r.nextFloat()*256
                val y=r.nextFloat()*256
                pen.color=if(r.nextBoolean())0x32ffffff else if(paper)0x19633817 else 0x13545585
                if(paper && it%20==0)c.drawLine(x,y,x+r.nextFloat()*11,y+r.nextFloat()*4-2,pen)
                else c.drawPoint(x,y,pen)
            }
            return BitmapShader(bmp,Shader.TileMode.REPEAT,Shader.TileMode.REPEAT)
        }
        private val kraft by lazy{grain(true)}
        private val frost by lazy{grain(false)}
        val names = listOf("纯色", "横线", "方格", "渐变", "照片", "牛皮纸", "磨砂", "点阵")
        val executor = Executors.newSingleThreadExecutor()
        private val cache = android.util.LruCache<String, Bitmap>(2)
        private fun folder(c: Context) = File(c.noBackupFilesDir, "papers")
        fun cached(key: String) = cache.get(key)
        fun load(c: Context, key: String): Bitmap? {
            if (key.isEmpty()) return null
            return cached(key) ?: BitmapFactory.decodeFile(File(folder(c), key).path)?.also { cache.put(key, it) }
        }

        // Decode only the single document chosen by the user, without retaining gallery access.
        fun import(c: Context, uri: Uri): String {
            val bitmap = if (Build.VERSION.SDK_INT >= 28) {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val side = maxOf(info.size.width, info.size.height)
                    decoder.setTargetSampleSize(maxOf(1, (side + 1439) / 1440))
                }
            } else {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                c.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, opts) }
                opts.inJustDecodeBounds = false
                opts.inSampleSize = 1
                while (maxOf(opts.outHeight, opts.outWidth) / opts.inSampleSize > 1440) opts.inSampleSize *= 2
                c.contentResolver.openInputStream(uri).use { requireNotNull(BitmapFactory.decodeStream(it, null, opts)) }
            }
            val dir = folder(c).also { it.mkdirs() }
            val file = File(dir, UUID.randomUUID().toString() + ".jpg")
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 89, it)) }
            cache.put(file.name, bitmap)
            return file.name
        }

        fun clean(c: Context) {
            val app = c.applicationContext
            executor.execute {
                val dir = folder(app)
                val files = dir.listFiles() ?: return@execute
                val db = app.getSharedPreferences("note", Context.MODE_PRIVATE)
                val used = db.all.filterKeys { it=="wall" || it.startsWith("photo.") || it.startsWith("images.") }.values.flatMap{it.toString().split(",")}.toSet()
                val history = db.getString("history", "").orEmpty()+db.all.filterKeys{it.startsWith("template.")}.values.joinToString()
                files.filter { it.name.endsWith(".jpg") && it.name !in used && !history.contains(it.name) }
                    .forEach { cache.remove(it.name); it.delete() }
            }
        }
    }
}
