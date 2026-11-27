"""Modern CustomTkinter floating translation popup for eaTranslate."""

from __future__ import annotations

import math
import tkinter as tk
from typing import Callable

import customtkinter as ctk
import pyperclip

from core.config import (
    APP_NAME,
    LABEL_TO_STYLE,
    LANGUAGES,
    MAX_CHARS,
    STYLE_LABELS,
    STYLES,
)
from core.win32_utils import (
    get_cursor_pos,
    get_monitor_work_area,
    write_clipboard_text,
)
from ui.theme import COLORS, font, style_window_native


class TranslationPopup:
    POPUP_WIDTH = 480
    MIN_TEXT_HEIGHT = 56
    MAX_TEXT_HEIGHT = 340
    LINE_HEIGHT_PX = 22

    def __init__(
        self,
        root: ctk.CTk,
        on_retranslate: Callable[[str, str, str], None] | None = None,
    ) -> None:
        self.root = root
        self.on_retranslate = on_retranslate

        self.win: ctk.CTkToplevel | None = None
        self.textbox: ctk.CTkTextbox | None = None
        self.source_box: ctk.CTkTextbox | None = None
        self.source_frame: ctk.CTkFrame | None = None
        self.banner_frame: ctk.CTkFrame | None = None
        self.banner_label: ctk.CTkLabel | None = None
        self.copy_btn: ctk.CTkButton | None = None
        self.pin_btn: ctk.CTkButton | None = None
        self.source_toggle_btn: ctk.CTkButton | None = None
        self.status_label: ctk.CTkLabel | None = None
        self.lang_menu: ctk.CTkOptionMenu | None = None
        self.style_menu: ctk.CTkOptionMenu | None = None

        self.current_translation = ""
        self.current_source = ""
        self.current_lang = "English"
        self.current_style = "natural"

        self.pinned = False
        self.source_visible = False
        self._px = 0
        self._py = 0
        self._user_dragged = False
        self._drag_offset_x = 0
        self._drag_offset_y = 0
        self._dropdown_active = False
        self._last_box_height = self.MIN_TEXT_HEIGHT
        self._pending_resize_job: str | None = None
        self._copy_reset_job: str | None = None
        self._syncing_controls = False

    # ------------------------------------------------------------------
    # Lifecycle
    # ------------------------------------------------------------------
    def show(
        self,
        message: str,
        source_text: str = "",
        target_language: str = "English",
        style: str = "natural",
        truncated: bool = False,
        status: str = "Translating...",
        keep_position: bool = False,
        auto_swap_label: str | None = None,
    ) -> None:
        prev_pos = None
        was_pinned = False
        if keep_position and self.win and self.win.winfo_exists():
            prev_pos = (self.win.winfo_x(), self.win.winfo_y())
            was_pinned = self.pinned

        self.close()

        self.current_source = source_text
        self.current_lang = target_language
        self.current_style = style if style in STYLES else "natural"
        self.current_translation = message
        self.pinned = was_pinned
        self.source_visible = False
        self._user_dragged = prev_pos is not None
        self._dropdown_active = False
        self._last_box_height = self.MIN_TEXT_HEIGHT

        if prev_pos is None:
            self._px, self._py = get_cursor_pos()

        w = ctk.CTkToplevel(self.root)
        w.withdraw()
        w.overrideredirect(True)
        w.attributes("-topmost", True)
        w.configure(fg_color=COLORS["surface"])
        self.win = w

        card = ctk.CTkFrame(
            w,
            fg_color=COLORS["surface"],
            border_color=COLORS["border"],
            border_width=1,
            corner_radius=0,
            width=self.POPUP_WIDTH,
        )
        card.pack(fill="both", expand=True)

        # ---- Header bar (draggable) ----
        header = ctk.CTkFrame(
            card,
            fg_color=COLORS["header"],
            corner_radius=0,
            height=40,
        )
        header.pack(fill="x", padx=1, pady=(1, 0))
        header.pack_propagate(False)

        title_lbl = ctk.CTkLabel(
            header,
            text=f"⋮⋮ {APP_NAME}",
            font=font(11, "bold"),
            text_color=COLORS["text_muted"],
            cursor="fleur",
        )
        title_lbl.pack(side="left", padx=(10, 6))

        for drag_widget in (header, title_lbl):
            drag_widget.bind("<ButtonPress-1>", self._start_drag)
            drag_widget.bind("<B1-Motion>", self._do_drag)

        close_btn = ctk.CTkButton(
            header,
            text="✕",
            width=26,
            height=26,
            corner_radius=6,
            fg_color="transparent",
            hover_color=COLORS["btn_subtle_hover"],
            text_color=COLORS["text_muted"],
            font=font(12, "bold"),
            command=self.close,
        )
        close_btn.pack(side="right", padx=(2, 8))

        self.pin_btn = ctk.CTkButton(
            header,
            text="Pinned" if self.pinned else "Pin",
            width=48 if self.pinned else 40,
            height=26,
            corner_radius=6,
            fg_color=COLORS["pin_active"] if self.pinned else "transparent",
            hover_color=COLORS["btn_subtle_hover"],
            text_color=COLORS["pin_active_text"] if self.pinned else COLORS["text_muted"],
            font=font(11, "bold" if self.pinned else "normal"),
            command=self.toggle_pin,
        )
        self.pin_btn.pack(side="right", padx=2)

        if source_text and self.on_retranslate:
            self._syncing_controls = True
            self.style_menu = ctk.CTkOptionMenu(
                header,
                values=STYLE_LABELS,
                width=84,
                height=26,
                corner_radius=6,
                fg_color=COLORS["btn_subtle"],
                button_color=COLORS["btn_subtle"],
                button_hover_color=COLORS["btn_subtle_hover"],
                text_color=COLORS["text"],
                dropdown_fg_color=COLORS["surface"],
                dropdown_hover_color=COLORS["btn_subtle_hover"],
                dropdown_text_color=COLORS["text"],
                font=font(11),
                dropdown_font=font(11),
                command=self._on_style_change,
            )
            self.style_menu.set(STYLES[self.current_style]["label"])
            self.style_menu.pack(side="right", padx=3)
            self.style_menu.bind("<ButtonPress-1>", self._mark_dropdown_open, add="+")

            lang_values = list(LANGUAGES)
            if self.current_lang not in lang_values:
                lang_values.insert(0, self.current_lang)

            self.lang_menu = ctk.CTkOptionMenu(
                header,
                values=lang_values,
                width=112,
                height=26,
                corner_radius=6,
                fg_color=COLORS["btn_subtle"],
                button_color=COLORS["btn_subtle"],
                button_hover_color=COLORS["btn_subtle_hover"],
                text_color=COLORS["text"],
                dropdown_fg_color=COLORS["surface"],
                dropdown_hover_color=COLORS["btn_subtle_hover"],
                dropdown_text_color=COLORS["text"],
                font=font(11),
                dropdown_font=font(11),
                command=self._on_lang_change,
            )
            self.lang_menu.set(auto_swap_label or self.current_lang)
            self.lang_menu.pack(side="right", padx=3)
            self.lang_menu.bind("<ButtonPress-1>", self._mark_dropdown_open, add="+")
            self._syncing_controls = False

        ctk.CTkFrame(card, fg_color=COLORS["border"], height=1, corner_radius=0).pack(
            fill="x", padx=1
        )

        # ---- Optional truncation warning banner ----
        self.banner_frame = ctk.CTkFrame(
            card,
            fg_color=COLORS["warning_bg"],
            corner_radius=6,
        )
        self.banner_label = ctk.CTkLabel(
            self.banner_frame,
            text=f"Text truncated — translating the first {MAX_CHARS:,} characters.",
            font=font(11),
            text_color=COLORS["warning"],
            anchor="w",
        )
        self.banner_label.pack(fill="x", padx=10, pady=4)
        if truncated:
            self.banner_frame.pack(fill="x", padx=12, pady=(8, 0))

        # ---- Main selectable & auto-sizing translation textbox ----
        self.textbox = ctk.CTkTextbox(
            card,
            width=self.POPUP_WIDTH - 24,
            height=self.MIN_TEXT_HEIGHT,
            fg_color=COLORS["surface"],
            text_color=COLORS["text"],
            font=font(13),
            wrap="word",
            border_width=0,
            corner_radius=0,
            activate_scrollbars=True,
        )
        self.textbox.pack(fill="both", expand=True, padx=12, pady=(10, 6))
        self.textbox.bind("<Control-c>", self._on_ctrl_c)
        self.textbox.bind("<Control-C>", self._on_ctrl_c)

        # ---- Collapsible Original Text Section ----
        self.source_frame = ctk.CTkFrame(
            card,
            fg_color=COLORS["surface_alt"],
            corner_radius=8,
        )
        ctk.CTkLabel(
            self.source_frame,
            text="Original Text",
            font=font(10, "bold"),
            text_color=COLORS["text_muted"],
            anchor="w",
        ).pack(fill="x", padx=10, pady=(6, 0))
        self.source_box = ctk.CTkTextbox(
            self.source_frame,
            width=self.POPUP_WIDTH - 40,
            height=72,
            fg_color="transparent",
            text_color=COLORS["text_muted"],
            font=font(11),
            wrap="word",
            border_width=0,
        )
        self.source_box.pack(fill="x", padx=6, pady=(2, 6))
        if source_text:
            self.source_box.insert("1.0", source_text)
        self.source_box.configure(state="disabled")

        # ---- Bottom Action Bar ----
        footer = ctk.CTkFrame(card, fg_color="transparent")
        footer.pack(fill="x", padx=12, pady=(4, 10))

        self.copy_btn = ctk.CTkButton(
            footer,
            text="Copy",
            width=74,
            height=28,
            corner_radius=7,
            fg_color=COLORS["accent"],
            hover_color=COLORS["accent_hover"],
            text_color="#FFFFFF",
            font=font(12, "bold"),
            command=self.copy_all,
        )
        self.copy_btn.pack(side="left")

        if source_text:
            self.source_toggle_btn = ctk.CTkButton(
                footer,
                text="Original",
                width=74,
                height=28,
                corner_radius=7,
                fg_color=COLORS["btn_subtle"],
                hover_color=COLORS["btn_subtle_hover"],
                text_color=COLORS["text"],
                font=font(11),
                command=self.toggle_source,
            )
            self.source_toggle_btn.pack(side="left", padx=(6, 0))

        self.status_label = ctk.CTkLabel(
            footer,
            text=status,
            font=font(11),
            text_color=COLORS["text_muted"],
            anchor="e",
        )
        self.status_label.pack(side="right")

        w.bind("<Escape>", lambda _e: self.close())
        w.bind("<Control-Shift-C>", lambda _e: self.copy_all())
        w.bind("<Control-Shift-c>", lambda _e: self.copy_all())
        w.bind("<FocusIn>", lambda _e: setattr(self, "_dropdown_active", False))

        self._write_textbox(message)
        self._resize_textbox_now()

        if prev_pos is not None:
            w.geometry(f"+{prev_pos[0]}+{prev_pos[1]}")
        else:
            self._place()

        w.deiconify()
        style_window_native(w, rounded=True)
        w.lift()
        w.focus_force()

        w.after(320, lambda: self.win is w and w.bind("<FocusOut>", self._on_focus_out))

    def set_text(self, text: str, final: bool = False) -> None:
        if not self.win or not self.win.winfo_exists() or not self.textbox:
            return
        self.current_translation = text
        self._write_textbox(text)

        if final:
            if self._pending_resize_job:
                try:
                    self.win.after_cancel(self._pending_resize_job)
                except Exception:
                    pass
                self._pending_resize_job = None
            self._resize_textbox_now()
            self._place(respect_drag=True)
        else:
            if not self._pending_resize_job:
                self._pending_resize_job = self.win.after(45, self._throttled_resize)

    def set_status(self, status: str, is_error: bool = False) -> None:
        if not self.win or not self.win.winfo_exists() or not self.status_label:
            return
        self.status_label.configure(
            text=status,
            text_color=COLORS["danger"] if is_error else COLORS["text_muted"],
        )

    def _write_textbox(self, text: str) -> None:
        if not self.textbox:
            return
        yview = self.textbox._textbox.yview()
        at_bottom = yview[1] >= 0.98
        self.textbox.configure(state="normal")
        self.textbox.delete("1.0", "end")
        self.textbox.insert("1.0", text)
        self.textbox.configure(state="disabled")
        if at_bottom and self._last_box_height >= self.MAX_TEXT_HEIGHT:
            self.textbox._textbox.yview_moveto(1.0)

    def _throttled_resize(self) -> None:
        self._pending_resize_job = None
        if not self.win or not self.win.winfo_exists():
            return
        self._resize_textbox_now()
        self._place(respect_drag=True)

    def _resize_textbox_now(self) -> None:
        if not self.win or not self.textbox:
            return
        text = self.current_translation or ""
        try:
            self.win.update_idletasks()
            res = self.textbox._textbox.count("1.0", "end-1c", "displaylines")
            if isinstance(res, tuple) and res:
                display_lines = max(1, int(res[0]))
            elif isinstance(res, int):
                display_lines = max(1, res)
            else:
                display_lines = self._estimate_lines(text)
        except Exception:
            display_lines = self._estimate_lines(text)

        desired = display_lines * self.LINE_HEIGHT_PX + 20
        desired = max(self.MIN_TEXT_HEIGHT, min(self.MAX_TEXT_HEIGHT, desired))

        if abs(desired - self._last_box_height) >= 8 or desired in (
            self.MIN_TEXT_HEIGHT,
            self.MAX_TEXT_HEIGHT,
        ):
            self._last_box_height = desired
            self.textbox.configure(height=desired)

    @staticmethod
    def _estimate_lines(text: str, chars_per_line: int = 56) -> int:
        if not text:
            return 1
        total = 0
        for line in text.splitlines() or [""]:
            total += max(1, math.ceil(len(line) / chars_per_line))
        return total

    def _place(self, respect_drag: bool = False) -> None:
        w = self.win
        if not w or not w.winfo_exists():
            return
        w.update_idletasks()
        width = w.winfo_reqwidth()
        height = w.winfo_reqheight()

        if respect_drag and self._user_dragged:
            cur_x, cur_y = w.winfo_x(), w.winfo_y()
            mon_l, mon_t, mon_r, mon_b = get_monitor_work_area(
                cur_x + width // 2, cur_y + 20
            )
            margin = 8
            new_x = max(mon_l + margin, min(cur_x, mon_r - width - margin))
            new_y = max(mon_t + margin, min(cur_y, mon_b - height - margin))
            w.geometry(f"+{new_x}+{new_y}")
            return

        mon_l, mon_t, mon_r, mon_b = get_monitor_work_area(self._px, self._py)
        margin = 10

        x = self._px + 14
        if x + width > mon_r - margin:
            x = mon_r - width - margin
        x = max(mon_l + margin, x)

        y = self._py + 20
        if y + height > mon_b - margin:
            above_y = self._py - height - 16
            if above_y >= mon_t + margin:
                y = above_y
            else:
                y = mon_b - height - margin
        y = max(mon_t + margin, y)

        w.geometry(f"+{x}+{y}")

    # ------------------------------------------------------------------
    # Interactive controls
    # ------------------------------------------------------------------
    def _start_drag(self, event) -> None:
        if not self.win:
            return
        self._drag_offset_x = event.x_root - self.win.winfo_x()
        self._drag_offset_y = event.y_root - self.win.winfo_y()

    def _do_drag(self, event) -> None:
        if not self.win:
            return
        self._user_dragged = True
        nx = event.x_root - self._drag_offset_x
        ny = event.y_root - self._drag_offset_y
        self.win.geometry(f"+{nx}+{ny}")

    def toggle_pin(self) -> None:
        self.pinned = not self.pinned
        if self.pin_btn:
            self.pin_btn.configure(
                fg_color=COLORS["pin_active"] if self.pinned else "transparent",
                text_color=COLORS["pin_active_text"] if self.pinned else COLORS["text_muted"],
                font=font(11, "bold" if self.pinned else "normal"),
                text="Pinned" if self.pinned else "Pin",
                width=48 if self.pinned else 40,
            )

    def toggle_source(self) -> None:
        if not self.source_frame or not self.win:
            return
        self.source_visible = not self.source_visible
        if self.source_visible:
            children = self.source_frame.master.winfo_children()
            footer = children[-1]
            self.source_frame.pack(fill="x", padx=12, pady=(0, 4), before=footer)
            if self.source_toggle_btn:
                self.source_toggle_btn.configure(text="Hide original")
        else:
            self.source_frame.pack_forget()
            if self.source_toggle_btn:
                self.source_toggle_btn.configure(text="Original")
        self._place(respect_drag=True)

    def _mark_dropdown_open(self, _event=None) -> None:
        self._dropdown_active = True
        if self.win and self.win.winfo_exists():
            self.win.after(220, self._clear_dropdown_guard)

    def _clear_dropdown_guard(self) -> None:
        self._dropdown_active = False

    def _on_lang_change(self, selected_lang: str) -> None:
        self._dropdown_active = False
        if self._syncing_controls or not self.current_source or not self.on_retranslate:
            return
        self.current_lang = selected_lang
        if self.win and self.win.winfo_exists():
            self.win.focus_force()
        self.on_retranslate(self.current_source, self.current_lang, self.current_style)

    def _on_style_change(self, selected_label: str) -> None:
        self._dropdown_active = False
        if self._syncing_controls or not self.current_source or not self.on_retranslate:
            return
        self.current_style = LABEL_TO_STYLE.get(selected_label, "natural")
        if self.win and self.win.winfo_exists():
            self.win.focus_force()
        self.on_retranslate(self.current_source, self.current_lang, self.current_style)

    def _on_ctrl_c(self, _event=None):
        """Copy selected substring if highlighted, otherwise copy entire translation."""
        if self.textbox:
            try:
                sel = self.textbox._textbox.get("sel.first", "sel.last")
                if sel:
                    self._write_clip(sel)
                    self._flash_copied()
                    return "break"
            except tk.TclError:
                pass
        self.copy_all()
        return "break"

    def copy_all(self) -> None:
        if not self.current_translation:
            return
        self._write_clip(self.current_translation)
        self._flash_copied()

    @staticmethod
    def _write_clip(text: str) -> None:
        if not write_clipboard_text(text, exclude_history=False):
            try:
                pyperclip.copy(text)
            except Exception:
                pass

    def _flash_copied(self) -> None:
        if not self.copy_btn or not self.win or not self.win.winfo_exists():
            return
        if self._copy_reset_job:
            try:
                self.win.after_cancel(self._copy_reset_job)
            except Exception:
                pass
        self.copy_btn.configure(
            text="Copied ✓",
            fg_color=COLORS["success"],
            hover_color=COLORS["success"],
        )
        self._copy_reset_job = self.win.after(1500, self._reset_copy_btn)

    def _reset_copy_btn(self) -> None:
        self._copy_reset_job = None
        if self.copy_btn and self.win and self.win.winfo_exists():
            self.copy_btn.configure(
                text="Copy",
                fg_color=COLORS["accent"],
                hover_color=COLORS["accent_hover"],
            )

    def _on_focus_out(self, _event=None) -> None:
        if self.pinned or self._dropdown_active:
            return
        if self.win and self.win.winfo_exists():
            self.root.after(160, self._check_focus)

    def _check_focus(self) -> None:
        if not self.win or not self.win.winfo_exists():
            return
        if self.pinned or self._dropdown_active:
            return
        try:
            focused = self.win.focus_get()
        except Exception:
            focused = None
        if focused is None:
            self.close()
            return
        try:
            if focused.winfo_toplevel() is not self.win:
                self.close()
        except Exception:
            self.close()

    def close(self) -> None:
        if self.win:
            try:
                if self._pending_resize_job:
                    self.win.after_cancel(self._pending_resize_job)
                if self._copy_reset_job:
                    self.win.after_cancel(self._copy_reset_job)
            except Exception:
                pass
            try:
                self.win.destroy()
            except Exception:
                pass
        self.win = None
        self.textbox = None
        self.source_box = None
        self.source_frame = None
        self.banner_frame = None
        self.banner_label = None
        self.copy_btn = None
        self.pin_btn = None
        self.source_toggle_btn = None
        self.status_label = None
        self.lang_menu = None
        self.style_menu = None
        self._pending_resize_job = None
        self._copy_reset_job = None
