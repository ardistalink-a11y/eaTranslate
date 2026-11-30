# eaTranslate

![Version](https://img.shields.io/badge/version-1.0.0-blue)
![Platform](https://img.shields.io/badge/platform-Windows%2010%2F11%20%7C%20Android%2010%2B-0078D6)
![License](https://img.shields.io/badge/license-MIT-green)

**eaTranslate** is a lightweight, fast cross-device translator for **Windows** and **Android** powered by the **Google Gemini API** (**Bring Your Own API Key**). Highlight text anywhere—or capture an entire mobile screen—and get natural-sounding translations in under a second with `gemini-3.5-flash-lite`.

---

## Key Features (Windows & Android)

- **Bring Your Own Gemini API Key:** Uses your own Google Gemini API key (free tier supported — create one at [Google AI Studio](https://aistudio.google.com/apikey)). Zero subscriptions, zero middleman servers.
- **Fast Streaming & Instant Cache:** Streams output in real time with `gemini-3.5-flash-lite` by default, plus an in-memory LRU cache (`0.0s` instant repeat lookups).
- **Live Model Loader (`↻`):** Fetch the latest active Gemini models directly from your API key right inside Settings.
- **4 Translation Styles:** `Natural`, `Formal`, `Accurate`, and `Concise`.
- **Smart 2-Way Auto-Swap (Optional):** Automatically translates into your secondary language when the source text is already in your primary target language (e.g., `EN ↔ ID` or `EN ↔ ES`).
- **Local History & Adaptive Themes:** Searchable local translation history (up to 200 entries) and Dark / Light / System themes.

---

## Windows Desktop App

### Highlights
- Translate highlighted text in any Windows app via a global hotkey (`Ctrl + Alt + T`).
- Modern CustomTkinter floating card with Windows 11 DWM rounded corners, HiDPI Per-Monitor V2, multi-monitor positioning, drag header, **Pin** toggle, **Original** preview, and quick Language/Style switchers.
- **Clipboard & `Win+V` friendly:** Preserves screenshots/files on your clipboard and never pollutes Windows Clipboard History.
- Quick Translate modal (`Ctrl + Alt + Q`), System Tray quick menus, single-instance lock, optional Windows startup toggle, and console-free `.vbs` launcher.

### Quick Start (Windows)
1. **Clone the repository:**
   ```bash
   git clone https://github.com/ardistalink-a11y/eaTranslate.git
   cd eaTranslate
   ```
2. **Install Python dependencies** *(Python 3.10+)*:
   ```bash
   pip install -r requirements.txt
   ```
3. **Run eaTranslate:**
   - **No console window:** Double-click **`eaTranslate.vbs`** (or `run_silent.bat`)
   - **With console logs:** `python ea_translate.py`
4. Enter your Gemini API key in **Settings**, click **Test**, and click **Save**.

| Windows Action | Shortcut / Trigger |
| :--- | :--- |
| Translate highlighted text | `Ctrl + Alt + T` *(customizable)* |
| Open Quick Translate (manual input) | `Ctrl + Alt + Q` *(customizable)* |
| Copy selected text (or full result) | `Ctrl + C` inside popup |
| Close popup | `Esc` or click outside *(unless pinned)* |
| Settings / History / Quit | Right-click the blue **T** icon in System Tray |

---

## Android Mobile App (`android/`)

### Highlights
- **Mode A — Full-Screen In-Place Translation:** Captures the screen and runs **on-device Google ML Kit OCR** (**Latin + Japanese + Korean + Chinese** included!) + 1 fast Gemini batch call, then overlays translations directly over the original text (with automatic background color matching, tap-to-copy per block, **Original/Translated** toggle, and **Copy All**). Also supports a **Summary Popup Card** mode.
- **Mode B — Selected-Text Floating Popup:** Highlight any sentence in any app and tap **`eaTranslate`** in Android's native Copy/Share toolbar (`ACTION_PROCESS_TEXT`)—or tap the floating trigger—to open a sleek Material 3 popup right over your current app (with Copy, Pin, Original preview, and quick Language/Style switchers).
- **All 4 Convenient Triggers Included:**
  1. **Android Text Selection Toolbar (`eaTranslate`)** — works immediately with **no extra permissions**!
  2. **Floating Bubble (`T`)** — draggable edge-snapping bubble; tap 1x for Smart Translate (selected text popup if highlighted, else full-screen translate), long-press for quick menu.
  3. **Navigation Bar Accessibility Button** — native shortcut right on your Android navigation bar (`flagRequestAccessibilityButton`).
  4. **Assist Gesture (Long-Press Home) & Quick Settings Tile** — optional Digital Assistant trigger + notification shade toggle.

### How to Get the Android `.apk`
- **From Releases (Recommended for users):** Download `eaTranslate-android-v1.0.0.apk` (and optional `.sha256` checksum) from the [Releases](https://github.com/ardistalink-a11y/eaTranslate/releases) page.
- **From GitHub Actions (Latest build):** Open the **Actions** tab → **Build & Release eaTranslate** → download **`eaTranslate-android-apk`** from **Artifacts**.
- *(Maintainers)* See [docs/RELEASE_SIGNING.md](docs/RELEASE_SIGNING.md) to configure a permanent Android release keystore via GitHub Secrets.

### Installing & Fixing "Restricted Setting / Access Denied" (Android 13–15)
Because **eaTranslate** is open-source and distributed outside Google Play Store:
1. **Google Play Protect prompt during install:** Tap **More details → Install anyway**. *(All source code is open in this repo and every APK ships with a `.sha256` checksum from GitHub Actions.)*
2. **Unlocking "Restricted setting / Access denied" (Android 13, 14 & 15):**
   Android locks *Display over other apps* and *Accessibility* by default for sideloaded APKs. To unlock them cleanly:
   - Open **eaTranslate → Settings** and try tapping **Enable** on Accessibility or Floating Bubble once *(Android requires one attempt before showing the unlock option)*.
   - Tap **"Open App Info"** inside eaTranslate *(or go to Android Settings → Apps → eaTranslate)*.
   - Tap the **⋮ menu** in the top-right corner → **"Allow restricted settings"** *(enter your PIN/fingerprint)*.
   - Return to **eaTranslate → Settings** — you can now enable **Floating Bubble** and **Accessibility Service** normally!

### First-Time Setup on Android
1. Open **eaTranslate** → **Settings** → paste your free **Gemini API Key** → tap **Test** (confirm `< 1s` response with `gemini-3.5-flash-lite`).
2. **Selected-Text Popup** works immediately with **zero extra permissions**: highlight any text in any app and tap **`eaTranslate`**.
3. For **1-Tap Full-Screen Translate & Floating Bubble**:
   - Unlock restricted settings above (Android 13–15).
   - Toggle **Floating Bubble (T)** on and enable **eaTranslate** in Android Accessibility Settings.
   - *(Optional)* Set *eaTranslate* as your Digital Assistant app for long-press Home triggering, or add the **eaTranslate** Quick Settings Tile.

---

## Project Structure

```text
eaTranslate/
├── ea_translate.py                     # Windows entry point, global hotkeys & System Tray
├── eaTranslate.vbs                     # Console-free Windows launcher
├── run_silent.bat                      # Alternative Windows batch launcher
├── requirements.txt                    # Python dependencies (Windows)
├── core/                               # Windows core modules (config, win32, translator, history)
├── ui/                                 # Windows CustomTkinter UI (popup, settings, history, quick input)
├── android/                            # Android Kotlin + Jetpack Compose app (API 29–35)
│   ├── app/src/main/java/com/eatranslate/app/
│   │   ├── MainActivity.kt             # Material 3 Translate, History & Settings UI
│   │   ├── core/                       # GeminiClient (SSE + JSON batch) & ML Kit OcrEngine (Latin+CJK)
│   │   ├── data/                       # AppConfig & SQLite HistoryStore
│   │   ├── service/                    # Accessibility, Floating Bubble, Screen Overlay, Assist & QS Tile
│   │   └── ui/                         # Material 3 Theme & Floating PopupTranslateActivity
│   └── ...
├── .github/workflows/build-android-apk.yml  # Automatic cloud APK builder
├── LICENSE                             # MIT License
└── README.md
```

---

## Privacy & Security

- Your Gemini API key and translation history are stored **locally on your device** (`%APPDATA%\eaTranslate\` on Windows; private app storage with `allowBackup="false"` on Android).
- Text is sent **directly** to the official Google Gemini API using your own key. On Android, screen OCR runs **100% locally on-device** using Google ML Kit—screenshots are never uploaded.

---

## License

This project is licensed under the **MIT License** — see the [LICENSE](LICENSE) file for details.
