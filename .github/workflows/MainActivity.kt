package com.example.mcggtracker

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private var webView: WebView? = null
    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val captureLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                val intent = Intent(this, FloatingTrackerService::class.java).apply {
                    putExtra("RESULT_CODE", result.resultCode)
                    putExtra("DATA", result.data)
                }
                startForegroundService(intent)
                Toast.makeText(this, "Pop-up Tracker aktif! Buka game MCGG.", Toast.LENGTH_LONG).show()
                moveTaskToBack(true)
            } else {
                Toast.makeText(this, "Izin rekam layar dibatalkan.", Toast.LENGTH_SHORT).show()
            }
        }

    private val overlayLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (Settings.canDrawOverlays(this)) {
                requestScreenCapture()
            } else {
                Toast.makeText(this, "Izin tampil di atas aplikasi belum aktif.", Toast.LENGTH_SHORT).show()
            }
        }

    private val imagePickerLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            if (uri != null) {
                runOcrOnImageUri(uri)
            }
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        // Paksa tema AppCompat agar tidak pernah crash karena masalah tema di Manifest
        setTheme(androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)
        super.onCreate(savedInstanceState)

        try {
            val dp = { v: Int -> (v * resources.displayMetrics.density).toInt() }

            val root = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Color.parseColor("#080d1a"))
            }

            val topBar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(Color.parseColor("#0f172a"))
                setPadding(dp(12), dp(8), dp(12), dp(8))
            }

            val appTitle = TextView(this).apply {
                text = "♔ MCGG Pro"
                setTextColor(Color.parseColor("#FACC15"))
                textSize = 15f
                setTypeface(null, android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val btnStartOverlay = Button(this).apply {
                text = "🪟 Pop-up Game"
                textSize = 12f
                isAllCaps = false
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.parseColor("#4F46E5"))
                setPadding(dp(10), dp(4), dp(10), dp(4))
                setOnClickListener { startTracker() }
            }

            val btnStopOverlay = Button(this).apply {
                text = "⏹ Stop"
                textSize = 12f
                isAllCaps = false
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.parseColor("#BE123C"))
                setPadding(dp(10), dp(4), dp(10), dp(4))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(6) }
                setOnClickListener {
                    stopService(Intent(this@MainActivity, FloatingTrackerService::class.java))
                    Toast.makeText(this@MainActivity, "Pop-up dimatikan", Toast.LENGTH_SHORT).show()
                }
            }

            topBar.addView(appTitle)
            topBar.addView(btnStartOverlay)
            topBar.addView(btnStopOverlay)

            val wv = WebView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
                )
                setBackgroundColor(Color.parseColor("#080d1a"))
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = true
                settings.allowContentAccess = true
                webViewClient = WebViewClient()
                webChromeClient = WebChromeClient()
                addJavascriptInterface(AndroidBridge(), "AndroidBridge")
                loadUrl("file:///android_asset/magic_chess_go_go_opponent_tracker.html")
            }
            webView = wv

            root.addView(topBar)
            root.addView(wv)
            setContentView(root)

            if (Build.VERSION.SDK_INT >= 33) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            }
        } catch (e: Throwable) {
            showCrashScreen(e)
        }
    }

    private fun showCrashScreen(e: Throwable) {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#111827"))
            setPadding(32, 32, 32, 32)
        }
        val tv = TextView(this).apply {
            setTextColor(Color.parseColor("#FCA5A5"))
            textSize = 13f
            text = "Terjadi Error:\n\n${e.stackTraceToString()}"
        }
        scroll.addView(tv)
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        webView?.evaluateJavascript(
            "if (window.reloadFromStorage) window.reloadFromStorage();", null
        )
    }

    private fun startTracker() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Aktifkan izin 'Tampil di atas aplikasi lain' dulu", Toast.LENGTH_LONG).show()
            overlayLauncher.launch(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
            return
        }
        requestScreenCapture()
    }

    private fun requestScreenCapture() {
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        captureLauncher.launch(mpm.createScreenCaptureIntent())
    }

    private fun runOcrOnImageUri(uri: Uri) {
        Toast.makeText(this, "Membaca nama dari gambar...", Toast.LENGTH_SHORT).show()
        try {
            val image = InputImage.fromFilePath(this, uri)
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    val ignoredWords = setOf(
                        "magic chess", "go go", "mcgg", "round", "ronde", "gold", "level",
                        "shop", "toko", "ready", "siap", "victory", "defeat", "eliminated",
                        "gugur", "damage", "synergy", "sinergi", "commander", "loading",
                        "rank", "peringkat", "player", "pemain", "battle", "pertarungan",
                        "preparation", "persiapan", "hp", "vs", "win", "lose", "streak",
                        "total", "detail", "tutup", "close", "ok", "batal", "cancel",
                        "info", "match", "history", "lobby", "start", "mulai"
                    )

                    val candidates = linkedSetOf<String>()
                    for (block in visionText.textBlocks) {
                        for (line in block.lines) {
                            val clean = line.text
                                .replace(Regex("[|\\[\\]{}<>•★☆●◆■□]+"), " ")
                                .replace(Regex("\\s+"), " ")
                                .trim()

                            if (clean.length < 2 || clean.length > 22) continue
                            if (clean.matches(Regex("^[0-9/:.%\\-+\\s]+$"))) continue
                            if (clean.matches(Regex("^(lv\\.?\\s*\\d+|r\\d+|#\\d+)$", RegexOption.IGNORE_CASE))) continue

                            val lower = clean.lowercase()
                            if (ignoredWords.any { lower == it || lower.startsWith("$it ") }) continue

                            candidates.add(clean)
                        }
                    }

                    val jsonArray = JSONArray(candidates.toList()).toString()
                    runOnUiThread {
                        webView?.evaluateJavascript(
                            "if (window.onScreenshotOcrResult) window.onScreenshotOcrResult($jsonArray);",
                            null
                        )
                    }
                }
                .addOnFailureListener { e ->
                    val errQuoted = JSONObject.quote(e.message ?: "Gagal membaca gambar")
                    runOnUiThread {
                        webView?.evaluateJavascript(
                            "if (window.onScreenshotOcrError) window.onScreenshotOcrError($errQuoted);",
                            null
                        )
                    }
                }
        } catch (e: Exception) {
            val errQuoted = JSONObject.quote(e.message ?: "Gambar tidak bisa dibuka")
            runOnUiThread {
                webView?.evaluateJavascript(
                    "if (window.onScreenshotOcrError) window.onScreenshotOcrError($errQuoted);",
                    null
                )
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try { recognizer.close() } catch (_: Exception) {}
    }

    inner class AndroidBridge {
        @JavascriptInterface
        fun pickScreenshotForOcr() {
            runOnUiThread {
                imagePickerLauncher.launch("image/*")
            }
        }

        @JavascriptInterface
        fun startOverlay() {
            runOnUiThread {
                startTracker()
            }
        }

        @JavascriptInterface
        fun stopOverlay() {
            runOnUiThread {
                stopService(Intent(this@MainActivity, FloatingTrackerService::class.java))
            }
        }
    }
}
