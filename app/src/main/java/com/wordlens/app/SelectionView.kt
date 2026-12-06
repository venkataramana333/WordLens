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
    private fun dp(v: Number) = v.toFloat() * density

    private val dimPaint = Paint().apply { color = 0xA6000000.toInt() }
    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCCFFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5)
    }
    private val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFF9A44.toInt()
        style = Paint.Style.STROKE
        strokeWidth = dp(4)
        strokeCap = Paint.Cap.ROUND
    }
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE61E1B4B.toInt() }
    private val pillStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x55FFFFFF
        style = Paint.Style.STROKE
        strokeWidth = dp(1)
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = dp(15)
    }
    private val cancelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFF9A44.toInt()
        textSize = dp(15)
        isFakeBoldText = true
    }

    private val loc = IntArray(2)
    private var rect: RectF? = null
    private var downX = 0f
    private var downY = 0f
    private val cancelArea = RectF()
    private val cancelText = "✕  Cancel"
    private val hintText = "Drag a box around the word"

    private fun drawShot(c: Canvas) {
        c.save()
        c.translate(-loc[0].toFloat(), -loc[1].toFloat())
        c.drawBitmap(shot, null, RectF(0f, 0f, screenW.toFloat(), screenH.toFloat()), null)
        c.restore()
    }

    private fun drawPill(c: Canvas, text: String, paint: Paint, left: Float, top: Float, out: RectF?) {
        val padX = dp(16)
        val h = dp(38)
        val w = paint.measureText(text) + padX * 2
        val r = RectF(left, top, left + w, top + h)
        c.drawRoundRect(r, h / 2, h / 2, pillPaint)
        c.drawRoundRect(r, h / 2, h / 2, pillStroke)
        val fm = paint.fontMetrics
        c.drawText(text, left + padX, r.centerY() - (fm.ascent + fm.descent) / 2, paint)
        out?.set(r)
    }

    private fun drawBrackets(c: Canvas, r: RectF) {
        val l = dp(18)
        c.drawLine(r.left, r.top, r.left + l, r.top, bracketPaint)
        c.drawLine(r.left, r.top, r.left, r.top + l, bracketPaint)
        c.drawLine(r.right, r.top, r.right - l, r.top, bracketPaint)
        c.drawLine(r.right, r.top, r.right, r.top + l, bracketPaint)
        c.drawLine(r.left, r.bottom, r.left + l, r.bottom, bracketPaint)
        c.drawLine(r.left, r.bottom, r.left, r.bottom - l, bracketPaint)
        c.drawLine(r.right, r.bottom, r.right - l, r.bottom, bracketPaint)
        c.drawLine(r.right, r.bottom, r.right, r.bottom - l, bracketPaint)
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
            c.drawRect(it, framePaint)
            drawBrackets(c, it)
        }
        val top = dp(24)
        drawPill(c, hintText, hintPaint, dp(20), top, null)
        val cw = cancelPaint.measureText(cancelText) + dp(32)
        drawPill(c, cancelText, cancelPaint, width - dp(20) - cw, top, cancelArea)
        cancelArea.inset(-dp(8), -dp(8))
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
