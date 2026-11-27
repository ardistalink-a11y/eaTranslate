"""Cohesive CustomTkinter theme palette and helpers for eaTranslate."""

from __future__ import annotations

import customtkinter as ctk

from core.win32_utils import apply_dwm_styling

# (Light mode color, Dark mode color)
COLORS = {
    "bg": ("#F5F7FA", "#16181D"),
    "surface": ("#FFFFFF", "#1E2128"),
    "surface_alt": ("#EEF1F6", "#262A34"),
    "header": ("#F0F3F8", "#1A1D24"),
    "border": ("#D5DCE6", "#313644"),
    "text": ("#151922", "#F1F3F8"),
    "text_muted": ("#5A6475", "#9AA3B5"),
    "accent": ("#2563EB", "#3B82F6"),
    "accent_hover": ("#1D4ED8", "#2563EB"),
    "success": ("#15803D", "#22C55E"),
    "success_bg": ("#DCFCE7", "#143523"),
    "warning": ("#B45309", "#F59E0B"),
    "warning_bg": ("#FEF3C7", "#352811"),
    "danger": ("#DC2626", "#EF4444"),
    "danger_hover": ("#B91C1C", "#DC2626"),
    "btn_subtle": ("#E5E9F0", "#2A2F3B"),
    "btn_subtle_hover": ("#D6DCE8", "#363C4C"),
    "pin_active": ("#DBEAFE", "#1E3A5F"),
    "pin_active_text": ("#1D4ED8", "#60A5FA"),
}

FONT_FAMILY = "Segoe UI"


def font(size: int = 13, weight: str = "normal") -> ctk.CTkFont:
    return ctk.CTkFont(family=FONT_FAMILY, size=size, weight=weight)


def apply_appearance(mode: str) -> None:
    """Apply Dark / Light / System appearance globally."""
    valid = mode if mode in ("Dark", "Light", "System") else "Dark"
    ctk.set_appearance_mode(valid)
    ctk.set_default_color_theme("blue")


def is_dark_active() -> bool:
    return ctk.get_appearance_mode().lower() == "dark"


def style_window_native(window, rounded: bool = True) -> None:
    """Apply Windows DWM dark titlebar & rounded corners matching active theme."""
    apply_dwm_styling(window, dark=is_dark_active(), rounded=rounded)
