package com.eatranslate.app

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.eatranslate.app.core.GeminiClient
import com.eatranslate.app.data.AppConfig
import com.eatranslate.app.data.HistoryItem
import com.eatranslate.app.service.EaTranslateAccessibilityService
import com.eatranslate.app.service.OverlayBubbleService
import com.eatranslate.app.ui.EaTranslateTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val app = EaTranslateApplication.instance
            val cfg by app.configRepo.config.collectAsState()
            EaTranslateTheme(themeMode = cfg.themeMode) {
                MainAppScaffold(cfg = cfg)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainAppScaffold(cfg: AppConfig) {
    val context = LocalContext.current
    val app = EaTranslateApplication.instance

    // Open Settings tab first only if neither user key nor built-in key is available
    var selectedTab by remember { mutableIntStateOf(if (cfg.effectiveApiKey.isBlank()) 2 else 0) }
    var showGuideDialog by remember { mutableStateOf(!cfg.onboardingSeen) }

    if (showGuideDialog) {
        FirstLaunchGuideDialog(
            usingBuiltInKey = cfg.hasBuiltInKey,
            onOpenAppInfo = {
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}"),
                )
                context.startActivity(intent)
            },
            onDismiss = {
                showGuideDialog = false
                if (!cfg.onboardingSeen) {
                    app.configRepo.update { it.copy(onboardingSeen = true) }
                }
            },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(AppConfig.APP_NAME, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "v${AppConfig.APP_VERSION}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showGuideDialog = true }) {
                        Icon(
                            Icons.Rounded.Info,
                            contentDescription = "Setup Guide",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Rounded.Translate, contentDescription = "Translate") },
                    label = { Text("Translate") },
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Rounded.History, contentDescription = "History") },
                    label = { Text("History") },
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = "Settings") },
                    label = { Text("Settings") },
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when (selectedTab) {
                0 -> QuickTranslateTab(cfg = cfg, onGoSettings = { selectedTab = 2 })
                1 -> HistoryTab()
                else -> SettingsTab(cfg = cfg)
            }
        }
    }
}

@Composable
private fun FirstLaunchGuideDialog(
    usingBuiltInKey: Boolean,
    onOpenAppInfo: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Welcome to ${AppConfig.APP_NAME}",
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (usingBuiltInKey) {
                    Surface(
                        color = Color(0x2222C55E),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "✓ Ready to use immediately — no API key needed! (You can also add your own Gemini key in Settings anytime.)",
                            fontSize = 12.sp,
                            color = Color(0xFF22C55E),
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                Text(
                    text = "1. Translate Selected Text (No setup needed)",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                )
                Text(
                    text = "Highlight any sentence in any app, then tap \"eaTranslate\" in the Copy / Share menu.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Text(
                    text = "2. Translate Full Screen & Floating Bubble",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                )
                Text(
                    text = "Go to Settings → turn on Floating Bubble and Accessibility Service.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = "Android 13–15: Seeing \"Restricted setting\" / \"Access denied\"?",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Android blocks Overlay & Accessibility by default for apps installed outside Google Play:\n" +
                                "• First, tap Enable once in Settings so Android unlocks the menu.\n" +
                                "• Tap \"Open App Info\" below (or Phone Settings → Apps → eaTranslate).\n" +
                                "• Tap ⋮ (top-right corner) → \"Allow restricted settings\".\n" +
                                "• Return to eaTranslate and turn both switches ON!",
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onOpenAppInfo) {
                Text("Open App Info", fontSize = 12.sp)
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("Got It", fontWeight = FontWeight.Bold)
            }
        },
    )
}

@Composable
private fun QuickTranslateTab(cfg: AppConfig, onGoSettings: () -> Unit) {
    val context = LocalContext.current
    val app = EaTranslateApplication.instance
    val scope = rememberCoroutineScope()

    var inputText by remember { mutableStateOf("") }
    var outputText by remember { mutableStateOf("") }
    var statusText by remember { mutableStateOf("") }
    var isError by remember { mutableStateOf(false) }
    var translating by remember { mutableStateOf(false) }

    var targetOverride by remember { mutableStateOf<String?>(null) }
    var styleKey by remember { mutableStateOf(cfg.style) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (cfg.effectiveApiKey.isBlank()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Add your free Gemini API key in Settings to start translating.",
                        modifier = Modifier.weight(1f),
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    TextButton(onClick = onGoSettings) {
                        Text("Settings", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Target language & style selectors
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val langLabel = targetOverride ?: if (cfg.autoSwap) {
                "Auto (${AppConfig.shortLangCode(cfg.targetLanguage)} ↔ ${AppConfig.shortLangCode(cfg.secondaryLanguage)})"
            } else {
                cfg.targetLanguage
            }
            CompactDropdown(
                label = "Target",
                selectedText = langLabel,
                options = listOf("Default") + AppConfig.LANGUAGES,
                onSelect = { picked ->
                    targetOverride = if (picked == "Default") null else picked
                },
                modifier = Modifier.weight(1.3f),
            )
            CompactDropdown(
                label = "Style",
                selectedText = AppConfig.styleByKey(styleKey).label,
                options = AppConfig.STYLES.map { it.label },
                onSelect = { picked ->
                    styleKey = AppConfig.STYLES.firstOrNull { it.label == picked }?.key ?: "natural"
                },
                modifier = Modifier.weight(1f),
            )
        }

        OutlinedTextField(
            value = inputText,
            onValueChange = { inputText = it },
            placeholder = { Text("Type or paste text to translate...") },
            minLines = 4,
            maxLines = 8,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = {
                    val trimmed = inputText.trim()
                    if (trimmed.isEmpty()) return@Button
                    if (cfg.effectiveApiKey.isBlank()) {
                        onGoSettings()
                        return@Button
                    }
                    scope.launch {
                        translating = true
                        isError = false
                        outputText = ""
                        statusText = "Translating..."
                        val t0 = System.nanoTime()
                        val acc = StringBuilder()
                        try {
                            app.geminiClient.streamTranslate(
                                text = trimmed,
                                cfg = cfg,
                                targetOverride = targetOverride,
                                styleOverride = styleKey,
                            ).collect { piece ->
                                acc.append(piece)
                                outputText = acc.toString()
                            }
                            val dt = (System.nanoTime() - t0) / 1_000_000_000.0
                            statusText = String.format("Done · %.2fs", dt)
                            val finalOut = acc.toString().trim()
                            if (finalOut.isNotEmpty()) {
                                withContext(Dispatchers.IO) {
                                    app.historyStore.add(
                                        source = trimmed,
                                        translation = finalOut,
                                        targetLanguage = targetOverride ?: cfg.targetLanguage,
                                        style = styleKey,
                                        model = cfg.model,
                                    )
                                }
                            }
                        } catch (e: Exception) {
                            isError = true
                            outputText = GeminiClient.friendlyError(e)
                            statusText = "Failed"
                        } finally {
                            translating = false
                        }
                    }
                },
                enabled = !translating && inputText.isNotBlank(),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(if (translating) "Translating..." else "Translate", fontWeight = FontWeight.Bold)
            }

            OutlinedButton(
                onClick = {
                    inputText = ""
                    outputText = ""
                    statusText = ""
                    isError = false
                },
                shape = RoundedCornerShape(10.dp),
            ) {
                Text("Clear")
            }
        }

        if (outputText.isNotEmpty() || statusText.isNotEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = statusText.ifBlank { "Translation" },
                            fontSize = 11.sp,
                            color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        if (outputText.isNotBlank() && !isError) {
                            IconButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("eaTranslate", outputText))
                                    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.ContentCopy,
                                    contentDescription = "Copy",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    SelectionContainer {
                        Text(
                            text = outputText,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryTab() {
    val context = LocalContext.current
    val app = EaTranslateApplication.instance
    val allItems by app.historyStore.items.collectAsState()
    var query by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }

    val filtered = remember(allItems, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) allItems
        else allItems.filter {
            it.source.lowercase().contains(q) ||
                it.translation.lowercase().contains(q) ||
                it.targetLanguage.lowercase().contains(q)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search history...", fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = {
                    if (!confirmClear) {
                        confirmClear = true
                    } else {
                        confirmClear = false
                        app.historyStore.clear()
                    }
                },
            ) {
                Text(
                    text = if (confirmClear) "Confirm?" else "Clear All",
                    color = if (confirmClear) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "No translation history yet.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                items(filtered, key = { it.id }) { item ->
                    HistoryCard(
                        item = item,
                        onCopy = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("eaTranslate", item.translation))
                            Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                        },
                        onDelete = { app.historyStore.delete(item.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryCard(
    item: HistoryItem,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${item.targetLanguage} · ${AppConfig.styleByKey(item.style).label} · ${item.timestamp}",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = onCopy, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy", modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Delete", modifier = Modifier.size(16.dp))
                }
            }
            Text(
                text = item.source,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = item.translation,
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsTab(cfg: AppConfig) {
    val context = LocalContext.current
    val app = EaTranslateApplication.instance
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    val accessibilityActive by EaTranslateAccessibilityService.isConnected.collectAsState()
    val bubbleRunning by OverlayBubbleService.isRunning.collectAsState()
    var hasOverlayPerm by remember { mutableStateOf(Settings.canDrawOverlays(context)) }

    // Re-check Overlay permission when returning from Android System Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlayPerm = Settings.canDrawOverlays(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* continue regardless */ }

    var apiKey by remember(cfg.apiKey) { mutableStateOf(cfg.apiKey) }
    var showKey by remember { mutableStateOf(false) }
    var model by remember(cfg.model) { mutableStateOf(cfg.model) }
    var availableModels by remember { mutableStateOf(AppConfig.MODEL_PRESETS) }
    var apiStatus by remember { mutableStateOf("") }
    var apiStatusError by remember { mutableStateOf(false) }
    var busyApi by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // ------------------------------------------------------------------
        // 1. Triggers & Permissions
        // ------------------------------------------------------------------
        SectionCard(title = "Triggers & Permissions") {
            // Floating Bubble Switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Floating Bubble (T)", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(
                        text = if (hasOverlayPerm) {
                            "Tap 1x: translate selected text or full screen. Long-press: menu."
                        } else {
                            "Requires 'Display over other apps' permission. Toggle on to grant."
                        },
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = bubbleRunning,
                    onCheckedChange = { enable ->
                        if (enable) {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                                != PackageManager.PERMISSION_GRANTED
                            ) {
                                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            if (!Settings.canDrawOverlays(context)) {
                                Toast.makeText(
                                    context,
                                    "Allow 'Display over other apps' for eaTranslate. If blocked, use Open App Info below.",
                                    Toast.LENGTH_LONG,
                                ).show()
                                try {
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            Uri.parse("package:${context.packageName}"),
                                        )
                                    )
                                } catch (_: Exception) {
                                    context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
                                }
                            } else {
                                app.configRepo.update { it.copy(bubbleEnabled = true) }
                                OverlayBubbleService.start(context)
                            }
                        } else {
                            app.configRepo.update { it.copy(bubbleEnabled = false) }
                            OverlayBubbleService.stop(context)
                        }
                    },
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outline)

            // Accessibility Service & Navigation Bar Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Screen Translate & Nav Button", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        if (accessibilityActive) {
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = "Active",
                                tint = Color(0xFF22C55E),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    Text(
                        text = if (accessibilityActive) {
                            "Active — 1-tap full-screen capture & nav-bar shortcut ready."
                        } else {
                            "Enable eaTranslate in Accessibility Settings for 1-tap full-screen translate."
                        },
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(
                    onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(if (accessibilityActive) "Manage" else "Enable", fontSize = 12.sp)
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outline)

            // Digital Assistant / Navigation Bar Long-Press Home trigger
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Assist / Nav Bar Gesture", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(
                        text = "Optional: set eaTranslate as Digital Assistant to translate on long-press Home.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(
                    onClick = {
                        try {
                            context.startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
                        } catch (_: Exception) {
                            context.startActivity(Intent(Settings.ACTION_SETTINGS))
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text("Open", fontSize = 12.sp)
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outline)

            // Android 13-15 Restricted Settings helper (shown when Overlay or Accessibility is not yet active)
            if (!hasOverlayPerm || !accessibilityActive) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "Seeing \"Restricted setting\" / \"Access denied\"? (Android 13–15)",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Android blocks Overlay & Accessibility by default for apps installed outside Google Play:\n" +
                                "1. First try tapping Enable above once so Android unlocks the option.\n" +
                                "2. Tap \"Open App Info\" below → tap ⋮ (top-right) → \"Allow restricted settings\".\n" +
                                "3. Come back here and turn on Floating Bubble & Accessibility.",
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                val intent = Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:${context.packageName}"),
                                )
                                context.startActivity(intent)
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text("Open App Info", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            // Built-in Text Selection Menu note
            Text(
                text = "✓ Text Selection Popup needs NO extra permissions: highlight any sentence in any app and tap \"eaTranslate\" in the Copy/Share toolbar.",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        // ------------------------------------------------------------------
        // 2. Gemini API
        // ------------------------------------------------------------------
        SectionCard(
            title = if (cfg.hasBuiltInKey) "Gemini API (Built-in Ready · Optional BYOK)" else "Gemini API (Bring Your Own Key)",
        ) {
            if (cfg.usingBuiltInKey) {
                Text(
                    text = "✓ Using built-in shared API key — ready to use! Enter your own key below only if you want a private quota.",
                    fontSize = 11.5.sp,
                    color = Color(0xFF22C55E),
                )
                Spacer(Modifier.height(8.dp))
            }

            OutlinedTextField(
                value = apiKey,
                onValueChange = {
                    apiKey = it
                    app.configRepo.update { c -> c.copy(apiKey = it.trim()) }
                },
                label = { Text(if (cfg.hasBuiltInKey) "Custom Gemini API Key (Optional)" else "Gemini API Key") },
                placeholder = { Text(if (cfg.hasBuiltInKey) "Leave empty to use built-in key" else "AIza...") },
                singleLine = true,
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showKey = !showKey }) {
                        Icon(
                            if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = "Toggle visibility",
                        )
                    }
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CompactDropdown(
                    label = "Model",
                    selectedText = model,
                    options = (listOf(model) + availableModels).distinct(),
                    onSelect = { picked ->
                        model = picked
                        app.configRepo.update { c -> c.copy(model = picked) }
                    },
                    modifier = Modifier.weight(1f),
                )

                OutlinedButton(
                    onClick = {
                        val effectiveKey = apiKey.trim().ifBlank { cfg.effectiveApiKey }
                        if (effectiveKey.isBlank()) {
                            apiStatus = "Enter your Gemini API key first."
                            apiStatusError = true
                            return@OutlinedButton
                        }
                        scope.launch {
                            busyApi = true
                            apiStatus = "Loading available models..."
                            apiStatusError = false
                            try {
                                val loaded = app.geminiClient.listAvailableModels(effectiveKey)
                                if (loaded.isNotEmpty()) {
                                    availableModels = loaded
                                    apiStatus = "✓ Loaded ${loaded.size} active models. Flash-Lite models are fastest."
                                } else {
                                    apiStatus = "No text models found."
                                    apiStatusError = true
                                }
                            } catch (e: Exception) {
                                apiStatus = "✗ ${GeminiClient.friendlyError(e)}"
                                apiStatusError = true
                            } finally {
                                busyApi = false
                            }
                        }
                    },
                    enabled = !busyApi,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh models", modifier = Modifier.size(18.dp))
                }

                Button(
                    onClick = {
                        val testCfg = cfg.copy(apiKey = apiKey.trim(), model = model)
                        if (testCfg.effectiveApiKey.isBlank()) {
                            apiStatus = "Enter your Gemini API key first."
                            apiStatusError = true
                            return@Button
                        }
                        scope.launch {
                            busyApi = true
                            apiStatus = "Testing connection..."
                            apiStatusError = false
                            val t0 = System.nanoTime()
                            val acc = StringBuilder()
                            try {
                                app.geminiClient.streamTranslate(
                                    text = "Hola, ¿cómo estás hoy?",
                                    cfg = testCfg,
                                    allowAutoSwap = false,
                                    useCache = false,
                                ).collect { acc.append(it) }
                                val dt = (System.nanoTime() - t0) / 1_000_000_000.0
                                apiStatus = String.format("✓ Connected (%.2fs): %s", dt, acc.toString().trim().take(60))
                            } catch (e: Exception) {
                                apiStatus = "✗ ${GeminiClient.friendlyError(e)}"
                                apiStatusError = true
                            } finally {
                                busyApi = false
                            }
                        }
                    },
                    enabled = !busyApi,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Text("Test", fontWeight = FontWeight.Bold)
                }
            }

            if (apiStatus.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = apiStatus,
                    fontSize = 12.sp,
                    color = if (apiStatusError) MaterialTheme.colorScheme.error else Color(0xFF22C55E),
                )
            }
        }

        // ------------------------------------------------------------------
        // 3. Language, Style & OCR
        // ------------------------------------------------------------------
        SectionCard(title = "Language, Style & Screen OCR") {
            CompactDropdown(
                label = "Target Language",
                selectedText = cfg.targetLanguage,
                options = AppConfig.LANGUAGES,
                onSelect = { lang -> app.configRepo.update { it.copy(targetLanguage = lang) } },
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Smart 2-Way Auto-Swap", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "If text is already ${cfg.targetLanguage}, translate into secondary language.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = cfg.autoSwap,
                    onCheckedChange = { on -> app.configRepo.update { it.copy(autoSwap = on) } },
                )
            }

            if (cfg.autoSwap) {
                Spacer(Modifier.height(8.dp))
                CompactDropdown(
                    label = "Secondary Language",
                    selectedText = cfg.secondaryLanguage,
                    options = AppConfig.LANGUAGES,
                    onSelect = { lang -> app.configRepo.update { it.copy(secondaryLanguage = lang) } },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(Modifier.height(12.dp))
            Text("Default Style", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                AppConfig.STYLES.forEach { st ->
                    FilterChip(
                        selected = cfg.style == st.key,
                        onClick = { app.configRepo.update { it.copy(style = st.key) } },
                        label = { Text(st.label, fontSize = 12.sp) },
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            val curOcr = AppConfig.OCR_SCRIPTS.firstOrNull { it.key == cfg.ocrScript }
                ?: AppConfig.OCR_SCRIPTS.first()
            CompactDropdown(
                label = "Screen OCR Script (On-Device)",
                selectedText = curOcr.label,
                options = AppConfig.OCR_SCRIPTS.map { it.label },
                onSelect = { lbl ->
                    val match = AppConfig.OCR_SCRIPTS.firstOrNull { it.label == lbl }
                    if (match != null) {
                        app.configRepo.update { it.copy(ocrScript = match.key) }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(10.dp))
            Text("Full-Screen Result View", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = cfg.fullScreenMode == "overlay",
                    onClick = { app.configRepo.update { it.copy(fullScreenMode = "overlay") } },
                    label = { Text("In-Place Overlay", fontSize = 12.sp) },
                )
                FilterChip(
                    selected = cfg.fullScreenMode == "card",
                    onClick = { app.configRepo.update { it.copy(fullScreenMode = "card") } },
                    label = { Text("Summary Popup Card", fontSize = 12.sp) },
                )
            }
        }

        // ------------------------------------------------------------------
        // 4. Appearance
        // ------------------------------------------------------------------
        SectionCard(title = "Appearance") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppConfig.THEME_MODES.forEach { mode ->
                    FilterChip(
                        selected = cfg.themeMode == mode,
                        onClick = { app.configRepo.update { it.copy(themeMode = mode) } },
                        label = { Text(mode, fontSize = 12.sp) },
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = title,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun CompactDropdown(
    label: String,
    selectedText: String,
    options: List<String>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = true },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = label,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = selectedText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            options.forEach { opt ->
                DropdownMenuItem(
                    text = { Text(opt, fontSize = 13.sp) },
                    onClick = {
                        expanded = false
                        onSelect(opt)
                    },
                )
            }
        }
    }
}
