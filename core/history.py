"""Persistent translation history stored safely in %APPDATA%/eaTranslate."""

from __future__ import annotations

import json
import os
import threading
import time
import uuid

from core.config import CONFIG_DIR, HISTORY_PATH

MAX_HISTORY_ITEMS = 200


class HistoryStore:
    """Thread-safe persistent store for recent translations."""

    def __init__(self, path: str = HISTORY_PATH, max_items: int = MAX_HISTORY_ITEMS):
        self._path = path
        self._max_items = max_items
        self._lock = threading.Lock()
        self._items: list[dict] = []
        self._load()

    def _load(self) -> None:
        with self._lock:
            try:
                with open(self._path, "r", encoding="utf-8") as f:
                    data = json.load(f)
                if isinstance(data, list):
                    self._items = [x for x in data if isinstance(x, dict)]
            except (FileNotFoundError, json.JSONDecodeError, OSError):
                self._items = []

    def _save_locked(self) -> None:
        os.makedirs(os.path.dirname(self._path) or CONFIG_DIR, exist_ok=True)
        tmp = self._path + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(self._items, f, indent=2, ensure_ascii=False)
        os.replace(tmp, self._path)

    def add(
        self,
        source: str,
        translation: str,
        target_language: str,
        style: str,
        model: str,
    ) -> dict:
        entry = {
            "id": uuid.uuid4().hex[:10],
            "timestamp": time.strftime("%Y-%m-%d %H:%M:%S"),
            "source": source.strip(),
            "translation": translation.strip(),
            "target_language": target_language,
            "style": style,
            "model": model,
        }
        with self._lock:
            if (
                self._items
                and self._items[0].get("source") == entry["source"]
                and self._items[0].get("translation") == entry["translation"]
                and self._items[0].get("target_language") == entry["target_language"]
            ):
                self._items[0]["timestamp"] = entry["timestamp"]
            else:
                self._items.insert(0, entry)
                if len(self._items) > self._max_items:
                    self._items = self._items[: self._max_items]
            try:
                self._save_locked()
            except OSError:
                pass
        return entry

    def list_items(self, query: str = "") -> list[dict]:
        q = query.strip().lower()
        with self._lock:
            if not q:
                return [dict(item) for item in self._items]
            return [
                dict(item)
                for item in self._items
                if q in item.get("source", "").lower()
                or q in item.get("translation", "").lower()
                or q in item.get("target_language", "").lower()
            ]

    def delete(self, item_id: str) -> None:
        with self._lock:
            self._items = [x for x in self._items if x.get("id") != item_id]
            try:
                self._save_locked()
            except OSError:
                pass

    def clear(self) -> None:
        with self._lock:
            self._items = []
            try:
                self._save_locked()
            except OSError:
                pass
