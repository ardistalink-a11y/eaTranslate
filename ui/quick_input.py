"""Quick manual translation dialog (type or paste any text and translate)."""

from __future__ import annotations

import customtkinter as ctk

from core.config import (
    APP_NAME,
    LABEL_TO_STYLE,
    LANGUAGES,
    STYLE_LABELS,
    STYLES,
)
from ui.theme import COLORS, font, style_window_native


class QuickInputWindow:
    def __init__(self, app) -> None:
        self.app = app
        self.alive = True
        cfg = app.cfg

        w = self.win = ctk.CTkToplevel(app.root)
        w.title(f"{APP_NAME} — Quick Translate")
        w.geometry("500x310")
        w.minsize(420, 260)
        w.attributes("-topmost", True)
        w.configure(fg_color=COLORS["bg"])
        w.protocol("WM_DELETE_WINDOW", self.close)

        outer = ctk.CTkFrame(w, fg_color="transparent")
        outer.pack(fill="both", expand=True, padx=16, pady=14)

        bar = ctk.CTkFrame(outer, fg_color="transparent")
        bar.pack(fill="x", pady=(0, 8))

        ctk.CTkLabel(
            bar,
            text="Target:",
            font=font(12, "bold"),
            text_color=COLORS["text_muted"],
        ).pack(side="left")

        lang_values = ["Auto (2-Way)"] + list(LANGUAGES)
        self.lang_var = ctk.StringVar(
            value="Auto (2-Way)"
            if cfg.get("auto_swap_language", False)
            else cfg.get("target_language", "English")
        )
        ctk.CTkOptionMenu(
            bar,
            variable=self.lang_var,
            values=lang_values,
            width=150,
            height=28,
            font=font(12),
            dropdown_font=font(12),
        ).pack(side="left", padx=(6, 10))

        cur_style = cfg.get("style", "natural")
        self.style_var = ctk.StringVar(
            value=STYLES.get(cur_style, STYLES["natural"])["label"]
        )
        ctk.CTkOptionMenu(
            bar,
            variable=self.style_var,
            values=STYLE_LABELS,
            width=105,
            height=28,
            font=font(12),
            dropdown_font=font(12),
        ).pack(side="left")

        self.input_box = ctk.CTkTextbox(
            outer,
            font=font(13),
            fg_color=COLORS["surface"],
            border_color=COLORS["border"],
            border_width=1,
            corner_radius=8,
            wrap="word",
        )
        self.input_box.pack(fill="both", expand=True, pady=(0, 10))
        self.input_box.bind("<Control-Return>", lambda _e: self._submit())
        w.bind("<Escape>", lambda _e: self.close())

        foot = ctk.CTkFrame(outer, fg_color="transparent")
        foot.pack(fill="x")
        ctk.CTkLabel(
            foot,
            text="Tip: Press Ctrl+Enter to translate immediately",
            font=font(11),
            text_color=COLORS["text_muted"],
        ).pack(side="left")

        ctk.CTkButton(
            foot,
            text="Translate",
            width=110,
            height=32,
            fg_color=COLORS["accent"],
            hover_color=COLORS["accent_hover"],
            text_color="#FFFFFF",
            font=font(12, "bold"),
            command=self._submit,
        ).pack(side="right")

        w.update_idletasks()
        self._center()
        style_window_native(w, rounded=True)
        w.lift()
        w.focus_force()
        self.input_box.focus_set()

    def _center(self) -> None:
        ww = self.win.winfo_width()
        wh = self.win.winfo_height()
        sw = self.win.winfo_screenwidth()
        sh = self.win.winfo_screenheight()
        self.win.geometry(f"+{(sw - ww) // 2}+{(sh - wh) // 2}")

    def _submit(self) -> None:
        text = self.input_box.get("1.0", "end").strip()
        if not text:
            return
        lang_choice = self.lang_var.get()
        target_override = None if lang_choice == "Auto (2-Way)" else lang_choice
        style_override = LABEL_TO_STYLE.get(self.style_var.get(), "natural")
        self.close()
        self.app.translate_text_async(
            text=text,
            target_override=target_override,
            style_override=style_override,
        )

    def close(self) -> None:
        self.alive = False
        self.app.quick_input_win = None
        try:
            self.win.destroy()
        except Exception:
            pass
