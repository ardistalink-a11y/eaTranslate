package com.eatranslate.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.eatranslate.app.EaTranslateApplication
import com.eatranslate.app.MainActivity
import com.eatranslate.app.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

/**
 * Foreground service hosting the draggable edge-snapping Floating Bubble.
 * - Single tap: Smart Translate (Selected Text Popup if highlighted, else Full-Screen Overlay)
 * - Long press: Quick action menu (Full Screen, Settings, Hide Bubble)
 */
class OverlayBubbleService : Service() {

    private var windowManager: WindowManager? = null
    private var bubbleView: TextView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var menuView: View? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        _isRunning.value = true
        createNotificationChannel()
        startForegroundCompat()
        if (Settings.canDrawOverlays(this)) {
            showBubble()
        } else {
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                EaTranslateApplication.instance.configRepo.update { it.copy(bubbleEnabled = false) }
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TRANSLATE_NOW -> {
                ScreenTranslatorCoordinator.triggerSmartTranslate(this)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        dismissQuickMenu()
        removeBubble()
        if (instance === this) instance = null
        _isRunning.value = false
    }

    private fun startForegroundCompat() {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val translateIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, OverlayBubbleService::class.java).setAction(ACTION_TRANSLATE_NOW),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, OverlayBubbleService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_translate_tile)
            .setContentTitle("eaTranslate bubble active")
            .setContentText("Tap the floating T button to translate screen or selected text.")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppIntent)
            .addAction(0, "Translate", translateIntent)
            .addAction(0, "Hide", stopIntent)
            .build()

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIF_ID, notification, fgsType)
    }

    private fun createNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "eaTranslate Floating Bubble",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Keeps the floating translation trigger ready in the background."
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun showBubble() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm
        val dm = resources.displayMetrics
        val density = dm.density
        val sizePx = (48 * density).toInt()

        val tv = TextView(this).apply {
            text = "T"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.DEFAULT_BOLD
            alpha = 0.88f
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#2563EB"))
                setStroke((2 * density).toInt(), Color.parseColor("#93C5FD"))
            }
            elevation = 8 * density
        }

        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dm.widthPixels - sizePx - (10 * density).toInt()
            y = (dm.heightPixels * 0.42f).toInt()
        }

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        var longPressed = false

        val longPressRunnable = Runnable {
            if (!moved) {
                longPressed = true
                showQuickMenu()
            }
        }

        tv.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    longPressed = false
                    tv.alpha = 1.0f
                    mainHandler.postDelayed(longPressRunnable, 450)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) {
                        moved = true
                        mainHandler.removeCallbacks(longPressRunnable)
                        dismissQuickMenu()
                    }
                    params.x = (initialX + dx).coerceIn(0, dm.widthPixels - sizePx)
                    params.y = (initialY + dy).coerceIn(
                        (24 * density).toInt(),
                        dm.heightPixels - sizePx - (40 * density).toInt(),
                    )
                    try {
                        wm.updateViewLayout(tv, params)
                    } catch (_: Exception) {
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    tv.alpha = 0.88f
                    if (!moved && !longPressed) {
                        dismissQuickMenu()
                        ScreenTranslatorCoordinator.triggerSmartTranslate(this@OverlayBubbleService)
                    } else if (moved) {
                        // Snap cleanly to left or right edge
                        val margin = (8 * density).toInt()
                        params.x = if (params.x + sizePx / 2 < dm.widthPixels / 2) {
                            margin
                        } else {
                            dm.widthPixels - sizePx - margin
                        }
                        try {
                            wm.updateViewLayout(tv, params)
                        } catch (_: Exception) {
                        }
                    }
                    true
                }
                else -> false
            }
        }

        try {
            wm.addView(tv, params)
            bubbleView = tv
            bubbleParams = params
        } catch (_: Exception) {
            stopSelf()
        }
    }

    private fun showQuickMenu() {
        dismissQuickMenu()
        val wm = windowManager ?: return
        val bp = bubbleParams ?: return
        val density = resources.displayMetrics.density

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (10 * density).toInt()
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F51E2128"))
                cornerRadius = 14 * density
                setStroke((1 * density).toInt(), Color.parseColor("#3B82F6"))
            }
            elevation = 10 * density
        }

        fun addItem(label: String, onClick: () -> Unit) {
            val tv = TextView(this).apply {
                text = label
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding((12 * density).toInt(), (8 * density).toInt(), (12 * density).toInt(), (8 * density).toInt())
                setOnClickListener {
                    dismissQuickMenu()
                    onClick()
                }
            }
            container.addView(tv)
        }

        addItem("Translate Full Screen") {
            ScreenTranslatorCoordinator.triggerSmartTranslate(this, forceFullScreen = true)
        }
        addItem("Open Settings") {
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            startActivity(intent)
        }
        addItem("Hide Bubble") {
            EaTranslateApplication.instance.configRepo.update { it.copy(bubbleEnabled = false) }
            stopSelf()
        }
        addItem("Cancel") {}

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = bp.y.coerceIn((60 * density).toInt(), (resources.displayMetrics.heightPixels * 0.65f).toInt())
        }

        try {
            wm.addView(container, params)
            menuView = container
        } catch (_: Exception) {
        }
    }

    private fun dismissQuickMenu() {
        val v = menuView ?: return
        menuView = null
        try {
            windowManager?.removeView(v)
        } catch (_: Exception) {
        }
    }

    private fun removeBubble() {
        val v = bubbleView ?: return
        bubbleView = null
        try {
            windowManager?.removeView(v)
        } catch (_: Exception) {
        }
    }

    private fun setHiddenInternal(hidden: Boolean) {
        mainHandler.post {
            bubbleView?.visibility = if (hidden) View.INVISIBLE else View.VISIBLE
            if (hidden) dismissQuickMenu()
        }
    }

    companion object {
        private const val CHANNEL_ID = "eatranslate_bubble_channel"
        private const val NOTIF_ID = 1001
        const val ACTION_STOP = "com.eatranslate.app.ACTION_STOP_BUBBLE"
        const val ACTION_TRANSLATE_NOW = "com.eatranslate.app.ACTION_TRANSLATE_NOW"

        @Volatile
        private var instance: OverlayBubbleService? = null

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, OverlayBubbleService::class.java)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, OverlayBubbleService::class.java))
        }

        fun setHiddenForCapture(hidden: Boolean) {
            instance?.setHiddenInternal(hidden)
        }
    }
}
