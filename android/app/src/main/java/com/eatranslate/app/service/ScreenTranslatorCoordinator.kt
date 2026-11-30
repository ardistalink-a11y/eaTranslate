package com.eatranslate.app.service

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import com.eatranslate.app.EaTranslateApplication
import com.eatranslate.app.MainActivity
import com.eatranslate.app.core.GeminiClient
import com.eatranslate.app.ui.PopupTranslateActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Coordinates Smart Translate (Selected Text Popup vs Full-Screen OCR Overlay)
 * triggered from Floating Bubble, Accessibility Nav Button, Assist Gesture, or Quick Tile.
 */
object ScreenTranslatorCoordinator {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeJob: Job? = null

    /**
     * Smart trigger:
     * 1. If a translation overlay is already visible -> dismiss it cleanly.
     * 2. If highlighted text is detected -> open Floating Popup for that text.
     * 3. Otherwise -> capture & translate the entire screen!
     */
    fun triggerSmartTranslate(context: Context, forceFullScreen: Boolean = false) {
        if (ScreenOverlayManager.isOverlayShowing()) {
            ScreenOverlayManager.dismissOverlay()
            return
        }

        val app = EaTranslateApplication.instance
        val cfg = app.configRepo.current
        if (cfg.effectiveApiKey.isBlank()) {
            showToast(context, "Please enter your Gemini API key in eaTranslate Settings first.")
            openMainApp(context)
            return
        }

        val accService = EaTranslateAccessibilityService.instance

        // Mode B: Check if user currently highlighted text in another app
        if (!forceFullScreen && accService != null) {
            val selected = accService.getSelectedText()
            if (!selected.isNullOrBlank()) {
                PopupTranslateActivity.launch(context, selected)
                return
            }
        }

        // Mode A: Full-Screen Translation
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (accService == null) {
                showToast(
                    context,
                    "Enable eaTranslate Accessibility Service in Settings for 1-tap full-screen translation.",
                )
                openMainApp(context)
                return
            }
            activeJob?.cancel()
            activeJob = scope.launch {
                OverlayBubbleService.setHiddenForCapture(true)
                delay(100)
                accService.captureScreen { bitmap ->
                    OverlayBubbleService.setHiddenForCapture(false)
                    if (bitmap == null) {
                        showToast(context, "Could not capture screen (protected screen or permission denied).")
                        return@captureScreen
                    }
                    processCapturedBitmap(
                        context = accService,
                        bitmap = bitmap,
                        useAccessibilityLayer = true,
                    )
                }
            }
        } else {
            // Android 10 (API 29) fallback using MediaProjection
            if (!Settings.canDrawOverlays(context)) {
                showToast(context, "Enable 'Display over other apps' permission in Settings.")
                openMainApp(context)
                return
            }
            ScreenCapturePermissionActivity.launch(context)
        }
    }

    fun processCapturedBitmap(
        context: Context,
        bitmap: Bitmap,
        useAccessibilityLayer: Boolean,
    ) {
        activeJob?.cancel()
        activeJob = scope.launch {
            val app = EaTranslateApplication.instance
            val cfg = app.configRepo.current
            val t0 = System.nanoTime()

            ScreenOverlayManager.showLoading(context, useAccessibilityLayer, "Scanning screen text...")
            try {
                val ocrBlocks = app.ocrEngine.recognize(bitmap, cfg.ocrScript, context)
                bitmap.recycle()

                if (ocrBlocks.isEmpty()) {
                    ScreenOverlayManager.dismissLoading()
                    showToast(context, "No readable text found on screen.")
                    return@launch
                }

                ScreenOverlayManager.showLoading(
                    context,
                    useAccessibilityLayer,
                    "Translating ${ocrBlocks.size} text blocks...",
                )

                val batchInput = ocrBlocks.map { it.id to it.text }
                val translatedMap = app.geminiClient.translateBlocksBatch(batchInput, cfg)

                val merged = ocrBlocks.map { block ->
                    block.copy(translated = translatedMap[block.id].orEmpty())
                }.filter { it.translated.isNotBlank() }

                val elapsed = (System.nanoTime() - t0) / 1_000_000_000.0

                if (merged.isEmpty()) {
                    ScreenOverlayManager.dismissLoading()
                    showToast(context, "No translation returned.")
                    return@launch
                }

                // Save concise record to local History
                val srcSummary = merged.joinToString("\n") { it.text }.take(1500)
                val trSummary = merged.joinToString("\n") { it.translated }.take(2500)
                withContext(Dispatchers.IO) {
                    app.historyStore.add(
                        source = srcSummary,
                        translation = trSummary,
                        targetLanguage = cfg.targetLanguage,
                        style = cfg.style,
                        model = cfg.model,
                    )
                }

                if (cfg.fullScreenMode == "card") {
                    ScreenOverlayManager.dismissLoading()
                    PopupTranslateActivity.launchPreTranslated(
                        context = context,
                        sourceText = srcSummary,
                        translatedText = trSummary,
                        elapsedSec = elapsed,
                    )
                } else {
                    ScreenOverlayManager.showTranslatedOverlay(
                        context = context,
                        blocks = merged,
                        elapsedSec = elapsed,
                        useAccessibilityLayer = useAccessibilityLayer,
                    )
                }
            } catch (e: Exception) {
                try {
                    if (!bitmap.isRecycled) bitmap.recycle()
                } catch (_: Exception) {
                }
                ScreenOverlayManager.dismissLoading()
                showToast(context, GeminiClient.friendlyError(e))
            }
        }
    }

    private fun openMainApp(context: Context) {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        context.startActivity(intent)
    }

    private fun showToast(context: Context, message: String) {
        mainHandler.post {
            Toast.makeText(context.applicationContext, message, Toast.LENGTH_LONG).show()
        }
    }
}
