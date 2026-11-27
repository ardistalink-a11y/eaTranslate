"""Windows-specific utilities: HiDPI, single-instance mutex, multi-monitor geometry,
DWM styling, autostart registry, and clipboard-safe selection grabbing.
"""

from __future__ import annotations

import ctypes
import ctypes.wintypes as wt
import os
import sys
import threading
import time
import winreg

# ---------------------------------------------------------------------------
# Win32 constants & structures
# ---------------------------------------------------------------------------
CF_TEXT = 1
CF_UNICODETEXT = 13
CF_DIB = 8
CF_DIBV5 = 17
CF_HDROP = 15

GMEM_MOVEABLE = 0x0002
MONITOR_DEFAULTTONEAREST = 2
ERROR_ALREADY_EXISTS = 183

INPUT_KEYBOARD = 1
KEYEVENTF_KEYUP = 0x0002

VK_SHIFT = 0x10
VK_CONTROL = 0x11
VK_MENU = 0x12  # Alt
VK_LWIN = 0x5B
VK_RWIN = 0x5C
VK_C = 0x43

DWMWA_USE_IMMERSIVE_DARK_MODE = 20
DWMWA_WINDOW_CORNER_PREFERENCE = 33
DWMWCP_ROUND = 2

MAX_SNAPSHOT_FORMAT_BYTES = 32 * 1024 * 1024  # 32 MB safety cap per format

_IS_WINDOWS = sys.platform == "win32"


class POINT(ctypes.Structure):
    _fields_ = [("x", wt.LONG), ("y", wt.LONG)]


class RECT(ctypes.Structure):
    _fields_ = [
        ("left", wt.LONG),
        ("top", wt.LONG),
        ("right", wt.LONG),
        ("bottom", wt.LONG),
    ]


class MONITORINFO(ctypes.Structure):
    _fields_ = [
        ("cbSize", wt.DWORD),
        ("rcMonitor", RECT),
        ("rcWork", RECT),
        ("dwFlags", wt.DWORD),
    ]


class KEYBDINPUT(ctypes.Structure):
    _fields_ = [
        ("wVk", wt.WORD),
        ("wScan", wt.WORD),
        ("dwFlags", wt.DWORD),
        ("time", wt.DWORD),
        ("dwExtraInfo", ctypes.c_size_t),
    ]


class MOUSEINPUT(ctypes.Structure):
    _fields_ = [
        ("dx", wt.LONG),
        ("dy", wt.LONG),
        ("mouseData", wt.DWORD),
        ("dwFlags", wt.DWORD),
        ("time", wt.DWORD),
        ("dwExtraInfo", ctypes.c_size_t),
    ]


class HARDWAREINPUT(ctypes.Structure):
    _fields_ = [
        ("uMsg", wt.DWORD),
        ("wParamL", wt.WORD),
        ("wParamH", wt.WORD),
    ]


class _INPUT_UNION(ctypes.Union):
    _fields_ = [
        ("ki", KEYBDINPUT),
        ("mi", MOUSEINPUT),
        ("hi", HARDWAREINPUT),
    ]


class INPUT(ctypes.Structure):
    _anonymous_ = ("_u",)
    _fields_ = [("type", wt.DWORD), ("_u", _INPUT_UNION)]


if _IS_WINDOWS:
    _user32 = ctypes.WinDLL("user32", use_last_error=True)
    _kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)

    _user32.GetCursorPos.argtypes = [ctypes.POINTER(POINT)]
    _user32.GetCursorPos.restype = wt.BOOL

    _user32.MonitorFromPoint.argtypes = [POINT, wt.DWORD]
    _user32.MonitorFromPoint.restype = wt.HANDLE

    _user32.GetMonitorInfoW.argtypes = [wt.HANDLE, ctypes.POINTER(MONITORINFO)]
    _user32.GetMonitorInfoW.restype = wt.BOOL

    _user32.GetAsyncKeyState.argtypes = [ctypes.c_int]
    _user32.GetAsyncKeyState.restype = ctypes.c_short

    _user32.SendInput.argtypes = [wt.UINT, ctypes.POINTER(INPUT), ctypes.c_int]
    _user32.SendInput.restype = wt.UINT

    _user32.GetClipboardSequenceNumber.argtypes = []
    _user32.GetClipboardSequenceNumber.restype = wt.DWORD

    _user32.OpenClipboard.argtypes = [wt.HWND]
    _user32.OpenClipboard.restype = wt.BOOL

    _user32.CloseClipboard.argtypes = []
    _user32.CloseClipboard.restype = wt.BOOL

    _user32.EmptyClipboard.argtypes = []
    _user32.EmptyClipboard.restype = wt.BOOL

    _user32.IsClipboardFormatAvailable.argtypes = [wt.UINT]
    _user32.IsClipboardFormatAvailable.restype = wt.BOOL

    _user32.GetClipboardData.argtypes = [wt.UINT]
    _user32.GetClipboardData.restype = wt.HANDLE

    _user32.SetClipboardData.argtypes = [wt.UINT, wt.HANDLE]
    _user32.SetClipboardData.restype = wt.HANDLE

    _user32.RegisterClipboardFormatW.argtypes = [wt.LPCWSTR]
    _user32.RegisterClipboardFormatW.restype = wt.UINT

    _user32.MessageBoxW.argtypes = [wt.HWND, wt.LPCWSTR, wt.LPCWSTR, wt.UINT]
    _user32.MessageBoxW.restype = ctypes.c_int

    _user32.GetParent.argtypes = [wt.HWND]
    _user32.GetParent.restype = wt.HWND

    _kernel32.GlobalAlloc.argtypes = [wt.UINT, ctypes.c_size_t]
    _kernel32.GlobalAlloc.restype = wt.HANDLE

    _kernel32.GlobalFree.argtypes = [wt.HANDLE]
    _kernel32.GlobalFree.restype = wt.HANDLE

    _kernel32.GlobalLock.argtypes = [wt.HANDLE]
    _kernel32.GlobalLock.restype = ctypes.c_void_p

    _kernel32.GlobalUnlock.argtypes = [wt.HANDLE]
    _kernel32.GlobalUnlock.restype = wt.BOOL

    _kernel32.GlobalSize.argtypes = [wt.HANDLE]
    _kernel32.GlobalSize.restype = ctypes.c_size_t

    _kernel32.CreateMutexW.argtypes = [ctypes.c_void_p, wt.BOOL, wt.LPCWSTR]
    _kernel32.CreateMutexW.restype = wt.HANDLE

    _kernel32.CloseHandle.argtypes = [wt.HANDLE]
    _kernel32.CloseHandle.restype = wt.BOOL

    _CF_EXCLUDE_MONITOR = _user32.RegisterClipboardFormatW(
        "ExcludeClipboardContentFromMonitorProcessing"
    )
    _CF_CAN_INCLUDE_HISTORY = _user32.RegisterClipboardFormatW(
        "CanIncludeInClipboardHistory"
    )
    _CF_CAN_UPLOAD_CLOUD = _user32.RegisterClipboardFormatW(
        "CanUploadToCloudClipboard"
    )
    _CF_PNG = _user32.RegisterClipboardFormatW("PNG")
    _CF_HTML = _user32.RegisterClipboardFormatW("HTML Format")
else:
    _user32 = None
    _kernel32 = None
    _CF_EXCLUDE_MONITOR = 0
    _CF_CAN_INCLUDE_HISTORY = 0
    _CF_CAN_UPLOAD_CLOUD = 0
    _CF_PNG = 0
    _CF_HTML = 0


# ---------------------------------------------------------------------------
# DPI Awareness (MUST be called BEFORE creating Tk/CTk root)
# ---------------------------------------------------------------------------
def enable_dpi_awareness() -> None:
    """Enable Per-Monitor V2 DPI awareness before any GUI window is created."""
    if not _IS_WINDOWS:
        return
    try:
        _user32.SetProcessDpiAwarenessContext.argtypes = [ctypes.c_void_p]
        _user32.SetProcessDpiAwarenessContext.restype = wt.BOOL
        if _user32.SetProcessDpiAwarenessContext(ctypes.c_void_p(-4)):
            return
    except Exception:
        pass
    try:
        shcore = ctypes.WinDLL("shcore")
        shcore.SetProcessDpiAwareness(2)
        return
    except Exception:
        pass
    try:
        shcore = ctypes.WinDLL("shcore")
        shcore.SetProcessDpiAwareness(1)
    except Exception:
        pass


# ---------------------------------------------------------------------------
# Single-Instance Mutex
# ---------------------------------------------------------------------------
class SingleInstanceLock:
    """Ensure only one instance of eaTranslate runs per user session."""

    def __init__(self, mutex_name: str = "Local\\eaTranslate_Mutex_v1"):
        self._name = mutex_name
        self._handle = None
        self.already_running = False

    def acquire(self) -> bool:
        if not _IS_WINDOWS:
            return True
        ctypes.set_last_error(0)
        handle = _kernel32.CreateMutexW(None, False, self._name)
        err = ctypes.get_last_error()
        if not handle:
            return True
        self._handle = handle
        if err == ERROR_ALREADY_EXISTS:
            self.already_running = True
            return False
        return True

    def release(self) -> None:
        if _IS_WINDOWS and self._handle:
            try:
                _kernel32.CloseHandle(self._handle)
            except Exception:
                pass
            self._handle = None


def show_info_messagebox(title: str, message: str) -> None:
    if _IS_WINDOWS:
        _user32.MessageBoxW(None, message, title, 0x00000040)


# ---------------------------------------------------------------------------
# Multi-monitor geometry & cursor position
# ---------------------------------------------------------------------------
def get_cursor_pos() -> tuple[int, int]:
    """Return physical screen coordinates of the mouse pointer."""
    if not _IS_WINDOWS:
        return (100, 100)
    pt = POINT()
    if _user32.GetCursorPos(ctypes.byref(pt)):
        return (int(pt.x), int(pt.y))
    return (100, 100)


def get_monitor_work_area(px: int, py: int) -> tuple[int, int, int, int]:
    """Return (left, top, right, bottom) work area of the monitor containing (px, py)."""
    if not _IS_WINDOWS:
        return (0, 0, 1920, 1040)
    pt = POINT(int(px), int(py))
    hmon = _user32.MonitorFromPoint(pt, MONITOR_DEFAULTTONEAREST)
    if hmon:
        info = MONITORINFO()
        info.cbSize = ctypes.sizeof(MONITORINFO)
        if _user32.GetMonitorInfoW(hmon, ctypes.byref(info)):
            r = info.rcWork
            return (int(r.left), int(r.top), int(r.right), int(r.bottom))
    return (0, 0, 1920, 1040)


# ---------------------------------------------------------------------------
# DWM Window styling (Windows 10/11 dark titlebar & smooth rounded corners)
# ---------------------------------------------------------------------------
def apply_dwm_styling(window, dark: bool = True, rounded: bool = True) -> None:
    """Apply native Windows 11 rounded corners and dark/light titlebar."""
    if not _IS_WINDOWS:
        return
    try:
        window.update_idletasks()
        hwnd = window.winfo_id()
        parent = _user32.GetParent(hwnd)
        target_hwnd = parent if parent else hwnd

        dwmapi = ctypes.WinDLL("dwmapi")
        dwmapi.DwmSetWindowAttribute.argtypes = [
            wt.HWND,
            wt.DWORD,
            ctypes.c_void_p,
            wt.DWORD,
        ]
        dwmapi.DwmSetWindowAttribute.restype = ctypes.c_long

        dark_val = ctypes.c_int(1 if dark else 0)
        dwmapi.DwmSetWindowAttribute(
            target_hwnd,
            DWMWA_USE_IMMERSIVE_DARK_MODE,
            ctypes.byref(dark_val),
            ctypes.sizeof(dark_val),
        )
        if rounded:
            corner_val = ctypes.c_int(DWMWCP_ROUND)
            dwmapi.DwmSetWindowAttribute(
                target_hwnd,
                DWMWA_WINDOW_CORNER_PREFERENCE,
                ctypes.byref(corner_val),
                ctypes.sizeof(corner_val),
            )
    except Exception:
        pass


# ---------------------------------------------------------------------------
# Safe Clipboard helpers (preserves images/files, avoids Win+V pollution)
# ---------------------------------------------------------------------------
def _open_clipboard_retry(retries: int = 18, delay: float = 0.015) -> bool:
    for _ in range(retries):
        if _user32.OpenClipboard(None):
            return True
        time.sleep(delay)
    return False


def _set_global_bytes(fmt: int, data: bytes) -> bool:
    hmem = _kernel32.GlobalAlloc(GMEM_MOVEABLE, len(data))
    if not hmem:
        return False
    ptr = _kernel32.GlobalLock(hmem)
    if not ptr:
        _kernel32.GlobalFree(hmem)
        return False
    try:
        ctypes.memmove(ptr, data, len(data))
    finally:
        _kernel32.GlobalUnlock(hmem)
    if not _user32.SetClipboardData(fmt, hmem):
        _kernel32.GlobalFree(hmem)
        return False
    return True


def _mark_exclude_from_history() -> None:
    """Prevent restored/internal clipboard writes from duplicating in Win+V history."""
    zero_dword = (0).to_bytes(4, "little")
    for fmt in (_CF_EXCLUDE_MONITOR, _CF_CAN_INCLUDE_HISTORY, _CF_CAN_UPLOAD_CLOUD):
        if fmt:
            _set_global_bytes(fmt, zero_dword)


def _snapshot_clipboard() -> list[tuple[int, bytes]]:
    """Snapshot common memory-backed clipboard formats (text, images, file drops, HTML)."""
    if not _IS_WINDOWS:
        return []
    formats_to_save = [
        CF_UNICODETEXT,
        CF_DIBV5,
        CF_DIB,
        CF_HDROP,
    ]
    if _CF_PNG:
        formats_to_save.append(_CF_PNG)
    if _CF_HTML:
        formats_to_save.append(_CF_HTML)

    saved: list[tuple[int, bytes]] = []
    if not _open_clipboard_retry(retries=8, delay=0.01):
        return saved
    try:
        for fmt in formats_to_save:
            if not _user32.IsClipboardFormatAvailable(fmt):
                continue
            hdata = _user32.GetClipboardData(fmt)
            if not hdata:
                continue
            size = _kernel32.GlobalSize(hdata)
            if size <= 0 or size > MAX_SNAPSHOT_FORMAT_BYTES:
                continue
            ptr = _kernel32.GlobalLock(hdata)
            if not ptr:
                continue
            try:
                raw = ctypes.string_at(ptr, size)
                saved.append((fmt, raw))
            finally:
                _kernel32.GlobalUnlock(hdata)
    finally:
        _user32.CloseClipboard()
    return saved


def _restore_clipboard(snapshot: list[tuple[int, bytes]]) -> None:
    """Restore previously snapshotted clipboard data without polluting Win+V history."""
    if not _IS_WINDOWS:
        return
    if not _open_clipboard_retry(retries=15, delay=0.015):
        return
    try:
        _user32.EmptyClipboard()
        for fmt, raw in snapshot:
            _set_global_bytes(fmt, raw)
        _mark_exclude_from_history()
    finally:
        _user32.CloseClipboard()


def read_clipboard_text() -> str:
    """Read CF_UNICODETEXT directly via Win32."""
    if not _IS_WINDOWS:
        return ""
    if not _open_clipboard_retry():
        return ""
    try:
        if not _user32.IsClipboardFormatAvailable(CF_UNICODETEXT):
            return ""
        hdata = _user32.GetClipboardData(CF_UNICODETEXT)
        if not hdata:
            return ""
        ptr = _kernel32.GlobalLock(hdata)
        if not ptr:
            return ""
        try:
            return ctypes.wstring_at(ptr)
        finally:
            _kernel32.GlobalUnlock(hdata)
    finally:
        _user32.CloseClipboard()


def write_clipboard_text(text: str, exclude_history: bool = False) -> bool:
    """Write Unicode text to Windows clipboard reliably."""
    if not _IS_WINDOWS:
        return False
    encoded = (text + "\x00").encode("utf-16-le")
    if not _open_clipboard_retry():
        return False
    try:
        _user32.EmptyClipboard()
        ok = _set_global_bytes(CF_UNICODETEXT, encoded)
        if ok and exclude_history:
            _mark_exclude_from_history()
        return ok
    finally:
        _user32.CloseClipboard()


def wait_modifiers_released(timeout: float = 1.5) -> None:
    """Wait until Ctrl/Alt/Shift/Win keys are released using OS key state."""
    if not _IS_WINDOWS:
        return
    modifier_vks = (VK_CONTROL, VK_MENU, VK_SHIFT, VK_LWIN, VK_RWIN)
    end = time.monotonic() + timeout
    while time.monotonic() < end:
        if not any(_user32.GetAsyncKeyState(vk) & 0x8000 for vk in modifier_vks):
            return
        time.sleep(0.015)


def send_ctrl_c() -> None:
    """Send Ctrl+C cleanly via Win32 SendInput."""
    if not _IS_WINDOWS:
        return
    inputs = (INPUT * 4)()
    inputs[0].type = INPUT_KEYBOARD
    inputs[0].ki = KEYBDINPUT(wVk=VK_CONTROL, wScan=0, dwFlags=0, time=0, dwExtraInfo=0)

    inputs[1].type = INPUT_KEYBOARD
    inputs[1].ki = KEYBDINPUT(wVk=VK_C, wScan=0, dwFlags=0, time=0, dwExtraInfo=0)

    inputs[2].type = INPUT_KEYBOARD
    inputs[2].ki = KEYBDINPUT(
        wVk=VK_C, wScan=0, dwFlags=KEYEVENTF_KEYUP, time=0, dwExtraInfo=0
    )

    inputs[3].type = INPUT_KEYBOARD
    inputs[3].ki = KEYBDINPUT(
        wVk=VK_CONTROL, wScan=0, dwFlags=KEYEVENTF_KEYUP, time=0, dwExtraInfo=0
    )

    _user32.SendInput(4, inputs, ctypes.sizeof(INPUT))


def grab_selection(wait_timeout: float = 0.55) -> str:
    """Copy the currently selected text via Ctrl+C without polluting Win+V history
    or destroying non-text clipboard contents (screenshots, files, etc.).
    """
    if not _IS_WINDOWS:
        return ""

    wait_modifiers_released(timeout=1.5)
    time.sleep(0.01)

    snapshot = _snapshot_clipboard()
    seq_before = _user32.GetClipboardSequenceNumber()

    send_ctrl_c()

    changed = False
    deadline = time.monotonic() + wait_timeout
    while time.monotonic() < deadline:
        if _user32.GetClipboardSequenceNumber() != seq_before:
            changed = True
            break
        time.sleep(0.01)

    if not changed:
        return ""

    text = read_clipboard_text()
    if not text:
        time.sleep(0.04)
        text = read_clipboard_text()

    if snapshot:
        threading.Thread(
            target=_restore_clipboard, args=(snapshot,), daemon=True
        ).start()

    return text.strip()


# ---------------------------------------------------------------------------
# Windows Startup (HKCU Run Registry)
# ---------------------------------------------------------------------------
_RUN_KEY_PATH = r"Software\Microsoft\Windows\CurrentVersion\Run"


def _get_autostart_command(script_path: str) -> str:
    if getattr(sys, "frozen", False):
        return f'"{sys.executable}" --silent'
    python_dir = os.path.dirname(sys.executable)
    pythonw = os.path.join(python_dir, "pythonw.exe")
    exe = pythonw if os.path.isfile(pythonw) else sys.executable
    return f'"{exe}" "{os.path.abspath(script_path)}" --silent'


def is_autostart_enabled(app_name: str = "eaTranslate") -> bool:
    if not _IS_WINDOWS:
        return False
    try:
        with winreg.OpenKey(
            winreg.HKEY_CURRENT_USER, _RUN_KEY_PATH, 0, winreg.KEY_READ
        ) as key:
            val, _ = winreg.QueryValueEx(key, app_name)
            return bool(val)
    except OSError:
        return False


def set_autostart(enabled: bool, script_path: str, app_name: str = "eaTranslate") -> bool:
    if not _IS_WINDOWS:
        return False
    try:
        with winreg.OpenKey(
            winreg.HKEY_CURRENT_USER, _RUN_KEY_PATH, 0, winreg.KEY_SET_VALUE
        ) as key:
            if enabled:
                cmd = _get_autostart_command(script_path)
                winreg.SetValueEx(key, app_name, 0, winreg.REG_SZ, cmd)
            else:
                try:
                    winreg.DeleteValue(key, app_name)
                except FileNotFoundError:
                    pass
        return True
    except OSError:
        return False
