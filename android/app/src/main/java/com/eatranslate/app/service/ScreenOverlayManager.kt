package com.eatranslate.app.service

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.eatranslate.app.core.OcrBlock

/**
 * Renders either a lightweight loading indicator or full-screen in-place translation
 * overlays right over the detected OCR coordinates.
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
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    typeface = Typeface.DEFAULT_BOLD
                    val padH = (18 * density).toInt()
                    val padV = (10 * density).toInt()
                    setPadding(padH, padV, padH, padV)
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#E61E2128"))
                        cornerRadius = 24 * density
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
                    y = (56 * density).toInt()
                }

                wm.addView(pill, params)
                loadingView = pill
                loadingWindowManager = wm
            } catch (_: Exception) {
                // Ignore if overlay permission was revoked mid-flight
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
            if (blocks.isEmpty()) return@post

            try {
                val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                val dm = context.resources.displayMetrics
                val density = dm.density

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
                    setBackgroundColor(Color.argb(32, 0, 0, 0))
                    setOnClickListener { dismissOverlayNow() }
                }

                val blockViews = mutableListOf<View>()

                for (block in blocks) {
                    val tr = block.translated.trim()
                    if (tr.isEmpty()) continue
                    val rect = block.bounds
                    val padH = (6 * density).toInt()
                    val padV = (3 * density).toInt()

                    val cardW = (rect.width() + padH * 2).coerceAtLeast((56 * density).toInt())
                        .coerceAtMost(dm.widthPixels - (12 * density).toInt())
                    val approxSp = estimateFontSp(tr, cardW, rect.height(), density)

                    val tv = TextView(context).apply {
                        text = tr
                        setTextColor(block.textColor)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, approxSp)
                        setLineSpacing(0f, 1.05f)
                        setPadding(padH, padV, padH, padV)
                        background = GradientDrawable().apply {
                            setColor(block.bgColor)
                            cornerRadius = 6 * density
                            setStroke(
                                (1 * density).toInt().coerceAtLeast(1),
                                Color.argb(70, 59, 130, 246),
                            )
                        }
                        elevation = 4 * density
                        setOnClickListener {
                            copyToClipboard(context, tr)
                            Toast.makeText(context, "Copied block translation", Toast.LENGTH_SHORT).show()
                        }
                    }

                    val lp = FrameLayout.LayoutParams(
                        cardW,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        leftMargin = (rect.left - padH).coerceIn(
                            (4 * density).toInt(),
                            (dm.widthPixels - cardW - (4 * density).toInt()).coerceAtLeast(0),
                        )
                        topMargin = (rect.top - padV).coerceIn(
                            (8 * density).toInt(),
                            (dm.heightPixels - (80 * density).toInt()).coerceAtLeast(8),
                        )
                    }
                    root.addView(tv, lp)
                    blockViews.add(tv)
                }

                // Bottom floating control pill (Toggle Original / Copy All / Close)
                var showingTranslation = true
                val controlBar = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    val pH = (12 * density).toInt()
                    val pV = (8 * density).toInt()
                    setPadding(pH, pV, pH, pV)
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#F0181B22"))
                        cornerRadius = 26 * density
                        setStroke((1 * density).toInt(), Color.parseColor("#3B82F6"))
                    }
                    elevation = 10 * density
                    setOnClickListener { /* consume tap */ }
                }

                val statusTv = TextView(context).apply {
                    text = String.format("%.1fs", elapsedSec)
                    setTextColor(Color.parseColor("#9AA3B5"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    setPadding(0, 0, (10 * density).toInt(), 0)
                }
                controlBar.addView(statusTv)

                val toggleBtn = makePillButton(context, "Original", density)
                toggleBtn.setOnClickListener {
                    showingTranslation = !showingTranslation
                    val vis = if (showingTranslation) View.VISIBLE else View.INVISIBLE
                    for (bv in blockViews) bv.visibility = vis
                    toggleBtn.text = if (showingTranslation) "Original" else "Translated"
                }
                controlBar.addView(toggleBtn)

                val copyAllBtn = makePillButton(context, "Copy All", density)
                copyAllBtn.setOnClickListener {
                    val combined = blocks.mapNotNull { it.translated.takeIf(String::isNotBlank) }
                        .joinToString("\n\n")
                    copyToClipboard(context, combined)
                    Toast.makeText(context, "Copied all translations", Toast.LENGTH_SHORT).show()
                }
                controlBar.addView(copyAllBtn)

                val closeBtn = makePillButton(context, "Close ✕", density, accent = true)
                closeBtn.setOnClickListener { dismissOverlayNow() }
                controlBar.addView(closeBtn)

                val barLp = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
                ).apply {
                    bottomMargin = (36 * density).toInt()
                }
                root.addView(controlBar, barLp)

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
                )

                wm.addView(root, params)
                root.requestFocus()
                activeOverlayView = root
                activeWindowManager = wm
            } catch (e: Exception) {
                Toast.makeText(
                    context,
                    "Overlay error: ${e.message ?: "Enable Display over other apps"}",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    private fun makePillButton(
        context: Context,
        label: String,
        density: Float,
        accent: Boolean = false,
    ): TextView {
        return TextView(context).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            val ph = (12 * density).toInt()
            val pv = (6 * density).toInt()
            setPadding(ph, pv, ph, pv)
            background = GradientDrawable().apply {
                setColor(if (accent) Color.parseColor("#2563EB") else Color.parseColor("#2B303C"))
                cornerRadius = 18 * density
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginStart = (6 * density).toInt()
            }
        }
    }

    private fun estimateFontSp(text: String, widthPx: Int, heightPx: Int, density: Float): Float {
        val widthDp = widthPx / density
        val heightDp = heightPx / density
        // Rough heuristic to fit translated text comfortably inside original block bounds
        val charsPerLine = (widthDp / 7.5f).coerceAtLeast(8f)
        val estimatedLines = (text.length / charsPerLine).coerceAtLeast(1f)
        val idealSp = (heightDp / (estimatedLines * 1.25f))
        return idealSp.coerceIn(10.5f, 15.5f)
    }

    private fun copyToClipboard(context: Context, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("eaTranslate", text))
    }
}
