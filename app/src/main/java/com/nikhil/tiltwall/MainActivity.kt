package com.nikhil.tiltwall

import android.annotation.SuppressLint
import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.MotionEvent
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

class MainActivity : Activity() {
    private lateinit var store: Store
    private lateinit var preview: WallView
    private lateinit var sensor: TiltSensor
    private lateinit var status: TextView
    private lateinit var sizeBar: SeekBar
    private lateinit var lockBox: CheckBox
    private var wantLock = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        preview = WallView(this, store)
        sensor = TiltSensor(this) { preview.step(it); syncSize() }

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(32))
        }
        status = label("")
        column.addView(button("1. Photos select (3-4)") { pick() })
        column.addView(status)

        val metrics = resources.displayMetrics
        val previewWidth = metrics.widthPixels * 6 / 10
        val previewHeight = previewWidth * maxOf(metrics.heightPixels, metrics.widthPixels) / metrics.widthPixels
        column.addView(preview, LinearLayout.LayoutParams(previewWidth, previewHeight).apply {
            gravity = android.view.Gravity.CENTER_HORIZONTAL
        })
        column.addView(label("Preview: clock ni drag chesi move cheyyi. Tap or tilt = next photo."))
        dragClock()

        column.addView(label("Clock size (ee photo ki)"))
        sizeBar = seek(100) { p -> currentId()?.let { store.setClockSize(it, 0.10f + p * 0.004f) } }
        column.addView(sizeBar)

        column.addView(label("Font"))
        column.addView(row(Renderer.FONTS.mapIndexed { i, f -> f.first to { store.font = i } }))
        column.addView(label("Color"))
        column.addView(row(listOf("White" to Color.WHITE, "Black" to Color.BLACK, "Yellow" to 0xFFFFD54F.toInt(),
            "Red" to 0xFFFF5252.toInt(), "Blue" to 0xFF64B5F6.toInt(), "Pink" to 0xFFFF80AB.toInt())
            .map { (name, c) -> name to { store.color = c } }))

        column.addView(check("Clock chupinchu", store.showClock) { store.showClock = it })
        column.addView(check("Stacked clock (hours paina, minutes kinda)", store.stacked) { store.stacked = it })
        column.addView(check("Depth effect (clock subject venaka)", store.depth) { store.depth = it })
        column.addView(button("Depth retry") { segment() })

        column.addView(label("Tilt sensitivity (right = takkuva tilt chalu)"))
        val tiltBar = seek(30) { p -> store.threshold = (40 - p).toFloat(); sensor.stop(); sensor.start(store.threshold) }
        tiltBar.progress = (40 - store.threshold).toInt()
        column.addView(tiltBar)

        column.addView(button("2. Live wallpaper set cheyyi") { setLiveWallpaper() })
        lockBox = check("Lock screen mode (mana clock matrame kanipisthundi)", store.lockMode) { setLockMode(it) }
        column.addView(lockBox)
        column.addView(label("Lock screen lo live wallpaper raakapothe ee mode on cheyyi. Swipe up = unlock. " +
            "Realme/Oppo/Xiaomi lo App info lo Auto-launch, lock screen display permission, " +
            "battery 'no restriction' kuda ivvali."))
        column.addView(button("App info / phone permissions") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })

        setContentView(ScrollView(this).apply { addView(column); fitsSystemWindows = true })
        syncSize()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun dragClock() {
        var startX = 0f
        var startY = 0f
        var clockX = 0f
        var clockY = 0f
        var moved = false
        preview.setOnTouchListener { v, e ->
            val id = currentId()
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent.requestDisallowInterceptTouchEvent(true)
                    startX = e.x; startY = e.y; moved = false
                    if (id != null) { clockX = store.clockX(id); clockY = store.clockY(id) }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(e.x - startX) > dp(8) || abs(e.y - startY) > dp(8)) moved = true
                    if (moved && id != null) {
                        store.setClockPos(id,
                            (clockX + (e.x - startX) / v.width).coerceIn(0f, 1f),
                            (clockY + (e.y - startY) / v.height).coerceIn(0.08f, 0.98f))
                        v.invalidate()
                    }
                }
                MotionEvent.ACTION_UP -> if (!moved) { preview.step(1); syncSize() }
            }
            true
        }
    }

    private fun currentId() = store.ids.getOrNull(store.current)

    private fun syncSize() {
        currentId()?.let { sizeBar.progress = ((store.clockSize(it) - 0.10f) / 0.004f).toInt() }
    }

    private fun pick() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("image/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        startActivityForResult(intent, PICK)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != PICK || resultCode != RESULT_OK || data == null) return
        val clip = data.clipData
        val uris = if (clip != null) (0 until clip.itemCount).map { clip.getItemAt(it).uri } else listOfNotNull(data.data)
        if (uris.size > Store.MAX_PHOTOS) toast("Modati ${Store.MAX_PHOTOS} photos matrame teeskunta")
        status.text = "Photos load avuthunnayi..."
        Thread {
            val count = store.replacePhotos(uris)
            runOnUiThread {
                preview.invalidate()
                syncSize()
                if (count == 0) status.text = "Photo open avvaledu, malli try cheyyi" else segment()
            }
        }.start()
    }

    private fun segment() {
        if (store.ids.isEmpty()) return
        status.text = "Subject cut chesthundi..."
        Segmenter(this, store).run { failed ->
            preview.invalidate()
            // Writing a setting makes a running live wallpaper redraw with the new cut-outs.
            store.prefs.edit().putLong("updated", System.currentTimeMillis()).apply()
            status.text = if (failed == 0) "${store.ids.size} photos ready"
            else "$failed photos ki depth raaledu. Internet on chesi 1 min tarvata 'Depth retry' nokku."
        }
    }

    private fun setLiveWallpaper() {
        if (store.ids.isEmpty()) return toast("Mundu photos select cheyyi")
        val component = ComponentName(this, TiltWallpaperService::class.java)
        try {
            startActivity(Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component))
        } catch (e: Exception) {
            toast("Ee phone lo live wallpaper screen open avvaledu. Lock screen mode vaadu.")
        }
    }

    private fun setLockMode(on: Boolean) {
        val service = Intent(this, LockService::class.java)
        if (!on) {
            wantLock = false
            store.lockMode = false
            stopService(service)
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            wantLock = true
            toast("'Display over other apps' allow chesi back raa")
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        store.lockMode = true
        startForegroundService(service)
    }

    override fun onResume() {
        super.onResume()
        if (wantLock) {
            wantLock = false
            if (Settings.canDrawOverlays(this)) setLockMode(true)
        }
        // Restart the service if the phone had killed it.
        if (store.lockMode && Settings.canDrawOverlays(this)) startForegroundService(Intent(this, LockService::class.java))
        lockBox.isChecked = store.lockMode
        sensor.start(store.threshold)
        preview.invalidate()
    }

    override fun onPause() {
        sensor.stop()
        super.onPause()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    private fun label(value: String) = TextView(this).apply { text = value; setPadding(0, dp(10), 0, dp(4)) }
    private fun button(value: String, action: () -> Unit) = Button(this).apply {
        text = value
        isAllCaps = false
        setOnClickListener { action() }
    }

    private fun check(value: String, on: Boolean, action: (Boolean) -> Unit) = CheckBox(this).apply {
        text = value
        isChecked = on
        // Only react to taps, not to isChecked being set from code.
        setOnClickListener { action(isChecked); preview.invalidate() }
    }

    private fun seek(limit: Int, action: (Int) -> Unit) = SeekBar(this).apply {
        max = limit
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, p: Int, fromUser: Boolean) {
                if (fromUser) { action(p); preview.invalidate() }
            }
            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {}
        })
    }

    private fun row(items: List<Pair<String, () -> Unit>>) = android.widget.HorizontalScrollView(this).apply {
        val line = LinearLayout(context)
        items.forEach { (name, action) ->
            line.addView(button(name) { action(); preview.invalidate() }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        }
        addView(line)
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
    }

    private companion object { const val PICK = 10 }
}
