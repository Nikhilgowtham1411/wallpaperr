package com.nikhil.tiltwall

import android.app.Activity
import android.hardware.biometrics.BiometricPrompt
import android.os.Bundle
import android.os.CancellationSignal
import android.graphics.Color
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Executors
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Extra TiltWall app gate. Android Keyguard remains the device security boundary. */
class PinGateActivity : Activity() {
    private val digits = StringBuilder()
    private lateinit var status: TextView
    private lateinit var display: TextView
    private var confirm: String? = null
    private var setup = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setup = intent.getBooleanExtra("setup", false)
        if (!setup && !getSharedPreferences("tiltwall", 0).contains("pin_hash")) {
            finish(); return
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 32, 28, 32)
            setBackgroundColor(Color.rgb(15, 20, 34))
        }
        root.addView(TextView(this).apply {
            text = if (setup) "Create your PIN" else "Welcome back"
            textSize = 30f
            typeface = android.graphics.Typeface.create("cursive", 0)
            setTextColor(Color.WHITE)
        })
        status = TextView(this).apply {
            text = if (setup) "Choose a 4-digit PIN" else "Enter your 4-digit PIN"
            textSize = 16f; setTextColor(0xFFCAD4E5.toInt())
            setPadding(0, 20, 0, 12)
        }
        display = TextView(this).apply {
            textSize = 28f; setTextColor(Color.WHITE); text = "○  ○  ○  ○"
            setPadding(0, 10, 0, 22)
        }
        root.addView(status); root.addView(display)
        listOf("1","2","3","4","5","6","7","8","9","⌫","0","Clear").chunked(3).forEach { row ->
            val line = LinearLayout(this).apply { gravity = Gravity.CENTER }
            row.forEach { value ->
                line.addView(Button(this).apply {
                    text = value; isAllCaps = false
                    setOnClickListener { press(value) }
                }, LinearLayout.LayoutParams(78, 58).apply { setMargins(5, 4, 5, 4) })
            }
            root.addView(line)
        }
        if (!setup && getSharedPreferences("tiltwall", 0).getBoolean("pin_bio", false)) {
            root.addView(Button(this).apply { text = "Use fingerprint"; setOnClickListener { biometric() } })
        }
        if (setup) root.addView(TextView(this).apply {
            text = "Extra app protection only. Keep Android screen lock enabled."
            setTextColor(0xFFFFD180.toInt()); textSize = 13f
        })
        setContentView(root)
    }

    private fun press(value: String) {
        when (value) {
            "⌫" -> if (digits.isNotEmpty()) digits.deleteCharAt(digits.length - 1)
            "Clear" -> digits.clear()
            else -> if (digits.length < 4) digits.append(value)
        }
        display.text = (0 until 4).joinToString("  ") { if (it < digits.length) "●" else "○" }
        if (digits.length != 4) return
        val entered = digits.toString()
        digits.clear(); display.text = "○  ○  ○  ○"
        if (setup) {
            if (confirm == null) { confirm = entered; status.text = "Confirm your PIN" }
            else if (confirm == entered) { savePin(entered); Toast.makeText(this, "PIN enabled", Toast.LENGTH_SHORT).show(); finish() }
            else { confirm = null; status.text = "PINs did not match. Try again." }
        } else if (verifyPin(entered)) {
            launchMain()
        } else status.text = "Incorrect PIN. Try again."
    }

    private fun savePin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = derive(pin, salt)
        val prefs = getSharedPreferences("tiltwall", 0)
        prefs.edit().putString("pin_salt", salt.joinToString("") { "%02x".format(it) })
            .putString("pin_hash", hash.joinToString("") { "%02x".format(it) }).apply()
    }

    private fun verifyPin(pin: String): Boolean {
        val prefs = getSharedPreferences("tiltwall", 0)
        return try {
            val salt = hex(prefs.getString("pin_salt", "")!!)
            val expected = hex(prefs.getString("pin_hash", "")!!)
            MessageDigest.isEqual(expected, derive(pin, salt))
        } catch (_: Exception) { false }
    }

    private fun derive(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 120000, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    }

    private fun hex(value: String) = ByteArray(value.length / 2) {
        value.substring(it * 2, it * 2 + 2).toInt(16).toByte()
    }

    private fun launchMain() {
        startActivity(android.content.Intent(this, MainActivity::class.java)
            .putExtra("pin_passed", true)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }

    private fun biometric() {
        if (android.os.Build.VERSION.SDK_INT < 28) return
        try {
            val prompt = BiometricPrompt.Builder(this).setTitle("Unlock TiltWall")
                .setSubtitle("Confirm with your fingerprint")
                .setNegativeButton("Use PIN", mainExecutor) { _, _ -> }.build()
            prompt.authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) { launchMain() }
                override fun onAuthenticationFailed() { runOnUiThread { status.text = "Fingerprint not recognised" } }
                override fun onAuthenticationError(code: Int, message: CharSequence?) {
                    runOnUiThread { status.text = message ?: "Enter your PIN" }
                }
            })
        } catch (_: Exception) { status.text = "Fingerprint unavailable. Enter PIN." }
    }
}
