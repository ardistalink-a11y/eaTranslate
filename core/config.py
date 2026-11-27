"""Configuration management and application constants for eaTranslate."""

from __future__ import annotations

import json
import os
import threading

APP_NAME = "eaTranslate"
APP_VERSION = "1.0.0"

CONFIG_DIR = os.path.join(
    os.environ.get("APPDATA", os.path.expanduser("~")),
    APP_NAME,
)
CONFIG_PATH = os.path.join(CONFIG_DIR, "config.json")
HISTORY_PATH = os.path.join(CONFIG_DIR, "history.json")

MAX_CHARS = 15000

LANGUAGES = [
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
]

LANGUAGE_CODES: dict[str, str] = {
    "English": "EN",
    "Indonesian": "ID",
    "Spanish": "ES",
    "French": "FR",
    "German": "DE",
    "Japanese": "JA",
    "Korean": "KO",
    "Chinese (Simplified)": "ZH",
    "Chinese (Traditional)": "ZH-TW",
    "Arabic": "AR",
    "Portuguese": "PT",
    "Russian": "RU",
    "Italian": "IT",
    "Dutch": "NL",
    "Turkish": "TR",
    "Hindi": "HI",
    "Thai": "TH",
    "Vietnamese": "VI",
    "Malay": "MS",
    "Polish": "PL",
    "Swedish": "SV",
}


def short_lang_code(lang: str) -> str:
    """Return a clean short display code for a language name (e.g. 'EN', 'ID')."""
    clean = lang.strip()
    if clean in LANGUAGE_CODES:
        return LANGUAGE_CODES[clean]
    return (clean[:3] or "??").upper()


QUICK_LANGUAGES = [
    "English",
    "Indonesian",
    "Spanish",
    "Japanese",
    "Korean",
    "Chinese (Simplified)",
    "French",
    "German",
    "Arabic",
]

MODEL_PRESETS = [
    "gemini-3.5-flash-lite",
    "gemini-3.1-flash-lite",
    "gemini-3.5-flash",
    "gemini-3.6-flash",
    "gemini-3.7-flash",
    "gemini-3.8-flash",
]

STYLES: dict[str, dict[str, str]] = {
    "natural": {
        "label": "Natural",
        "desc": "Relaxed and idiomatic, like a native speaker",
        "instruction": (
            "Translate the way a fluent native speaker would naturally say it: "
            "relaxed, idiomatic, not stiff or word-for-word, while keeping the original "
            "meaning, tone, formatting and line breaks."
        ),
    },
    "formal": {
        "label": "Formal",
        "desc": "Polite and polished for business or academic use",
        "instruction": (
            "Translate in a polite, formal, and professional tone suitable for "
            "business or academic communication, keeping the original meaning, "
            "structure, formatting and line breaks."
        ),
    },
    "accurate": {
        "label": "Accurate",
        "desc": "High precision while preserving technical terms",
        "instruction": (
            "Translate faithfully and accurately with high precision. Preserve "
            "technical terms, proper nouns, code identifiers, numbers, formatting "
            "and line breaks accurately without adding or omitting details."
        ),
    },
    "concise": {
        "label": "Concise",
        "desc": "Clear and tight prose without losing key points",
        "instruction": (
            "Translate naturally into clear, concise prose that tightens wordiness "
            "while preserving all key facts, intent, and essential formatting."
        ),
    },
}

STYLE_KEYS = list(STYLES.keys())
STYLE_LABELS = [STYLES[k]["label"] for k in STYLE_KEYS]
LABEL_TO_STYLE = {STYLES[k]["label"]: k for k in STYLE_KEYS}

APPEARANCE_MODES = ["Dark", "Light", "System"]

DEFAULT_CONFIG: dict = {
    "hotkey": "ctrl+alt+t",
    "quick_hotkey": "ctrl+alt+q",
    "target_language": "English",
    "secondary_language": "Spanish",
    "auto_swap_language": False,
    "style": "natural",
    "api_key": "",
    "model": "gemini-3.5-flash-lite",
    "appearance": "Dark",
    "autostart": False,
}

_config_lock = threading.Lock()


def get_effective_api_key(cfg: dict) -> str:
    """Return configured API key, falling back to GEMINI_API_KEY env var."""
    key = str(cfg.get("api_key", "")).strip()
    if key:
        return key
    return os.environ.get("GEMINI_API_KEY", "").strip()


def load_config() -> dict:
    """Load config from disk merged with defaults."""
    cfg = dict(DEFAULT_CONFIG)
    with _config_lock:
        try:
            with open(CONFIG_PATH, "r", encoding="utf-8") as f:
                data = json.load(f)
            if isinstance(data, dict):
                cfg.update(data)
        except (FileNotFoundError, json.JSONDecodeError, OSError):
            pass

    if cfg.get("style") not in STYLES:
        cfg["style"] = DEFAULT_CONFIG["style"]
    if cfg.get("appearance") not in APPEARANCE_MODES:
        cfg["appearance"] = DEFAULT_CONFIG["appearance"]
    if not str(cfg.get("target_language", "")).strip():
        cfg["target_language"] = DEFAULT_CONFIG["target_language"]
    if not str(cfg.get("secondary_language", "")).strip():
        cfg["secondary_language"] = DEFAULT_CONFIG["secondary_language"]
    if not str(cfg.get("model", "")).strip():
        cfg["model"] = DEFAULT_CONFIG["model"]
    cfg["auto_swap_language"] = bool(cfg.get("auto_swap_language", False))
    cfg["autostart"] = bool(cfg.get("autostart", False))
    return cfg


def save_config(cfg: dict) -> None:
    """Atomically write config JSON to disk."""
    with _config_lock:
        os.makedirs(CONFIG_DIR, exist_ok=True)
        tmp_path = CONFIG_PATH + ".tmp"
        with open(tmp_path, "w", encoding="utf-8") as f:
            json.dump(cfg, f, indent=2, ensure_ascii=False)
        os.replace(tmp_path, CONFIG_PATH)
