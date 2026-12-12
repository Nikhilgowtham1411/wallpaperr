package com.nikhil.tiltwall

import android.content.Context
import android.graphics.Bitmap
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

    var font: Int
        get() = prefs.getInt("font", 0)
        set(v) = prefs.edit().putInt("font", v).apply()
    var color: Int
        get() = prefs.getInt("color", -1)
        set(v) = prefs.edit().putInt("color", v).apply()
    var stacked: Boolean
        get() = prefs.getBoolean("stacked", false)
        set(v) = prefs.edit().putBoolean("stacked", v).apply()
    var showClock: Boolean
        get() = prefs.getBoolean("clock", true)
        set(v) = prefs.edit().putBoolean("clock", v).apply()
    var depth: Boolean
        get() = prefs.getBoolean("depth", true)
        set(v) = prefs.edit().putBoolean("depth", v).apply()
    var threshold: Float
        get() = prefs.getFloat("threshold", 22f)
        set(v) = prefs.edit().putFloat("threshold", v).apply()
    var lockMode: Boolean
        get() = prefs.getBoolean("lockMode", false)
        set(v) = prefs.edit().putBoolean("lockMode", v).apply()

    // Clock place and size are kept per photo, as fractions of the screen.
    fun clockX(id: String) = prefs.getFloat("x_$id", 0.5f)
    fun clockY(id: String) = prefs.getFloat("y_$id", 0.24f)
    fun clockSize(id: String) = prefs.getFloat("s_$id", 0.26f)
    fun setClockPos(id: String, x: Float, y: Float) =
        prefs.edit().putFloat("x_$id", x).putFloat("y_$id", y).apply()
    fun setClockSize(id: String, s: Float) = prefs.edit().putFloat("s_$id", s).apply()

    fun photo(id: String) = File(context.filesDir, "photo_$id.jpg")
    fun cutout(id: String) = File(context.filesDir, "cut_$id.png")

    fun step(delta: Int) {
        val n = ids.size
        if (n > 1) current = Math.floorMod(current + delta, n)
    }

    /** Copies the picked photos in, replacing the old set. Call off the main thread. */
    fun replacePhotos(uris: List<Uri>): Int {
        val added = mutableListOf<String>()
        val stamp = System.currentTimeMillis()
        uris.take(MAX_PHOTOS).forEachIndexed { i, uri ->
            val id = "${stamp}_$i"
            try {
                val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val long = max(info.size.width, info.size.height)
                    if (long > MAX_SIDE) d.setTargetSize(
                        max(1, info.size.width * MAX_SIDE / long), max(1, info.size.height * MAX_SIDE / long))
                }
                photo(id).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                added.add(id)
            } catch (e: Exception) {
                photo(id).delete()
            }
        }
        if (added.isNotEmpty()) {
            val old = ids
            ids = added
            current = 0
            old.forEach {
                photo(it).delete(); cutout(it).delete()
                prefs.edit().remove("x_$it").remove("y_$it").remove("s_$it").apply()
            }
        }
        return added.size
    }

    companion object {
        const val MAX_PHOTOS = 4
        const val MAX_SIDE = 2200
    }
}
