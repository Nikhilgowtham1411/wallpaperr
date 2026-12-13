package com.nikhil.tiltwall

import android.app.Activity
import android.app.WallpaperManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var store: Store
    private lateinit var strip: LinearLayout
    private lateinit var status: TextView
    private lateinit var lockState: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(32))
        }

        column.addView(title("Lock screen photos (2-4)"))
        strip = LinearLayout(this)
        column.addView(HorizontalScrollView(this).apply { addView(strip) })
        status = label("")
        column.addView(status)
        column.addView(button("+ Photos add") { pick(PICK_LOCK, true) })
        column.addView(button("Depth retry (clock subject venaka raakapothe)") { segment() })

        column.addView(title("Lock screen"))
        column.addView(button("Edit & Apply (photo position, clock, font, style)") {
            if (store.ids.isEmpty()) toast("Mundu photos add cheyyi")
            else startActivity(Intent(this, EditActivity::class.java))
        })
        lockState = label("")
        column.addView(lockState)
        column.addView(button("Lock screen off") { disableLockScreen(); refresh() })

        column.addView(label("Tilt sensitivity (right = takkuva tilt chalu)"))
        column.addView(SeekBar(this).apply {
            max = 28
            progress = (40 - store.threshold).toInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, p: Int, fromUser: Boolean) {
                    if (fromUser) store.threshold = (40 - p).toFloat()
                }
                override fun onStartTrackingTouch(bar: SeekBar) {}
                override fun onStopTrackingTouch(bar: SeekBar) {}
            })
        })

        column.addView(title("Home screen (optional)"))
        column.addView(label("Home ki static photo kavalante matrame. Vaddu ante vadileyyi."))
        column.addView(button("Home screen photo set") { pick(PICK_HOME, false) })

        column.addView(title("Phone permissions"))
        column.addView(label("Lock screen kanipinchakapothe: App info lo Auto-launch, 'show on lock screen', " +
            "battery 'no restriction' allow cheyyi (realme, vivo, Oppo, Xiaomi)."))
        column.addView(button("App info") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })

        setContentView(ScrollView(this).apply { addView(column); fitsSystemWindows = true })
    }

    override fun onResume() {
        super.onResume()
        // Restart the service if the phone had killed it.
        if (store.lockMode && Settings.canDrawOverlays(this)) startForegroundService(Intent(this, LockService::class.java))
        refresh()
    }

    private fun refresh() {
        lockState.text = if (store.lockMode && Settings.canDrawOverlays(this))
            "ON. Swipe up chesthe phone PIN / fingerprint vastundi."
        else "OFF. Edit & Apply lo ✓ Apply nokku."
        strip.removeAllViews()
        val ids = store.ids
        status.text = if (ids.isEmpty()) "Photos levu" else {
            val cut = ids.count { store.cutout(it).exists() }
            "${ids.size} photos, depth ready: $cut/${ids.size}"
        }
        ids.forEach { id ->
            val cell = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, dp(8), 0) }
            val small = BitmapFactory.decodeFile(store.photo(id).path, BitmapFactory.Options().apply { inSampleSize = 8 })
            cell.addView(ImageView(this).apply {
                setImageBitmap(small)
                scaleType = ImageView.ScaleType.CENTER_CROP
            }, LinearLayout.LayoutParams(dp(84), dp(140)))
            cell.addView(button("◀") { store.moveEarlier(id); refresh() }, LinearLayout.LayoutParams(dp(84), WRAP_CONTENT))
            cell.addView(button("✕") { store.remove(id); refresh() }, LinearLayout.LayoutParams(dp(84), WRAP_CONTENT))
            strip.addView(cell)
        }
    }

    private fun pick(request: Int, many: Boolean) {
        if (request == PICK_LOCK && store.ids.size >= Store.MAX_PHOTOS) return toast("4 photos unnayi. Okati ✕ chesi add cheyyi")
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("image/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, many)
        startActivityForResult(intent, request)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (resultCode != RESULT_OK || data == null) return
        val clip = data.clipData
        val uris = if (clip != null) (0 until clip.itemCount).map { clip.getItemAt(it).uri } else listOfNotNull(data.data)
        if (uris.isEmpty()) return
        if (requestCode == PICK_HOME) return setHome(uris[0])
        status.text = "Photos load avuthunnayi..."
        Thread {
            val count = store.addPhotos(uris)
            runOnUiThread {
                refresh()
                if (count == 0) status.text = "Photo open avvaledu, malli try cheyyi" else segment()
            }
        }.start()
    }

    /** Sets only the system (home) wallpaper; the lock screen is drawn by this app. */
    private fun setHome(uri: Uri) {
        toast("Home photo set avuthundi...")
        val screen = resources.displayMetrics
        Thread {
            val ok = try {
                val source = Store.decode(this, uri, Store.MAX_SIDE)
                val ratio = screen.widthPixels.toFloat() / screen.heightPixels
                val w = minOf(source.width, (source.height * ratio).toInt())
                val h = minOf(source.height, (source.width / ratio).toInt())
                val cropped = Bitmap.createBitmap(source, (source.width - w) / 2, (source.height - h) / 2, w, h)
                WallpaperManager.getInstance(this).setBitmap(cropped, null, true, WallpaperManager.FLAG_SYSTEM)
                true
            } catch (e: Exception) {
                false
            }
            runOnUiThread { toast(if (ok) "Home screen photo set ayyindi" else "Set avvaledu") }
        }.start()
    }

    private fun segment() {
        if (store.ids.isEmpty()) return
        status.text = "Subject cut chesthundi..."
        Segmenter(this, store).run { failed ->
            refresh()
            if (failed > 0) status.text = "$failed photos ki depth raaledu. Internet on chesi 1 min tarvata 'Depth retry' nokku."
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    private fun label(value: String) = TextView(this).apply { text = value; setPadding(0, dp(6), 0, dp(4)) }
    private fun title(value: String) = label(value).apply { textSize = 18f; setPadding(0, dp(20), 0, dp(6)) }
    private fun button(value: String, action: () -> Unit) = Button(this).apply {
        text = value
        isAllCaps = false
        setOnClickListener { action() }
    }

    private companion object {
        const val PICK_LOCK = 10
        const val PICK_HOME = 11
    }
}
