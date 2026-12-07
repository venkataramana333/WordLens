package com.wordlens.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Full-screen overlay that shows a frozen screenshot, dims it, and lets the user
 * drag a box around a word. The box has an animated gradient border, glow,
 * scanning line and sparkles. Returns the box in real screen coordinates
 * (or null = cancelled).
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

    private val twoPi = (2.0 * Math.PI).toFloat()

    private val dimPaint = Paint().apply { color = 0xB3000000.toInt() }
    private val tintPaint = Paint().apply { color = 0x14FFFFFF }

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFFFF9A44.toInt()
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(3)
    }
    private val scanPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val scanLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCCFFFFFF.toInt()
        strokeWidth = dp(2)
    }
    private val dotFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val dotRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFF9A44.toInt()
        style = Paint.Style.STROKE
        strokeWidth = dp(2.5)
    }
    private val sparklePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeWidth = dp(2)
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
    private val smallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFC48A.toInt()
        textSize = dp(13)
        isFakeBoldText = true
    }
    private val cancelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFF9A44.toInt()
        textSize = dp(15)
        isFakeBoldText = true
    }

    private val borderColors = intArrayOf(
        0xFFFF9A44.toInt(), 0xFFFC6076.toInt(), 0xFF8B5CF6.toInt(),
        0xFF38BDF8.toInt(), 0xFFFF9A44.toInt()
    )

    private val loc = IntArray(2)
    private var rect: RectF? = null
    private var downX = 0f
    private var downY = 0f
    private val cancelArea = RectF()
    private val cancelText = "✕  Cancel"
    private val hintText = "Drag a box around the word"
    private val releaseText = "Release to translate"

    private var phase = 0f
    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2400
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            if (rect != null) invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    private fun drawShot(c: Canvas) {
        c.save()
        c.translate(-loc[0].toFloat(), -loc[1].toFloat())
        c.drawBitmap(shot, null, RectF(0f, 0f, screenW.toFloat(), screenH.toFloat()), null)
        c.restore()
    }

    private fun pillWidth(text: String, paint: Paint) = paint.measureText(text) + dp(32)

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

    private fun drawSparkle(c: Canvas, x: Float, y: Float, size: Float, alpha: Float) {
        sparklePaint.alpha = (255 * alpha).toInt().coerceIn(0, 255)
        c.drawLine(x - size, y, x + size, y, sparklePaint)
        c.drawLine(x, y - size, x, y + size, sparklePaint)
        val d = size * 0.55f
        c.drawLine(x - d, y - d, x + d, y + d, sparklePaint)
        c.drawLine(x - d, y + d, x + d, y - d, sparklePaint)
    }

    private fun drawSelection(c: Canvas, r: RectF) {
        val radius = dp(12)
        val path = Path().apply { addRoundRect(r, radius, radius, Path.Direction.CW) }

        // 1. Clear window with a soft tint and a scanning line
        c.save()
        c.clipPath(path)
        drawShot(c)
        c.drawRect(r, tintPaint)
        val band = dp(34)
        val y = r.top + ((phase * 2f) % 1f) * r.height()
        scanPaint.shader = LinearGradient(
            0f, y - band, 0f, y,
            0x00FF9A44, 0x66FF9A44, Shader.TileMode.CLAMP
        )
        c.drawRect(r.left, y - band, r.right, y, scanPaint)
        c.drawLine(r.left, y, r.right, y, scanLinePaint)
        c.restore()

        // 2. Soft glow (three fading strokes)
        for (i in 1..3) {
            glowPaint.strokeWidth = dp(3) + dp(5) * i
            glowPaint.alpha = 56 - i * 14
            c.drawRoundRect(r, radius, radius, glowPaint)
        }

        // 3. Rotating gradient border
        val shader = SweepGradient(r.centerX(), r.centerY(), borderColors, null)
        val m = Matrix()
        m.setRotate(phase * 360f, r.centerX(), r.centerY())
        shader.setLocalMatrix(m)
        borderPaint.shader = shader
        c.drawRoundRect(r, radius, radius, borderPaint)

        // 4. Corner dots
        val dotR = dp(6)
        val corners = arrayOf(
            floatArrayOf(r.left, r.top), floatArrayOf(r.right, r.top),
            floatArrayOf(r.left, r.bottom), floatArrayOf(r.right, r.bottom)
        )
        for (p in corners) {
            c.drawCircle(p[0], p[1], dotR, dotFill)
            c.drawCircle(p[0], p[1], dotR, dotRing)
        }

        // 5. Twinkling sparkles
        val a1 = abs(sin(phase * twoPi))
        val a2 = abs(sin(phase * twoPi + 1.6f))
        drawSparkle(c, r.right - dp(14), r.top - dp(14), dp(8), a1)
        drawSparkle(c, r.left + dp(14), r.bottom + dp(14), dp(8), a2)

        // 6. Label under (or above) the box
        if (r.width() > dp(24) && r.height() > dp(12)) {
            val w = pillWidth(releaseText, smallPaint)
            var left = r.centerX() - w / 2
            left = left.coerceIn(dp(8), max(dp(8), width - w - dp(8)))
            var top = r.bottom + dp(26)
            if (top + dp(38) > height - dp(8)) top = r.top - dp(64)
            drawPill(c, releaseText, smallPaint, left, top, null)
        }
    }

    override fun onDraw(c: Canvas) {
        getLocationOnScreen(loc)
        drawShot(c)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
        rect?.let { drawSelection(c, it) }

        val top = dp(24)
        drawPill(c, hintText, hintPaint, dp(20), top, null)
        val cw = pillWidth(cancelText, cancelPaint)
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
