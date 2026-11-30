package com.eatranslate.app.core

import android.content.Context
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
import kotlin.math.abs

data class OcrBlock(
    val id: Int,
    val text: String,
    val bounds: Rect,
    val bgColor: Int,
    val textColor: Int,
    val translated: String = "",
    val bitmapWidth: Int = 0,
    val bitmapHeight: Int = 0,
)

/**
 * Multi-script On-Device OCR powered by Google ML Kit (Latin + Japanese + Korean + Chinese).
 * Features:
 * - Excludes Android status bar & navigation bar noise
 * - Skips UUIDs, license keys, hashes, URLs, and numeric-only strings
 * - Merges fragmented lines in the same paragraph/column
 * - Samples median perimeter color for seamless opaque in-place overlays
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

    private val uuidRegex = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    private val urlOrEmailRegex = Regex("^(https?://\\S+|www\\.\\S+|\\S+@\\S+\\.\\S+)$")
    private val nonWordNoiseRegex = Regex("^[\\d\\s:.,/%\\-+•·→←|\\[\\]()<>#@*_~]+$")
    private val codeTokenRegex = Regex("^[A-Za-z0-9_-]{16,}$")

    suspend fun recognize(
        bitmap: Bitmap,
        scriptMode: String,
        context: Context? = null,
    ): List<OcrBlock> = withContext(Dispatchers.Default) {
        val image = InputImage.fromBitmap(bitmap, 0)
        val rawCandidates: List<Pair<String, Rect>> = when (scriptMode) {
            "latin" -> runSingle(latinRecognizer, image)
            "japanese" -> runSingle(japaneseRecognizer, image)
            "korean" -> runSingle(koreanRecognizer, image)
            "chinese" -> runSingle(chineseRecognizer, image)
            else -> runAllMerged(image)
        }

        val statusBarPx = getSystemBarHeight(context, "status_bar_height")
            .coerceAtLeast((bitmap.height * 0.048f).toInt())
        val navBarPx = getSystemBarHeight(context, "navigation_bar_height")
            .coerceAtLeast((bitmap.height * 0.035f).toInt())
        val minY = statusBarPx + 8
        val maxY = bitmap.height - navBarPx - 6

        val cleaned = rawCandidates
            .map { (txt, rect) ->
                val normalized = txt
                    .replace(Regex("\\s*\\n\\s*"), " ")
                    .replace(Regex("\\s{2,}"), " ")
                    .trim()
                normalized to Rect(rect)
            }
            .filter { (txt, rect) ->
                txt.length >= 2 &&
                    rect.width() >= 22 &&
                    rect.height() >= 14 &&
                    rect.top >= minY &&
                    rect.bottom <= maxY &&
                    !shouldSkipText(txt)
            }
            .sortedWith(compareBy<Pair<String, Rect>> { it.second.top }.thenBy { it.second.left })

        // Merge fragmented lines that belong to the same paragraph & background
        val merged = mergeParagraphBlocks(cleaned, bitmap)
            .sortedWith(compareBy<Triple<String, Rect, Int>> { it.second.top }.thenBy { it.second.left })
            .take(40)

        merged.mapIndexed { idx, (txt, rect, bg) ->
            OcrBlock(
                id = idx,
                text = txt,
                bounds = rect,
                bgColor = bg,
                textColor = contrastingTextColor(bg),
                bitmapWidth = bitmap.width,
                bitmapHeight = bitmap.height,
            )
        }
    }

    private fun shouldSkipText(txt: String): Boolean {
        if (nonWordNoiseRegex.matches(txt)) return true
        if (uuidRegex.matches(txt)) return true
        if (urlOrEmailRegex.matches(txt)) return true
        if (codeTokenRegex.matches(txt)) return true
        // Skip single-letter + number status badges like "H 85", "5G", "4G"
        if (txt.matches(Regex("^[A-Za-z0-9]{1,3}\\s*\\d{1,3}%?$"))) return true
        return false
    }

    private fun mergeParagraphBlocks(
        items: List<Pair<String, Rect>>,
        bitmap: Bitmap,
    ): List<Triple<String, Rect, Int>> {
        if (items.isEmpty()) return emptyList()
        val working = items.map { (txt, rect) ->
            Triple(txt, Rect(rect), sampleMedianBackgroundColor(bitmap, rect))
        }.toMutableList()

        val result = mutableListOf<Triple<String, Rect, Int>>()
        val used = BooleanArray(working.size)

        for (i in working.indices) {
            if (used[i]) continue
            used[i] = true
            var curText = working[i].first
            val curRect = Rect(working[i].second)
            val curBg = working[i].third

            var changed = true
            while (changed) {
                changed = false
                for (j in working.indices) {
                    if (used[j]) continue
                    val (nextText, nextRect, nextBg) = working[j]
                    if (canMerge(curRect, curBg, nextRect, nextBg, bitmap.width)) {
                        curText = "$curText $nextText"
                        curRect.union(nextRect)
                        used[j] = true
                        changed = true
                    }
                }
            }
            result.add(Triple(curText, curRect, curBg))
        }
        return result
    }

    private fun canMerge(a: Rect, bgA: Int, b: Rect, bgB: Int, screenW: Int): Boolean {
        // Must have very similar background color (prevents merging button into body text)
        if (colorDistance(bgA, bgB) > 36) return false

        // Horizontal neighbor on the same line (e.g. broken arrow segment "settings -> usage -> plan")
        val sameRow = abs(a.centerY() - b.centerY()) < minOf(a.height(), b.height()) * 0.65f
        val horizGap = b.left - a.right
        if (sameRow && horizGap in -12..(screenW * 0.08f).toInt()) {
            return true
        }

        // Vertically adjacent lines in the same left-aligned paragraph
        val verticalGap = b.top - a.bottom
        val lineRef = minOf(a.height(), b.height()).coerceIn(22, 80)
        val leftDiff = abs(a.left - b.left)
        val overlapX = minOf(a.right, b.right) - maxOf(a.left, b.left)
        val minW = minOf(a.width(), b.width()).coerceAtLeast(1)

        if (verticalGap in -8..(lineRef * 0.65f).toInt() &&
            leftDiff <= (screenW * 0.06f).toInt() &&
            overlapX > minW * 0.35f
        ) {
            return true
        }
        return false
    }

    private fun colorDistance(c1: Int, c2: Int): Int {
        return abs(Color.red(c1) - Color.red(c2)) +
            abs(Color.green(c1) - Color.green(c2)) +
            abs(Color.blue(c1) - Color.blue(c2))
    }

    private fun getSystemBarHeight(context: Context?, resName: String): Int {
        if (context == null) return 0
        return try {
            val resId = context.resources.getIdentifier(resName, "dimen", "android")
            if (resId > 0) context.resources.getDimensionPixelSize(resId) else 0
        } catch (_: Exception) {
            0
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
                scored.add(ScoredBox(txt, rect, scoreScriptMatch(script, txt)))
            }
        }

        val accepted = mutableListOf<ScoredBox>()
        for (cand in scored.sortedByDescending { it.score }) {
            val overlaps = accepted.any { existing -> overlapRatio(existing.rect, cand.rect) > 0.40f }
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

    /**
     * Uses the MEDIAN of 12 perimeter pixels around the text box so stray text pixels
     * never muddy the sampled surface color (gives clean, opaque native matching).
     */
    private fun sampleMedianBackgroundColor(bitmap: Bitmap, rect: Rect): Int {
        val w = bitmap.width
        val h = bitmap.height
        val pad = 5
        val l = (rect.left - pad).coerceIn(0, w - 1)
        val r = (rect.right + pad).coerceIn(0, w - 1)
        val t = (rect.top - pad).coerceIn(0, h - 1)
        val b = (rect.bottom + pad).coerceIn(0, h - 1)
        val mx = ((rect.left + rect.right) / 2).coerceIn(0, w - 1)
        val my = ((rect.top + rect.bottom) / 2).coerceIn(0, h - 1)
        val qx1 = (rect.left + rect.width() / 4).coerceIn(0, w - 1)
        val qx3 = (rect.left + (rect.width() * 3) / 4).coerceIn(0, w - 1)

        val points = listOf(
            l to t, r to t, l to b, r to b,
            mx to t, mx to b, qx1 to t, qx3 to t,
            qx1 to b, qx3 to b, l to my, r to my,
        )
        val rs = IntArray(points.size)
        val gs = IntArray(points.size)
        val bs = IntArray(points.size)
        for (i in points.indices) {
            val px = bitmap.getPixel(points[i].first, points[i].second)
            rs[i] = Color.red(px)
            gs[i] = Color.green(px)
            bs[i] = Color.blue(px)
        }
        rs.sort()
        gs.sort()
        bs.sort()
        val mid = points.size / 2
        return Color.argb(255, rs[mid], gs[mid], bs[mid])
    }

    private fun contrastingTextColor(bgColor: Int): Int {
        val r = Color.red(bgColor) / 255.0
        val g = Color.green(bgColor) / 255.0
        val b = Color.blue(bgColor) / 255.0
        val luminance = 0.299 * r + 0.587 * g + 0.114 * b
        return if (luminance > 0.55) Color.parseColor("#111827") else Color.parseColor("#F5F7FA")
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
