package com.nikhil.tiltwall

import android.annotation.SuppressLint
import android.app.Activity
import android.content.SharedPreferences
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

/** Full screen editor: what you see here is exactly what the lock screen shows. */
class EditActivity : Activity() {
    private lateinit var store: Store
    private lateinit var view: WallView
    private lateinit var sensor: TiltSensor
    private lateinit var panel: LinearLayout
    private lateinit var content: LinearLayout
    private lateinit var before: Map<String, *>
    private var tab = 0
    private var applied = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        before = HashMap(store.prefs.all)
        view = WallView(this, store)
        sensor = TiltSensor(this) { step, progress -> view.tilt(step, progress) }

        val root = FrameLayout(this)
        root.addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        val top = LinearLayout(this).apply {
            setPadding(dp(12), dp(32), dp(12), 0)
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(button("✕") { cancel() })
        top.addView(TextView(this).apply {
            text = "Lock screen"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setShadowLayer(6f, 0f, 0f, Color.BLACK)
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        top.addView(button("✓ Apply") { apply() })
        root.addView(top, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP))

        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xCC101018.toInt())
            setPadding(dp(8), dp(6), dp(8), dp(16))
        }
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(content)
        panel.addView(row(listOf("Photo", "Clock", "Font", "Style", "Color").mapIndexed { i, name ->
            button(name) { show(i) }
        }))
        root.addView(panel, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))

        setContentView(root)
        gestures()
        show(0)
    }

    private fun show(index: Int) {
        tab = index
        content.removeAllViews()
        when (index) {
            0 -> {
                content.addView(hint("Photo: drag = move, 2 fingers = zoom. Prati photo ki separate."))
                content.addView(row(listOf(
                    button("◀ Photo") { view.tilt(-1, 0f) },
                    button("Photo ▶") { view.tilt(1, 0f) },
                    button("Reset") { currentId()?.let { store.setTransform(it, 1f, 0f, 0f); view.invalidate() } })))
            }
            1 -> {
                content.addView(hint("Clock: screen meeda drag chesi ekkadaina pettu."))
                slider("Size", (store.clockSize - 0.12f) / 0.48f) { store.clockSize = 0.12f + it * 0.48f }
                slider("Height", (store.clockStretch - 0.8f) / 2.2f) { store.clockStretch = 0.8f + it * 2.2f }
                content.addView(row(listOf(
                    button("Row / Stacked") { store.stacked = !store.stacked; view.invalidate() },
                    button("Date on/off") { store.showDate = !store.showDate; view.invalidate() },
                    button("Depth on/off") { store.depth = !store.depth; view.invalidate() },
                    button("Clock on/off") { store.showClock = !store.showClock; view.invalidate() })))
            }
            2 -> content.addView(row(Renderer.FONTS.mapIndexed { i, f ->
                button(f.name) { store.font = i; view.invalidate() }
            }))
            3 -> content.addView(row(Renderer.STYLES.mapIndexed { i, name ->
                button(name) { store.style = i; view.invalidate() }
            }))
            4 -> {
                content.addView(row(COLORS.map { c ->
                    View(this).apply {
                        setBackgroundColor(c)
                        layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
                        setOnClickListener { store.color = c; view.invalidate() }
                    }
                }))
                val hsv = FloatArray(3)
                Color.colorToHSV(store.color, hsv)
                slider("Any colour", hsv[0] / 360f) { store.color = Color.HSVToColor(floatArrayOf(it * 360f, 0.55f, 1f)); view.invalidate() }
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun gestures() {
        var lastX = 0f
        var lastY = 0f
        var travelled = 0f
        var zoomed = false
        val pinch = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                val id = currentId() ?: return true
                if (tab == 1) store.clockSize = (store.clockSize * d.scaleFactor).coerceIn(0.12f, 0.6f)
                else store.setTransform(id, (store.zoom(id) * d.scaleFactor).coerceIn(1f, 5f), store.offsetX(id), store.offsetY(id))
                view.invalidate()
                return true
            }
        })
        view.setOnTouchListener { v, e ->
            pinch.onTouchEvent(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { lastX = e.x; lastY = e.y; travelled = 0f; zoomed = false }
                MotionEvent.ACTION_POINTER_DOWN -> zoomed = true
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.x - lastX
                    val dy = e.y - lastY
                    lastX = e.x; lastY = e.y
                    travelled += abs(dx) + abs(dy)
                    // After a pinch, ignore the finger that is still down to avoid a jump.
                    if (!zoomed) drag(dx / v.width, dy / v.height)
                }
                MotionEvent.ACTION_UP -> if (!zoomed && travelled < dp(8)) {
                    panel.visibility = if (panel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                }
            }
            true
        }
    }

    private fun drag(dx: Float, dy: Float) {
        if (tab == 1) {
            store.clockX = (store.clockX + dx).coerceIn(0f, 1f)
            store.clockY = (store.clockY + dy).coerceIn(0.08f, 0.95f)
        } else {
            val id = currentId() ?: return
            // Offsets beyond the zoomed photo's edge are clamped when drawing; keep them bounded here too.
            val limit = store.zoom(id)
            store.setTransform(id, store.zoom(id),
                (store.offsetX(id) + dx).coerceIn(-limit, limit), (store.offsetY(id) + dy).coerceIn(-limit, limit))
        }
        view.invalidate()
    }

    private fun apply() {
        applied = true
        if (!enableLockScreen()) return
        Toast.makeText(this, "Lock screen set ayyindi. Screen off chesi on chey.", Toast.LENGTH_LONG).show()
        finish()
    }

    private fun cancel() {
        val edit = store.prefs.edit()
        before.forEach { (key, value) ->
            when (value) {
                is Int -> edit.putInt(key, value)
                is Float -> edit.putFloat(key, value)
                is Boolean -> edit.putBoolean(key, value)
                is String -> edit.putString(key, value)
                is Long -> edit.putLong(key, value)
            }
        }
        // Keys first written while editing go back to their defaults.
        store.prefs.all.keys.filter { it !in before }.forEach { edit.remove(it) }
        edit.apply()
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (applied) finish() else cancel() }

    override fun onResume() {
        super.onResume()
        goFullScreen()
        sensor.start(store.threshold)
        view.invalidate()
    }

    override fun onPause() {
        sensor.stop()
        view.tilt(0, 0f)
        super.onPause()
    }

    private fun currentId() = store.ids.getOrNull(store.current)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun button(value: String, action: () -> Unit) = Button(this).apply {
        text = value
        isAllCaps = false
        setOnClickListener { action() }
    }

    private fun hint(value: String) = TextView(this).apply { text = value; setTextColor(Color.WHITE) }

    private fun slider(name: String, at: Float, action: (Float) -> Unit) {
        content.addView(hint(name))
        content.addView(SeekBar(this).apply {
            max = 1000
            progress = (at * 1000).toInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, p: Int, fromUser: Boolean) {
                    if (fromUser) { action(p / 1000f); view.invalidate() }
                }
                override fun onStartTrackingTouch(bar: SeekBar) {}
                override fun onStopTrackingTouch(bar: SeekBar) {}
            })
        })
    }

    private fun row(items: List<View>) = HorizontalScrollView(this).apply {
        val line = LinearLayout(context)
        items.forEach { line.addView(it) }
        addView(line)
    }

    private companion object {
        val COLORS = listOf(0xFFD6E4FF, 0xFFFFFFFF, 0xFF000000, 0xFFFFD54F, 0xFFFF8A65, 0xFFFF5252,
            0xFFFF80AB, 0xFFCE93D8, 0xFF64B5F6, 0xFF4DD0E1, 0xFFAED581).map { it.toInt() }
    }
}
