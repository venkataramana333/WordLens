package com.wordlens.app

import android.animation.ObjectAnimator
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/**
 * Intro animation: glow burst, Luffy pops in and waves, a shockwave ring,
 * then "WordLens" drops in letter by letter. Tap anywhere to skip.
 */
class IntroActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private var done = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(ColorDrawable(0xFF0B0F1F.toInt()))
        window.statusBarColor = 0xFF0B0F1F.toInt()
        window.navigationBarColor = 0xFF3B1E6E.toInt()

        val root = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF0B0F1F.toInt(), 0xFF1E1B4B.toInt(), 0xFF3B1E6E.toInt())
            )
            setOnClickListener { goNext() }
        }

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        root.addView(
            column,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // ----- Luffy stack: glow + ring + character -----
        val stackSize = dp(320)
        val stack = FrameLayout(this)
        column.addView(stack, LinearLayout.LayoutParams(stackSize, stackSize))

        val glow = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setGradientType(GradientDrawable.RADIAL_GRADIENT)
                setGradientRadius(stackSize / 2f)
                setColors(intArrayOf(0xAAFF9A44.toInt(), 0x00FF9A44))
            }
            alpha = 0f
            scaleX = 0.3f
            scaleY = 0.3f
        }
        stack.addView(glow, FrameLayout.LayoutParams(stackSize, stackSize, Gravity.CENTER))

        val ringSize = dp(190)
        val ring = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(3), 0xFFFFC48A.toInt())
            }
            alpha = 0f
            scaleX = 0.4f
            scaleY = 0.4f
        }
        stack.addView(ring, FrameLayout.LayoutParams(ringSize, ringSize, Gravity.CENTER))

        val opts = BitmapFactory.Options().apply { inScaled = false }
        val luffy = ImageView(this).apply {
            setImageBitmap(BitmapFactory.decodeResource(resources, R.drawable.luffy, opts))
            scaleType = ImageView.ScaleType.FIT_CENTER
            alpha = 0f
            scaleX = 0.2f
            scaleY = 0.2f
            translationY = dp(120).toFloat()
            rotation = -12f
        }
        stack.addView(luffy, FrameLayout.LayoutParams(dp(270), dp(270), Gravity.CENTER))

        // ----- Title: letters drop in one by one -----
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val word = "WordLens"
        val letters = ArrayList<TextView>()
        for (i in word.indices) {
            val t = TextView(this).apply {
                text = word[i].toString()
                textSize = 40f
                setTypeface(null, Typeface.BOLD)
                setTextColor(if (i < 4) Color.WHITE else 0xFFFF9A44.toInt())
                alpha = 0f
                translationY = dp(28).toFloat()
            }
            letters.add(t)
            titleRow.addView(t)
        }
        column.addView(titleRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) })

        val tagline = TextView(this).apply {
            text = "Understand every word you watch"
            textSize = 15f
            setTextColor(0xFFC7D2FE.toInt())
            alpha = 0f
        }
        column.addView(tagline, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) })

        setContentView(root)

        // ----- Timeline -----
        luffy.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).rotation(0f)
            .setStartDelay(250).setDuration(700)
            .setInterpolator(OvershootInterpolator(1.8f)).start()

        glow.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setStartDelay(500).setDuration(600).start()

        ring.animate().setStartDelay(750).withStartAction { ring.alpha = 0.9f }
            .scaleX(2.3f).scaleY(2.3f).alpha(0f).setDuration(850).start()

        ObjectAnimator.ofFloat(luffy, View.ROTATION, 0f, -8f, 8f, -5f, 5f, 0f).apply {
            startDelay = 1050
            duration = 750
            start()
        }

        letters.forEachIndexed { i, t ->
            t.animate().alpha(1f).translationY(0f)
                .setStartDelay(1000L + 70L * i).setDuration(380)
                .setInterpolator(DecelerateInterpolator()).start()
        }

        tagline.animate().alpha(1f).setStartDelay(1750).setDuration(500).start()

        handler.postDelayed({ goNext() }, 3200)
    }

    private fun goNext() {
        if (done) return
        done = true
        startActivity(Intent(this, MainActivity::class.java))
        @Suppress("DEPRECATION")
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
