package com.nikhil.tiltwall

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Camera
import android.graphics.Path
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LightingColorFilter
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
import java.util.concurrent.Executors

/** Draws photo, then clock, then the subject cut-out on top, which puts the clock behind the subject. */
class Renderer(private val context: Context, private val store: Store) {
    class Font(val name: String, val file: String?, val weight: Int = 0)

    private class Layers(val photo: Bitmap, val cutout: Bitmap?, val stamp: Long) {
        /** Tiny copy that, stretched over the screen, gives a soft background behind a photo shown whole. */
        val blur: Bitmap by lazy {
            Bitmap.createScaledBitmap(photo, 24, maxOf(1, 24 * photo.height / photo.width), true)
        }
    }

    var withClock = true
    private val dim = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = LightingColorFilter(0x808080, 0) }
    private val cache = LruCache<String, Layers>(4)
    private val loader = Executors.newSingleThreadExecutor()
    private var home: Layers? = null
    private var homePath = ""
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val matrix = Matrix()
    private val turn = Matrix()
    private val camera = Camera()
    private val clip = Path()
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

    /** Time of the picture being drawn, so every layer of it uses the same video frame. */
    private var now = 0L
    private val frames = LruCache<String, Layers>(8)
    private val lastFrame = java.util.concurrent.ConcurrentHashMap<String, Layers>()
    private val loading = java.util.Collections.synchronizedSet(HashSet<String>())

    /** Milliseconds between pictures while a video is on show, 0 when the picture is still. */
    fun playDelay(): Long {
        val id = store.ids.getOrNull(store.current) ?: return 0
        return if (store.videoFrames(id) > 1) 1000L / store.videoFps(id) else 0
    }

    private fun stepOf(id: String) = now * store.videoFps(id) / 1000

    private fun loadFrame(id: String, i: Int): Layers? {
        val photo = decode(store.frameFile(id, i).path) ?: return null
        val cut = store.frameCut(id, i)
        return Layers(photo, if (cut.exists()) decode(cut.path) else null, 1L)
    }

    /** Starts decoding the next few pictures of a video in the background. */
    private fun ahead(id: String, step: Long) {
        val n = store.videoFrames(id)
        for (k in 0L..3L) {
            val i = Store.pingPong(step + k, n)
            val key = "$id#$i"
            if (frames.get(key) == null && loading.add(key)) loader.execute {
                try { loadFrame(id, i)?.let { frames.put(key, it) } } finally { loading.remove(key) }
            }
        }
    }

    private fun videoLayers(id: String, n: Int): Layers? {
        val step = stepOf(id)
        val i = Store.pingPong(step, n)
        ahead(id, step)
        frames.get("$id#$i")?.let { lastFrame[id] = it; return it }
        // Not decoded yet: stay on the previous picture rather than stall.
        return lastFrame[id] ?: loadFrame(id, i)?.also { lastFrame[id] = it; frames.put("$id#$i", it) }
    }

    private fun layers(id: String): Layers? {
        val n = store.videoFrames(id)
        if (n > 1) return videoLayers(id, n)
        val cut = store.cutout(id)
        val stamp = cut.lastModified()
        cache.get(id)?.let { if (it.stamp == stamp) return it }
        val photo = decode(store.photo(id).path) ?: return null
        val cutBitmap = if (stamp > 0) decode(cut.path) else null
        return Layers(photo, cutBitmap, stamp).also { cache.put(id, it) }
    }

    /** With many large photos memory can run short; drop the cache and try once more. */
    private fun decode(path: String): Bitmap? = try {
        BitmapFactory.decodeFile(path)
    } catch (e: OutOfMemoryError) {
        cache.evictAll()
        try { BitmapFactory.decodeFile(path) } catch (again: OutOfMemoryError) { null }
    }

    /** The lock picture, [progress] -1..1 of the way to the previous or next photo. */
    fun draw(canvas: Canvas, w: Int, h: Int, progress: Float) {
        now = android.os.SystemClock.uptimeMillis()
        canvas.drawColor(Color.BLACK)
        val ids = store.ids
        if (ids.isEmpty()) {
            drawClock(canvas, w, h)
            return
        }
        val p = progress.coerceIn(-1f, 1f)
        fun at(offset: Int) = ids[Math.floorMod(store.current + offset, ids.size)]
        when {
            ids.size < 2 || p == 0f -> { scene(canvas, w, h, at(0), 1f); preload() }
            // Always drawn as "from one photo to the one after it", so every style stays continuous.
            p > 0 -> between(canvas, w, h, at(0), at(1), p)
            else -> between(canvas, w, h, at(-1), at(0), 1f + p)
        }
    }

    private fun between(canvas: Canvas, w: Int, h: Int, from: String, to: String, t: Float) {
        val width = w.toFloat()
        val height = h.toFloat()
        val all = canvas.save()
        when (TRANSITIONS[store.transition.coerceIn(0, TRANSITIONS.size - 1)]) {
            "Slide", "Parallax" -> {
                // Photos move as pages under a clock that stays still.
                val lag = if (TRANSITIONS[store.transition] == "Parallax") 0.3f else 1f
                val out = -width * t * lag
                val into = width * (1 - t)
                page(canvas, w, h, from, false, out, out, into)
                page(canvas, w, h, to, false, into, into, width)
                drawClock(canvas, w, h)
                if (store.depth) {
                    page(canvas, w, h, from, true, out, out, into)
                    page(canvas, w, h, to, true, into, into, width)
                }
            }
            "Wipe" -> {
                scene(canvas, w, h, from, 1f)
                canvas.clipRect(width * (1 - t), 0f, width, height)
                scene(canvas, w, h, to, 1f)
            }
            "Circle" -> {
                scene(canvas, w, h, from, 1f)
                clip.reset()
                clip.addCircle(width / 2, height * 0.55f, t * kotlin.math.hypot(width, height) * 0.65f, Path.Direction.CW)
                canvas.clipPath(clip)
                scene(canvas, w, h, to, 1.08f - 0.08f * t)
            }
            "Blinds" -> {
                scene(canvas, w, h, from, 1f)
                clip.reset()
                val strip = width / 7
                for (i in 0 until 7) clip.addRect(i * strip, 0f, i * strip + strip * t, height, Path.Direction.CW)
                canvas.clipPath(clip)
                scene(canvas, w, h, to, 1f)
            }
            "Flip" -> {
                val second = t >= 0.5f
                camera.save()
                camera.setLocation(0f, 0f, -24f)
                camera.rotateY(if (second) -180f * (1 - t) else 180f * t)
                camera.getMatrix(turn)
                camera.restore()
                turn.preTranslate(-width / 2, -height / 2)
                turn.postTranslate(width / 2, height / 2)
                canvas.concat(turn)
                scene(canvas, w, h, if (second) to else from, 1f)
            }
            "Spin" -> {
                val second = t >= 0.5f
                val local = if (second) (t - 0.5f) * 2f else t * 2f
                canvas.save()
                canvas.rotate(if (second) 360f * (1f - local) else 360f * local, width / 2f, height / 2f)
                canvas.scale(0.72f + 0.28f * kotlin.math.abs(1f - 2f * local),
                    0.72f + 0.28f * kotlin.math.abs(1f - 2f * local), width / 2f, height / 2f)
                scene(canvas, w, h, if (second) to else from, 1f)
                canvas.restore()
            }
            "Rise" -> {
                scene(canvas, w, h, from, 1f)
                val layer = canvas.saveLayerAlpha(0f, 0f, width, height, (t * 255).toInt())
                canvas.translate(0f, height * (1f - t) * 0.22f)
                scene(canvas, w, h, to, 1f)
                canvas.restoreToCount(layer)
            }
            "Dissolve" -> {
                scene(canvas, w, h, from, 1f)
                clip.reset()
                val columns = 12
                val rows = 18
                val cellW = width / columns
                val cellH = height / rows
                for (yCell in 0 until rows) for (xCell in 0 until columns) {
                    val order = ((xCell * 7 + yCell * 11) % (columns * rows)).toFloat() / (columns * rows)
                    val reveal = ((t - order * 0.72f) / 0.28f).coerceIn(0f, 1f)
                    if (reveal > 0f) clip.addRect(xCell * cellW, yCell * cellH,
                        xCell * cellW + cellW * reveal, yCell * cellH + cellH * reveal, Path.Direction.CW)
                }
                canvas.clipPath(clip)
                scene(canvas, w, h, to, 1f)
            }
            else -> {
                val zoom = TRANSITIONS[store.transition.coerceIn(0, TRANSITIONS.size - 1)] == "Zoom"
                scene(canvas, w, h, from, if (zoom) 1f + 0.08f * t else 1f)
                // Composed whole and then faded, so the clock never shows through the subject.
                canvas.saveLayerAlpha(0f, 0f, width, height, (t * 255).toInt())
                scene(canvas, w, h, to, if (zoom) 1.14f - 0.14f * t else 1f)
            }
        }
        canvas.restoreToCount(all)
    }

    private fun page(canvas: Canvas, w: Int, h: Int, id: String, cut: Boolean, shift: Float, left: Float, right: Float) {
        val save = canvas.save()
        canvas.clipRect(left, 0f, right, h.toFloat())
        photo(canvas, w, h, id, cut, 1f, shift)
        canvas.restoreToCount(save)
    }

    /** Decodes the neighbouring photos ahead of time so a tilt either way starts without a stall. */
    private fun preload() {
        val ids = store.ids
        if (ids.size < 2) return
        val neighbours = listOf(1, -1).map { ids[Math.floorMod(store.current + it, ids.size)] }
        neighbours.filter { store.videoFrames(it) > 1 }.forEach { ahead(it, stepOf(it)) }
        neighbours.filter { store.videoFrames(it) == 0 && cache.get(it) == null }
            .forEach { loader.execute { layers(it) } }
    }

    fun drawHome(canvas: Canvas, w: Int, h: Int) {
        canvas.drawColor(Color.BLACK)
        val file = store.homeSource() ?: return
        val stamp = file.lastModified()
        val cached = home?.takeIf { it.stamp == stamp && homePath == file.path }
        val l = cached ?: BitmapFactory.decodeFile(file.path)?.let { Layers(it, null, stamp) } ?: return
        home = l
        homePath = file.path
        val scale = maxOf(w.toFloat() / l.photo.width, h.toFloat() / l.photo.height)
        matrix.setScale(scale, scale)
        matrix.postTranslate((w - l.photo.width * scale) / 2, (h - l.photo.height * scale) / 2)
        bitmapPaint.alpha = 255
        canvas.drawBitmap(l.photo, matrix, bitmapPaint)
    }

    private fun scene(canvas: Canvas, w: Int, h: Int, id: String, scale: Float) {
        photo(canvas, w, h, id, false, scale, 0f)
        drawClock(canvas, w, h)
        if (store.depth) photo(canvas, w, h, id, true, scale, 0f)
    }

    private fun photo(canvas: Canvas, w: Int, h: Int, id: String, cut: Boolean, grow: Float, shift: Float) {
        val l = layers(id) ?: return
        val bitmap = (if (cut) l.cutout else l.photo) ?: return
        val scale = maxOf(w.toFloat() / l.photo.width, h.toFloat() / l.photo.height) * store.zoom(id)
        val dw = l.photo.width * scale
        val dh = l.photo.height * scale
        // A photo larger than the screen always covers it; a smaller one always stays inside it.
        val x = ((w - dw) / 2 + store.offsetX(id) * w).coerceIn(minOf(0f, w - dw), maxOf(0f, w - dw))
        val y = ((h - dh) / 2 + store.offsetY(id) * h).coerceIn(minOf(0f, h - dh), maxOf(0f, h - dh))
        if (!cut && (dw < w - 1 || dh < h - 1)) {
            val cover = maxOf(w.toFloat() / l.blur.width, h.toFloat() / l.blur.height)
            matrix.setScale(cover, cover)
            matrix.postTranslate((w - l.blur.width * cover) / 2, (h - l.blur.height * cover) / 2)
            matrix.postTranslate(shift, 0f)
            canvas.drawBitmap(l.blur, matrix, dim)
        }
        matrix.setScale(dw / bitmap.width, dh / bitmap.height)
        matrix.postTranslate(x, y)
        matrix.postScale(grow, grow, w / 2f, h / 2f)
        matrix.postTranslate(shift, 0f)
        bitmapPaint.alpha = 255
        canvas.drawBitmap(bitmap, matrix, bitmapPaint)
    }

    fun typeface(index: Int): Typeface = face(index)

    private fun format(pattern: String) = SimpleDateFormat(pattern, Locale.getDefault()).format(Date())

    private fun drawClock(canvas: Canvas, w: Int, h: Int) {
        if (!withClock || !store.showClock) return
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
        val clockStyle = STYLES[store.style.coerceIn(0, STYLES.size - 1)]
        when (clockStyle) {
            "Fill" -> Unit
            "Shadow" -> text.setShadowLayer(drawn * 0.08f, drawn * 0.02f, drawn * 0.04f, 0x99000000.toInt())
            "Outline" -> { text.style = Paint.Style.STROKE; text.strokeWidth = drawn * 0.022f }
            "Glass" -> text.alpha = 140
            "Neon", "Glow" -> text.setShadowLayer(drawn * 0.20f, 0f, 0f, color)
            "Gradient" -> text.shader = LinearGradient(0f, top, 0f, y + (lines.size - 1) * drawn * 0.92f,
                color, color and 0x00FFFFFF or 0x33000000, Shader.TileMode.CLAMP)
            "Emboss" -> text.setShadowLayer(drawn * 0.07f, drawn * 0.035f, drawn * 0.035f, 0xCC000000.toInt())
            "Minimal" -> text.alpha = 210
            "Retro" -> { text.style = Paint.Style.STROKE; text.strokeWidth = drawn * 0.035f }
        }
        if (clockStyle == "Neon" || clockStyle == "Glow") text.color = Color.WHITE

        canvas.save()
        canvas.scale(1f, stretch, x, y)
        lines.forEachIndexed { i, line ->
            val baseline = y + i * drawn * 0.92f
            if (clockStyle == "Double") {
                text.color = color and 0x66FFFFFF
                canvas.drawText(line, x + drawn * 0.035f, baseline + drawn * 0.035f, text)
                text.color = color
            } else if (clockStyle == "Retro") {
                canvas.drawText(line, x, baseline, text)
                text.style = Paint.Style.FILL
                text.color = color
            }
            canvas.drawText(line, x, baseline, text)
        }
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
        val TRANSITIONS = listOf("Fade", "Zoom", "Slide", "Parallax", "Wipe", "Circle", "Flip", "Blinds", "Spin", "Rise", "Dissolve")
        val STYLES = listOf("Fill", "Shadow", "Outline", "Glass", "Neon", "Gradient", "Glow", "Emboss", "Double", "Retro", "Minimal")
    }
}
