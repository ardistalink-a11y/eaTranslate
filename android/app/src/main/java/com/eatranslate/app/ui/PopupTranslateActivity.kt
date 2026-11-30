package com.eatranslate.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eatranslate.app.EaTranslateApplication
import com.eatranslate.app.MainActivity
import com.eatranslate.app.core.GeminiClient
import com.eatranslate.app.data.AppConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Translucent floating popup card launched from:
 * - Android native text selection menu (ACTION_PROCESS_TEXT -> "eaTranslate")
 * - Android Share menu (ACTION_SEND)
 * - Floating Bubble / Accessibility Nav Button when text is highlighted
 * - Full-Screen Summary Card mode
 */
class PopupTranslateActivity : ComponentActivity() {

    private val incomingSource = mutableStateOf("")
    private val preTranslatedText = mutableStateOf<String?>(null)
    private val preElapsedSec = mutableStateOf(0.0)
    private val requestVersion = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        extractIntent(intent)

        setContent {
            val app = EaTranslateApplication.instance
            val cfg by app.configRepo.config.collectAsState()

            EaTranslateTheme(themeMode = cfg.themeMode) {
                FloatingPopupScreen(
                    sourceText = incomingSource.value,
                    preTranslated = preTranslatedText.value,
                    preElapsed = preElapsedSec.value,
                    versionKey = requestVersion.intValue,
                    cfg = cfg,
                    onOpenSettings = {
                        val i = Intent(this, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        }
                        startActivity(i)
                        finish()
                    },
                    onDismiss = { finish() },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractIntent(intent)
    }

    private fun extractIntent(intent: Intent?) {
        if (intent == null) return
        val preTr = intent.getStringExtra(EXTRA_PRE_TRANSLATED)
        val text = when (intent.action) {
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            else -> intent.getStringExtra(EXTRA_SOURCE_TEXT)
        }?.trim().orEmpty()

        incomingSource.value = text
        preTranslatedText.value = preTr
        preElapsedSec.value = intent.getDoubleExtra(EXTRA_ELAPSED_SEC, 0.0)
        requestVersion.intValue++
    }

    companion object {
        private const val EXTRA_SOURCE_TEXT = "extra_source_text"
        private const val EXTRA_PRE_TRANSLATED = "extra_pre_translated"
        private const val EXTRA_ELAPSED_SEC = "extra_elapsed_sec"

        fun launch(context: Context, sourceText: String) {
            val intent = Intent(context, PopupTranslateActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(EXTRA_SOURCE_TEXT, sourceText)
            }
            context.startActivity(intent)
        }

        fun launchPreTranslated(
            context: Context,
            sourceText: String,
            translatedText: String,
            elapsedSec: Double,
        ) {
            val intent = Intent(context, PopupTranslateActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(EXTRA_SOURCE_TEXT, sourceText)
                putExtra(EXTRA_PRE_TRANSLATED, translatedText)
                putExtra(EXTRA_ELAPSED_SEC, elapsedSec)
            }
            context.startActivity(intent)
        }
    }
}

@Composable
private fun FloatingPopupScreen(
    sourceText: String,
    preTranslated: String?,
    preElapsed: Double,
    versionKey: Int,
    cfg: AppConfig,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val app = EaTranslateApplication.instance

    var pinned by remember { mutableStateOf(false) }
    var showOriginal by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }

    var selectedLangOverride by remember(versionKey) { mutableStateOf<String?>(null) }
    var selectedStyle by remember(versionKey) { mutableStateOf(cfg.style) }

    var output by remember(versionKey) { mutableStateOf(preTranslated ?: "Translating...") }
    var statusText by remember(versionKey) {
        mutableStateOf(
            if (preTranslated != null) String.format("Done · %.2fs", preElapsed) else "Connecting to Gemini..."
        )
    }
    var isError by remember(versionKey) { mutableStateOf(false) }
    var retranslateTick by remember(versionKey) { mutableIntStateOf(0) }

    var langMenuOpen by remember { mutableStateOf(false) }
    var styleMenuOpen by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1500)
            copied = false
        }
    }

    LaunchedEffect(versionKey, retranslateTick) {
        if (retranslateTick == 0 && preTranslated != null) {
            output = preTranslated
            statusText = String.format("Done · %.2fs", preElapsed)
            isError = false
            return@LaunchedEffect
        }

        if (sourceText.isBlank()) {
            output = "No text selected."
            statusText = "Close"
            isError = false
            return@LaunchedEffect
        }

        if (cfg.effectiveApiKey.isBlank()) {
            output = "Gemini API key is not configured yet.\nTap Settings below to add your free Gemini API key."
            statusText = "API key required"
            isError = true
            return@LaunchedEffect
        }

        val payload = sourceText.take(AppConfig.MAX_CHARS)
        val allowAutoSwap = cfg.autoSwap && selectedLangOverride == null
        val cached = app.geminiClient.getCached(
            text = payload,
            cfg = cfg,
            targetOverride = selectedLangOverride,
            styleOverride = selectedStyle,
            allowAutoSwap = allowAutoSwap,
        )
        if (cached != null) {
            output = cached
            statusText = "Instant (cached)"
            isError = false
            return@LaunchedEffect
        }

        output = "Translating..."
        statusText = "Connecting to Gemini..."
        isError = false
        val t0 = System.nanoTime()
        val acc = StringBuilder()

        try {
            app.geminiClient.streamTranslate(
                text = payload,
                cfg = cfg,
                targetOverride = selectedLangOverride,
                styleOverride = selectedStyle,
                allowAutoSwap = allowAutoSwap,
            ).collect { chunk ->
                acc.append(chunk)
                output = acc.toString()
            }
            val elapsed = (System.nanoTime() - t0) / 1_000_000_000.0
            val finalStr = acc.toString().trim()
            if (finalStr.isEmpty()) {
                output = "(No output)"
                statusText = "Done"
            } else {
                output = finalStr
                statusText = String.format("Done · %.2fs", elapsed)
                val langLabel = if (allowAutoSwap && !cfg.secondaryLanguage.equals(cfg.targetLanguage, true)) {
                    "${cfg.targetLanguage} ↔ ${cfg.secondaryLanguage}"
                } else {
                    selectedLangOverride ?: cfg.targetLanguage
                }
                withContext(Dispatchers.IO) {
                    app.historyStore.add(
                        source = payload,
                        translation = finalStr,
                        targetLanguage = langLabel,
                        style = selectedStyle,
                        model = cfg.model,
                    )
                }
            }
        } catch (e: Exception) {
            output = "Translation failed:\n${GeminiClient.friendlyError(e)}"
            statusText = "Error"
            isError = true
        }
    }

    val effectiveLangDisplay = when {
        selectedLangOverride != null -> selectedLangOverride!!
        cfg.autoSwap && !cfg.secondaryLanguage.equals(cfg.targetLanguage, true) ->
            "${AppConfig.shortLangCode(cfg.targetLanguage)} ↔ ${AppConfig.shortLangCode(cfg.secondaryLanguage)}"
        else -> cfg.targetLanguage
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                if (!pinned) onDismiss()
            }
            .imePadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 24.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { /* consume click inside card */ },
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            shadowElevation = 12.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = AppConfig.APP_NAME,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.weight(1f))

                    // Quick Language Switcher
                    Box {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.clickable { langMenuOpen = true },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = effectiveLangDisplay,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Icon(
                                    Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "Language",
                                    modifier = Modifier.size(15.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        DropdownMenu(
                            expanded = langMenuOpen,
                            onDismissRequest = { langMenuOpen = false },
                        ) {
                            AppConfig.LANGUAGES.forEach { lang ->
                                DropdownMenuItem(
                                    text = { Text(lang, fontSize = 13.sp) },
                                    onClick = {
                                        langMenuOpen = false
                                        selectedLangOverride = lang
                                        retranslateTick++
                                    },
                                )
                            }
                        }
                    }

                    Spacer(Modifier.width(6.dp))

                    // Quick Style Switcher
                    Box {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.clickable { styleMenuOpen = true },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = AppConfig.styleByKey(selectedStyle).label,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Icon(
                                    Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "Style",
                                    modifier = Modifier.size(15.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        DropdownMenu(
                            expanded = styleMenuOpen,
                            onDismissRequest = { styleMenuOpen = false },
                        ) {
                            AppConfig.STYLES.forEach { st ->
                                DropdownMenuItem(
                                    text = { Text(st.label, fontSize = 13.sp) },
                                    onClick = {
                                        styleMenuOpen = false
                                        selectedStyle = st.key
                                        retranslateTick++
                                    },
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = { pinned = !pinned },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            Icons.Rounded.PushPin,
                            contentDescription = "Pin",
                            modifier = Modifier.size(16.dp),
                            tint = if (pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Close",
                            modifier = Modifier.size(17.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                // Truncation notice
                if (sourceText.length > AppConfig.MAX_CHARS) {
                    Text(
                        text = "Text truncated — translating first ${AppConfig.MAX_CHARS} characters.",
                        fontSize = 11.sp,
                        color = Color(0xFFF59E0B),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0x22F59E0B))
                            .padding(horizontal = 14.dp, vertical = 5.dp),
                    )
                }

                // Translation output (selectable + scrollable)
                SelectionContainer {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 68.dp, max = 300.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Text(
                            text = output,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                            lineHeight = 22.sp,
                        )
                    }
                }

                // Collapsible Original Text section
                if (showOriginal && sourceText.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .heightIn(max = 110.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(10.dp),
                        ) {
                            Text(
                                text = "Original Text",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = sourceText,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                }

                // Bottom Action Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (cfg.effectiveApiKey.isBlank()) {
                        Button(
                            onClick = onOpenSettings,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text("Open Settings", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Button(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("eaTranslate", output))
                                copied = true
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (copied) Color(0xFF16A34A) else MaterialTheme.colorScheme.primary,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Icon(
                                Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (copied) "Copied ✓" else "Copy",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    if (sourceText.isNotBlank()) {
                        TextButton(
                            onClick = { showOriginal = !showOriginal },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = if (showOriginal) "Hide original" else "Original",
                                fontSize = 12.sp,
                            )
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    Text(
                        text = statusText,
                        fontSize = 11.sp,
                        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
