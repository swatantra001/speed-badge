package com.example.speedbadge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var speedGraph: SpeedGraphView
    private lateinit var tvRxSpeed: TextView
    private lateinit var tvTxSpeed: TextView

    private lateinit var tvTodayUsage: TextView
    private lateinit var tvMonthUsage: TextView
    private lateinit var tvPrevMonthUsage: TextView
    private lateinit var historyContainer: LinearLayout
    private lateinit var yearlyContainer: LinearLayout

    private val speedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == NetworkSpeedService.ACTION_SPEED_UPDATE) {
                val rxSpeed = intent.getLongExtra(NetworkSpeedService.EXTRA_RX_SPEED, 0)
                val txSpeed = intent.getLongExtra(NetworkSpeedService.EXTRA_TX_SPEED, 0)

                speedGraph.addDataPoints(rxSpeed.toFloat(), txSpeed.toFloat())
                tvRxSpeed.text = formatSpeed(rxSpeed)
                tvTxSpeed.text = formatSpeed(txSpeed)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        speedGraph = findViewById(R.id.speedGraph)
        tvRxSpeed = findViewById(R.id.tvRxSpeed)
        tvTxSpeed = findViewById(R.id.tvTxSpeed)

        tvTodayUsage = findViewById(R.id.tvTodayUsage)
        tvMonthUsage = findViewById(R.id.tvMonthUsage)
        tvPrevMonthUsage = findViewById(R.id.tvPrevMonthUsage)
        historyContainer = findViewById(R.id.historyContainer)
        yearlyContainer = findViewById(R.id.yearlyContainer)

        findViewById<Button>(R.id.btnToggle).setOnClickListener {
            checkPermissionsAndStart()
        }
    }

    override fun onResume() {
        super.onResume()
        val filter = IntentFilter(NetworkSpeedService.ACTION_SPEED_UPDATE)
        ContextCompat.registerReceiver(this, speedReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        loadConsumptionHistory()
    }

    override fun onPause() {
        super.onPause()
        try { unregisterReceiver(speedReceiver) } catch (e: Exception) {}
    }

    private fun loadConsumptionHistory() {
        val prefs = getSharedPreferences(NetworkSpeedService.PREFS_NAME, Context.MODE_PRIVATE)
        val dbFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val displayFormat = SimpleDateFormat("dd MMM, EEEE", Locale.getDefault())
        val monthFormat = SimpleDateFormat("MMMM yyyy", Locale.getDefault())

        val calendar = Calendar.getInstance()
        val currentYear = calendar.get(Calendar.YEAR)
        val currentMonth = calendar.get(Calendar.MONTH)

        // --- 1. TODAY & DAILY LIST ---
        historyContainer.removeAllViews()
        val todayKey = dbFormat.format(calendar.time)
        val todayBytes = prefs.getLong(todayKey, 0)
        tvTodayUsage.text = formatData(todayBytes)

        var thisMonthTotal: Long = 0
        val maxDay = calendar.get(Calendar.DAY_OF_MONTH)

        // Loop: Today -> 1st of Month
        for (day in maxDay downTo 1) {
            calendar.set(currentYear, currentMonth, day)
            val dateKey = dbFormat.format(calendar.time)
            val bytes = prefs.getLong(dateKey, 0)

            if (bytes > 0) {
                thisMonthTotal += bytes
                addRow(historyContainer, displayFormat.format(calendar.time), formatData(bytes))
            }
        }
        tvMonthUsage.text = formatData(thisMonthTotal)

        // --- 2. PREVIOUS MONTH TOTAL ---
        calendar.set(Calendar.DAY_OF_MONTH, 1) // Reset
        calendar.add(Calendar.MONTH, -1) // Go back 1 month
        var prevMonthTotal: Long = 0
        val daysInPrev = calendar.getActualMaximum(Calendar.DAY_OF_MONTH)

        for (day in 1..daysInPrev) {
            calendar.set(Calendar.DAY_OF_MONTH, day)
            val dateKey = dbFormat.format(calendar.time)
            prevMonthTotal += prefs.getLong(dateKey, 0)
        }
        tvPrevMonthUsage.text = formatData(prevMonthTotal)

        // --- 3. YEARLY BREAKDOWN (Jan -> Current Month) ---
        yearlyContainer.removeAllViews()
        calendar.set(Calendar.YEAR, currentYear) // Reset Year

        // Loop: Jan (0) to Current Month
        for (month in 0..currentMonth) {
            calendar.set(Calendar.MONTH, month)
            calendar.set(Calendar.DAY_OF_MONTH, 1)

            var monthTotal: Long = 0
            val daysInMonth = calendar.getActualMaximum(Calendar.DAY_OF_MONTH)

            for (day in 1..daysInMonth) {
                calendar.set(Calendar.DAY_OF_MONTH, day)
                val dateKey = dbFormat.format(calendar.time)
                monthTotal += prefs.getLong(dateKey, 0)
            }

            // Only show if there is data (or if it is the current month)
            if (monthTotal > 0 || month == currentMonth) {
                calendar.set(Calendar.MONTH, month) // Reset month for formatting
                addRow(yearlyContainer, monthFormat.format(calendar.time), formatData(monthTotal))
            }
        }
    }

    private fun addRow(container: LinearLayout, label: String, value: String) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 12, 0, 12)
        }
        val tvLabel = TextView(this).apply {
            text = label
            setTextColor(0xFFB3B3B3.toInt())
            textSize = 14f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val tvValue = TextView(this).apply {
            text = value
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 14f
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        row.addView(tvLabel)
        row.addView(tvValue)
        container.addView(row)

        val divider = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
            setBackgroundColor(0x10FFFFFF.toInt())
        }
        container.addView(divider)
    }

    private fun checkPermissionsAndStart() {
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            overlayPermissionLauncher.launch(intent)
            return
        }
        startService()
    }

    private val overlayPermissionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (Settings.canDrawOverlays(this)) startService()
    }

    private fun startService() {
        val intent = Intent(this, NetworkSpeedService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }

    private fun formatSpeed(bytes: Long): String {
        return when {
            bytes >= 1024 * 1024 -> String.format("%.1f MB/s", bytes / (1024f * 1024f))
            bytes >= 1024 -> String.format("%d KB/s", bytes / 1024)
            else -> "$bytes B/s"
        }
    }

    private fun formatData(bytes: Long): String {
        return when {
            bytes >= 1024 * 1024 * 1024 -> String.format("%.2f GB", bytes / (1024f * 1024f * 1024f))
            bytes >= 1024 * 1024 -> String.format("%.1f MB", bytes / (1024f * 1024f))
            else -> String.format("%.0f KB", bytes / 1024f)
        }
    }
}