package com.nikhil.tiltwall

import android.annotation.SuppressLint
import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File
import kotlin.math.abs

/** One screen: the lock picture full size, with a tabbed sheet of controls over the bottom. */
class MainActivity : Activity() {
    private lateinit var store: Store
    private lateinit var view: WallView
    private lateinit var sensor: TiltSensor
    private lateinit var sheet: LinearLayout
    private lateinit var tabs: LinearLayout
    private lateinit var body: LinearLayout
    private lateinit var top: LinearLayout
    private lateinit var setButton: TextView
    private var tab = 0
    private var message = ""
    private var reading: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        if (store.prefs.contains("pin_hash") && !intent.getBooleanExtra("pin_passed", false)) {
            startActivity(Intent(this, PinGateActivity::class.java))
            finish()
            return
        }
        view = WallView(this, store)
        sensor = TiltSensor(this) { step, progress ->
            if (tab != HOME) view.tilt(step, progress)
            // Live reading, so it is plain whether this phone's sensor is reacting.
            val value = "Ippudu tilt: ${Math.round(abs(sensor.away))}° / ${Math.round(store.threshold)}°" +
                if (sensor.usesGyroscope) " (gyroscope)" else " (accelerometer)"
            // Only on a change: setting the same text 30 times a second still redraws.
            if (tab == CHANGE && reading?.text?.toString() != value) reading?.text = value
        }

        val root = FrameLayout(this)
        root.addView(view, FrameLayout.LayoutParams(-1, -1))

        top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(30), dp(12), 0)
        }
        top.addView(TextView(this).apply {
            text = "TiltWall ${packageManager.getPackageInfo(packageName, 0).versionName}"
            textSize = 17f
            setTextColor(Color.WHITE)
            setShadowLayer(8f, 0f, 0f, Color.BLACK)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        setButton = Ui.chip(this, "Set wallpaper", true) { setWallpaper() }
        top.addView(setButton)
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(18))
            val r = dp(24).toFloat()
            background = Ui.shape(Ui.PANEL, r).apply { cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }
        }
        tabs = LinearLayout(this)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        sheet.addView(tabs)
        sheet.addView(body)
        root.addView(sheet, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        setContentView(root)
        gestures()
        show(PHOTOS)
        // A video shared to TiltWall from the gallery goes straight in.
        if (intent.action == Intent.ACTION_SEND) {
            @Suppress("DEPRECATION")
            (intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))?.let { addMedia(listOf(it), PICK_LOCK, intent.type) }
        }
    }

    private fun show(index: Int) {
        tab = index
        view.showHome = index == HOME
        view.showClockGuide = index == CLOCK && !onlyClockOn()
        view.showExtras = index == CLOCK
        tabs.removeAllViews()
        listOf("Photos", "Clock", "Style", "Tilt", "Home").forEachIndexed { i, name ->
            val chip = Ui.chip(this, name, i == tab) { show(i) }
            chip.setPadding(0, dp(9), 0, dp(9))
            tabs.addView(chip, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), 0, dp(3), dp(6)) })
        }
        body.removeAllViews()
        when (index) {
            PHOTOS -> photosTab()
            CLOCK -> clockTab()
            STYLE -> styleTab()
            HOME -> homeTab()
            CHANGE -> changeTab()
        }
        if (index == CLOCK) view.extras.pulse()
        view.invalidate()
    }

    private fun refresh() = show(tab)

    private fun photosTab() {
        val cells = store.ids.mapIndexed { i, id ->
            thumbnail(store.photo(id), store.videoFrames(id) > 1, i == store.current, { view.stopChange(); store.current = i; refresh() },
                { view.stopChange(); store.remove(id); refresh() })
        }.toMutableList()
        cells.add(0, addTile { pick(PICK_LOCK, true) })
        body.addView(Ui.row(this, cells))
        body.addView(Ui.note(this, message.ifEmpty {
            if (store.ids.isEmpty()) "+ nokki photos add cheyyi (enni aina)"
            else "Photo ${store.current + 1} / ${store.ids.size}. Drag = move, 2 fingers = zoom. Tap = panel hide."
        }))
        val id = currentId() ?: return
        val actions = mutableListOf<View>(
            Ui.chip(this, "◀ Mundhuki", false) { view.stopChange(); store.moveEarlier(id); refresh() },
            Ui.chip(this, "Full photo", store.zoom(id) < 0.999f) {
                val zoom = if (store.zoom(id) < 0.999f) 1f else store.fitZoom(id, view.width, view.height)
                store.setTransform(id, zoom, 0f, 0f)
                view.invalidate()
                refresh()
            },
            Ui.chip(this, "Reset position", false) { store.setTransform(id, 1f, 0f, 0f); view.invalidate(); refresh() },
            Ui.chip(this, "Depth effect", store.depth) { store.depth = !store.depth; refresh() })
        if (store.ids.any { !store.cutout(it).exists() || (store.videoFrames(it) > 1 && !store.frameCut(it, store.videoFrames(it) - 1).exists()) }) actions.add(Ui.chip(this, "Depth retry", false) { segment() })
        body.addView(Ui.row(this, actions))
    }

    private fun clockTab() {
        body.addView(Ui.row(this, listOf(
            Ui.chip(this, "Clock", store.showClock) { store.showClock = !store.showClock; refresh() },
            Ui.chip(this, "Stacked", store.stacked) { store.stacked = !store.stacked; refresh() },
            Ui.chip(this, "Date", store.showDate) { store.showDate = !store.showDate; refresh() })))
        body.addView(Ui.row(this, Renderer.FONTS.mapIndexed { i, font ->
            Ui.chip(this, font.name, i == store.font) { store.font = i; refresh() }.apply {
                typeface = view.renderer.typeface(i)
            }
        }))
        body.addView(Ui.slider(this, "Size", (store.clockSize - 0.12f) / 0.48f) {
            store.clockSize = 0.12f + it * 0.48f; view.invalidate()
        })
        body.addView(Ui.slider(this, "Height", (store.clockStretch - 0.8f) / 2.2f) {
            store.clockStretch = 0.8f + it * 2.2f; view.invalidate()
        })
        body.addView(Ui.row(this, listOf(
            Ui.chip(this, "Mana clock matrame (phone clock hide)", onlyClockOn()) { setOnlyAppClock(!onlyClockOn()) })))
        body.addView(Ui.row(this, listOf(
            Ui.chip(this, if (store.prefs.contains("pin_hash")) "Change app PIN" else "Set app PIN", false) {
                startActivity(Intent(this, PinGateActivity::class.java).putExtra("setup", true))
            },
            Ui.chip(this, if (store.prefs.getBoolean("pin_bio", false)) "Fingerprint ON" else "Fingerprint OFF", false) {
                if (!store.prefs.contains("pin_hash")) toast("First set an app PIN")
                else {
                    val enabled = !store.prefs.getBoolean("pin_bio", false)
                    store.prefs.edit().putBoolean("pin_bio", enabled).apply()
                    toast(if (enabled) "Fingerprint option enabled" else "Fingerprint option disabled")
                    refresh()
                }
            },
            Ui.chip(this, "Remove PIN", false) {
                store.prefs.edit().remove("pin_hash").remove("pin_salt").remove("pin_bio").apply()
                toast("App PIN removed")
                refresh()
            })))
        body.addView(Ui.row(this, LockExtras.CHARGE_STYLES.mapIndexed { i, name ->
            Ui.chip(this, "⚡ $name", store.showCharging && i == store.chargeStyle) {
                store.chargeStyle = i; store.showCharging = true; view.extras.pulse(); refresh()
            }
        }))
        body.addView(Ui.row(this, listOf(
            Ui.chip(this, "Charging animation", store.showCharging) { store.showCharging = !store.showCharging; refresh() },
            Ui.chip(this, "Notification icons", store.notifIcons && notificationsAllowed()) {
                store.notifIcons = true
                if (!notificationsAllowed()) {
                    toast("'TiltWall lock screen' ni ON chey. Icons matrame chaduvutundi, text kadu")
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                } else { store.notifIcons = !store.notifIcons; refresh() }
            },
            Ui.chip(this, "Battery: no restriction", false) {
                toast("List lo TiltWall → 'Don't optimise' / Allow background")
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            })))
        body.addView(Ui.row(this, listOf(
            Ui.chip(this, "GPay pay mode: cover OFF", false) {
                if (CoverSwitch.set(this, false)) { toast("Cover OFF. Ippudu pay cheyyochu"); refreshLater() }
                else { toast("Accessibility lo TiltWall OFF chey"); startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            },
            Ui.chip(this, "Cover ON", false) {
                if (CoverSwitch.set(this, true)) refreshLater()
                else { toast("Accessibility lo TiltWall ON chey"); startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            })))
        body.addView(Ui.note(this, "GPay/PhonePe: Accessibility ON unte payments block avuthayi (Google safety). " +
            "Pay mundu 'cover OFF', tarvata 'Cover ON'. Quick Settings lo 'TiltWall cover' tile add chesukunte akkadi nunchi kuda ayipothundi. " +
            "OFF chesaka kuda block ayithe phone restart chey." +
            if (CoverSwitch.canWrite(this)) "" else "\nEka tap tho ON/OFF kavalante, PC nundi okasari: adb shell pm grant $packageName ${CoverSwitch.PERMISSION}"))
        body.addView(Ui.note(this, when {
            !store.onlyAppClock -> "Mana clock matrame OFF. On cheyyadaniki Accessibility lo 'TiltWall lock screen' allow cheyyali."
            LockState.connected -> "Cover: RUNNING. Screen off chesi on chey."
            else -> "Cover: NOT RUNNING, anduke phone clock kanipisthundi. Accessibility lo TiltWall OFF → ON chey, " +
                "Battery lo 'no restriction' pettu, recents lo app ni lock chey."
        }))
        // The service can take a moment to start after the app opens.
        view.postDelayed({ if (tab == CLOCK && !LockState.connected && store.onlyAppClock) refresh() }, 1500)
    }

    private fun styleTab() {
        Renderer.STYLES.withIndex().chunked(4).forEach { line ->
            body.addView(Ui.row(this, line.map { (i, name) ->
                Ui.chip(this, name, i == store.style) { store.style = i; refresh() }
            }))
        }
        body.addView(Ui.row(this, COLORS.map { color ->
            View(this).apply {
                background = Ui.shape(color, dp(18).toFloat(), dp(2),
                    if (color == store.color) Ui.ACCENT else 0x55FFFFFF)
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { setMargins(0, dp(6), dp(10), dp(6)) }
                setOnClickListener { store.color = color; refresh() }
            }
        }))
        val hsv = FloatArray(3)
        Color.colorToHSV(store.color, hsv)
        body.addView(Ui.slider(this, "Colour", hsv[0] / 360f) {
            store.color = Color.HSVToColor(floatArrayOf(it * 360f, 0.55f, 1f)); view.invalidate()
        })
    }

    private fun changeTab() {
        body.addView(Ui.note(this, "Phone ni entha vanchithe photo antha maarutundi."))
        reading = Ui.note(this, "Phone ni left/right ki tippu...").apply { textSize = 16f; setTextColor(Color.WHITE) }
        body.addView(reading)
        body.addView(Ui.row(this, listOf(
            Ui.chip(this, "Etu vanchina next", store.bothNext) { setBothNext(true) },
            Ui.chip(this, "Left next, right venakki", !store.bothNext) { setBothNext(false) })))
        Renderer.TRANSITIONS.withIndex().chunked(4).forEach { line ->
            body.addView(Ui.row(this, line.map { (i, name) ->
                Ui.chip(this, name, i == store.transition) { store.transition = i; refresh(); view.step(1) }
            }))
        }
        body.addView(Ui.slider(this, "Tilt", (24f - store.threshold) / 20f) {
            store.threshold = 24f - it * 20f
            restartSensor()
        })
        body.addView(Ui.note(this, "Slider right ki = koncham vanchina maarutundi"))
        body.addView(Ui.note(this, LockDiag(this).summary()))
    }

    private fun setBothNext(both: Boolean) {
        store.bothNext = both
        restartSensor()
        refresh()
    }

    private fun restartSensor() {
        sensor.stop()
        view.stopChange()
        sensor.start(store.threshold, store.bothNext)
        view.invalidate()
    }

    private fun homeTab() {
        body.addView(Ui.note(this, "Unlock chesaka home screen lo ee photo untundi (tilt, clock undavu). " +
            "Select cheyyakapothe modati lock photo vastundi."))
        val items = mutableListOf<View>(Ui.chip(this, "Home photo select", false) { pick(PICK_HOME, false) })
        if (store.homePhoto.exists()) items.add(Ui.chip(this, "Remove", false) { store.clearHomePhoto(); changed(); refresh() })
        body.addView(Ui.row(this, items))
    }

    private fun thumbnail(file: File, video: Boolean, selected: Boolean, open: () -> Unit, remove: () -> Unit): View {
        val cell = FrameLayout(this)
        val image = ImageView(this).apply {
            setImageBitmap(small(file))
            scaleType = ImageView.ScaleType.CENTER_CROP
            setOnClickListener { open() }
        }
        Ui.rounded(image, dp(14).toFloat())
        cell.addView(image, FrameLayout.LayoutParams(dp(64), dp(104)))
        if (selected) cell.addView(View(this).apply {
            background = Ui.shape(0, dp(14).toFloat(), dp(3), Ui.ACCENT)
        }, FrameLayout.LayoutParams(dp(64), dp(104)))
        if (video) cell.addView(TextView(this).apply {
            text = "▶ video"
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = Ui.shape(0xAA000000.toInt(), dp(8).toFloat())
            setPadding(dp(4), 0, dp(4), 0)
        }, FrameLayout.LayoutParams(-2, dp(18), Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(4), 0, 0, dp(4)) })
        cell.addView(TextView(this).apply {
            text = "✕"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = Ui.shape(0xDDE5484D.toInt(), dp(12).toFloat())
            setOnClickListener { remove() }
        }, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP or Gravity.END))
        cell.layoutParams = LinearLayout.LayoutParams(dp(64), dp(104)).apply { rightMargin = dp(10) }
        return cell
    }

    private val thumbnails = HashMap<String, Bitmap?>()
    private fun small(file: File) = thumbnails.getOrPut(file.path) {
        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = 8 })
    }

    private fun addTile(action: () -> Unit) = TextView(this).apply {
        text = "+"
        textSize = 28f
        gravity = Gravity.CENTER
        setTextColor(Ui.ACCENT)
        background = Ui.shape(Ui.CHIP, dp(14).toFloat())
        layoutParams = LinearLayout.LayoutParams(dp(64), dp(104))
        setOnClickListener { action() }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun gestures() {
        var lastX = 0f
        var lastY = 0f
        var travelled = 0f
        var pinched = false
        val pinch = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                if (tab == CLOCK) store.clockSize = (store.clockSize * d.scaleFactor).coerceIn(0.12f, 0.6f)
                else currentId()?.let {
                    if (tab != HOME) store.setTransform(it, (store.zoom(it) * d.scaleFactor).coerceIn(store.fitZoom(it, view.width, view.height), 5f),
                        store.offsetX(it), store.offsetY(it))
                }
                view.invalidate()
                return true
            }
        })
        view.setOnTouchListener { v, e ->
            pinch.onTouchEvent(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { lastX = e.x; lastY = e.y; travelled = 0f; pinched = false }
                MotionEvent.ACTION_POINTER_DOWN -> pinched = true
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.x - lastX
                    val dy = e.y - lastY
                    lastX = e.x; lastY = e.y
                    travelled += abs(dx) + abs(dy)
                    // After a pinch, ignore the finger that is still down to avoid a jump.
                    if (!pinched && travelled > dp(4)) drag(dx / v.width, dy / v.height)
                }
                MotionEvent.ACTION_UP -> if (!pinched && travelled < dp(8)) {
                    val hide = sheet.visibility == View.VISIBLE
                    sheet.visibility = if (hide) View.GONE else View.VISIBLE
                    top.visibility = sheet.visibility
                }
            }
            true
        }
    }

    private fun drag(dx: Float, dy: Float) {
        if (tab == HOME) return
        if (tab == CLOCK) {
            store.clockX = (store.clockX + dx).coerceIn(0f, 1f)
            store.clockY = (store.clockY + dy).coerceIn(0.08f, 0.95f)
        } else {
            val id = currentId() ?: return
            val limit = maxOf(store.zoom(id), 1f)
            store.setTransform(id, store.zoom(id),
                (store.offsetX(id) + dx).coerceIn(-limit, limit), (store.offsetY(id) + dy).coerceIn(-limit, limit))
        }
        view.invalidate()
    }

    private fun notificationsAllowed() = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
        ?.contains(packageName) == true

    /** Setting changes land a moment after the switch. */
    private fun refreshLater() = view.postDelayed({ refresh() }, 800)

    private fun onlyClockOn() = store.onlyAppClock && LockOverlayService.isEnabled(this)

    private fun setOnlyAppClock(on: Boolean) {
        store.onlyAppClock = on
        if (on && !LockOverlayService.isEnabled(this)) {
            toast("Accessibility lo 'TiltWall lock screen' ON chesi back raa")
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            return
        }
        refresh()
    }

    private fun setWallpaper() {
        if (store.ids.isEmpty()) return toast("Mundu photos add cheyyi")
        if (isActive()) return toast("Already set ayyindi. Changes ventane apply avtayi.")
        toast("Next screen lo 'Set wallpaper' nokki, 'Home and lock screen' select cheyyi")
        val component = ComponentName(this, TiltWallpaperService::class.java)
        try {
            startActivity(Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component))
        } catch (e: Exception) {
            toast("Ee phone lo live wallpaper screen open avvaledu")
        }
    }

    private fun isActive() = WallpaperManager.getInstance(this).wallpaperInfo?.packageName == packageName

    private fun pick(request: Int, many: Boolean) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, if (request == PICK_LOCK) arrayOf("image/*", "video/*") else arrayOf("image/*"))
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, many)
        startActivityForResult(intent, request)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (resultCode != RESULT_OK || data == null) return
        val clip = data.clipData
        val uris = if (clip != null) (0 until clip.itemCount).map { clip.getItemAt(it).uri } else listOfNotNull(data.data)
        if (uris.isEmpty()) return
        addMedia(uris, requestCode, null)
    }

    private fun addMedia(uris: List<Uri>, request: Int, typeHint: String?) {
        message = "Photos load avuthunnayi..."
        refresh()
        Thread {
            var ok = false
            if (request == PICK_HOME) ok = store.setHomePhoto(uris[0])
            else {
                val (videos, photos) = uris.partition { (contentResolver.getType(it) ?: typeHint)?.startsWith("video/") == true }
                if (photos.isNotEmpty()) ok = store.addPhotos(photos) { n -> runOnUiThread { message = "Photos load: $n/${photos.size}"; refresh() } } > 0
                videos.forEach { uri ->
                    val id = VideoImport.add(this, store, uri) { n, total ->
                        runOnUiThread { message = "Video load: $n/$total"; refresh() }
                    }
                    if (id != null) ok = true
                }
            }
            runOnUiThread {
                message = if (ok) "" else "Photo/video open avvaledu, malli try cheyyi"
                changed()
                refresh()
                if (ok && request == PICK_LOCK) segment()
            }
        }.start()
    }

    /** Writing a setting makes the running wallpaper redraw after files change. */
    private fun changed() = store.prefs.edit().putLong("updated", System.currentTimeMillis()).apply()

    private fun segment() {
        message = "Subject cut chesthundi..."
        refresh()
        Segmenter(this, store).run { failed ->
            Thread {
                val videoFailed = VideoImport.cutOut(this, store) { n, total ->
                    runOnUiThread { message = "Video depth: $n/$total (konchem sepu)"; refresh() }
                }
                runOnUiThread {
                    message = if (failed + videoFailed == 0) "" else "Konni ki depth raaledu. Internet on chesi 'Depth retry' nokku."
                    changed()
                    refresh()
                }
            }.start()
        }
    }

    override fun onResume() {
        super.onResume()
        goFullScreen()
        refresh()
        setButton.text = if (isActive()) "✓ Wallpaper set" else "Set wallpaper"
        sensor.start(store.threshold, store.bothNext)
        view.invalidate()
    }

    override fun onPause() {
        sensor.stop()
        view.stopChange()
        super.onPause()
    }

    private fun currentId() = store.ids.getOrNull(store.current)
    private fun dp(v: Int) = Ui.dp(this, v)
    private fun toast(value: String) = Toast.makeText(this, value, Toast.LENGTH_LONG).show()

    private companion object {
        const val PHOTOS = 0
        const val CLOCK = 1
        const val STYLE = 2
        const val CHANGE = 3
        const val HOME = 4
        const val PICK_LOCK = 10
        const val PICK_HOME = 11
        val COLORS = listOf(0xFFD6E4FF, 0xFFFFFFFF, 0xFF000000, 0xFFFFD54F, 0xFFFF8A65, 0xFFFF5252,
            0xFFFF80AB, 0xFFCE93D8, 0xFF64B5F6, 0xFF4DD0E1, 0xFFAED581).map { it.toInt() }
    }
}
