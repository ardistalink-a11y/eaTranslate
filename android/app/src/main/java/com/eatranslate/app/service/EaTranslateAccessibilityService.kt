package com.eatranslate.app.service

import android.accessibilityservice.AccessibilityButtonController
import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Powers:
 * 1. Navigation Bar Accessibility Button trigger (1-tap translate).
 * 2. Reading currently highlighted text in other apps for smart popup mode.
 * 3. Instant full-screen capture on Android 11+ (API 30+) without repeated screen-record dialogs.
 */
class EaTranslateAccessibilityService : AccessibilityService() {

    private var lastSelectedText: String = ""
    private var lastSelectedAtMs: Long = 0L

    private val buttonCallback = object : AccessibilityButtonController.AccessibilityButtonCallback() {
        override fun onClicked(controller: AccessibilityButtonController) {
            ScreenTranslatorCoordinator.triggerSmartTranslate(this@EaTranslateAccessibilityService)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
        try {
            accessibilityButtonController.registerAccessibilityButtonCallback(buttonCallback)
        } catch (_: Exception) {
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED) {
            val from = event.fromIndex
            val to = event.toIndex
            if (from >= 0 && to > from) {
                val full = event.text?.joinToString("") ?: event.source?.text?.toString() ?: ""
                if (to <= full.length) {
                    val selected = full.substring(from, to).trim()
                    if (selected.isNotEmpty()) {
                        lastSelectedText = selected
                        lastSelectedAtMs = System.currentTimeMillis()
                    }
                }
            }
        } else if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            // Clear stale selection when switching apps
            val pkg = event.packageName?.toString()
            if (pkg != null && pkg != packageName) {
                lastSelectedText = ""
            }
        }
    }

    override fun onInterrupt() {
        ScreenOverlayManager.dismissOverlay()
        ScreenOverlayManager.dismissLoading()
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            accessibilityButtonController.unregisterAccessibilityButtonCallback(buttonCallback)
        } catch (_: Exception) {
        }
        if (instance === this) {
            instance = null
        }
        _isConnected.value = false
    }

    /**
     * Returns currently highlighted text if the user has an active selection.
     */
    fun getSelectedText(): String? {
        // 1. Check live focused node selection first
        try {
            val root = rootInActiveWindow
            if (root != null) {
                val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                    ?: root.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
                val live = extractSelectionFromNode(focused) ?: searchSelectionInTree(root)
                if (!live.isNullOrBlank()) return live
            }
        } catch (_: Exception) {
        }

        // 2. Fallback to recent selection event within last 6 seconds
        val ageMs = System.currentTimeMillis() - lastSelectedAtMs
        if (lastSelectedText.isNotBlank() && ageMs in 0..6000) {
            val picked = lastSelectedText
            lastSelectedText = ""
            return picked
        }
        return null
    }

    private fun extractSelectionFromNode(node: AccessibilityNodeInfo?): String? {
        if (node == null) return null
        val start = node.textSelectionStart
        val end = node.textSelectionEnd
        val text = node.text?.toString() ?: return null
        if (start >= 0 && end > start && end <= text.length) {
            val sub = text.substring(start, end).trim()
            if (sub.isNotEmpty()) return sub
        }
        return null
    }

    private fun searchSelectionInTree(node: AccessibilityNodeInfo?, depth: Int = 0): String? {
        if (node == null || depth > 14) return null
        val own = extractSelectionFromNode(node)
        if (!own.isNullOrBlank()) return own
        for (i in 0 until node.childCount) {
            val found = searchSelectionInTree(node.getChild(i), depth + 1)
            if (!found.isNullOrBlank()) return found
        }
        return null
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun captureScreen(onResult: (Bitmap?) -> Unit) {
        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val hwBuffer = screenshot.hardwareBuffer
                        val colorSpace = screenshot.colorSpace
                        val softBitmap = try {
                            val hw = Bitmap.wrapHardwareBuffer(hwBuffer, colorSpace)
                            val copy = hw?.copy(Bitmap.Config.ARGB_8888, false)
                            hw?.recycle()
                            copy
                        } catch (_: Exception) {
                            null
                        } finally {
                            hwBuffer.close()
                        }
                        onResult(softBitmap)
                    }

                    override fun onFailure(errorCode: Int) {
                        onResult(null)
                    }
                },
            )
        } catch (_: Exception) {
            onResult(null)
        }
    }

    companion object {
        @Volatile
        var instance: EaTranslateAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()
    }
}
