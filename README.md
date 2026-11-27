# eaTranslate

![Version](https://img.shields.io/badge/version-1.0.0-blue)
![Platform](https://img.shields.io/badge/platform-Windows%2010%20%2F%2011-0078D6)
![Python](https://img.shields.io/badge/python-3.10%2B-3776AB)
![License](https://img.shields.io/badge/license-MIT-green)

**eaTranslate** is a lightweight, fast Windows desktop translator powered by the **Google Gemini API** (Bring Your Own API Key). Highlight text in any application, press a global hotkey, and read a natural-sounding streaming translation right next to your cursor in a modern CustomTkinter floating card.

---

## Features

- **Translate Anywhere on Windows:** Works across browsers, PDFs, Office apps, chat clients, terminals, and code editors.
- **Bring Your Own Gemini API Key:** Uses your own Google Gemini API key (free tier supported) — no account, subscription, or middleman server required. Also supports the `GEMINI_API_KEY` environment variable.
- **Fast Streaming & Instant Cache:** Streams output in real time, minimizes latency with Flash-Lite models (`gemini-3.5-flash-lite` by default), pre-warms the client on startup, and caches recent translations in memory for instant (`0.0s`) repeat lookups.
- **Live Model Refresh:** Built-in `↻` button in Settings fetches currently available Gemini models directly from your API key so you never have to guess model names.
- **Clipboard & `Win+V` Friendly:** Reads selections via Win32 clipboard sequence numbers without writing sentinel text, preserves non-text clipboard contents (screenshots, images, files), and excludes clipboard restoration from Windows Clipboard History (`Win+V`).
- **Modern Floating Popup (CustomTkinter + Windows 11 DWM):**
  - Native Windows 11 rounded corners and Per-Monitor V2 HiDPI crispness.
  - Multi-monitor aware positioning (supports negative coordinates, taskbar bounds, and auto-flips above cursor near the screen edge).
  - Draggable header bar, **Pin** toggle to keep the popup open, and collapsible **Original** text preview.
  - Selectable text for partial or full copy (`Ctrl+C`) with smooth auto-resizing and scrollbar for long passages.
  - Quick **Language** and **Style** dropdowns right in the popup to re-translate on the fly.
- **Smart 2-Way Auto-Swap (Optional):** Automatically translates into your secondary language when the selected text is already in your primary target language (e.g., `EN ↔ ES` or `EN ↔ ID`).
- **4 Translation Styles:** `Natural`, `Formal`, `Accurate`, and `Concise`.
- **Quick Translate & History:** Dedicated modal (`Ctrl+Alt+Q`) for typing/pasting text manually, plus searchable local translation history (up to 200 entries).
- **Windows Integration:** System Tray icon with quick menus, single-instance lock, Dark / Light / System themes, optional Windows startup toggle, and a console-free `.vbs` launcher.

---

## Requirements

- **Windows 10 or Windows 11**
- **Python 3.10+**
- A **Google Gemini API key** — you can create a free key at [Google AI Studio](https://aistudio.google.com/apikey)

---

## Quick Start

1. **Clone the repository:**
   ```bash
   git clone https://github.com/ardistalink-a11y/eaTranslate.git
   cd eaTranslate
   ```

2. **Install dependencies:**
   ```bash
   pip install -r requirements.txt
   ```

3. **Run eaTranslate:**
   - **Without a console window:** Double-click **`eaTranslate.vbs`** (or `run_silent.bat`)
   - **From terminal (with logs):**
     ```bash
     python ea_translate.py
     ```

4. **Configure your API key:**
   - On first launch, the **Settings** window opens automatically.
   - Paste your Gemini API key into **Gemini API Key** (or set the `GEMINI_API_KEY` environment variable).
   - Click **`↻`** if you want to load all models available on your account, select a fast Flash-Lite model (e.g. `gemini-3.5-flash-lite`), click **Test**, and then **Save**.

---

## Usage & Default Shortcuts

| Action | Shortcut / Trigger |
| :--- | :--- |
| Translate highlighted text | `Ctrl + Alt + T` *(customizable in Settings)* |
| Open Quick Translate (manual input) | `Ctrl + Alt + Q` *(customizable or removable)* |
| Copy selected text (or full translation) | `Ctrl + C` inside popup |
| Copy full translation | `Ctrl + Shift + C` or **Copy** button |
| Close popup | `Esc` or click outside *(unless pinned)* |
| Open Settings / History / Quit | Right-click the blue **T** icon in the System Tray |

> **Note:** Closing the Settings window does not exit the app — **eaTranslate** stays running quietly in the System Tray. To exit completely, right-click the tray icon and choose **Quit**.

---

## Configuration & Privacy

- All user settings and translation history are stored locally on your machine in `%APPDATA%\eaTranslate\`:
  - `config.json` — your preferences and API key
  - `history.json` — local translation history (can be cleared anytime in the History window)
- Selected text is sent **directly** from your PC to the official Google Gemini API using your own API key. No telemetry or third-party servers are used.

---

## Project Structure

```text
eaTranslate/
├── ea_translate.py        # Main entry point, global hotkeys, and System Tray
├── eaTranslate.vbs        # Console-free Windows launcher (recommended)
├── run_silent.bat         # Alternative Windows batch launcher
├── requirements.txt       # Python dependencies
├── LICENSE                # MIT License
├── README.md
├── core/
│   ├── config.py          # Defaults, languages, model presets, styles, atomic JSON config
│   ├── history.py         # Persistent searchable translation history
│   ├── translator.py      # Thread-safe Gemini streaming client + in-memory cache
│   └── win32_utils.py     # HiDPI, single-instance lock, multi-monitor, DWM, safe clipboard
└── ui/
    ├── theme.py           # Adaptive Dark/Light/System palette & DWM styling
    ├── popup.py           # Floating translation card with drag, pin, & quick switchers
    ├── settings.py        # Settings window with hotkey recorder & live model loader
    ├── quick_input.py     # Manual text translation modal
    └── history_window.py  # Searchable translation history viewer
```

---

## License

This project is licensed under the **MIT License** — see the [LICENSE](LICENSE) file for details.
