package com.example.mcggtracker

import android.Manifest
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private val captureLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val intent = Intent(this, FloatingTrackerService::class.java).apply {
                putExtra("RESULT_CODE", result.resultCode)
                putExtra("DATA", result.data)
            }
            startForegroundService(intent)
            Toast.makeText(this, "Tracker aktif. Buka game MCGG.", Toast.LENGTH_LONG).show()
            moveTaskToBack(true)
        }

    private val overlayLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            // izin dicek ulang saat tombol Start ditekan
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val pad = (24 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        root.addView(TextView(this).apply {
            text = "MCGG Tracker\n\n1. Beri izin \"Tampil di atas aplikasi lain\"\n" +
                "2. Tekan Start, lalu pilih \"Start now\" pada dialog rekam layar\n" +
                "3. Buka game Magic Chess Go Go"
            textSize = 16f
        })
        root.addView(Button(this).apply {
            text = "Start Tracker"
            setOnClickListener { startTracker() }
        })
        root.addView(Button(this).apply {
            text = "Stop Tracker"
            setOnClickListener {
                stopService(Intent(this@MainActivity, FloatingTrackerService::class.java))
            }
        })
        setContentView(root)

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    private fun startTracker() {
        if (!Settings.canDrawOverlays(this)) {
            overlayLauncher.launch(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
            return
        }
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        captureLauncher.launch(mpm.createScreenCaptureIntent())
    }
}
