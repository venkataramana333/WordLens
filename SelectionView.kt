package com.wordlens.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.max
import kotlin.math.min

/**
 * Full-screen overlay that shows a frozen screenshot, dims it, and lets the user
 * drag a box around a word. Returns the box in real screen coordinates (or null = cancelled).
 */
class SelectionView(
    context: Context,
    private val shot: Bitmap,
    private val screenW: Int,
    private val screenH: Int,
    private val onDone: (Rect?) -> Unit
) : View(context) {

    private val density = resources.displayMetrics.density
    private fun dp(v: Int) = v * density

    private val dimPaint = Paint().apply { color = 0x99000000.toInt() }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFB74D.toInt()
        style = Paint.Style.STROKE
        strokeWidth = dp(2)
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = dp(16)
    }
    private val cancelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFB74D.toInt()
        textSize = dp(18)
        textAlign = Paint.Align.RIGHT
    }

    private val loc = IntArray(2)
    private var rect: RectF? = null
    private var downX = 0f
    private var downY = 0f
    private val cancelArea = RectF()

    private fun drawShot(c: Canvas) {
        c.save()
        c.translate(-loc[0].toFloat(), -loc[1].toFloat())
        c.drawBitmap(shot, null, RectF(0f, 0f, screenW.toFloat(), screenH.toFloat()), null)
        c.restore()
    }

    override fun onDraw(c: Canvas) {
        getLocationOnScreen(loc)
        drawShot(c)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
        rect?.let {
            c.save()
            c.clipRect(it)
            drawShot(c)
            c.restore()
            c.drawRect(it, strokePaint)
        }
        c.drawText("Drag a box around the word", dp(16), dp(36), hintPaint)
        cancelArea.set(width - dp(130), dp(6), width - dp(6), dp(54))
        c.drawText("✕ Cancel", width - dp(16), dp(36), cancelPaint)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN -> {
                if (cancelArea.contains(e.x, e.y)) {
                    onDone(null)
                    return true
                }
                downX = e.x
                downY = e.y
                rect = RectF(e.x, e.y, e.x, e.y)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                rect = RectF(min(downX, e.x), min(downY, e.y), max(downX, e.x), max(downY, e.y))
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                val r = rect
                if (r != null && r.width() > dp(24) && r.height() > dp(12)) {
                    getLocationOnScreen(loc)
                    onDone(
                        Rect(
                            r.left.toInt() + loc[0], r.top.toInt() + loc[1],
                            r.right.toInt() + loc[0], r.bottom.toInt() + loc[1]
                        )
                    )
                } else {
                    rect = null
                    invalidate()
                }
            }
        }
        return true
    }
}
