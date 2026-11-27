"""Translation history viewer window with live search, copy, and management."""

from __future__ import annotations

import customtkinter as ctk
import pyperclip

from core.config import APP_NAME, STYLES
from core.win32_utils import write_clipboard_text
from ui.theme import COLORS, font, style_window_native


class HistoryWindow:
    def __init__(self, app) -> None:
        self.app = app
        self.alive = True

        w = self.win = ctk.CTkToplevel(app.root)
        w.title(f"{APP_NAME} — Translation History")
        w.geometry("620x520")
        w.minsize(480, 380)
        w.configure(fg_color=COLORS["bg"])
        w.protocol("WM_DELETE_WINDOW", self.close)

        top = ctk.CTkFrame(w, fg_color="transparent")
        top.pack(fill="x", padx=16, pady=(14, 10))

        self.search_var = ctk.StringVar()
        self.search_var.trace_add("write", lambda *_: self.refresh())

        search_entry = ctk.CTkEntry(
            top,
            textvariable=self.search_var,
            placeholder_text="Search original text, translation, or language...",
            height=34,
            font=font(12),
        )
        search_entry.pack(side="left", fill="x", expand=True, padx=(0, 8))

        self.clear_btn = ctk.CTkButton(
            top,
            text="Clear All",
            width=96,
            height=34,
            fg_color=COLORS["btn_subtle"],
            hover_color=COLORS["danger"],
            text_color=COLORS["text"],
            font=font(12),
            command=self._confirm_clear,
        )
        self.clear_btn.pack(side="right")

        self.count_label = ctk.CTkLabel(
            w,
            text="",
            font=font(11),
            text_color=COLORS["text_muted"],
            anchor="w",
        )
        self.count_label.pack(fill="x", padx=18, pady=(0, 6))

        self.scroll = ctk.CTkScrollableFrame(
            w,
            fg_color="transparent",
            corner_radius=0,
        )
        self.scroll.pack(fill="both", expand=True, padx=12, pady=(0, 12))

        self._confirming_clear = False
        self.refresh()

        w.update_idletasks()
        style_window_native(w, rounded=True)
        w.lift()
        w.focus_force()

    def refresh(self) -> None:
        if not self.alive:
            return
        for child in self.scroll.winfo_children():
            child.destroy()

        items = self.app.history.list_items(self.search_var.get())
        suffix = "entry" if len(items) == 1 else "entries"
        self.count_label.configure(text=f"Showing {len(items)} {suffix}")

        if not items:
            ctk.CTkLabel(
                self.scroll,
                text="No matching translation history yet.",
                font=font(13),
                text_color=COLORS["text_muted"],
            ).pack(pady=40)
            return

        for item in items[:80]:
            self._build_card(item)

    def _build_card(self, item: dict) -> None:
        card = ctk.CTkFrame(
            self.scroll,
            fg_color=COLORS["surface"],
            border_color=COLORS["border"],
            border_width=1,
            corner_radius=10,
        )
        card.pack(fill="x", pady=(0, 8), padx=4)

        meta = ctk.CTkFrame(card, fg_color="transparent")
        meta.pack(fill="x", padx=12, pady=(8, 4))

        style_lbl = STYLES.get(item.get("style", "natural"), STYLES["natural"])["label"]
        badge_text = f"{item.get('target_language', '')} · {style_lbl} · {item.get('timestamp', '')}"
        ctk.CTkLabel(
            meta,
            text=badge_text,
            font=font(10, "bold"),
            text_color=COLORS["text_muted"],
        ).pack(side="left")

        item_id = item.get("id", "")
        ctk.CTkButton(
            meta,
            text="Delete",
            width=52,
            height=22,
            corner_radius=5,
            fg_color="transparent",
            hover_color=COLORS["btn_subtle_hover"],
            text_color=COLORS["text_muted"],
            font=font(10),
            command=lambda iid=item_id: self._delete_item(iid),
        ).pack(side="right")

        copy_btn = ctk.CTkButton(
            meta,
            text="Copy",
            width=54,
            height=22,
            corner_radius=5,
            fg_color=COLORS["btn_subtle"],
            hover_color=COLORS["btn_subtle_hover"],
            text_color=COLORS["text"],
            font=font(10, "bold"),
        )
        copy_btn.configure(
            command=lambda t=item.get("translation", ""), b=copy_btn: self._copy(t, b)
        )
        copy_btn.pack(side="right", padx=(0, 4))

        src = item.get("source", "").replace("\n", " ")
        if len(src) > 160:
            src = src[:160] + "…"
        ctk.CTkLabel(
            card,
            text=src,
            font=font(11),
            text_color=COLORS["text_muted"],
            anchor="w",
            justify="left",
            wraplength=540,
        ).pack(fill="x", padx=12, pady=(0, 4))

        tr = item.get("translation", "")
        if len(tr) > 360:
            tr = tr[:360] + "…"
        ctk.CTkLabel(
            card,
            text=tr,
            font=font(13),
            text_color=COLORS["text"],
            anchor="w",
            justify="left",
            wraplength=540,
        ).pack(fill="x", padx=12, pady=(0, 10))

    def _copy(self, text: str, btn: ctk.CTkButton) -> None:
        if not write_clipboard_text(text, exclude_history=False):
            try:
                pyperclip.copy(text)
            except Exception:
                pass
        btn.configure(text="✓", fg_color=COLORS["success"], text_color="#FFFFFF")
        self.win.after(
            1200,
            lambda: self.alive
            and btn.winfo_exists()
            and btn.configure(
                text="Copy", fg_color=COLORS["btn_subtle"], text_color=COLORS["text"]
            ),
        )

    def _delete_item(self, item_id: str) -> None:
        self.app.history.delete(item_id)
        self.refresh()

    def _confirm_clear(self) -> None:
        if not self._confirming_clear:
            self._confirming_clear = True
            self.clear_btn.configure(
                text="Confirm?", fg_color=COLORS["danger"], text_color="#FFFFFF"
            )
            self.win.after(3000, self._reset_clear_btn)
            return
        self._confirming_clear = False
        self.app.history.clear()
        self._reset_clear_btn()
        self.refresh()

    def _reset_clear_btn(self) -> None:
        self._confirming_clear = False
        if self.alive and self.clear_btn.winfo_exists():
            self.clear_btn.configure(
                text="Clear All",
                fg_color=COLORS["btn_subtle"],
                text_color=COLORS["text"],
            )

    def close(self) -> None:
        self.alive = False
        self.app.history_win = None
        try:
            self.win.destroy()
        except Exception:
            pass
