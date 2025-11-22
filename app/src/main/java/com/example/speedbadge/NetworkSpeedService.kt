package com.example.speedbadge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.net.TrafficStats
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

class NetworkSpeedService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var overlayView: View
    private lateinit var tvValue: TextView
    private lateinit var tvUnit: TextView
    private lateinit var layoutParams: WindowManager.LayoutParams

    private val handler = Handler(Looper.getMainLooper())
    private var lastRxBytes: Long = 0
    private var lastTxBytes: Long = 0
    private var lastTimeStamp: Long = 0

    // --- CONFIG: Offset for Dragging ---
    // This moves the meter 150 pixels ABOVE your finger while dragging
    // so your thumb doesn't block it.
    private val Y_OFFSET_FROM_FINGER = 150

    companion object {
        const val ACTION_SPEED_UPDATE = "com.example.speedbadge.SPEED_UPDATE"
        const val EXTRA_RX_SPEED = "extra_rx_speed"
        const val EXTRA_TX_SPEED = "extra_tx_speed"
        const val PREFS_NAME = "DataUsageHistory"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundService()
        setupOverlay()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!::overlayView.isInitialized) setupOverlay()
        return START_STICKY
    }

    private fun startForegroundService() {
        val channelId = "SpeedBadgeChannel"
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "Internet Monitor", NotificationManager.IMPORTANCE_LOW)
            manager.createNotificationChannel(channel)
        }
        val notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Speed Badge Active")
            .setContentText("Monitoring network traffic...")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .build()
        startForeground(1, notification)
    }

    private fun setupOverlay() {
        try {
            windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
            overlayView = LayoutInflater.from(this).inflate(R.layout.overlay_speed_badge, null)

            tvValue = overlayView.findViewById(R.id.tvValue)
            tvUnit = overlayView.findViewById(R.id.tvUnit)

            layoutParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            )
            layoutParams.gravity = Gravity.TOP or Gravity.START
            layoutParams.x = 30
            layoutParams.y = 130

            // --- DRAG LOGIC UPDATE ---
            overlayView.setOnTouchListener(object : View.OnTouchListener {
                private var initialTouchX = 0f
                private var initialTouchY = 0f
                private var isDragging = false

                override fun onTouch(v: View, event: MotionEvent): Boolean {
                    when (event.action) {
                        MotionEvent.ACTION_DOWN -> {
                            initialTouchX = event.rawX
                            initialTouchY = event.rawY
                            isDragging = false
                            return true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            // Check if user moved finger enough to count as a "drag"
                            if (!isDragging && (abs(event.rawX - initialTouchX) > 10 || abs(event.rawY - initialTouchY) > 10)) {
                                isDragging = true
                            }

                            if (isDragging) {
                                // Center horizontally on finger
                                layoutParams.x = (event.rawX - (overlayView.width / 2)).toInt()

                                // Position vertically ABOVE finger using the offset
                                var targetY = event.rawY.toInt() - Y_OFFSET_FROM_FINGER

                                // Prevent going off-screen at the top
                                if (targetY < 0) targetY = 0

                                layoutParams.y = targetY
                                windowManager.updateViewLayout(overlayView, layoutParams)
                            }
                            return true
                        }
                        MotionEvent.ACTION_UP -> {
                            isDragging = false
                            return true
                        }
                    }
                    return false
                }
            })

            windowManager.addView(overlayView, layoutParams)
            Handler(Looper.getMainLooper()).post { Toast.makeText(this, "Badge Attached!", Toast.LENGTH_SHORT).show() }
        } catch (e: Exception) {
            e.printStackTrace()
            stopSelf()
        }

        lastRxBytes = TrafficStats.getTotalRxBytes()
        lastTxBytes = TrafficStats.getTotalTxBytes()
        lastTimeStamp = System.currentTimeMillis()
        handler.postDelayed(updateRunnable, 1000)
    }

    private val updateRunnable = object : Runnable {
        override fun run() {
            val currentRx = TrafficStats.getTotalRxBytes()
            val currentTx = TrafficStats.getTotalTxBytes()
            val currentTime = System.currentTimeMillis()
            val timeDelta = currentTime - lastTimeStamp

            if (timeDelta > 0) {
                val rxDelta = if (currentRx >= lastRxBytes) currentRx - lastRxBytes else 0
                val txDelta = if (currentTx >= lastTxBytes) currentTx - lastTxBytes else 0

                val rxSpeed = (rxDelta * 1000.0) / timeDelta
                val txSpeed = (txDelta * 1000.0) / timeDelta
                val totalSpeed = rxSpeed + txSpeed

                saveUsage(rxDelta + txDelta)
                updateUI(totalSpeed)

                val intent = Intent(ACTION_SPEED_UPDATE)
                intent.setPackage(packageName)
                intent.putExtra(EXTRA_RX_SPEED, rxSpeed.toLong())
                intent.putExtra(EXTRA_TX_SPEED, txSpeed.toLong())
                sendBroadcast(intent)
            }

            lastRxBytes = currentRx
            lastTxBytes = currentTx
            lastTimeStamp = currentTime
            handler.postDelayed(this, 1000)
        }
    }

    private fun saveUsage(bytes: Long) {
        if (bytes <= 0) return
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        val currentTotal = prefs.getLong(todayKey, 0)
        prefs.edit().putLong(todayKey, currentTotal + bytes).apply()
    }

    private fun updateUI(speedBytesPerSec: Double) {
        val (value, unit) = formatDynamicSpeed(speedBytesPerSec)
        handler.post {
            tvValue.text = value
            tvUnit.text = unit
        }
    }

    // Dynamic Decimal Precision
    private fun formatDynamicSpeed(bytes: Double): Pair<String, String> {
        val (valRaw, unit) = when {
            bytes >= 1024 * 1024 * 1024 -> Pair(bytes / (1024 * 1024 * 1024), "GB/s")
            bytes >= 1024 * 1024 -> Pair(bytes / (1024 * 1024), "MB/s")
            else -> Pair(bytes / 1024, "KB/s")
        }

        val formattedValue = when {
            valRaw >= 100 -> String.format(Locale.US, "%.0f", valRaw) // 3 digits: 120 KB/s
            valRaw >= 10 -> String.format(Locale.US, "%.1f", valRaw)  // 2 digits: 12.5 KB/s
            else -> String.format(Locale.US, "%.2f", valRaw)          // 1 digit: 1.05 KB/s
        }

        return Pair(formattedValue, unit)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(updateRunnable)
        if (::windowManager.isInitialized && ::overlayView.isInitialized) {
            try { windowManager.removeView(overlayView) } catch (e: Exception) {}
        }
    }
}