package com.example.mcggtracker

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import org.json.JSONObject

class FloatingTrackerService : Service() {

    private lateinit var windowManager: WindowManager
    private var overlayView: View? = null
    private lateinit var overlayParams: WindowManager.LayoutParams
    private var webView: WebView? = null

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastOcrTime = 0L
    private var lastText = ""
    private var keyboardOn = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundNotification()
        if (overlayView == null) setupFloatingOverlay()

        val resultCode = intent?.getIntExtra("RESULT_CODE", Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>("DATA")
        if (resultCode == Activity.RESULT_OK && data != null && mediaProjection == null) {
            val mpManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjection = mpManager.getMediaProjection(resultCode, data)
            mediaProjection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    releaseCapture()
                }
            }, mainHandler)
            startScreenOcrLoop()
        }
        return START_NOT_STICKY
    }

    private fun startForegroundNotification() {
        val channelId = "mcgg_tracker_channel"
        val channel = NotificationChannel(
            channelId, "MCGG Overlay Service", NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)

        val notification = Notification.Builder(this, channelId)
            .setContentTitle("MCGG Tracker Pro Aktif")
            .setContentText("Mendeteksi rotasi lawan di atas game...")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .build()

        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(101, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(101, notification)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun setupFloatingOverlay() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val metrics = resources.displayMetrics
        val winW = minOf(dp(320), (metrics.widthPixels * 0.88f).toInt())
        val winH = minOf(dp(420), (metrics.heightPixels * 0.80f).toInt())

        overlayParams = WindowManager.LayoutParams(
            winW, winH,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(8)
            y = dp(40)
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#080d1a"))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#4F46E5"))
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        val title = TextView(this).apply {
            text = "≡ MCGG Tracker (seret)"
            setTextColor(Color.WHITE)
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val kbBtn = TextView(this).apply {
            text = "⌨"
            setTextColor(Color.WHITE)
            textSize = 17f
            setPadding(dp(10), 0, dp(10), 0)
            setOnClickListener { toggleKeyboard() }
        }
        val closeBtn = TextView(this).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            textSize = 17f
            setPadding(dp(10), 0, dp(4), 0)
            setOnClickListener { stopSelf() }
        }
        header.addView(title)
        header.addView(kbBtn)
        header.addView(closeBtn)

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        title.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = overlayParams.x
                    startY = overlayParams.y
                    touchX = e.rawX
                    touchY = e.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    overlayParams.x = startX + (e.rawX - touchX).toInt()
                    overlayParams.y = startY + (e.rawY - touchY).toInt()
                    overlayView?.let { windowManager.updateViewLayout(it, overlayParams) }
                }
            }
            true
        }

        val wv = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#080d1a"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            webViewClient = WebViewClient()
            webChromeClient = WebChromeClient()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
            loadUrl("file:///android_asset/magic_chess_go_go_opponent_tracker.html?mode=overlay")
        }
        webView = wv

        container.addView(header)
        container.addView(wv)
        overlayView = container
        windowManager.addView(container, overlayParams)
    }

    private fun toggleKeyboard() {
        keyboardOn = !keyboardOn
        overlayParams.flags = if (keyboardOn) {
            overlayParams.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        } else {
            overlayParams.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        overlayView?.let { windowManager.updateViewLayout(it, overlayParams) }
    }

    private fun startScreenOcrLoop() {
        val metrics = resources.displayMetrics
        val w = metrics.widthPixels
        val h = metrics.heightPixels
        imageReader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "MCGG_OCR", w, h, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface, null, null
        )

        imageReader?.setOnImageAvailableListener({ reader ->
            val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val now = System.currentTimeMillis()
                if (now - lastOcrTime < 1200) return@setOnImageAvailableListener
                lastOcrTime = now

                val plane = image.planes[0]
                val rowPadding = plane.rowStride - plane.pixelStride * image.width
                val full = Bitmap.createBitmap(
                    image.width + rowPadding / plane.pixelStride,
                    image.height, Bitmap.Config.ARGB_8888
                )
                full.copyPixelsFromBuffer(plane.buffer)

                // Area 35% atas layar (lokasi banner VS & papan nama lawan)
                val cropX = (image.width * 0.12f).toInt().coerceAtLeast(0)
                val cropY = 0
                val cropW = (image.width * 0.76f).toInt().coerceAtMost(full.width - cropX)
                val cropH = (image.height * 0.35f).toInt().coerceAtMost(full.height - cropY)

                if (cropW <= 0 || cropH <= 0) {
                    full.recycle()
                    return@setOnImageAvailableListener
                }

                val crop = Bitmap.createBitmap(full, cropX, cropY, cropW, cropH)
                full.recycle()

                recognizer.process(InputImage.fromBitmap(crop, 0))
                    .addOnSuccessListener { visionText ->
                        val text = visionText.text.trim()
                        if (text.isNotEmpty() && text != lastText) {
                            lastText = text
                            sendToWebView(text)
                        }
                    }
                    .addOnCompleteListener { crop.recycle() }
            } finally {
                image.close()
            }
        }, mainHandler)
    }

    private fun sendToWebView(text: String) {
        val quoted = JSONObject.quote(text)
        mainHandler.post {
            webView?.evaluateJavascript(
                "if (window.autoMatchOpponent) window.autoMatchOpponent($quoted);", null
            )
        }
    }

    private fun releaseCapture() {
        imageReader?.setOnImageAvailableListener(null, null)
        virtualDisplay?.release(); virtualDisplay = null
        imageReader?.close(); imageReader = null
    }

    override fun onDestroy() {
        super.onDestroy()
        releaseCapture()
        mediaProjection?.stop(); mediaProjection = null
        overlayView?.let { windowManager.removeView(it) }
        overlayView = null
        webView?.destroy(); webView = null
        recognizer.close()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
