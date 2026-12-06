#!/usr/bin/env python3
"""
SoundCloud Parser Engine & Test Module for Socaline.
Features:
- Mobile web parsing (m.soundcloud.com) with mobile User-Agent
- Desktop web parsing (soundcloud.com) with desktop User-Agent
- Multiple regex patterns for extracting script bundles
- Multiple regex patterns for extracting client_id
- Fully dynamic client_id extraction with live API validation (no static tokens)
- Deep Auto-Scanner that inspects all JS chunks if fast methods fail
- Track search and stream URL extraction (Progressive MP3 / HLS / Opus)
"""

import json
import re
import time
import urllib.parse
import urllib.request
from typing import Dict, List, Optional, Tuple

MOBILE_UA = (
    "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/UD1A.230804.049) "
    "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.6099.144 Mobile Safari/537.36"
)

DESKTOP_UA = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
    "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"
)

# Purely dynamic extraction without hardcoded static tokens

# Regex patterns for script bundles
SCRIPT_SRC_PATTERNS = [
    re.compile(r'<script[^>]+src=["\'](https://[^"\']*(?:sndcdn\.com|snd-cdn)[^"\']*\.js)["\']', re.IGNORECASE),
    re.compile(r'<script[^>]+src=["\'](/assets/[^"\']*\.js)["\']', re.IGNORECASE),
    re.compile(r'https://[a-zA-Z0-9-.]+(?:sndcdn\.com|snd-cdn)[a-zA-Z0-9/_.-]*\.js', re.IGNORECASE),
]

# Regex patterns for client_id
CLIENT_ID_PATTERNS = [
    re.compile(r'client_id[:=]["\']([a-zA-Z0-9_-]{32})["\']'),
    re.compile(r'client_id\s*:\s*["\']([a-zA-Z0-9]{32})["\']'),
    re.compile(r'clientId\s*:\s*["\']([a-zA-Z0-9]{32})["\']'),
    re.compile(r'[,{]client_id:"([a-zA-Z0-9]{32})"'),
    re.compile(r'\"clientId\":\"([a-zA-Z0-9]{32})\"'),
    re.compile(r'client_id=([a-zA-Z0-9]{32})'),
]


def http_get(url: str, user_agent: str = DESKTOP_UA, timeout: int = 10) -> Tuple[int, bytes]:
    req = urllib.request.Request(
        url,
        headers={
            "User-Agent": user_agent,
            "Accept": "*/*",
            "Accept-Language": "en-US,en;q=0.9,ru;q=0.8",
        },
    )
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return resp.status, resp.read()
    except urllib.error.HTTPError as e:
        return e.code, e.read()
    except Exception:
        return 0, b""


def validate_client_id(client_id: str, timeout: int = 5) -> bool:
    """Verifies if a client_id can query SoundCloud API v2."""
    if not client_id or len(client_id) < 20:
        return False
    test_url = f"https://api-v2.soundcloud.com/search/tracks?q=test&limit=1&client_id={client_id}"
    code, data = http_get(test_url, timeout=timeout)
    if code == 200:
        try:
            parsed = json.loads(data.decode("utf-8", "ignore"))
            return "collection" in parsed
        except Exception:
            return False
    return False


def extract_scripts_from_html(html_text: str, base_url: str = "https://soundcloud.com") -> List[str]:
    scripts = []
    for pattern in SCRIPT_SRC_PATTERNS:
        for match in pattern.findall(html_text):
            url = match.strip()
            if url.startswith("/"):
                url = urllib.parse.urljoin(base_url, url)
            if url not in scripts and url.endswith(".js"):
                scripts.append(url)
    return scripts


def extract_client_id_from_js(js_text: str) -> Optional[str]:
    for pattern in CLIENT_ID_PATTERNS:
        matches = pattern.findall(js_text)
        for candidate in matches:
            if isinstance(candidate, str) and len(candidate) == 32:
                return candidate
    return None


class DeepScanRequiredException(Exception):
    """Raised when fast scraping fails and user consent is required to run deep auto-scanner."""
    pass


class SoundCloudParser:
    def __init__(self):
        self.cached_client_id: Optional[str] = None
        self.cache_time: float = 0.0
        self.cache_ttl: float = 86400.0  # 24 hours

    def get_client_id(self, force_refresh: bool = False, allow_deep_scan: bool = False) -> str:
        now = time.time()
        if not force_refresh and self.cached_client_id and (now - self.cache_time < self.cache_ttl):
            return self.cached_client_id

        # Tier 1: Fast Mobile Web Scraping
        cid = self._scrape_mobile()
        if cid and validate_client_id(cid):
            self._save_cache(cid)
            return cid

        # Tier 2: Fast Desktop Web Scraping
        cid = self._scrape_desktop()
        if cid and validate_client_id(cid):
            self._save_cache(cid)
            return cid

        # Fast methods failed: prompt user before launching heavy deep auto-scanner!
        if not allow_deep_scan:
            raise DeepScanRequiredException(
                "Обычный способ не сработал. Требуется подтверждение пользователя на глубокое сканирование."
            )

        # Tier 3: Deep Auto-Scanner across all script chunks (executed strictly with user consent)
        cid = self._deep_auto_scan()
        if cid and validate_client_id(cid):
            self._save_cache(cid)
            return cid

        raise RuntimeError("Глубокое сканирование не смогло извлечь валидный client_id SoundCloud")

    def run_deep_scan(self) -> bool:
        """Explicitly executes deep auto-scanner on user confirmation."""
        cid = self._deep_auto_scan()
        if cid and validate_client_id(cid):
            self._save_cache(cid)
            return True
        return False

    def _save_cache(self, cid: str):
        self.cached_client_id = cid
        self.cache_time = time.time()

    def _scrape_mobile(self) -> Optional[str]:
        code, data = http_get("https://m.soundcloud.com", user_agent=MOBILE_UA, timeout=6)
        if code != 200:
            return None
        html = data.decode("utf-8", "ignore")
        scripts = extract_scripts_from_html(html, "https://m.soundcloud.com")
        # Check last scripts first (bundle chunks usually at the bottom)
        for s_url in reversed(scripts[-6:]):
            c, js_data = http_get(s_url, user_agent=MOBILE_UA, timeout=6)
            if c == 200:
                cid = extract_client_id_from_js(js_data.decode("utf-8", "ignore"))
                if cid:
                    return cid
        return None

    def _scrape_desktop(self) -> Optional[str]:
        code, data = http_get("https://soundcloud.com", user_agent=DESKTOP_UA, timeout=6)
        if code != 200:
            return None
        html = data.decode("utf-8", "ignore")
        scripts = extract_scripts_from_html(html, "https://soundcloud.com")
        for s_url in reversed(scripts[-8:]):
            c, js_data = http_get(s_url, user_agent=DESKTOP_UA, timeout=6)
            if c == 200:
                cid = extract_client_id_from_js(js_data.decode("utf-8", "ignore"))
                if cid:
                    return cid
        return None

    def _deep_auto_scan(self) -> Optional[str]:
        """Deep auto-scanner: fetches all JS chunks across desktop and mobile."""
        for target_url, ua in [("https://soundcloud.com", DESKTOP_UA), ("https://m.soundcloud.com", MOBILE_UA)]:
            code, data = http_get(target_url, user_agent=ua, timeout=8)
            if code != 200:
                continue
            html = data.decode("utf-8", "ignore")
            scripts = extract_scripts_from_html(html, target_url)
            for s_url in scripts:
                c, js_bytes = http_get(s_url, user_agent=ua, timeout=6)
                if c == 200:
                    text = js_bytes.decode("utf-8", "ignore")
                    cid = extract_client_id_from_js(text)
                    if cid and validate_client_id(cid):
                        return cid
        return None

    def search_tracks(self, query: str, limit: int = 10) -> List[Dict]:
        cid = self.get_client_id()
        encoded = urllib.parse.quote(query)
        url = f"https://api-v2.soundcloud.com/search/tracks?q={encoded}&limit={limit}&client_id={cid}"
        code, data = http_get(url)
        if code != 200:
            return []
        try:
            parsed = json.loads(data.decode("utf-8", "ignore"))
            tracks = []
            for item in parsed.get("collection", []):
                media = item.get("media", {})
                transcodings = media.get("transcodings", [])
                tracks.append({
                    "id": item.get("id"),
                    "title": item.get("title"),
                    "artist": item.get("user", {}).get("username", "Unknown Artist"),
                    "artist_id": item.get("user", {}).get("id"),
                    "artist_avatar": item.get("user", {}).get("avatar_url"),
                    "duration_ms": item.get("duration", 0),
                    "artwork_url": item.get("artwork_url") or item.get("user", {}).get("avatar_url"),
                    "waveform_url": item.get("waveform_url"),
                    "permalink_url": item.get("permalink_url"),
                    "playback_count": item.get("playback_count", 0),
                    "likes_count": item.get("likes_count", 0),
                    "transcodings": transcodings,
                })
            return tracks
        except Exception:
            return []

    def resolve_stream_url(self, transcoding: Dict, preferred_format: str = "auto") -> Optional[str]:
        """Resolves the direct audio stream URL (Progressive MP3 / HLS)."""
        url = transcoding.get("url")
        if not url:
            return None
        cid = self.get_client_id()
        auth_url = f"{url}?client_id={cid}"
        code, data = http_get(auth_url)
        if code != 200:
            return None
        try:
            parsed = json.loads(data.decode("utf-8", "ignore"))
            return parsed.get("url")
        except Exception:
            return None

    def get_related_tracks(self, track_id: int, limit: int = 10) -> List[Dict]:
        cid = self.get_client_id()
        url = f"https://api-v2.soundcloud.com/tracks/{track_id}/related?limit={limit}&client_id={cid}"
        code, data = http_get(url)
        if code != 200:
            return []
        try:
            parsed = json.loads(data.decode("utf-8", "ignore"))
            tracks = []
            for item in parsed.get("collection", []):
                tracks.append({
                    "id": item.get("id"),
                    "title": item.get("title"),
                    "artist": item.get("user", {}).get("username", "Unknown Artist"),
                    "duration_ms": item.get("duration", 0),
                    "artwork_url": item.get("artwork_url"),
                    "waveform_url": item.get("waveform_url"),
                    "transcodings": item.get("media", {}).get("transcodings", []),
                })
            return tracks
        except Exception:
            return []

    def get_artist_profile(self, user_id: int) -> Optional[Dict]:
        cid = self.get_client_id()
        url = f"https://api-v2.soundcloud.com/users/{user_id}?client_id={cid}"
        code, data = http_get(url)
        if code != 200:
            return None
        try:
            return json.loads(data.decode("utf-8", "ignore"))
        except Exception:
            return None


def test_deep_scan_consent_required() -> Tuple[bool, str]:
    parser = SoundCloudParser()
    parser._scrape_mobile = lambda: None
    parser._scrape_desktop = lambda: None
    deep_scan_calls = []

    def forbidden_deep_scan():
        deep_scan_calls.append(True)
        return None

    parser._deep_auto_scan = forbidden_deep_scan
    try:
        parser.get_client_id(allow_deep_scan=False)
    except DeepScanRequiredException:
        if deep_scan_calls:
            return False, "Deep scanner was invoked without consent"
    else:
        return False, "Expected DeepScanRequiredException without consent"

    try:
        parser.get_client_id(allow_deep_scan=True)
    except RuntimeError:
        pass
    if not deep_scan_calls:
        return False, "Deep scanner was not invoked after explicit consent"
    return True, "Consent gate enforced: no deep scan until explicitly allowed"
