package com.example.speedbadge

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.CornerPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.util.AttributeSet
import java.util.Locale
import kotlin.math.abs

class SpeedGraphView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    // Data lists
    private val downloadPoints = mutableListOf<Float>().apply { repeat(50) { add(0f) } }
    private val uploadPoints = mutableListOf<Float>().apply { repeat(50) { add(0f) } }
    private val maxPoints = 50

    // Drawing tools
    private val pathDownload = Path()
    private val pathUpload = Path()

    // Paint for Download (Blue)
    private val paintDownload = Paint().apply {
        color = Color.parseColor("#00E5FF")
        strokeWidth = 5f
        style = Paint.Style.STROKE
        isAntiAlias = true
        pathEffect = CornerPathEffect(30f)
        setShadowLayer(12f, 0f, 0f, Color.parseColor("#00E5FF"))
    }

    // Paint for Upload (Purple)
    private val paintUpload = Paint().apply {
        color = Color.parseColor("#D500F9")
        strokeWidth = 5f
        style = Paint.Style.STROKE
        isAntiAlias = true
        pathEffect = CornerPathEffect(30f)
        setShadowLayer(12f, 0f, 0f, Color.parseColor("#D500F9"))
    }

    // Touch Selection Paint
    private val paintIndicatorLine = Paint().apply {
        color = Color.WHITE
        strokeWidth = 2f
        style = Paint.Style.STROKE
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(10f, 10f), 0f)
    }

    private val paintTooltipBg = Paint().apply {
        color = Color.parseColor("#CC121212") // Semi-transparent dark
        style = Paint.Style.FILL
        isAntiAlias = true
    }

    private val paintTooltipBorder = Paint().apply {
        color = Color.parseColor("#33FFFFFF")
        style = Paint.Style.STROKE
        strokeWidth = 2f
        isAntiAlias = true
    }

    private val paintText = Paint().apply {
        color = Color.WHITE
        textSize = 32f
        isAntiAlias = true
        textAlign = Paint.Align.LEFT
    }

    // Touch State
    private var touchedIndex: Int = -1
    private var lastTouchX: Float = -1f

    fun addDataPoints(download: Float, upload: Float) {
        downloadPoints.add(download)
        uploadPoints.add(upload)

        if (downloadPoints.size > maxPoints) {
            downloadPoints.removeAt(0)
            uploadPoints.removeAt(0)
        }

        // If user is touching, keep the selection index valid but shift it left
        // This creates the effect of the graph moving "under" the finger
        if (touchedIndex >= 0) {
            touchedIndex = (touchedIndex - 1).coerceAtLeast(-1)
            if(touchedIndex == -1) lastTouchX = -1f // Clear if it scrolled off
        }

        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                val width = width.toFloat()
                val stepX = width / (maxPoints - 1)

                // Calculate nearest index based on X touch
                val index = (event.x / stepX).toInt().coerceIn(0, maxPoints - 1)
                touchedIndex = index
                lastTouchX = index * stepX
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                // Optional: Clear selection on lift. Comment out to keep selection visible.
                touchedIndex = -1
                lastTouchX = -1f
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        if (downloadPoints.isEmpty()) return

        val width = width.toFloat()
        val height = height.toFloat()
        val stepX = width / (maxPoints - 1)

        val maxDownload = downloadPoints.maxOrNull() ?: 0f
        val maxUpload = uploadPoints.maxOrNull() ?: 0f
        val overallMax = maxOf(maxDownload, maxUpload, 1f)

        val scaleY = (height * 0.8f) / overallMax // Leave 20% padding for tooltip

        pathDownload.reset()
        pathUpload.reset()

        // Build paths
        for (i in 0 until downloadPoints.size) {
            val x = i * stepX
            // Download Y
            val yDown = height - (downloadPoints[i] * scaleY) - 5f
            if (i == 0) pathDownload.moveTo(x, yDown) else pathDownload.lineTo(x, yDown)

            // Upload Y
            val yUp = height - (uploadPoints[i] * scaleY) - 5f
            if (i == 0) pathUpload.moveTo(x, yUp) else pathUpload.lineTo(x, yUp)
        }

        // Draw Graphs
        canvas.drawPath(pathUpload, paintUpload)
        canvas.drawPath(pathDownload, paintDownload)

        // Draw Touch Indicator & Tooltip
        if (touchedIndex != -1 && touchedIndex < downloadPoints.size) {
            val x = touchedIndex * stepX

            // 1. Draw Vertical Line
            canvas.drawLine(x, 0f, x, height, paintIndicatorLine)

            // 2. Draw Tooltip Box
            val downSpeed = formatSpeed(downloadPoints[touchedIndex].toDouble())
            val upSpeed = formatSpeed(uploadPoints[touchedIndex].toDouble())

            val textDown = "↓ $downSpeed"
            val textUp = "↑ $upSpeed"

            val boxWidth = 220f
            val boxHeight = 100f
            val padding = 20f

            // Position tooltip: prevent going off-screen
            var boxX = x + 20f
            if (boxX + boxWidth > width) {
                boxX = x - boxWidth - 20f // Flip to left side
            }
            val boxY = 20f // Top padding

            val rect = RectF(boxX, boxY, boxX + boxWidth, boxY + boxHeight)

            // Draw Box Background
            canvas.drawRoundRect(rect, 16f, 16f, paintTooltipBg)
            canvas.drawRoundRect(rect, 16f, 16f, paintTooltipBorder)

            // Draw Text
            paintText.color = Color.parseColor("#00E5FF") // Blue for Down
            canvas.drawText(textDown, boxX + padding, boxY + 40f, paintText)

            paintText.color = Color.parseColor("#D500F9") // Purple for Up
            canvas.drawText(textUp, boxX + padding, boxY + 80f, paintText)
        }
    }

    // Helper for clean speed formatting inside the view
    private fun formatSpeed(bytes: Double): String {
        return when {
            bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1f M", bytes / (1024 * 1024))
            bytes >= 1024 -> String.format(Locale.US, "%.0f K", bytes / 1024)
            else -> String.format(Locale.US, "%.0f B", bytes)
        }
    }
}