package com.wordlens.app

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.min

class OverlayService : Service() {

    companion object {
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        const val ACTION_STOP = "com.wordlens.app.STOP"
        private const val CHANNEL = "wordlens"
        private const val NOTIF_ID = 1
    }

    private lateinit var wm: WindowManager
    private val main = Handler(Looper.getMainLooper())
    private lateinit var bgThread: HandlerThread
    private lateinit var bgHandler: Handler
    private val executor = Executors.newSingleThreadExecutor()
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var heldImage: Image? = null
    private val lock = Any()

    private var bubble: TextView? = null
    private var pulse: ObjectAnimator? = null
    private var selection: SelectionView? = null
    private var card: View? = null
    private var translatedTv: TextView? = null
    private var extraTv: TextView? = null
    private var langBtn: TextView? = null
    private var currentText = ""
    private var requestId = 0
    private var langIndex = 0

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun prefs() = getSharedPreferences("wordlens", MODE_PRIVATE)
    private fun langLabel() = Langs.list[langIndex].second.substringBefore(" (") + "  ⇄"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        bgThread = HandlerThread("wordlens-capture").also { it.start() }
        bgHandler = Handler(bgThread.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startAsForeground()
        if (projection != null) return START_NOT_STICKY

        val code = intent?.getIntExtra(EXTRA_CODE, 0) ?: 0
        val data = intent?.let { IntentCompat.getParcelableExtra(it, EXTRA_DATA, Intent::class.java) }
        if (data == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = mpm.getMediaProjection(code, data)
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    main.post { stopSelf() }
                }
            }, main)
            langIndex = prefs().getInt("lang", 0)
            setupCapture()
            addBubble()
            warmUp()
        } catch (e: Exception) {
            Toast.makeText(this, "Could not start screen capture: ${e.message}", Toast.LENGTH_LONG).show()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startAsForeground() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "WordLens", NotificationManager.IMPORTANCE_LOW)
        )
        val stopPi = PendingIntent.getService(
            this, 0,
            Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("WordLens is running")
            .setContentText("Tap the glowing button while watching")
            .addAction(0, "Stop", stopPi)
            .setOngoing(true)
            .build()
        ServiceCompat.startForeground(
            this, NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        )
    }

    // ---------- Screen capture ----------

    private fun screenSize(): Triple<Int, Int, Int> {
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(dm)
        return Triple(dm.widthPixels, dm.heightPixels, dm.densityDpi)
    }

    private fun newReader(w: Int, h: Int): ImageReader {
        val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
        r.setOnImageAvailableListener({ reader ->
            try {
                val img = reader.acquireLatestImage()
                if (img != null) {
                    synchronized(lock) {
                        heldImage?.close()
                        heldImage = img
                    }
                }
            } catch (e: Exception) {
                // ignore transient errors
            }
        }, bgHandler)
        return r
    }

    private fun setupCapture() {
        val (w, h, dpi) = screenSize()
        val reader = newReader(w, h)
        imageReader = reader
        virtualDisplay = projection!!.createVirtualDisplay(
            "wordlens", w, h, dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface, null, bgHandler
        )
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val vd = virtualDisplay ?: return
        try {
            val (w, h, dpi) = screenSize()
            synchronized(lock) {
                heldImage?.close()
                heldImage = null
            }
            val old = imageReader
            val reader = newReader(w, h)
            imageReader = reader
            vd.resize(w, h, dpi)
            vd.surface = reader.surface
            old?.close()
        } catch (e: Exception) {
            // keep going with whatever we have
        }
    }

    private fun grabBitmap(): Bitmap? {
        synchronized(lock) {
            val img = heldImage ?: return null
            return try {
                val plane = img.planes[0]
                val pixelStride = plane.pixelStride
                val rowPadding = plane.rowStride - pixelStride * img.width
                val bmp = Bitmap.createBitmap(
                    img.width + rowPadding / pixelStride, img.height, Bitmap.Config.ARGB_8888
                )
                plane.buffer.rewind()
                bmp.copyPixelsFromBuffer(plane.buffer)
                if (rowPadding == 0) bmp else {
                    val cropped = Bitmap.createBitmap(bmp, 0, 0, img.width, img.height)
                    bmp.recycle()
                    cropped
                }
            } catch (e: Exception) {
                null
            }
        }
    }

    // ---------- Floating bubble ----------

    private fun overlayParams(w: Int, h: Int, flags: Int): WindowManager.LayoutParams {
        val p = WindowManager.LayoutParams(
            w, h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        if (Build.VERSION.SDK_INT >= 28) {
            p.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        return p
    }

    private fun addBubble() {
        val size = dp(66)
        val tv = TextView(this).apply {
            text = "文A"
            textSize = 15f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            val glow = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x33FF7A59)
            }
            val core = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFFFF9A44.toInt(), 0xFFFC6076.toInt())
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(2), 0xCCFFFFFF.toInt())
            }
            val layers = LayerDrawable(arrayOf(glow, core))
            layers.setLayerInset(1, dp(8), dp(8), dp(8), dp(8))
            background = layers
        }
        val params = overlayParams(size, size, WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(6)
            y = dp(160)
        }

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        var heldStop = false
        val longPress = Runnable {
            if (!moved) {
                heldStop = true
                hideCloseTarget()
                Toast.makeText(this, "WordLens stopped", Toast.LENGTH_SHORT).show()
                stopSelf()
            }
        }
        tv.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x; startY = params.y
                    touchX = e.rawX; touchY = e.rawY
                    moved = false
                    heldStop = false
                    main.removeCallbacks(longPress)
                    main.postDelayed(longPress, 1000)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - touchX
                    val dy = e.rawY - touchY
                    if (abs(dx) > 12 || abs(dy) > 12) {
                        moved = true
                        main.removeCallbacks(longPress)
                    }
                    if (moved) {
                        if (closeTarget == null) showCloseTarget()
                        params.x = (startX + dx).toInt()
                        params.y = (startY + dy).toInt()
                        wm.updateViewLayout(v, params)
                        setTargetActive(isNearTarget(params, size))
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    main.removeCallbacks(longPress)
                    if (heldStop) return@setOnTouchListener true
                    val shouldStop = moved && isNearTarget(params, size)
                    hideCloseTarget()
                    if (shouldStop) {
                        Toast.makeText(this, "WordLens stopped", Toast.LENGTH_SHORT).show()
                        stopSelf()
                    } else if (!moved) {
                        onBubbleClick()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(longPress)
                    hideCloseTarget()
                    true
                }
                else -> false
            }
        }
        wm.addView(tv, params)
        bubble = tv

        pulse = ObjectAnimator.ofPropertyValuesHolder(
            tv,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 0.9f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 0.9f)
        ).apply {
            duration = 1100
            repeatCount = ObjectAnimator.INFINITE
            repeatMode = ObjectAnimator.REVERSE
            start()
        }
    }

    // ---------- Drag-to-close target ----------

    private var closeTarget: TextView? = null
    private var closeBg: GradientDrawable? = null
    private var closeParams: WindowManager.LayoutParams? = null
    private var closeActive = false

    private fun showCloseTarget() {
        val t = dp(64)
        val (sw, sh, _) = screenSize()
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xCC1F2937.toInt())
            setStroke(dp(2), 0x88FFFFFF.toInt())
        }
        val v = TextView(this).apply {
            text = "✕"
            textSize = 22f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = bg
            alpha = 0f
        }
        val p = overlayParams(t, t, WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (sw - t) / 2
            y = sh - t - dp(110)
        }
        wm.addView(v, p)
        v.animate().alpha(1f).setDuration(150).start()
        closeTarget = v
        closeBg = bg
        closeParams = p
        closeActive = false
    }

    private fun isNearTarget(bp: WindowManager.LayoutParams, size: Int): Boolean {
        val tp = closeParams ?: return false
        val t = dp(64)
        val dx = (bp.x + size / 2) - (tp.x + t / 2)
        val dy = (bp.y + size / 2) - (tp.y + t / 2)
        val r = dp(70)
        return dx * dx + dy * dy < r * r
    }

    private fun setTargetActive(active: Boolean) {
        if (active == closeActive) return
        closeActive = active
        closeBg?.setColor(if (active) 0xFFEF4444.toInt() else 0xCC1F2937.toInt())
        val scale = if (active) 1.3f else 1f
        closeTarget?.animate()?.scaleX(scale)?.scaleY(scale)?.setDuration(120)?.start()
    }

    private fun hideCloseTarget() {
        closeTarget?.let { try { wm.removeView(it) } catch (e: Exception) {} }
        closeTarget = null
        closeBg = null
        closeParams = null
        closeActive = false
    }

    private fun onBubbleClick() {
        if (selection != null) return
        removeCard()
        val shot = grabBitmap()
        if (shot == null) {
            Toast.makeText(this, "Screen not ready yet. Try again in a second.", Toast.LENGTH_SHORT).show()
            return
        }
        val (sw, sh, _) = screenSize()
        val view = SelectionView(this, shot, sw, sh) { rect ->
            main.post {
                closeSelection()
                if (rect != null) onSelected(shot, rect, sw, sh)
            }
        }
        val p = overlayParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        )
        p.gravity = Gravity.TOP or Gravity.START
        view.alpha = 0f
        wm.addView(view, p)
        view.animate().alpha(1f).setDuration(180).start()
        selection = view
        bubble?.visibility = View.GONE
    }

    private fun closeSelection() {
        selection?.let { try { wm.removeView(it) } catch (e: Exception) {} }
        selection = null
        bubble?.visibility = View.VISIBLE
    }

    // ---------- OCR + translate ----------

    private fun onSelected(shot: Bitmap, r: Rect, sw: Int, sh: Int) {
        val sx = shot.width.toFloat() / sw
        val sy = shot.height.toFloat() / sh
        val l = (r.left * sx).toInt().coerceIn(0, shot.width - 2)
        val t = (r.top * sy).toInt().coerceIn(0, shot.height - 2)
        val w = ((r.width()) * sx).toInt().coerceIn(2, shot.width - l)
        val h = ((r.height()) * sy).toInt().coerceIn(2, shot.height - t)

        val crop = try {
            Bitmap.createBitmap(shot, l, t, w, h)
        } catch (e: Exception) {
            showCard("", "Could not read that area.", false)
            return
        }
        val input = if (crop.height < 120)
            Bitmap.createScaledBitmap(crop, crop.width * 2, crop.height * 2, true) else crop

        recognizer.process(InputImage.fromBitmap(input, 0))
            .addOnSuccessListener { result ->
                val text = result.text.replace("\n", " ").trim()
                if (text.isEmpty()) {
                    showCard(
                        "",
                        "No text found. Try a tighter box. (Netflix, Prime Video and Hotstar block screen capture.)",
                        false
                    )
                } else {
                    showCard(text, null, true)
                }
            }
            .addOnFailureListener {
                showCard("", "Text reading failed. Try again.", false)
            }
    }

    private fun runTranslation() {
        val text = currentText
        val code = Langs.list[langIndex].first
        val id = ++requestId
        translatedTv?.text = "Translating…"
        extraTv?.visibility = View.GONE
        executor.execute {
            val out = Translator.translate(text, code)
            main.post {
                if (id == requestId) {
                    translatedTv?.apply {
                        this.text = out?.main ?: "Could not translate. Check your internet."
                        alpha = 0f
                        animate().alpha(1f).setDuration(220).start()
                    }
                    val lines = ArrayList<String>()
                    val roman = out?.roman
                    if (roman != null && roman.isNotBlank()) lines.add(roman)
                    if (out != null && out.alts.isNotEmpty()) {
                        lines.add("Also: " + out.alts.joinToString("  •  "))
                    }
                    extraTv?.apply {
                        if (lines.isEmpty()) {
                            visibility = View.GONE
                        } else {
                            this.text = lines.joinToString("\n")
                            visibility = View.VISIBLE
                            alpha = 0f
                            animate().alpha(1f).setDuration(260).start()
                        }
                    }
                }
            }
        }
    }

    private fun pill(txt: String, size: Float, bold: Boolean, filled: Boolean): TextView =
        TextView(this).apply {
            text = txt
            textSize = size
            setTextColor(Color.WHITE)
            if (bold) setTypeface(null, Typeface.BOLD)
            setPadding(dp(14), dp(7), dp(14), dp(7))
            background = if (filled) {
                GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(0xFFFF9A44.toInt(), 0xFFFC6076.toInt())
                ).apply { cornerRadius = dp(20).toFloat() }
            } else {
                GradientDrawable().apply {
                    cornerRadius = dp(20).toFloat()
                    setColor(0x1AFFFFFF)
                    setStroke(dp(1), 0x44FFFFFF)
                }
            }
        }

    private fun showCard(original: String, message: String?, doTranslate: Boolean) {
        removeCard()
        currentText = original

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(16))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xF21E1B4B.toInt(), 0xF20F172A.toInt())
            ).apply {
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), 0x44FFFFFF)
            }
        }
        val wrap = LinearLayout.LayoutParams.WRAP_CONTENT
        val match = LinearLayout.LayoutParams.MATCH_PARENT

        // Header row: ENGLISH ........ Copy  [language]  X
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val tag = TextView(this).apply {
            text = "ENGLISH"
            textSize = 11f
            letterSpacing = 0.14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(0xFFA5B4FC.toInt())
        }
        header.addView(tag, LinearLayout.LayoutParams(0, wrap, 1f))

        val copy = pill("Copy", 13f, false, false).apply {
            setOnClickListener {
                val t = translatedTv?.text?.toString().orEmpty()
                if (t.isNotBlank() && t != "Translating…") {
                    val cm = this@OverlayService.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("translation", t))
                    Toast.makeText(this@OverlayService, "Copied", Toast.LENGTH_SHORT).show()
                }
            }
        }
        header.addView(copy)

        val lang = pill(langLabel(), 14f, true, true).apply {
            setOnClickListener {
                langIndex = (langIndex + 1) % Langs.list.size
                prefs().edit().putInt("lang", langIndex).apply()
                text = langLabel()
                if (currentText.isNotEmpty()) runTranslation()
            }
        }
        header.addView(lang, LinearLayout.LayoutParams(wrap, wrap).apply { leftMargin = dp(8) })

        val close = TextView(this).apply {
            text = "✕"
            textSize = 18f
            setTextColor(0xFFC7D2FE.toInt())
            setPadding(dp(12), dp(6), dp(4), dp(6))
            setOnClickListener { removeCard() }
        }
        header.addView(close)
        box.addView(header, LinearLayout.LayoutParams(match, wrap))
        langBtn = lang

        if (original.isNotEmpty()) {
            box.addView(TextView(this).apply {
                text = original
                textSize = 15f
                setTypeface(null, Typeface.ITALIC)
                setTextColor(0xFFC7D2FE.toInt())
            }, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(10) })

            box.addView(View(this).apply { setBackgroundColor(0x22FFFFFF) },
                LinearLayout.LayoutParams(match, dp(1)).apply {
                    topMargin = dp(10)
                    bottomMargin = dp(10)
                })
        }

        val tr = TextView(this).apply {
            text = message ?: "Translating…"
            textSize = if (original.isEmpty()) 16f else 24f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            setLineSpacing(0f, 1.15f)
        }
        box.addView(
            tr,
            LinearLayout.LayoutParams(match, wrap).apply {
                if (original.isEmpty()) topMargin = dp(10)
            }
        )
        translatedTv = tr

        val extra = TextView(this).apply {
            textSize = 15f
            setTextColor(0xFFA5B4FC.toInt())
            setLineSpacing(0f, 1.2f)
            visibility = View.GONE
        }
        box.addView(extra, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(8) })
        extraTv = extra

        val (sw, _, _) = screenSize()
        val width = min((sw * 0.92f).toInt(), dp(600))
        val p = overlayParams(width, WindowManager.LayoutParams.WRAP_CONTENT, 0).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(24)
        }
        box.alpha = 0f
        box.translationY = -dp(24).toFloat()
        wm.addView(box, p)
        box.animate().alpha(1f).translationY(0f).setDuration(240).start()
        card = box

        if (doTranslate) runTranslation()
    }

    private fun removeCard() {
        card?.let { try { wm.removeView(it) } catch (e: Exception) {} }
        card = null
        translatedTv = null
        extraTv = null
        langBtn = null
    }

    // ---------- Warm-up (makes the first translation fast) ----------

    private fun warmUp() {
        Translator.warmUp()
        try {
            val tiny = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
            recognizer.process(InputImage.fromBitmap(tiny, 0))
        } catch (e: Exception) {
            // not important
        }
    }

    // ---------- Cleanup ----------

    override fun onDestroy() {
        super.onDestroy()
        pulse?.cancel()
        pulse = null
        hideCloseTarget()
        closeSelection()
        removeCard()
        bubble?.let { try { wm.removeView(it) } catch (e: Exception) {} }
        bubble = null
        synchronized(lock) {
            heldImage?.close()
            heldImage = null
        }
        virtualDisplay?.release()
        imageReader?.close()
        try { projection?.stop() } catch (e: Exception) {}
        projection = null
        bgThread.quitSafely()
        executor.shutdown()
        recognizer.close()
    }
}
