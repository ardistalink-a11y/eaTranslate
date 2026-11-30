package com.eatranslate.app.core

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class OcrBlock(
    val id: Int,
    val text: String,
    val bounds: Rect,
    val bgColor: Int,
    val textColor: Int,
    val translated: String = "",
)

/**
 * Multi-script On-Device OCR powered by Google ML Kit (Latin + Japanese + Korean + Chinese).
 * Runs 100% locally on the phone with zero API cost and pixel-accurate bounding boxes.
 */
class OcrEngine {

    private val latinRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }
    private val japaneseRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }
    private val koreanRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    }
    private val chineseRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    suspend fun recognize(bitmap: Bitmap, scriptMode: String): List<OcrBlock> = withContext(Dispatchers.Default) {
        val image = InputImage.fromBitmap(bitmap, 0)
        val rawCandidates: List<Pair<String, Rect>> = when (scriptMode) {
            "latin" -> runSingle(latinRecognizer, image)
            "japanese" -> runSingle(japaneseRecognizer, image)
            "korean" -> runSingle(koreanRecognizer, image)
            "chinese" -> runSingle(chineseRecognizer, image)
            else -> runAllMerged(image)
        }

        // Filter out tiny status-bar noise / empty strings, sort top-to-bottom
        val minY = (bitmap.height * 0.03f).toInt() // skip top system status bar
        val filtered = rawCandidates
            .map { (txt, rect) -> txt.replace(Regex("\\s+"), " ").trim() to rect }
            .filter { (txt, rect) ->
                txt.length >= 2 &&
                    rect.width() >= 20 &&
                    rect.height() >= 14 &&
                    rect.bottom > minY &&
                    !txt.matches(Regex("^[\\d:.,/%\\-+]+$"))
            }
            .sortedWith(compareBy<Pair<String, Rect>> { it.second.top / 40 }.thenBy { it.second.left })
            .take(45) // keep overlay crisp & fast

        filtered.mapIndexed { idx, (txt, rect) ->
            val bg = sampleBackgroundColor(bitmap, rect)
            val fg = contrastingTextColor(bg)
            OcrBlock(
                id = idx,
                text = txt,
                bounds = rect,
                bgColor = bg,
                textColor = fg,
            )
        }
    }

    private suspend fun runSingle(recognizer: TextRecognizer, image: InputImage): List<Pair<String, Rect>> {
        val textResult = recognizer.process(image).awaitTask()
        return textResult.textBlocks.mapNotNull { block ->
            val rect = block.boundingBox ?: return@mapNotNull null
            val t = block.text.trim()
            if (t.isEmpty()) null else t to rect
        }
    }

    /**
     * Runs Latin + Japanese + Korean + Chinese recognizers in parallel and deduplicates
     * overlapping boxes, preferring the recognizer whose script matches the detected characters.
     */
    private suspend fun runAllMerged(image: InputImage): List<Pair<String, Rect>> = coroutineScope {
        val tasks = listOf(
            async { "latin" to runSingle(latinRecognizer, image) },
            async { "japanese" to runSingle(japaneseRecognizer, image) },
            async { "korean" to runSingle(koreanRecognizer, image) },
            async { "chinese" to runSingle(chineseRecognizer, image) },
        )
        val allResults = tasks.awaitAll()

        data class ScoredBox(val text: String, val rect: Rect, val score: Int)
        val scored = mutableListOf<ScoredBox>()

        for ((script, boxes) in allResults) {
            for ((txt, rect) in boxes) {
                val s = scoreScriptMatch(script, txt)
                scored.add(ScoredBox(txt, rect, s))
            }
        }

        // Sort highest confidence script match first, then non-maximum suppression by IoU
        val accepted = mutableListOf<ScoredBox>()
        for (cand in scored.sortedByDescending { it.score }) {
            val overlaps = accepted.any { existing -> overlapRatio(existing.rect, cand.rect) > 0.45f }
            if (!overlaps) {
                accepted.add(cand)
            }
        }
        accepted.map { it.text to it.rect }
    }

    private fun scoreScriptMatch(script: String, text: String): Int {
        var hiraganaKatakana = 0
        var hangul = 0
        var han = 0
        var latin = 0
        for (ch in text) {
            val code = ch.code
            when {
                code in 0x3040..0x30FF -> hiraganaKatakana++
                code in 0xAC00..0xD7AF || code in 0x1100..0x11FF -> hangul++
                code in 0x4E00..0x9FFF -> han++
                ch in 'A'..'Z' || ch in 'a'..'z' -> latin++
            }
        }
        return when (script) {
            "japanese" -> hiraganaKatakana * 6 + han * 3 + latin
            "korean" -> hangul * 6 + latin
            "chinese" -> han * 4 + latin - hiraganaKatakana * 4
            else -> latin * 3 + text.length
        }
    }

    private fun overlapRatio(a: Rect, b: Rect): Float {
        val interL = maxOf(a.left, b.left)
        val interT = maxOf(a.top, b.top)
        val interR = minOf(a.right, b.right)
        val interB = minOf(a.bottom, b.bottom)
        if (interR <= interL || interB <= interT) return 0f
        val interArea = (interR - interL).toFloat() * (interB - interT).toFloat()
        val minArea = minOf(
            (a.width() * a.height()).coerceAtLeast(1),
            (b.width() * b.height()).coerceAtLeast(1),
        ).toFloat()
        return interArea / minArea
    }

    private fun sampleBackgroundColor(bitmap: Bitmap, rect: Rect): Int {
        val w = bitmap.width
        val h = bitmap.height
        val pad = 4
        val points = listOf(
            (rect.left - pad).coerceIn(0, w - 1) to (rect.top - pad).coerceIn(0, h - 1),
            (rect.right + pad).coerceIn(0, w - 1) to (rect.top - pad).coerceIn(0, h - 1),
            (rect.left - pad).coerceIn(0, w - 1) to (rect.bottom + pad).coerceIn(0, h - 1),
            (rect.right + pad).coerceIn(0, w - 1) to (rect.bottom + pad).coerceIn(0, h - 1),
            ((rect.left + rect.right) / 2).coerceIn(0, w - 1) to (rect.top - pad).coerceIn(0, h - 1),
            ((rect.left + rect.right) / 2).coerceIn(0, w - 1) to (rect.bottom + pad).coerceIn(0, h - 1),
        )
        var rSum = 0
        var gSum = 0
        var bSum = 0
        for ((x, y) in points) {
            val px = bitmap.getPixel(x, y)
            rSum += Color.red(px)
            gSum += Color.green(px)
            bSum += Color.blue(px)
        }
        val n = points.size
        return Color.argb(242, rSum / n, gSum / n, bSum / n)
    }

    private fun contrastingTextColor(bgColor: Int): Int {
        val r = Color.red(bgColor) / 255.0
        val g = Color.green(bgColor) / 255.0
        val b = Color.blue(bgColor) / 255.0
        val luminance = 0.299 * r + 0.587 * g + 0.114 * b
        return if (luminance > 0.55) Color.parseColor("#111827") else Color.parseColor("#F8FAFC")
    }

    private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { exc ->
            if (cont.isActive) cont.resumeWithException(exc)
        }
    }
}
