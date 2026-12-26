package com.nikhil.tiltwall

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.File
import kotlin.math.max

/** Settings and private copies of the chosen photos. */
class Store(private val context: Context) {
    val prefs = context.getSharedPreferences("tiltwall", Context.MODE_PRIVATE)

    var ids: List<String>
        get() = prefs.getString("ids", "")!!.split(',').filter { it.isNotEmpty() }
        private set(v) = prefs.edit().putString("ids", v.joinToString(",")).apply()

    var current: Int
        get() = prefs.getInt("current", 0).coerceIn(0, max(0, ids.size - 1))
        set(v) = prefs.edit().putInt("current", v).apply()

    var font by IntPref("font", 1)
    var color by IntPref("color", 0xFFD6E4FF.toInt())
    var style by IntPref("style", 0)
    var stacked by BoolPref("stacked", false)
    var showClock by BoolPref("clock", true)
    var showDate by BoolPref("date", true)
    var depth by BoolPref("depth", true)
    var transition by IntPref("transition", 0)
    var bothNext by BoolPref("bothNext", true)
    var onlyAppClock by BoolPref("onlyClock", false)
    var chargeStyle by IntPref("chargeStyle", 0)
    var showCharging by BoolPref("charging", true)
    var notifIcons by BoolPref("notifIcons", true)
    var threshold by FloatPref("turn", 14f)

    // One clock for all photos, so it stays still while the photos change behind it.
    var clockX by FloatPref("cx", 0.5f)
    var clockY by FloatPref("cy", 0.42f)
    var clockSize by FloatPref("cs", 0.34f)
    var clockStretch by FloatPref("stretch", 1.5f)

    // Zoom and offset (fractions of the screen) are kept per photo.
    fun zoom(id: String) = prefs.getFloat("z_$id", 1f)
    fun offsetX(id: String) = prefs.getFloat("ox_$id", 0f)
    fun offsetY(id: String) = prefs.getFloat("oy_$id", 0f)
    fun setTransform(id: String, zoom: Float, x: Float, y: Float) =
        prefs.edit().putFloat("z_$id", zoom).putFloat("ox_$id", x).putFloat("oy_$id", y).apply()

    /** The zoom at which the whole photo fits on a [w] x [h] screen; 1 fills the screen. */
    fun fitZoom(id: String, w: Int, h: Int): Float {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(photo(id).path, size)
        if (size.outWidth <= 0 || size.outHeight <= 0 || w <= 0 || h <= 0) return 1f
        val x = w.toFloat() / size.outWidth
        val y = h.toFloat() / size.outHeight
        return minOf(x, y) / maxOf(x, y)
    }

    // A video is kept as a few pictures per second: vid_<id>/f0000.jpg with its subject cut-out
    // c0000.png beside it, and a "meta" file saying how many and at what speed. photo_<id>.jpg is
    // its first frame, so lists, fitting and the home picture treat it like any photo.
    fun videoDir(id: String) = File(context.filesDir, "vid_$id")
    fun frameFile(id: String, i: Int) = File(videoDir(id), "f%04d.jpg".format(i))
    fun frameCut(id: String, i: Int) = File(videoDir(id), "c%04d.png".format(i))
    private val clips = java.util.concurrent.ConcurrentHashMap<String, IntArray>()
    private fun clip(id: String): IntArray = clips.getOrPut(id) {
        val parts = try { File(videoDir(id), "meta").readText().trim().split(' ').map { it.toInt() } } catch (e: Exception) { emptyList() }
        if (parts.size == 2) intArrayOf(parts[0], parts[1]) else intArrayOf(0, 1)
    }

    /** Number of pictures in a video, 0 for an ordinary photo. */
    fun videoFrames(id: String) = clip(id)[0]
    fun videoFps(id: String) = clip(id)[1]

    /** A finished video becomes the picture on show. */
    fun addVideo(id: String) {
        clips.remove(id)
        ids = ids + id
        current = ids.size - 1
    }

    fun photo(id: String) = File(context.filesDir, "photo_$id.jpg")
    fun cutout(id: String) = File(context.filesDir, "cut_$id.png")

    val homePhoto get() = File(context.filesDir, "home.jpg")

    /** The home screen picture: the one chosen for it, otherwise the first lock photo. */
    fun homeSource(): File? = homePhoto.takeIf { it.exists() } ?: ids.firstOrNull()?.let { photo(it) }

    fun setHomePhoto(uri: Uri): Boolean = try {
        val bmp = decode(context, uri, MAX_SIDE)
        homePhoto.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        true
    } catch (e: Exception) {
        false
    }

    fun clearHomePhoto() { homePhoto.delete() }

    fun step(delta: Int) {
        val n = ids.size
        if (n > 1) current = Math.floorMod(current + delta, n)
    }

    /** Copies the picked photos in. Call off the main thread. */
    fun addPhotos(uris: List<Uri>, progress: (Int) -> Unit = {}): Int {
        val added = mutableListOf<String>()
        val stamp = System.currentTimeMillis()
        uris.forEachIndexed { i, uri ->
            progress(i + 1)
            val id = "${stamp}_$i"
            try {
                val bmp = decode(context, uri, MAX_SIDE)
                photo(id).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                added.add(id)
            } catch (e: Exception) {
                photo(id).delete()
            }
        }
        if (added.isNotEmpty()) ids = ids + added
        return added.size
    }

    fun remove(id: String) {
        ids = ids - id
        current = 0
        photo(id).delete()
        cutout(id).delete()
        videoDir(id).deleteRecursively()
        clips.remove(id)
        prefs.edit().remove("z_$id").remove("ox_$id").remove("oy_$id").apply()
    }

    /** Moves a photo one place earlier, wrapping the first one to the end. */
    fun moveEarlier(id: String) {
        val list = ids.toMutableList()
        val i = list.indexOf(id)
        if (i < 0 || list.size < 2) return
        list.removeAt(i)
        list.add(if (i == 0) list.size else i - 1, id)
        ids = list
        current = 0
    }

    private class IntPref(val key: String, val default: Int) {
        operator fun getValue(s: Store, p: Any?) = s.prefs.getInt(key, default)
        operator fun setValue(s: Store, p: Any?, v: Int) = s.prefs.edit().putInt(key, v).apply()
    }
    private class BoolPref(val key: String, val default: Boolean) {
        operator fun getValue(s: Store, p: Any?) = s.prefs.getBoolean(key, default)
        operator fun setValue(s: Store, p: Any?, v: Boolean) = s.prefs.edit().putBoolean(key, v).apply()
    }
    private class FloatPref(val key: String, val default: Float) {
        operator fun getValue(s: Store, p: Any?) = s.prefs.getFloat(key, default)
        operator fun setValue(s: Store, p: Any?, v: Float) = s.prefs.edit().putFloat(key, v).apply()
    }

    companion object {
        const val MAX_SIDE = 2400

        /** Which picture of a clip that plays forwards and then backwards is up at [step]. */
        fun pingPong(step: Long, count: Int): Int {
            if (count < 2) return 0
            val k = (step % (2L * (count - 1))).toInt()
            return if (k < count) k else 2 * (count - 1) - k
        }

        fun decode(context: Context, uri: Uri, maxSide: Int): Bitmap =
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val long = max(info.size.width, info.size.height)
                if (long > maxSide) d.setTargetSize(
                    max(1, info.size.width * maxSide / long), max(1, info.size.height * maxSide / long))
            }
    }
}
