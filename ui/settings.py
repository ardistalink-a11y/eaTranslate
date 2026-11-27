"""Modern CustomTkinter Settings Window for eaTranslate."""

from __future__ import annotations

import threading
import time

import customtkinter as ctk
import keyboard

from core.config import (
    APPEARANCE_MODES,
    APP_NAME,
    APP_VERSION,
    DEFAULT_CONFIG,
    LABEL_TO_STYLE,
    LANGUAGES,
    MODEL_PRESETS,
    STYLE_LABELS,
    STYLES,
    save_config,
)
from core.translator import friendly_error
from core.win32_utils import is_autostart_enabled, set_autostart
from ui.theme import COLORS, apply_appearance, font, style_window_native


class SettingsWindow:
    def __init__(self, app) -> None:
        self.app = app
        self.alive = True
        self._recording_target: str | None = None
        self._show_key = False
        cfg = app.cfg

        w = self.win = ctk.CTkToplevel(app.root)
        w.title(f"{APP_NAME} v{APP_VERSION} — Settings")
        w.resizable(False, False)
        w.configure(fg_color=COLORS["bg"])
        w.protocol("WM_DELETE_WINDOW", self.close)

        self.hotkey_var = ctk.StringVar(value=cfg.get("hotkey", DEFAULT_CONFIG["hotkey"]))
        self.quick_hotkey_var = ctk.StringVar(
            value=cfg.get("quick_hotkey", DEFAULT_CONFIG["quick_hotkey"])
        )
        self.lang_var = ctk.StringVar(
            value=cfg.get("target_language", DEFAULT_CONFIG["target_language"])
        )
        self.sec_lang_var = ctk.StringVar(
            value=cfg.get("secondary_language", DEFAULT_CONFIG["secondary_language"])
        )
        self.auto_swap_var = ctk.BooleanVar(
            value=bool(cfg.get("auto_swap_language", False))
        )
        cur_style = cfg.get("style", "natural")
        self.style_var = ctk.StringVar(
            value=STYLES.get(cur_style, STYLES["natural"])["label"]
        )
        self.key_var = ctk.StringVar(value=cfg.get("api_key", ""))
        self.model_var = ctk.StringVar(value=cfg.get("model", DEFAULT_CONFIG["model"]))
        self.appearance_var = ctk.StringVar(
            value=cfg.get("appearance", DEFAULT_CONFIG["appearance"])
        )
        self.autostart_var = ctk.BooleanVar(
            value=is_autostart_enabled(APP_NAME) or bool(cfg.get("autostart", False))
        )

        outer = ctk.CTkFrame(w, fg_color="transparent")
        outer.pack(fill="both", expand=True, padx=18, pady=16)

        header = ctk.CTkFrame(outer, fg_color="transparent")
        header.pack(fill="x", pady=(0, 12))
        ctk.CTkLabel(
            header,
            text=APP_NAME,
            font=font(18, "bold"),
            text_color=COLORS["text"],
        ).pack(side="left")
        ctk.CTkLabel(
            header,
            text=f"v{APP_VERSION}",
            font=font(11),
            text_color=COLORS["text_muted"],
        ).pack(side="left", padx=(8, 0), pady=(4, 0))

        # --------------------------------------------------------------
        # Section 1: Keyboard Shortcuts
        # --------------------------------------------------------------
        sec_hk = self._section_card(outer, "Keyboard Shortcuts")

        r0 = ctk.CTkFrame(sec_hk, fg_color="transparent")
        r0.pack(fill="x", pady=(0, 8))
        ctk.CTkLabel(
            r0, text="Translate selected text", width=175, anchor="w", font=font(12)
        ).pack(side="left")
        ctk.CTkEntry(
            r0,
            textvariable=self.hotkey_var,
            state="readonly",
            width=165,
            font=font(12),
        ).pack(side="left", padx=(8, 8))
        self.rec_main_btn = ctk.CTkButton(
            r0,
            text="Record",
            width=74,
            height=28,
            fg_color=COLORS["btn_subtle"],
            hover_color=COLORS["btn_subtle_hover"],
            text_color=COLORS["text"],
            font=font(12),
            command=lambda: self._start_record("main"),
        )
        self.rec_main_btn.pack(side="left")

        r1 = ctk.CTkFrame(sec_hk, fg_color="transparent")
        r1.pack(fill="x")
        ctk.CTkLabel(
            r1, text="Quick input (optional)", width=175, anchor="w", font=font(12)
        ).pack(side="left")
        ctk.CTkEntry(
            r1,
            textvariable=self.quick_hotkey_var,
            state="readonly",
            width=165,
            font=font(12),
        ).pack(side="left", padx=(8, 8))
        self.rec_quick_btn = ctk.CTkButton(
            r1,
            text="Record",
            width=74,
            height=28,
            fg_color=COLORS["btn_subtle"],
            hover_color=COLORS["btn_subtle_hover"],
            text_color=COLORS["text"],
            font=font(12),
            command=lambda: self._start_record("quick"),
        )
        self.rec_quick_btn.pack(side="left")
        ctk.CTkButton(
            r1,
            text="✕",
            width=28,
            height=28,
            fg_color="transparent",
            hover_color=COLORS["btn_subtle_hover"],
            text_color=COLORS["text_muted"],
            font=font(11),
            command=lambda: self.quick_hotkey_var.set(""),
        ).pack(side="left", padx=(4, 0))

        # --------------------------------------------------------------
        # Section 2: Language & Style
        # --------------------------------------------------------------
        sec_lang = self._section_card(outer, "Language & Style")

        l0 = ctk.CTkFrame(sec_lang, fg_color="transparent")
        l0.pack(fill="x", pady=(0, 8))
        ctk.CTkLabel(
            l0, text="Target language", width=175, anchor="w", font=font(12)
        ).pack(side="left")
        ctk.CTkComboBox(
            l0,
            variable=self.lang_var,
            values=LANGUAGES,
            width=248,
            font=font(12),
            dropdown_font=font(12),
        ).pack(side="left", padx=(8, 0))

        l1 = ctk.CTkFrame(sec_lang, fg_color="transparent")
        l1.pack(fill="x", pady=(0, 8))
        self.auto_swap_switch = ctk.CTkSwitch(
            l1,
            text="Smart 2-way auto-swap (if already target language → translate to secondary)",
            variable=self.auto_swap_var,
            font=font(11),
            command=self._sync_secondary_state,
        )
        self.auto_swap_switch.pack(side="left")

        l2 = ctk.CTkFrame(sec_lang, fg_color="transparent")
        l2.pack(fill="x", pady=(0, 8))
        ctk.CTkLabel(
            l2, text="Secondary language", width=175, anchor="w", font=font(12)
        ).pack(side="left")
        self.sec_lang_combo = ctk.CTkComboBox(
            l2,
            variable=self.sec_lang_var,
            values=LANGUAGES,
            width=248,
            font=font(12),
            dropdown_font=font(12),
        )
        self.sec_lang_combo.pack(side="left", padx=(8, 0))

        l3 = ctk.CTkFrame(sec_lang, fg_color="transparent")
        l3.pack(fill="x")
        ctk.CTkLabel(
            l3, text="Default style", width=175, anchor="w", font=font(12)
        ).pack(side="left")
        ctk.CTkSegmentedButton(
            l3,
            values=STYLE_LABELS,
            variable=self.style_var,
            width=248,
            font=font(12),
        ).pack(side="left", padx=(8, 0))

        self._sync_secondary_state()

        # --------------------------------------------------------------
        # Section 3: Gemini API
        # --------------------------------------------------------------
        sec_api = self._section_card(outer, "Gemini API (Bring Your Own Key)")

        a0 = ctk.CTkFrame(sec_api, fg_color="transparent")
        a0.pack(fill="x", pady=(0, 8))
        ctk.CTkLabel(
            a0, text="Gemini API Key", width=175, anchor="w", font=font(12)
        ).pack(side="left")
        self.key_entry = ctk.CTkEntry(
            a0,
            textvariable=self.key_var,
            show="•",
            width=182,
            font=font(12),
            placeholder_text="AIza...",
        )
        self.key_entry.pack(side="left", padx=(8, 6))
        self.eye_btn = ctk.CTkButton(
            a0,
            text="Show",
            width=54,
            height=28,
            fg_color=COLORS["btn_subtle"],
            hover_color=COLORS["btn_subtle_hover"],
            text_color=COLORS["text"],
            font=font(11),
            command=self._toggle_show_key,
        )
        self.eye_btn.pack(side="left")

        a1 = ctk.CTkFrame(sec_api, fg_color="transparent")
        a1.pack(fill="x")
        ctk.CTkLabel(
            a1, text="Gemini Model", width=175, anchor="w", font=font(12)
        ).pack(side="left")
        model_list = list(MODEL_PRESETS)
        cur_model = self.model_var.get().strip()
        if cur_model and cur_model not in model_list:
            model_list.insert(0, cur_model)
        self.model_combo = ctk.CTkComboBox(
            a1,
            variable=self.model_var,
            values=model_list,
            width=150,
            font=font(12),
            dropdown_font=font(12),
        )
        self.model_combo.pack(side="left", padx=(8, 4))
        self.refresh_models_btn = ctk.CTkButton(
            a1,
            text="↻",
            width=28,
            height=28,
            fg_color=COLORS["btn_subtle"],
            hover_color=COLORS["btn_subtle_hover"],
            text_color=COLORS["text"],
            font=font(13, "bold"),
            command=self.refresh_models,
        )
        self.refresh_models_btn.pack(side="left", padx=(0, 4))
        self.test_btn = ctk.CTkButton(
            a1,
            text="Test",
            width=54,
            height=28,
            fg_color=COLORS["btn_subtle"],
            hover_color=COLORS["btn_subtle_hover"],
            text_color=COLORS["text"],
            font=font(12),
            command=self.test_key,
        )
        self.test_btn.pack(side="left")

        # --------------------------------------------------------------
        # Section 4: Appearance & Windows
        # --------------------------------------------------------------
        sec_app = self._section_card(outer, "Appearance & Windows")

        p0 = ctk.CTkFrame(sec_app, fg_color="transparent")
        p0.pack(fill="x", pady=(0, 8))
        ctk.CTkLabel(
            p0, text="Theme", width=175, anchor="w", font=font(12)
        ).pack(side="left")
        ctk.CTkSegmentedButton(
            p0,
            values=APPEARANCE_MODES,
            variable=self.appearance_var,
            width=248,
            font=font(12),
            command=self._preview_theme,
        ).pack(side="left", padx=(8, 0))

        p1 = ctk.CTkFrame(sec_app, fg_color="transparent")
        p1.pack(fill="x")
        ctk.CTkSwitch(
            p1,
            text="Launch automatically at Windows startup",
            variable=self.autostart_var,
            font=font(12),
        ).pack(side="left")

        # --------------------------------------------------------------
        # Status & Save/Close bar
        # --------------------------------------------------------------
        self.status_label = ctk.CTkLabel(
            outer,
            text="",
            font=font(12),
            text_color=COLORS["text_muted"],
            wraplength=460,
            anchor="w",
            justify="left",
        )
        self.status_label.pack(fill="x", pady=(4, 10))

        btns = ctk.CTkFrame(outer, fg_color="transparent")
        btns.pack(fill="x")
        ctk.CTkLabel(
            btns,
            text=f"{APP_NAME} keeps running in the System Tray when closed.",
            font=font(10),
            text_color=COLORS["text_muted"],
        ).pack(side="left")
        ctk.CTkButton(
            btns,
            text="Save",
            width=96,
            height=34,
            fg_color=COLORS["accent"],
            hover_color=COLORS["accent_hover"],
            text_color="#FFFFFF",
            font=font(13, "bold"),
            command=self.save,
        ).pack(side="right")
        ctk.CTkButton(
            btns,
            text="Close",
            width=78,
            height=34,
            fg_color=COLORS["btn_subtle"],
            hover_color=COLORS["btn_subtle_hover"],
            text_color=COLORS["text"],
            font=font(13),
            command=self.close,
        ).pack(side="right", padx=(0, 8))

        w.update_idletasks()
        self._center_window()
        style_window_native(w, rounded=True)
        w.lift()
        w.focus_force()

    def _section_card(self, parent, title: str) -> ctk.CTkFrame:
        card = ctk.CTkFrame(
            parent,
            fg_color=COLORS["surface"],
            border_color=COLORS["border"],
            border_width=1,
            corner_radius=10,
        )
        card.pack(fill="x", pady=(0, 10))
        ctk.CTkLabel(
            card,
            text=title,
            font=font(11, "bold"),
            text_color=COLORS["text_muted"],
            anchor="w",
        ).pack(fill="x", padx=14, pady=(10, 6))
        body = ctk.CTkFrame(card, fg_color="transparent")
        body.pack(fill="x", padx=14, pady=(0, 12))
        return body

    def _center_window(self) -> None:
        self.win.update_idletasks()
        ww = self.win.winfo_reqwidth()
        wh = self.win.winfo_reqheight()
        sw = self.win.winfo_screenwidth()
        sh = self.win.winfo_screenheight()
        x = max(20, (sw - ww) // 2)
        y = max(20, (sh - wh) // 2)
        self.win.geometry(f"+{x}+{y}")

    def _set_status(self, msg: str, kind: str = "muted") -> None:
        color = {
            "muted": COLORS["text_muted"],
            "success": COLORS["success"],
            "error": COLORS["danger"],
        }.get(kind, COLORS["text_muted"])
        self.status_label.configure(text=msg, text_color=color)

    def _sync_secondary_state(self) -> None:
        state = "normal" if self.auto_swap_var.get() else "disabled"
        self.sec_lang_combo.configure(state=state)

    def _toggle_show_key(self) -> None:
        self._show_key = not self._show_key
        self.key_entry.configure(show="" if self._show_key else "•")
        self.eye_btn.configure(text="Hide" if self._show_key else "Show")

    def _preview_theme(self, mode: str) -> None:
        apply_appearance(mode)
        style_window_native(self.win, rounded=True)

    # ------------------------------------------------------------------
    # Hotkey Recording
    # ------------------------------------------------------------------
    def _start_record(self, target: str) -> None:
        if self._recording_target is not None:
            return
        self._recording_target = target
        self.rec_main_btn.configure(state="disabled")
        self.rec_quick_btn.configure(state="disabled")
        var = self.hotkey_var if target == "main" else self.quick_hotkey_var
        old_val = var.get()
        var.set("Press key combo...")
        self._set_status("Press a new key combination (e.g. Ctrl+Alt+T)...", "muted")
        self.app.unregister_hotkeys()

        def work():
            try:
                hk = keyboard.read_hotkey(suppress=False)
            except Exception:
                hk = None
            self.app.ui(lambda: self._finish_record(target, hk, old_val))

        threading.Thread(target=work, daemon=True).start()

    def _finish_record(self, target: str, hk: str | None, old_val: str) -> None:
        self._recording_target = None
        self.app.register_hotkeys()
        if not self.alive:
            return
        self.rec_main_btn.configure(state="normal")
        self.rec_quick_btn.configure(state="normal")
        var = self.hotkey_var if target == "main" else self.quick_hotkey_var
        if hk and hk.lower() != "esc":
            var.set(hk)
            self._set_status(f"Recorded shortcut: {hk}", "success")
        else:
            var.set(old_val)
            self._set_status("Recording cancelled.", "muted")

    # ------------------------------------------------------------------
    # Refresh Models / Test / Save
    # ------------------------------------------------------------------
    def _collect(self) -> dict:
        return {
            "hotkey": self.hotkey_var.get().strip(),
            "quick_hotkey": self.quick_hotkey_var.get().strip(),
            "target_language": self.lang_var.get().strip() or DEFAULT_CONFIG["target_language"],
            "secondary_language": self.sec_lang_var.get().strip()
            or DEFAULT_CONFIG["secondary_language"],
            "auto_swap_language": bool(self.auto_swap_var.get()),
            "style": LABEL_TO_STYLE.get(self.style_var.get(), "natural"),
            "api_key": self.key_var.get().strip(),
            "model": self.model_var.get().strip() or DEFAULT_CONFIG["model"],
            "appearance": self.appearance_var.get(),
            "autostart": bool(self.autostart_var.get()),
        }

    def refresh_models(self) -> None:
        key = self.key_var.get().strip()
        if not key:
            self._set_status("Enter your Gemini API key first to load available models.", "error")
            return
        self.refresh_models_btn.configure(state="disabled")
        self._set_status("Loading available models for your API key...", "muted")

        def work():
            try:
                models = self.app.translator.list_available_models(key)
                if not models:
                    msg = "No text-capable Gemini models found."
                    kind = "error"
                else:
                    msg = f"✓ Loaded {len(models)} available models. Flash-Lite models are fastest."
                    kind = "success"
            except Exception as e:
                models = []
                msg = "✗ " + friendly_error(e)
                kind = "error"

            def finish():
                if not self.alive:
                    return
                self.refresh_models_btn.configure(state="normal")
                if models:
                    self.model_combo.configure(values=models)
                self._set_status(msg, kind)

            self.app.ui(finish)

        threading.Thread(target=work, daemon=True).start()

    def test_key(self) -> None:
        cfg = self._collect()
        if not cfg["api_key"]:
            self._set_status("Please enter your Gemini API key first.", "error")
            return
        self.test_btn.configure(state="disabled")
        self._set_status("Testing connection to Gemini...", "muted")

        def work():
            t0 = time.monotonic()
            try:
                out = "".join(
                    self.app.translator.stream(
                        "Hola, ¿cómo estás hoy?",
                        cfg,
                        allow_auto_swap=False,
                        use_cache=False,
                    )
                )
                dt = time.monotonic() - t0
                msg = f"✓ Connected ({dt:.2f}s)! Sample: {out.strip()[:70]}"
                kind = "success"
            except Exception as e:
                msg = "✗ " + friendly_error(e)
                kind = "error"

            def finish():
                if not self.alive:
                    return
                self.test_btn.configure(state="normal")
                self._set_status(msg, kind)

            self.app.ui(finish)

        threading.Thread(target=work, daemon=True).start()

    @staticmethod
    def _validate_hotkey(hk: str) -> bool:
        parts = [p.strip().lower() for p in hk.split("+") if p.strip()]
        if not parts:
            return False
        looks_ok = len(parts) > 1 or (parts[0].startswith("f") and parts[0][1:].isdigit())
        if not looks_ok:
            return False
        try:
            keyboard.parse_hotkey(hk)
            return True
        except Exception:
            return False

    def save(self) -> None:
        if self._recording_target is not None:
            self._set_status("Finish recording the shortcut first.", "error")
            return

        cfg = self._collect()
        hk = cfg["hotkey"]
        if not hk or hk.startswith("Press") or not self._validate_hotkey(hk):
            self._set_status(
                "Main shortcut must be a key combo (e.g. ctrl+alt+t) or a function key (F1–F24).",
                "error",
            )
            return

        qhk = cfg["quick_hotkey"]
        if qhk:
            if qhk.startswith("Press") or not self._validate_hotkey(qhk):
                self._set_status(
                    "Quick input shortcut is invalid. Re-record or clear it.",
                    "error",
                )
                return
            if qhk.lower() == hk.lower():
                self._set_status(
                    "Quick input shortcut cannot be the same as the main shortcut.",
                    "error",
                )
                return

        self.app.cfg = cfg
        save_config(cfg)
        apply_appearance(cfg["appearance"])
        set_autostart(cfg["autostart"], self.app.script_path, APP_NAME)
        self.app.register_hotkeys()
        self.app.refresh_tray_menu()
        self.close()

    def close(self) -> None:
        self.alive = False
        apply_appearance(self.app.cfg.get("appearance", "Dark"))
        self.app.settings_win = None
        try:
            self.win.destroy()
        except Exception:
            pass
