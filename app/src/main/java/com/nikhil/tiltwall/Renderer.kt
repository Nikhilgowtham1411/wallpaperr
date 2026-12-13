package com.nikhil.tiltwall

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.text.format.DateFormat
import android.util.LruCache
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Draws photo, then clock, then the subject cut-out on top, which puts the clock behind the subject. */
class Renderer(private val context: Context, private val store: Store) {
    class Font(val name: String, val file: String?, val weight: Int = 0)

    private class Layers(val photo: Bitmap, val cutout: Bitmap?, val stamp: Long)

    private val cache = LruCache<String, Layers>(Store.MAX_PHOTOS)
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val matrix = Matrix()
    private val faces = arrayOfNulls<Typeface>(FONTS.size)

    private fun face(i: Int): Typeface = faces[i] ?: run {
        val f = FONTS[i]
        val face = when {
            f.file == null -> Typeface.create("sans-serif-thin", Typeface.NORMAL)
            f.weight > 0 -> Typeface.Builder(context.assets, "fonts/${f.file}")
                .setFontVariationSettings("'wght' ${f.weight}").build()
            else -> Typeface.createFromAsset(context.assets, "fonts/${f.file}")
        }
        faces[i] = face
        face
    }

    private fun layers(id: String): Layers? {
        val cut = store.cutout(id)
        val stamp = cut.lastModified()
        cache.get(id)?.let { if (it.stamp == stamp) return it }
        val photo = BitmapFactory.decodeFile(store.photo(id).path) ?: return null
        val cutBitmap = if (stamp > 0) BitmapFactory.decodeFile(cut.path) else null
        return Layers(photo, cutBitmap, stamp).also { cache.put(id, it) }
    }

    /** progress -1..1 blends towards the previous or next photo while the phone is tilted. */
    fun draw(canvas: Canvas, w: Int, h: Int, progress: Float) {
        canvas.drawColor(Color.BLACK)
        val ids = store.ids
        if (ids.isEmpty()) {
            drawClock(canvas, w, h)
            return
        }
        val id = ids[store.current]
        val other = if (ids.size > 1 && progress != 0f)
            ids[Math.floorMod(store.current + if (progress > 0) 1 else -1, ids.size)] else null
        val mix = if (other == null) 0f else kotlin.math.abs(progress).coerceAtMost(1f)

        drawLayer(canvas, w, h, id, false, 1f)
        if (other != null) drawLayer(canvas, w, h, other, false, mix)
        drawClock(canvas, w, h)
        if (store.depth) {
            drawLayer(canvas, w, h, id, true, 1f - mix)
            if (other != null) drawLayer(canvas, w, h, other, true, mix)
        }
    }

    private fun drawLayer(canvas: Canvas, w: Int, h: Int, id: String, cut: Boolean, alpha: Float) {
        val l = layers(id) ?: return
        val bitmap = (if (cut) l.cutout else l.photo) ?: return
        val zoom = store.zoom(id)
        val scale = maxOf(w.toFloat() / l.photo.width, h.toFloat() / l.photo.height) * zoom
        val dw = l.photo.width * scale
        val dh = l.photo.height * scale
        // Offsets are clamped so the photo always covers the screen.
        val x = ((w - dw) / 2 + store.offsetX(id) * w).coerceIn(w - dw, 0f)
        val y = ((h - dh) / 2 + store.offsetY(id) * h).coerceIn(h - dh, 0f)
        matrix.setScale(dw / bitmap.width, dh / bitmap.height)
        matrix.postTranslate(x, y)
        bitmapPaint.alpha = (alpha * 255).toInt()
        canvas.drawBitmap(bitmap, matrix, bitmapPaint)
    }

    private fun format(pattern: String) = SimpleDateFormat(pattern, Locale.getDefault()).format(Date())

    private fun drawClock(canvas: Canvas, w: Int, h: Int) {
        if (!store.showClock) return
        val hours = format(if (DateFormat.is24HourFormat(context)) "HH" else "hh")
        val minutes = format("mm")
        val lines = if (store.stacked) listOf(hours, minutes) else listOf("$hours:$minutes")
        val x = store.clockX * w
        val y = store.clockY * h
        val size = store.clockSize * w
        val stretch = store.clockStretch
        val color = store.color

        text.reset()
        text.isAntiAlias = true
        text.textAlign = Paint.Align.CENTER
        text.typeface = face(store.font.coerceIn(0, FONTS.size - 1))
        text.textSize = size
        // Wide fonts shrink to stay on screen.
        val widest = lines.maxOf { text.measureText(it) }
        if (widest > w * 0.96f) text.textSize = size * w * 0.96f / widest
        val drawn = text.textSize
        val top = y - drawn * 0.8f * stretch

        text.color = color
        when (STYLES[store.style.coerceIn(0, STYLES.size - 1)]) {
            "Fill" -> Unit
            "Shadow" -> text.setShadowLayer(drawn * 0.08f, drawn * 0.02f, drawn * 0.04f, 0x99000000.toInt())
            "Outline" -> { text.style = Paint.Style.STROKE; text.strokeWidth = drawn * 0.022f }
            "Glass" -> text.alpha = 140
            "Neon" -> text.setShadowLayer(drawn * 0.14f, 0f, 0f, color)
            "Gradient" -> text.shader = LinearGradient(0f, top, 0f, y + (lines.size - 1) * drawn * 0.92f,
                color, color and 0x00FFFFFF or 0x33000000, Shader.TileMode.CLAMP)
        }
        val neon = STYLES[store.style.coerceIn(0, STYLES.size - 1)] == "Neon"
        if (neon) text.color = Color.WHITE

        canvas.save()
        canvas.scale(1f, stretch, x, y)
        lines.forEachIndexed { i, line -> canvas.drawText(line, x, y + i * drawn * 0.92f, text) }
        canvas.restore()

        if (!store.showDate) return
        text.reset()
        text.isAntiAlias = true
        text.textAlign = Paint.Align.CENTER
        text.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        text.textSize = w * 0.042f
        text.color = color
        text.setShadowLayer(w * 0.01f, 0f, 0f, 0x88000000.toInt())
        canvas.drawText(format("EEE, d MMMM"), x, top - w * 0.035f, text)
    }

    companion object {
        val FONTS = listOf(
            Font("Thin", null), Font("Oswald", "Oswald.ttf", 600), Font("Antonio", "Antonio.ttf", 700),
            Font("Bebas", "Bebas.ttf"), Font("Anton", "Anton.ttf"), Font("Teko", "Teko.ttf", 600),
            Font("Serif", "Playfair.ttf", 700), Font("Round", "Righteous.ttf"), Font("Retro", "Monoton.ttf"),
            Font("Script", "Lobster.ttf"), Font("Cursive", "Pacifico.ttf"), Font("Tech", "Orbitron.ttf", 700),
            Font("Wide", "Audiowide.ttf"))
        val STYLES = listOf("Fill", "Shadow", "Outline", "Glass", "Neon", "Gradient")
    }
}
