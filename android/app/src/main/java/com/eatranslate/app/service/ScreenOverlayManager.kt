package com.eatranslate.app.service

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.eatranslate.app.core.OcrBlock
import java.util.Locale
import kotlin.math.abs

/**
 * Renders:
 * 1. A lightweight floating loading pill during OCR + Gemini batch call.
 * 2. Pixel-aligned, seamless full-screen in-place translation overlays:
 *    - Automatically compensates for display cutout / status bar offsets via getLocationOnScreen()
 *    - Opaque median-matched backgrounds with zero cluttered borders
 *    - StaticLayout auto-fit font sizing so translated text fits cleanly inside its original bounds
 *    - Compact, DRAGGABLE top-right mini control pill (never blocks bottom app buttons!)
 */
object ScreenOverlayManager {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeOverlayView: View? = null
    private var activeWindowManager: WindowManager? = null
    private var loadingView: View? = null
    private var loadingWindowManager: WindowManager? = null

    fun isOverlayShowing(): Boolean = activeOverlayView != null

    fun showLoading(context: Context, useAccessibilityLayer: Boolean, message: String = "Translating screen...") {
        mainHandler.post {
            dismissLoadingNow()
            try {
                val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                val density = context.resources.displayMetrics.density

                val pill = TextView(context).apply {
                    text = message
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    typeface = Typeface.DEFAULT_BOLD
                    val padH = (16 * density).toInt()
                    val padV = (8 * density).toInt()
                    setPadding(padH, padV, padH, padV)
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#EB181B22"))
                        cornerRadius = 22 * density
                        setStroke((1 * density).toInt(), Color.parseColor("#3B82F6"))
                    }
                    elevation = 8 * density
                }

                val type = if (useAccessibilityLayer) {
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                } else {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                }

                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    y = (44 * density).toInt()
                }

                wm.addView(pill, params)
                loadingView = pill
                loadingWindowManager = wm
            } catch (_: Exception) {
            }
        }
    }

    fun dismissLoading() {
        mainHandler.post { dismissLoadingNow() }
    }

    private fun dismissLoadingNow() {
        val v = loadingView
        val wm = loadingWindowManager
        loadingView = null
        loadingWindowManager = null
        if (v != null && wm != null) {
            try {
                wm.removeView(v)
            } catch (_: Exception) {
            }
        }
    }

    fun dismissOverlay() {
        mainHandler.post { dismissOverlayNow() }
    }

    private fun dismissOverlayNow() {
        val v = activeOverlayView
        val wm = activeWindowManager
        activeOverlayView = null
        activeWindowManager = null
        if (v != null && wm != null) {
            try {
                wm.removeView(v)
            } catch (_: Exception) {
            }
        }
    }

    fun showTranslatedOverlay(
        context: Context,
        blocks: List<OcrBlock>,
        elapsedSec: Double,
        useAccessibilityLayer: Boolean,
    ) {
        mainHandler.post {
            dismissLoadingNow()
            dismissOverlayNow()

            // Skip blocks with empty or unchanged translations (e.g. UUIDs, brand names, numbers)
            val renderable = blocks.filter { b ->
                val tr = b.translated.trim()
                tr.isNotEmpty() && !tr.equals(b.text.trim(), ignoreCase = true)
            }
            if (renderable.isEmpty()) {
                Toast.makeText(context, "Screen text is already in target language.", Toast.LENGTH_SHORT).show()
                return@post
            }

            try {
                val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                val density = context.resources.displayMetrics.density

                val root = object : FrameLayout(context) {
                    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                            dismissOverlayNow()
                            return true
                        }
                        return super.dispatchKeyEvent(event)
                    }
                }.apply {
                    isFocusableInTouchMode = true
                    setBackgroundColor(Color.TRANSPARENT)
                    setOnClickListener { dismissOverlayNow() }
                }

                val type = if (useAccessibilityLayer) {
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                } else {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                }

                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    type,
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    } else {
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        fitInsetsTypes = 0
                    }
                }

                wm.addView(root, params)
                activeOverlayView = root
                activeWindowManager = wm

                // Wait one layout pass so root.getLocationOnScreen() gives exact pixel offset (0px drift!)
                root.post {
                    if (activeOverlayView !== root) return@post
                    populateOverlayViews(context, root, renderable, elapsedSec, density)
                    root.requestFocus()
                }
            } catch (e: Exception) {
                Toast.makeText(
                    context,
                    "Overlay error: ${e.message ?: "Enable Display over other apps"}",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    private fun populateOverlayViews(
        context: Context,
        root: FrameLayout,
        blocks: List<OcrBlock>,
        elapsedSec: Double,
        density: Float,
    ) {
        val loc = IntArray(2)
        root.getLocationOnScreen(loc)
        val offsetX = loc[0]
        val offsetY = loc[1]

        val rootW = root.width.coerceAtLeast(context.resources.displayMetrics.widthPixels)
        val rootH = root.height.coerceAtLeast(context.resources.displayMetrics.heightPixels)

        val blockViews = mutableListOf<View>()
        val padH = (5 * density).toInt()
        val padV = (3 * density).toInt()

        for (block in blocks) {
            val tr = block.translated.trim()
            if (tr.isEmpty()) continue

            val bmpW = if (block.bitmapWidth > 0) block.bitmapWidth else rootW
            val bmpH = if (block.bitmapHeight > 0) block.bitmapHeight else rootH
            val scaleX = rootW.toFloat() / bmpW.toFloat()
            val scaleY = rootH.toFloat() / bmpH.toFloat()

            val leftPx = (block.bounds.left * scaleX).toInt() - offsetX
            val topPx = (block.bounds.top * scaleY).toInt() - offsetY
            val rightPx = (block.bounds.right * scaleX).toInt() - offsetX
            val bottomPx = (block.bounds.bottom * scaleY).toInt() - offsetY

            val origW = (rightPx - leftPx).coerceAtLeast((36 * density).toInt())
            val origH = (bottomPx - topPx).coerceAtLeast((18 * density).toInt())

            // Slight expansion so original letters never peek out around the edges
            val boxW = (origW + padH * 2).coerceAtMost(rootW - (8 * density).toInt())
            val minBoxH = origH + padV * 2

            val fittedSp = fitFontSizeSp(
                text = tr,
                availableWidthPx = (boxW - padH * 2).coerceAtLeast(24),
                targetHeightPx = (origH * 1.18f).toInt(),
                density = density,
            )

            val tv = TextView(context).apply {
                text = tr
                setTextColor(block.textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, fittedSp)
                setLineSpacing(0f, 1.04f)
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                setPadding(padH, padV, padH, padV)
                minimumHeight = minBoxH
                // Clean 100% opaque sampled background with subtle rounding & NO noisy border
                background = GradientDrawable().apply {
                    setColor(block.bgColor)
                    cornerRadius = 4 * density
                }
                setOnClickListener {
                    copyToClipboard(context, tr)
                    Toast.makeText(context, "Copied block translation", Toast.LENGTH_SHORT).show()
                }
            }

            val marginL = (leftPx - padH).coerceIn(0, (rootW - boxW).coerceAtLeast(0))
            val marginT = (topPx - padV).coerceIn(0, (rootH - minBoxH).coerceAtLeast(0))

            val lp = FrameLayout.LayoutParams(
                boxW,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                leftMargin = marginL
                topMargin = marginT
            }
            root.addView(tv, lp)
            blockViews.add(tv)
        }

        // Compact, DRAGGABLE mini floating pill placed at TOP-RIGHT (never blocks bottom nav/buttons!)
        var showingTranslation = true
        val statusBarPx = getStatusBarHeight(context, density)

        val controlBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val pH = (8 * density).toInt()
            val pV = (5 * density).toInt()
            setPadding(pH, pV, pH, pV)
            alpha = 0.90f
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E616181D"))
                cornerRadius = 20 * density
                setStroke((1 * density).toInt(), Color.parseColor("#403B82F6"))
            }
            elevation = 10 * density
        }

        val timeTv = TextView(context).apply {
            text = String.format(Locale.US, "⋮ %.1fs", elapsedSec)
            setTextColor(Color.parseColor("#9AA3B5"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setPadding((2 * density).toInt(), 0, (6 * density).toInt(), 0)
        }
        controlBar.addView(timeTv)

        val toggleBtn = makeMiniChip(context, "Original", density)
        toggleBtn.setOnClickListener {
            showingTranslation = !showingTranslation
            val vis = if (showingTranslation) View.VISIBLE else View.INVISIBLE
            for (bv in blockViews) bv.visibility = vis
            toggleBtn.text = if (showingTranslation) "Original" else "Translated"
        }
        controlBar.addView(toggleBtn)

        val copyAllBtn = makeMiniChip(context, "Copy", density)
        copyAllBtn.setOnClickListener {
            val combined = blocks.mapNotNull { it.translated.trim().takeIf(String::isNotEmpty) }
                .joinToString("\n\n")
            copyToClipboard(context, combined)
            Toast.makeText(context, "Copied all translations", Toast.LENGTH_SHORT).show()
        }
        controlBar.addView(copyAllBtn)

        val closeBtn = makeMiniChip(context, "✕", density, accent = true)
        closeBtn.setOnClickListener { dismissOverlayNow() }
        controlBar.addView(closeBtn)

        val barLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END,
        ).apply {
            topMargin = (statusBarPx - offsetY + (8 * density).toInt()).coerceAtLeast((8 * density).toInt())
            rightMargin = (10 * density).toInt()
        }

        // Allow dragging the mini control pill anywhere on screen if desired
        var downX = 0f
        var downY = 0f
        var startTransX = 0f
        var startTransY = 0f
        var dragging = false
        controlBar.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startTransX = v.translationX
                    startTransY = v.translationY
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (abs(dx) > 8 || abs(dy) > 8) dragging = true
                    if (dragging) {
                        v.translationX = startTransX + dx
                        v.translationY = startTransY + dy
                    }
                    true
                }
                else -> dragging
            }
        }

        root.addView(controlBar, barLp)
    }

    /**
     * Uses Android StaticLayout to choose the largest crisp font size (9.5sp..16sp)
     * that fits cleanly inside the original text bounding box without overflowing.
     */
    private fun fitFontSizeSp(
        text: String,
        availableWidthPx: Int,
        targetHeightPx: Int,
        density: Float,
    ): Float {
        val paint = TextPaint().apply { isAntiAlias = true }
        val candidates = floatArrayOf(15.5f, 14.5f, 13.5f, 12.5f, 11.5f, 10.5f, 9.5f)
        for (sp in candidates) {
            paint.textSize = sp * density
            val layout = StaticLayout.Builder
                .obtain(text, 0, text.length, paint, availableWidthPx)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.04f)
                .setIncludePad(false)
                .build()
            if (layout.height <= targetHeightPx) {
                return sp
            }
        }
        return 9.5f
    }

    private fun makeMiniChip(
        context: Context,
        label: String,
        density: Float,
        accent: Boolean = false,
    ): TextView {
        return TextView(context).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            val ph = (9 * density).toInt()
            val pv = (4 * density).toInt()
            setPadding(ph, pv, ph, pv)
            background = GradientDrawable().apply {
                setColor(if (accent) Color.parseColor("#2563EB") else Color.parseColor("#2A2F3B"))
                cornerRadius = 14 * density
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginStart = (5 * density).toInt()
            }
        }
    }

    private fun getStatusBarHeight(context: Context, density: Float): Int {
        return try {
            val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
            if (id > 0) context.resources.getDimensionPixelSize(id) else (32 * density).toInt()
        } catch (_: Exception) {
            (32 * density).toInt()
        }
    }

    private fun copyToClipboard(context: Context, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("eaTranslate", text))
    }
}
