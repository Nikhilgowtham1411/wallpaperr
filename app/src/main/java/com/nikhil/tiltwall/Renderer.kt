package com.nikhil.tiltwall

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.text.format.DateFormat
import android.util.LruCache
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** Draws photo, then clock, then the subject cut-out on top, which puts the clock behind the subject. */
class Renderer(private val context: Context, private val store: Store) {
    private class Layers(val photo: Bitmap, val cutout: Bitmap?, val stamp: Long)

    private val cache = LruCache<String, Layers>(3)
    private val loader = Executors.newSingleThreadExecutor()
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val matrix = Matrix()
    private val faces = arrayOfNulls<Typeface>(FONTS.size)

    private fun face(i: Int): Typeface {
        val index = i.coerceIn(0, FONTS.size - 1)
        return faces[index] ?: (FONTS[index].second?.let { Typeface.createFromAsset(context.assets, "fonts/$it") }
            ?: Typeface.create("sans-serif-thin", Typeface.NORMAL)).also { faces[index] = it }
    }

    private fun layers(id: String): Layers? {
        val cut = store.cutout(id)
        val stamp = cut.lastModified()
        cache.get(id)?.let { if (it.stamp == stamp) return it }
        val photo = BitmapFactory.decodeFile(store.photo(id).path) ?: return null
        val cutBitmap = if (stamp > 0) BitmapFactory.decodeFile(cut.path) else null
        return Layers(photo, cutBitmap, stamp).also { cache.put(id, it) }
    }

    private fun preload() {
        val ids = store.ids
        if (ids.size < 2) return
        val i = store.current
        loader.execute {
            layers(ids[Math.floorMod(i + 1, ids.size)])
            layers(ids[Math.floorMod(i - 1, ids.size)])
        }
    }

    /** fade runs 0..1 from the previous photo to the current one. */
    fun draw(canvas: Canvas, w: Int, h: Int, previous: String? = null, fade: Float = 1f) {
        canvas.drawColor(Color.BLACK)
        val id = store.ids.getOrNull(store.current)
        if (id == null) {
            drawClock(canvas, w, h, 0.5f, 0.24f, 0.26f)
            return
        }
        if (previous != null && fade < 1f) {
            drawPhoto(canvas, w, h, previous)
            val save = canvas.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), (fade * 255).toInt())
            drawPhoto(canvas, w, h, id)
            canvas.restoreToCount(save)
        } else {
            drawPhoto(canvas, w, h, id)
        }
        preload()
    }

    private fun drawPhoto(canvas: Canvas, w: Int, h: Int, id: String) {
        val l = layers(id) ?: return
        val scale = maxOf(w.toFloat() / l.photo.width, h.toFloat() / l.photo.height)
        matrix.setScale(scale, scale)
        matrix.postTranslate((w - l.photo.width * scale) / 2, (h - l.photo.height * scale) / 2)
        canvas.drawBitmap(l.photo, matrix, bitmapPaint)
        drawClock(canvas, w, h, store.clockX(id), store.clockY(id), store.clockSize(id))
        if (store.depth) l.cutout?.let { canvas.drawBitmap(it, matrix, bitmapPaint) }
    }

    private fun drawClock(canvas: Canvas, w: Int, h: Int, fx: Float, fy: Float, fs: Float) {
        if (!store.showClock) return
        val now = Date()
        val h24 = DateFormat.is24HourFormat(context)
        val hours = SimpleDateFormat_(if (h24) "HH" else "h", now)
        val minutes = SimpleDateFormat_("mm", now)
        val x = fx * w
        val y = fy * h
        val size = fs * w
        text.typeface = face(store.font)
        text.color = store.color
        text.setShadowLayer(size * 0.04f, 0f, size * 0.02f, 0x66000000)
        text.textSize = size
        val top: Float
        if (store.stacked) {
            canvas.drawText(hours, x, y, text)
            canvas.drawText(minutes, x, y + size * 1.02f, text)
            top = y - size
        } else {
            canvas.drawText("$hours:$minutes", x, y, text)
            top = y - size
        }
        text.textSize = maxOf(size * 0.17f, w * 0.038f)
        canvas.drawText(SimpleDateFormat_("EEEE, d MMMM", now), x, top - text.textSize * 0.4f, text)
    }

    @Suppress("FunctionName")
    private fun SimpleDateFormat_(pattern: String, date: Date) =
        java.text.SimpleDateFormat(pattern, Locale.getDefault()).format(date)

    companion object {
        val FONTS: List<Pair<String, String?>> = listOf(
            "Thin" to null, "Anton" to "Anton.ttf", "Bebas" to "Bebas.ttf",
            "Pacifico" to "Pacifico.ttf", "Orbitron" to "Orbitron.ttf")
    }
}
