package com.eatranslate.app.data

import android.content.Context
import com.eatranslate.app.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class TranslationStyle(
    val key: String,
    val label: String,
    val description: String,
    val instruction: String,
)

data class OcrScriptOption(
    val key: String,
    val label: String,
    val description: String,
)

data class AppConfig(
    val apiKey: String = "",
    val model: String = DEFAULT_MODEL,
    val targetLanguage: String = "English",
    val secondaryLanguage: String = "Spanish",
    val autoSwap: Boolean = false,
    val style: String = "natural",
    val ocrScript: String = "auto",
    val themeMode: String = "System",
    val fullScreenMode: String = "overlay", // "overlay" or "card"
    val bubbleEnabled: Boolean = false,
    val onboardingSeen: Boolean = false,
) {
    /** User's own API key if entered, otherwise falls back to optional build-time default key. */
    val effectiveApiKey: String
        get() = apiKey.trim().ifBlank { BuildConfig.DEFAULT_API_KEY.trim() }

    val hasBuiltInKey: Boolean
        get() = BuildConfig.DEFAULT_API_KEY.isNotBlank()

    val usingBuiltInKey: Boolean
        get() = apiKey.isBlank() && hasBuiltInKey

    companion object {
        const val APP_NAME = "eaTranslate"
        const val APP_VERSION = "1.0.0"
        const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
        const val MAX_CHARS = 15000

        val LANGUAGES = listOf(
            "English",
            "Indonesian",
            "Spanish",
            "French",
            "German",
            "Japanese",
            "Korean",
            "Chinese (Simplified)",
            "Chinese (Traditional)",
            "Arabic",
            "Portuguese",
            "Russian",
            "Italian",
            "Dutch",
            "Turkish",
            "Hindi",
            "Thai",
            "Vietnamese",
            "Malay",
            "Polish",
            "Swedish",
        )

        val MODEL_PRESETS = listOf(
            "gemini-3.5-flash-lite",
            "gemini-3.1-flash-lite",
            "gemini-3.5-flash",
            "gemini-3.6-flash",
            "gemini-3.7-flash",
            "gemini-3.8-flash",
        )

        val STYLES = listOf(
            TranslationStyle(
                key = "natural",
                label = "Natural",
                description = "Relaxed and idiomatic, like a native speaker",
                instruction = "Translate the way a fluent native speaker would naturally say it: " +
                    "relaxed, idiomatic, not stiff or word-for-word, while keeping the original " +
                    "meaning, tone, formatting and line breaks.",
            ),
            TranslationStyle(
                key = "formal",
                label = "Formal",
                description = "Polite and polished for work or academic use",
                instruction = "Translate in a polite, formal, and professional tone suitable for " +
                    "business or academic communication, keeping the original meaning, " +
                    "structure, formatting and line breaks.",
            ),
            TranslationStyle(
                key = "accurate",
                label = "Accurate",
                description = "High precision while preserving technical terms",
                instruction = "Translate faithfully and accurately with high precision. Preserve " +
                    "technical terms, proper nouns, code identifiers, numbers, formatting " +
                    "and line breaks accurately without adding or omitting details.",
            ),
            TranslationStyle(
                key = "concise",
                label = "Concise",
                description = "Clear and tight prose without losing key points",
                instruction = "Translate naturally into clear, concise prose that tightens wordiness " +
                    "while preserving all key facts, intent, and essential formatting.",
            ),
        )

        val OCR_SCRIPTS = listOf(
            OcrScriptOption("auto", "Auto (All Scripts)", "Detects Latin, Japanese, Korean & Chinese"),
            OcrScriptOption("latin", "Latin Only (Fastest)", "English, Indonesian, Spanish, French, German, etc."),
            OcrScriptOption("japanese", "Japanese + Latin", "Best for Japanese apps, manga & games"),
            OcrScriptOption("korean", "Korean + Latin", "Best for Korean apps & webtoons"),
            OcrScriptOption("chinese", "Chinese + Latin", "Best for Simplified & Traditional Chinese"),
        )

        val THEME_MODES = listOf("System", "Dark", "Light")

        private val LANG_CODES = mapOf(
            "English" to "EN",
            "Indonesian" to "ID",
            "Spanish" to "ES",
            "French" to "FR",
            "German" to "DE",
            "Japanese" to "JA",
            "Korean" to "KO",
            "Chinese (Simplified)" to "ZH",
            "Chinese (Traditional)" to "ZH-TW",
            "Arabic" to "AR",
            "Portuguese" to "PT",
            "Russian" to "RU",
            "Italian" to "IT",
            "Dutch" to "NL",
            "Turkish" to "TR",
            "Hindi" to "HI",
            "Thai" to "TH",
            "Vietnamese" to "VI",
            "Malay" to "MS",
            "Polish" to "PL",
            "Swedish" to "SV",
        )

        fun shortLangCode(lang: String): String {
            val clean = lang.trim()
            return LANG_CODES[clean] ?: clean.take(3).uppercase().ifEmpty { "??" }
        }

        fun styleByKey(key: String): TranslationStyle =
            STYLES.firstOrNull { it.key == key } ?: STYLES.first()
    }
}

class ConfigRepository(context: Context) {
    private val prefs = context.getSharedPreferences("eatranslate_config", Context.MODE_PRIVATE)
    private val _config = MutableStateFlow(loadFromPrefs())
    val config: StateFlow<AppConfig> = _config.asStateFlow()

    val current: AppConfig
        get() = _config.value

    private fun loadFromPrefs(): AppConfig = AppConfig(
        apiKey = prefs.getString("api_key", "") ?: "",
        model = (prefs.getString("model", AppConfig.DEFAULT_MODEL) ?: AppConfig.DEFAULT_MODEL)
            .ifBlank { AppConfig.DEFAULT_MODEL },
        targetLanguage = (prefs.getString("target_language", "English") ?: "English")
            .ifBlank { "English" },
        secondaryLanguage = (prefs.getString("secondary_language", "Spanish") ?: "Spanish")
            .ifBlank { "Spanish" },
        autoSwap = prefs.getBoolean("auto_swap", false),
        style = prefs.getString("style", "natural") ?: "natural",
        ocrScript = prefs.getString("ocr_script", "auto") ?: "auto",
        themeMode = prefs.getString("theme_mode", "System") ?: "System",
        fullScreenMode = prefs.getString("fullscreen_mode", "overlay") ?: "overlay",
        bubbleEnabled = prefs.getBoolean("bubble_enabled", false),
        onboardingSeen = prefs.getBoolean("onboarding_seen", false),
    )

    fun update(transform: (AppConfig) -> AppConfig) {
        val next = transform(_config.value)
        save(next)
    }

    fun save(cfg: AppConfig) {
        prefs.edit()
            .putString("api_key", cfg.apiKey.trim())
            .putString("model", cfg.model.trim().ifBlank { AppConfig.DEFAULT_MODEL })
            .putString("target_language", cfg.targetLanguage.trim().ifBlank { "English" })
            .putString("secondary_language", cfg.secondaryLanguage.trim().ifBlank { "Spanish" })
            .putBoolean("auto_swap", cfg.autoSwap)
            .putString("style", cfg.style)
            .putString("ocr_script", cfg.ocrScript)
            .putString("theme_mode", cfg.themeMode)
            .putString("fullscreen_mode", cfg.fullScreenMode)
            .putBoolean("bubble_enabled", cfg.bubbleEnabled)
            .putBoolean("onboarding_seen", cfg.onboardingSeen)
            .apply()
        _config.value = cfg
    }
}
