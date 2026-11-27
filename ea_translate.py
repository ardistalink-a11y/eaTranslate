"""
eaTranslate v1.0.0
------------------
Highlight text anywhere on Windows, press a global hotkey, and get a fast,
natural-sounding translation powered by the Google Gemini API in a modern
floating popup right next to your cursor.

Run:      python ea_translate.py        (or double-click eaTranslate.vbs)
Install:  pip install -r requirements.txt
"""

from __future__ import annotations

import os
import queue
import sys
import threading
import time
import traceback

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
if SCRIPT_DIR not in sys.path:
    sys.path.insert(0, SCRIPT_DIR)

# Enable Per-Monitor V2 DPI awareness BEFORE importing/instantiating Tkinter/CustomTkinter
from core.win32_utils import (  # noqa: E402
    SingleInstanceLock,
    enable_dpi_awareness,
    grab_selection,
    show_info_messagebox,
)

enable_dpi_awareness()

import customtkinter as ctk  # noqa: E402
import keyboard  # noqa: E402
import pystray  # noqa: E402
from PIL import Image, ImageDraw  # noqa: E402

from core.config import (  # noqa: E402
    APP_NAME,
    CONFIG_DIR,
    MAX_CHARS,
    QUICK_LANGUAGES,
    STYLE_KEYS,
    STYLES,
    get_effective_api_key,
    load_config,
    save_config,
    short_lang_code,
)
from core.history import HistoryStore  # noqa: E402
from core.translator import Translator, friendly_error  # noqa: E402
from ui.history_window import HistoryWindow  # noqa: E402
from ui.popup import TranslationPopup  # noqa: E402
from ui.quick_input import QuickInputWindow  # noqa: E402
from ui.settings import SettingsWindow  # noqa: E402
from ui.theme import apply_appearance  # noqa: E402


def make_icon_image() -> Image.Image:
    """Create a crisp supersampled tray icon (256 -> 64px LANCZOS)."""
    size = 256
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)

    d.rounded_rectangle(
        (16, 16, size - 16, size - 16),
        radius=56,
        fill=(37, 99, 235, 255),
        outline=(96, 165, 250, 255),
        width=8,
    )
    d.rounded_rectangle((68, 66, 188, 96), radius=12, fill=(255, 255, 255, 255))
    d.rounded_rectangle((112, 86, 144, 194), radius=12, fill=(255, 255, 255, 255))
    return img.resize((64, 64), Image.Resampling.LANCZOS)


class EaTranslateApp:
    def __init__(self, instance_lock: SingleInstanceLock) -> None:
        self.instance_lock = instance_lock
        self.script_path = os.path.abspath(__file__)
        self.cfg = load_config()
        apply_appearance(self.cfg.get("appearance", "Dark"))

        self.q: queue.Queue = queue.Queue()
        self.root = ctk.CTk()
        self.root.withdraw()

        self.translator = Translator()
        self.history = HistoryStore()
        self.popup = TranslationPopup(self.root, on_retranslate=self._on_popup_retranslate)

        self.settings_win: SettingsWindow | None = None
        self.history_win: HistoryWindow | None = None
        self.quick_input_win: QuickInputWindow | None = None

        self.hotkey_handles: list = []
        self.grab_lock = threading.Lock()
        self.job_lock = threading.Lock()
        self.job = 0
        self._cancel_event: threading.Event | None = None
        self.icon: pystray.Icon | None = None

    # ------------------------------------------------------------------
    # Thread-safe UI dispatch
    # ------------------------------------------------------------------
    def ui(self, fn) -> None:
        self.q.put(fn)

    def _poll(self) -> None:
        try:
            while True:
                fn = self.q.get_nowait()
                try:
                    fn()
                except Exception as e:
                    print(f"[ui error] {e}", file=sys.stderr)
        except queue.Empty:
            pass
        self.root.after(25, self._poll)

    # ------------------------------------------------------------------
    # Global Hotkeys
    # ------------------------------------------------------------------
    def register_hotkeys(self) -> bool:
        self.unregister_hotkeys()
        ok = True

        main_hk = str(self.cfg.get("hotkey", "")).strip()
        if main_hk:
            try:
                h = keyboard.add_hotkey(main_hk, self._on_main_hotkey)
                self.hotkey_handles.append(h)
                print(f"[hotkey] main registered: {main_hk}")
            except Exception as e:
                ok = False
                self.ui(
                    lambda err=e, hk=main_hk: self.popup.show(
                        f"Failed to register main shortcut '{hk}':\n{err}",
                        status="Shortcut error",
                    )
                )

        quick_hk = str(self.cfg.get("quick_hotkey", "")).strip()
        if quick_hk and quick_hk.lower() != main_hk.lower():
            try:
                h2 = keyboard.add_hotkey(quick_hk, self._on_quick_hotkey)
                self.hotkey_handles.append(h2)
                print(f"[hotkey] quick input registered: {quick_hk}")
            except Exception as e:
                print(f"[hotkey] quick input failed ({quick_hk}): {e}")

        return ok

    def unregister_hotkeys(self) -> None:
        for h in self.hotkey_handles:
            try:
                keyboard.remove_hotkey(h)
            except Exception:
                pass
        self.hotkey_handles.clear()

    def _on_main_hotkey(self) -> None:
        threading.Thread(target=self._handle_selection_hotkey, daemon=True).start()

    def _on_quick_hotkey(self) -> None:
        self.ui(self.open_quick_input)

    # ------------------------------------------------------------------
    # Job management (cancels previous streaming call cleanly)
    # ------------------------------------------------------------------
    def _begin_job(self) -> tuple[int, threading.Event]:
        with self.job_lock:
            if self._cancel_event is not None:
                self._cancel_event.set()
            self.job += 1
            ev = threading.Event()
            self._cancel_event = ev
            return self.job, ev

    def _is_current_job(self, job_id: int) -> bool:
        with self.job_lock:
            return self.job == job_id

    # ------------------------------------------------------------------
    # Translation flows
    # ------------------------------------------------------------------
    def _handle_selection_hotkey(self) -> None:
        try:
            if not self.grab_lock.acquire(blocking=False):
                return
            try:
                cfg = dict(self.cfg)
                if not get_effective_api_key(cfg):
                    self.ui(self._need_key)
                    return
                text = grab_selection()
            finally:
                self.grab_lock.release()

            if not text:
                self.ui(
                    lambda: self.popup.show(
                        "No text selected.\nHighlight some text first, then press your shortcut.",
                        status="Esc to close",
                    )
                )
                return

            self._run_translation(text=text, cfg=cfg, keep_position=False)
        except Exception as e:
            traceback.print_exc()
            msg = friendly_error(e)
            self.ui(
                lambda m=msg: self.popup.show(
                    f"Something went wrong:\n{m}", status="Error"
                )
            )

    def translate_text_async(
        self,
        text: str,
        target_override: str | None = None,
        style_override: str | None = None,
        keep_position: bool = False,
    ) -> None:
        cfg = dict(self.cfg)
        if not get_effective_api_key(cfg):
            self._need_key()
            return
        threading.Thread(
            target=self._run_translation,
            kwargs=dict(
                text=text,
                cfg=cfg,
                target_override=target_override,
                style_override=style_override,
                keep_position=keep_position,
            ),
            daemon=True,
        ).start()

    def _on_popup_retranslate(
        self, source_text: str, target_lang: str, style: str
    ) -> None:
        self.translate_text_async(
            text=source_text,
            target_override=target_lang,
            style_override=style,
            keep_position=True,
        )

    def _run_translation(
        self,
        text: str,
        cfg: dict,
        target_override: str | None = None,
        style_override: str | None = None,
        keep_position: bool = False,
    ) -> None:
        job_id, cancel_ev = self._begin_job()

        truncated = len(text) > MAX_CHARS
        payload = text[:MAX_CHARS]
        effective_lang = (target_override or cfg.get("target_language") or "English").strip()
        effective_style = style_override or cfg.get("style") or "natural"
        auto_swap = bool(cfg.get("auto_swap_language", False)) and not target_override
        sec_lang = str(cfg.get("secondary_language", "Spanish")).strip()

        swap_label = None
        if auto_swap and sec_lang.lower() != effective_lang.lower():
            swap_label = f"{short_lang_code(effective_lang)} ↔ {short_lang_code(sec_lang)}"

        # Instant in-memory cache hit -> show result immediately (0.0s)
        cached = self.translator.get_cached(
            payload,
            cfg,
            target_override=target_override,
            style_override=style_override,
            allow_auto_swap=auto_swap,
        )
        if cached is not None:
            self.ui(
                lambda c=cached: self._is_current_job(job_id)
                and self.popup.show(
                    message=c,
                    source_text=payload,
                    target_language=effective_lang,
                    style=effective_style,
                    truncated=truncated,
                    status="Instant (cached) · Esc to close",
                    keep_position=keep_position,
                    auto_swap_label=swap_label,
                )
            )
            return

        self.ui(
            lambda: self._is_current_job(job_id)
            and self.popup.show(
                message="Translating...",
                source_text=payload,
                target_language=effective_lang,
                style=effective_style,
                truncated=truncated,
                status="Connecting to Gemini...",
                keep_position=keep_position,
                auto_swap_label=swap_label,
            )
        )

        acc = ""
        t0 = time.monotonic()
        try:
            for piece in self.translator.stream(
                payload,
                cfg,
                cancel_event=cancel_ev,
                target_override=target_override,
                style_override=style_override,
                allow_auto_swap=auto_swap,
            ):
                if cancel_ev.is_set() or not self._is_current_job(job_id):
                    return
                acc += piece
                snapshot = acc
                self.ui(
                    lambda a=snapshot: self._is_current_job(job_id)
                    and self.popup.set_text(a, final=False)
                )

            if cancel_ev.is_set() or not self._is_current_job(job_id):
                return

            elapsed = time.monotonic() - t0
            final_text = acc.strip()
            if not final_text:
                self.ui(
                    lambda: self._is_current_job(job_id)
                    and (
                        self.popup.set_text("(No output)", final=True),
                        self.popup.set_status("Done"),
                    )
                )
                return

            lang_record = (
                f"{effective_lang} ↔ {sec_lang}"
                if auto_swap and sec_lang.lower() != effective_lang.lower()
                else effective_lang
            )
            self.history.add(
                source=payload,
                translation=final_text,
                target_language=lang_record,
                style=effective_style,
                model=str(cfg.get("model", "")),
            )

            def finalize_ui():
                if not self._is_current_job(job_id):
                    return
                self.popup.set_text(final_text, final=True)
                self.popup.set_status(f"Done · {elapsed:.2f}s · Esc to close")
                if self.history_win and self.history_win.alive:
                    self.history_win.refresh()

            self.ui(finalize_ui)
        except Exception as e:
            if cancel_ev.is_set() or not self._is_current_job(job_id):
                return
            msg = friendly_error(e)

            def show_err():
                if not self._is_current_job(job_id):
                    return
                self.popup.set_text(f"Translation failed:\n{msg}", final=True)
                self.popup.set_status("Error", is_error=True)

            self.ui(show_err)

    def _need_key(self) -> None:
        self.popup.show(
            "Gemini API key is not set yet.\nPlease enter your own API key in Settings.",
            status="API key required",
        )
        self.open_settings()

    # ------------------------------------------------------------------
    # Windows (Settings, History, Quick Input)
    # ------------------------------------------------------------------
    def open_settings(self) -> None:
        if self.settings_win and self.settings_win.alive:
            self.settings_win.win.lift()
            self.settings_win.win.focus_force()
            return
        self.settings_win = SettingsWindow(self)

    def open_history(self) -> None:
        if self.history_win and self.history_win.alive:
            self.history_win.win.lift()
            self.history_win.win.focus_force()
            return
        self.history_win = HistoryWindow(self)

    def open_quick_input(self) -> None:
        if self.quick_input_win and self.quick_input_win.alive:
            self.quick_input_win.win.lift()
            self.quick_input_win.win.focus_force()
            return
        self.quick_input_win = QuickInputWindow(self)

    # ------------------------------------------------------------------
    # Quick config actions from System Tray
    # ------------------------------------------------------------------
    def _set_quick_language(self, lang: str) -> None:
        self.cfg["target_language"] = lang
        save_config(self.cfg)
        self.refresh_tray_menu()

    def _set_quick_style(self, style_key: str) -> None:
        self.cfg["style"] = style_key
        save_config(self.cfg)
        self.refresh_tray_menu()

    def _toggle_auto_swap(self) -> None:
        self.cfg["auto_swap_language"] = not bool(self.cfg.get("auto_swap_language", False))
        save_config(self.cfg)
        self.refresh_tray_menu()

    def _build_tray_menu(self) -> pystray.Menu:
        def make_lang_action(lang: str):
            return lambda _icon, _item: self.ui(lambda: self._set_quick_language(lang))

        def make_lang_checked(lang: str):
            return lambda _item: self.cfg.get("target_language") == lang

        def make_style_action(style_key: str):
            return lambda _icon, _item: self.ui(lambda: self._set_quick_style(style_key))

        def make_style_checked(style_key: str):
            return lambda _item: self.cfg.get("style", "natural") == style_key

        lang_items = [
            pystray.MenuItem(
                lang,
                make_lang_action(lang),
                checked=make_lang_checked(lang),
                radio=True,
            )
            for lang in QUICK_LANGUAGES
        ]

        style_items = [
            pystray.MenuItem(
                f"{STYLES[k]['label']} — {STYLES[k]['desc']}",
                make_style_action(k),
                checked=make_style_checked(k),
                radio=True,
            )
            for k in STYLE_KEYS
        ]

        return pystray.Menu(
            pystray.MenuItem("Quick Translate", lambda: self.ui(self.open_quick_input)),
            pystray.MenuItem("Translation History", lambda: self.ui(self.open_history)),
            pystray.Menu.SEPARATOR,
            pystray.MenuItem("Target Language", pystray.Menu(*lang_items)),
            pystray.MenuItem("Translation Style", pystray.Menu(*style_items)),
            pystray.MenuItem(
                "Smart 2-Way Auto-Swap (↔)",
                lambda: self.ui(self._toggle_auto_swap),
                checked=lambda _item: bool(self.cfg.get("auto_swap_language", False)),
            ),
            pystray.Menu.SEPARATOR,
            pystray.MenuItem(
                "Settings", lambda: self.ui(self.open_settings), default=True
            ),
            pystray.MenuItem("Quit", lambda: self.ui(self.quit)),
        )

    def refresh_tray_menu(self) -> None:
        if self.icon:
            try:
                self.icon.menu = self._build_tray_menu()
                self.icon.update_menu()
            except Exception:
                pass

    # ------------------------------------------------------------------
    # Run & Shutdown
    # ------------------------------------------------------------------
    def quit(self) -> None:
        with self.job_lock:
            if self._cancel_event is not None:
                self._cancel_event.set()
        self.unregister_hotkeys()
        try:
            keyboard.unhook_all()
        except Exception:
            pass
        try:
            if self.icon:
                self.icon.stop()
        except Exception:
            pass
        self.popup.close()
        self.instance_lock.release()
        try:
            self.root.quit()
        except Exception:
            pass

    def run(self, silent: bool = False) -> None:
        self.icon = pystray.Icon(
            APP_NAME,
            make_icon_image(),
            f"{APP_NAME} ({self.cfg.get('hotkey', 'ctrl+alt+t')})",
            menu=self._build_tray_menu(),
        )
        self.icon.run_detached()

        self.register_hotkeys()
        threading.Thread(
            target=self.translator.warm_up, args=(dict(self.cfg),), daemon=True
        ).start()
        if not silent or not get_effective_api_key(self.cfg):
            self.open_settings()

        def notify_ready():
            try:
                if self.icon and self.icon.visible:
                    hk = self.cfg.get("hotkey", "ctrl+alt+t")
                    self.icon.notify(
                        f"Running in the background. Select text and press {hk}.",
                        APP_NAME,
                    )
            except Exception:
                pass

        if silent:
            self.root.after(1200, notify_ready)

        self.root.after(25, self._poll)
        self.root.mainloop()


def main() -> None:
    silent = "--silent" in sys.argv
    lock = SingleInstanceLock()
    if not lock.acquire():
        show_info_messagebox(
            APP_NAME,
            f"{APP_NAME} is already running in the System Tray (bottom-right corner).",
        )
        return

    try:
        app = EaTranslateApp(lock)
        app.run(silent=silent)
    except Exception:
        err_text = traceback.format_exc()
        log_path = os.path.join(CONFIG_DIR, "error.log")
        try:
            os.makedirs(CONFIG_DIR, exist_ok=True)
            with open(log_path, "w", encoding="utf-8") as f:
                f.write(err_text)
        except OSError:
            pass
        show_info_messagebox(
            f"{APP_NAME} — Error",
            f"Failed to launch {APP_NAME}:\n\n{err_text[-600:]}\n\nLog saved to:\n{log_path}",
        )
    finally:
        lock.release()


if __name__ == "__main__":
    main()
