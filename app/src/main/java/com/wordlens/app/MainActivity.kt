package com.wordlens.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private val prefs by lazy { getSharedPreferences("wordlens", MODE_PRIVATE) }
    private val chips = mutableListOf<TextView>()

    private val projectionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val data = res.data
            if (res.resultCode == RESULT_OK && data != null) {
                val i = Intent(this, OverlayService::class.java)
                    .putExtra(OverlayService.EXTRA_CODE, res.resultCode)
                    .putExtra(OverlayService.EXTRA_DATA, data)
                ContextCompat.startForegroundService(this, i)
                Toast.makeText(this, "Started! Open your movie and tap the glowing button.", Toast.LENGTH_LONG).show()
                moveTaskToBack(true)
            } else {
                Toast.makeText(this, "Screen capture permission was denied.", Toast.LENGTH_LONG).show()
            }
        }

    private val notifLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            requestProjection() // continue even if denied
        }

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun lp(w: Int, h: Int, top: Int = 0) =
        LinearLayout.LayoutParams(w, h).apply { topMargin = dp(top) }

    private fun gradient(c1: Int, c2: Int, radius: Float) =
        GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(c1, c2)).apply {
            cornerRadius = radius
        }

    private fun glass(radius: Float) = GradientDrawable().apply {
        cornerRadius = radius
        setColor(0x1AFFFFFF)
        setStroke(dp(1), 0x33FFFFFF)
    }

    private fun tv(txt: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = txt
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(null, Typeface.BOLD)
        }

    private fun pressEffect(v: View) {
        v.setOnTouchListener { view, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN ->
                    view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(80).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
            }
            false
        }
    }

    private fun styleChip(chip: TextView, selected: Boolean) {
        chip.background = if (selected) {
            gradient(0xFFFF9A44.toInt(), 0xFFFC6076.toInt(), dp(20).toFloat())
        } else {
            GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(0x22FFFFFF)
                setStroke(dp(1), 0x44FFFFFF)
            }
        }
        chip.setTextColor(if (selected) Color.WHITE else 0xFFE0E7FF.toInt())
    }

    private fun refreshChips() {
        val sel = prefs.getInt("lang", 0)
        chips.forEachIndexed { i, c -> styleChip(c, i == sel) }
    }

    private fun stepRow(n: Int, msg: String): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(7), 0, dp(7))
        }
        val num = TextView(this).apply {
            text = n.toString()
            gravity = Gravity.CENTER
            textSize = 13f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFFFF7A59.toInt())
            }
        }
        row.addView(num, LinearLayout.LayoutParams(dp(26), dp(26)))
        val t = tv(msg, 14f, 0xFFE0E7FF.toInt()).apply { setPadding(dp(12), 0, 0, 0) }
        row.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f))
        return row
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF0F172A.toInt()
        window.navigationBarColor = 0xFF3B1E6E.toInt()

        val bg = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xFF0F172A.toInt(), 0xFF1E1B4B.toInt(), 0xFF3B1E6E.toInt())
        )

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(22), dp(36), dp(22), dp(28))
        }

        // Logo + title
        val logoOpts = BitmapFactory.Options().apply { inScaled = false }
        val logo = ImageView(this).apply {
            setImageBitmap(BitmapFactory.decodeResource(resources, R.drawable.luffy, logoOpts))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        root.addView(logo, lp(dp(130), dp(130)))
        root.addView(
            tv("WordLens", 36f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                letterSpacing = 0.02f
            }, lp(WRAP, WRAP, 12)
        )
        root.addView(
            tv("Understand every word you watch", 15f, 0xFFC7D2FE.toInt()).apply {
                gravity = Gravity.CENTER
            }, lp(WRAP, WRAP, 4)
        )

        // Language card
        val langCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(18))
            background = glass(dp(22).toFloat())
        }
        langCard.addView(
            tv("TRANSLATE TO", 12f, 0xFFA5B4FC.toInt(), true).apply { letterSpacing = 0.12f }
        )
        val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        Langs.list.forEachIndexed { i, pair ->
            val native = pair.second.substringBefore(" (")
            val eng = pair.second.substringAfter("(").removeSuffix(")")
            val chip = TextView(this).apply {
                text = "$native\n$eng"
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(dp(18), dp(10), dp(18), dp(10))
                setOnClickListener {
                    prefs.edit().putInt("lang", i).apply()
                    refreshChips()
                    animate().scaleX(1.08f).scaleY(1.08f).setDuration(90).withEndAction {
                        animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                    }.start()
                }
            }
            chips.add(chip)
            chipRow.addView(chip, LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = dp(10) })
        }
        refreshChips()
        val hs = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chipRow)
        }
        langCard.addView(hs, lp(MATCH, WRAP, 12))
        root.addView(langCard, lp(MATCH, WRAP, 26))

        // Start / Stop
        val start = tv("▶   START", 18f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(16), dp(20), dp(16))
            background = gradient(0xFFFF9A44.toInt(), 0xFFFC6076.toInt(), dp(30).toFloat())
            elevation = dp(8).toFloat()
            letterSpacing = 0.08f
            setOnClickListener { startFlow() }
        }
        pressEffect(start)
        root.addView(start, lp(MATCH, WRAP, 22))

        val stop = tv("STOP", 15f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(13), dp(20), dp(13))
            background = GradientDrawable().apply {
                cornerRadius = dp(30).toFloat()
                setColor(0x11FFFFFF)
                setStroke(dp(1), 0x66FFFFFF)
            }
            letterSpacing = 0.08f
            setOnClickListener {
                stopService(Intent(this@MainActivity, OverlayService::class.java))
                Toast.makeText(this@MainActivity, "Stopped.", Toast.LENGTH_SHORT).show()
            }
        }
        pressEffect(stop)
        root.addView(stop, lp(MATCH, WRAP, 12))

        // How it works
        val how = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(12))
            background = glass(dp(22).toFloat())
        }
        how.addView(tv("How it works", 16f, Color.WHITE, true))
        how.addView(stepRow(1, "Tap START and allow the permissions"), lp(MATCH, WRAP, 8))
        how.addView(stepRow(2, "Open your movie. A glowing button floats on screen"), lp(MATCH, WRAP))
        how.addView(stepRow(3, "Tap it, then drag a box around any word"), lp(MATCH, WRAP))
        how.addView(stepRow(4, "Read the translation. Tap the language to switch"), lp(MATCH, WRAP))
        root.addView(how, lp(MATCH, WRAP, 26))

        root.addView(
            tv("Needs internet  •  Some apps block screen capture", 12f, 0xFF94A3B8.toInt()).apply {
                gravity = Gravity.CENTER
            }, lp(WRAP, WRAP, 18)
        )

        val scroll = ScrollView(this).apply {
            background = bg
            isFillViewport = true
            addView(root)
        }
        setContentView(scroll)

        // Entrance animation
        for (i in 0 until root.childCount) {
            val c = root.getChildAt(i)
            c.alpha = 0f
            c.translationY = dp(24).toFloat()
            c.animate().alpha(1f).translationY(0f).setStartDelay(60L * i).setDuration(450).start()
        }
    }

    private fun startFlow() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Allow \"Display over other apps\", then come back and tap START again.", Toast.LENGTH_LONG).show()
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        requestProjection()
    }

    private fun requestProjection() {
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(mpm.createScreenCaptureIntent())
    }
}
