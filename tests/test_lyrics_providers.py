#!/usr/bin/env python3
"""
Zero-Auth Lyrics Providers Engine & Benchmark for Socaline.
Strictly requires NO user accounts, NO API keys, and NO user configuration.

Supported Providers:
1. LRCLIB (synced LRC + plain)
2. Musixmatch (anonymous runtime token, no user key)
3. LrcRed / BetterLyrics (word/line-synced LRC from lrc.red)
4. NetEase (synced LRC via anonymous guest API)
5. KuGou (synced LRC via public Kugou lyrics API)
6. PetitLyrics (synced LRC via public API)
7. Genius (plain lyrics scraper from public song pages)
"""

import base64
import json
import os
import re
import time
import urllib.parse
import uuid
import urllib.request
from typing import Dict, List, Optional, Tuple

USER_AGENT = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/122.0.0.0 Mobile Safari/537.36"


def http_request(url: str, headers: Optional[Dict[str, str]] = None, timeout: int = 8) -> Tuple[int, bytes]:
    default_headers = {
        "User-Agent": USER_AGENT,
        "Accept": "*/*",
        "Accept-Language": "en-US,en;q=0.9,ru;q=0.8",
    }
    if headers:
        default_headers.update(headers)
    req = urllib.request.Request(url, headers=default_headers)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return resp.status, resp.read()
    except urllib.error.HTTPError as e:
        return e.code, e.read()
    except Exception:
        return 0, b""


class LyricsResult:
    def __init__(self, provider: str, synced: bool, raw_lrc: str, lines: List[Dict]):
        self.provider = provider
        self.synced = synced
        self.raw_lrc = raw_lrc
        self.lines = lines  # list of {"time_ms": int, "text": str}

    def to_dict(self) -> Dict:
        return {
            "provider": self.provider,
            "synced": self.synced,
            "line_count": len(self.lines),
            "preview": self.lines[:3] if self.lines else [],
        }


def parse_lrc(lrc_text: str) -> List[Dict]:
    """Parses standard and enhanced LRC text into timestamps (ms) and text."""
    stamp = re.compile(r'\[(\d{1,2}):(\d{2})(?:[.,](\d{1,3}))?\]')
    offset_tag = re.compile(r'^\[offset:([+-]?\d+)\]', re.IGNORECASE)
    tag_cleaner = re.compile(r'<[^>]+>')
    lines = []
    offset_ms = 0
    for raw_line in lrc_text.splitlines():
        stripped = raw_line.strip()
        offset_match = offset_tag.match(stripped)
        if offset_match:
            offset_ms = int(offset_match.group(1)) * 10
            continue
        stamps = []
        pos = 0
        while True:
            match = stamp.match(stripped, pos)
            if not match:
                break
            mins = int(match.group(1))
            secs = int(match.group(2))
            millis_raw = match.group(3) or "0"
            if len(millis_raw) == 1:
                millis = int(millis_raw) * 100
            elif len(millis_raw) == 2:
                millis = int(millis_raw) * 10
            else:
                millis = int(millis_raw[:3])
            stamps.append((mins * 60 + secs) * 1000 + millis)
            pos = match.end()
        if not stamps:
            continue
        text = tag_cleaner.sub("", stripped[pos:]).strip()
        if not text:
            continue
        for time_ms in stamps:
            lines.append({"time_ms": max(0, time_ms - offset_ms), "text": text})
    lines.sort(key=lambda x: x["time_ms"])
    return lines


# ==================== 1. LRCLIB ====================
def fetch_lrclib(title: str, artist: str = "", duration: int = 0) -> Optional[LyricsResult]:
    q = urllib.parse.quote(f"{title} {artist}".strip())
    url = f"https://lrclib.net/api/search?q={q}"
    code, data = http_request(url)
    if code != 200:
        return None
    try:
        items = json.loads(data.decode("utf-8", "ignore"))
        if not items:
            return None
        hit = items[0]
        synced = hit.get("syncedLyrics")
        plain = hit.get("plainLyrics")
        if synced:
            return LyricsResult("LRCLIB", True, synced, parse_lrc(synced))
        elif plain:
            lines = [{"time_ms": -1, "text": line} for line in plain.splitlines() if line.strip()]
            return LyricsResult("LRCLIB", False, plain, lines)
    except Exception:
        pass
    return None


# ==================== Musixmatch (anonymous runtime token, no user key) ====================
MUSIXMATCH_APP_ID = "android-player-v1.0"
MUSIXMATCH_UA = "Dalvik/2.1.0 (Linux; U; Android 17)"
MUSIXMATCH_TOKEN_FILE = os.path.join(os.path.dirname(os.path.abspath(__file__)), ".mxm_token")
_mxm_cached_token: Optional[str] = None


def _mxm_json(url: str) -> Optional[Dict]:
    code, data = http_request(url, {"User-Agent": MUSIXMATCH_UA, "Cookie": "AWSELB=0; AWSELBCORS=0"})
    if code != 200:
        return None
    try:
        return json.loads(data.decode("utf-8", "ignore"))
    except Exception:
        return None


def _mxm_ensure_token() -> Optional[str]:
    global _mxm_cached_token
    if _mxm_cached_token:
        return _mxm_cached_token
    try:
        with open(MUSIXMATCH_TOKEN_FILE, encoding="utf-8") as f:
            cached = f.read().strip()
        if cached and cached != "null" and any(ch != "0" for ch in cached):
            _mxm_cached_token = cached
            return cached
    except OSError:
        pass
    for attempt, backoff in enumerate((0, 0.5, 1.0, 2.0, 3.0)):
        if backoff:
            time.sleep(backoff)
        root = _mxm_json(
            f"https://apic.musixmatch.com/ws/1.1/token.get?user_language=en"
            f"&app_id={MUSIXMATCH_APP_ID}&t={uuid.uuid4().hex}"
        )
        message = root.get("message", {}) if root else {}
        if message.get("header", {}).get("status_code") != 200:
            continue
        token = message.get("body", {}).get("user_token")
        if token and token != "null" and any(ch != "0" for ch in token):
            _mxm_cached_token = token
            try:
                with open(MUSIXMATCH_TOKEN_FILE, "w", encoding="utf-8") as f:
                    f.write(token)
            except OSError:
                pass
            return token
    return None


def _mxm_api(url_template: str) -> Optional[Dict]:
    for _ in range(2):
        token = _mxm_ensure_token()
        if not token:
            return None
        root = _mxm_json(url_template.format(token=token, t=uuid.uuid4().hex))
        message = root.get("message", {}) if root else {}
        status = message.get("header", {}).get("status_code")
        if status == 401:
            global _mxm_cached_token
            _mxm_cached_token = None
            try:
                os.remove(MUSIXMATCH_TOKEN_FILE)
            except OSError:
                pass
            continue
        if status != 200:
            return None
        return message.get("body")
    return None


def _mxm_normalize(value: str) -> str:
    return re.sub(r"[^\w\s]", " ", value.lower()).strip()


def fetch_musixmatch(title: str, artist: str = "", duration: int = 0) -> Optional[LyricsResult]:
    try:
        common = f"format=json&app_id={MUSIXMATCH_APP_ID}&t={{t}}"
        q_track = urllib.parse.quote(title)
        q_artist = urllib.parse.quote(artist)
        duration_param = f"&q_duration={duration}" if duration > 0 else ""
        search_body = _mxm_api(
            f"https://apic.musixmatch.com/ws/1.1/track.search?page_size=10&page=1"
            f"&s_track_rating=desc&q_track={q_track}&q_artist={q_artist}"
            f"&usertoken={{token}}&{common}{duration_param}"
        )
        if not search_body:
            return None
        wanted_title = _mxm_normalize(title)
        wanted_artist = _mxm_normalize(artist)
        best_id, best_score = None, 0
        for hit in search_body.get("track_list", []):
            track = hit.get("track", {})
            track_id = track.get("track_id")
            if not track_id:
                continue
            name = _mxm_normalize(track.get("track_name", ""))
            artist_name = _mxm_normalize(track.get("artist_name", ""))
            score = 0
            if name == wanted_title:
                score += 5
            elif name and wanted_title and (name in wanted_title or wanted_title in name):
                score += 3
            if artist_name == wanted_artist:
                score += 5
            elif artist_name and wanted_artist and (artist_name in wanted_artist or wanted_artist in artist_name):
                score += 3
            length = track.get("track_length", 0)
            if duration > 0 and length:
                diff = abs(length - duration)
                score += 6 if diff <= 3 else (4 if diff <= 10 else (2 if diff <= 30 else 0))
            if score > best_score:
                best_id, best_score = track_id, score
        if not best_id or best_score < 3:
            return None

        lyrics_body = _mxm_api(
            f"https://apic.musixmatch.com/ws/1.1/macro.subtitles.get"
            f"?namespace=lyrics_richsynched&optional_calls=track.richsync"
            f"&subtitle_format=lrc&track_id={best_id}"
            f"&f_subtitle_length_max_deviation=40&usertoken={{token}}&{common}"
        )
        if not lyrics_body:
            return None
        calls = lyrics_body.get("macro_calls", {})

        def sub_body(name: str, body_key: str, field: str) -> str:
            msg = calls.get(name, {}).get("message", {})
            if msg.get("header", {}).get("status_code") != 200:
                return ""
            body = msg.get("body", {})
            if body_key == "subtitle_list":
                items = body.get("subtitle_list", [])
                return (items[0].get("subtitle", {}).get(field, "") if items else "") or ""
            return body.get(body_key, {}).get(field, "") or ""

        richsync = sub_body("track.richsync.get", "richsync", "richsync_body")
        if richsync:
            items = json.loads(richsync) if richsync.lstrip().startswith("[") else []
            lines = [
                {"time_ms": max(0, int(float(item.get("ts", 0)) * 1000)), "text": item.get("x", "").strip()}
                for item in items if isinstance(item, dict) and item.get("x", "").strip()
            ]
            if lines:
                return LyricsResult("Musixmatch", True, richsync, lines)

        subtitles = sub_body("track.subtitles.get", "subtitle_list", "subtitle_body")
        if subtitles:
            if subtitles.lstrip().startswith("["):
                lines = parse_lrc(subtitles)
            else:
                try:
                    items = json.loads(subtitles)
                    lines = [
                        {"time_ms": max(0, int(float(item.get("time", {}).get("total", 0)) * 1000)),
                         "text": item.get("text") or "♪"}
                        for item in items if isinstance(item, dict)
                    ]
                except Exception:
                    lines = []
            if lines:
                return LyricsResult("Musixmatch", True, subtitles, lines)

        plain = sub_body("track.lyrics.get", "lyrics", "lyrics_body")
        if plain:
            plain = plain.replace("\r", "")
            lines = [{"time_ms": -1, "text": line.strip()} for line in plain.splitlines() if line.strip()]
            if lines:
                return LyricsResult("Musixmatch", False, plain, lines)
    except Exception:
        pass
    return None


# ==================== 2. LrcRed / BetterLyrics ====================
def fetch_lrcred(title: str, artist: str = "") -> Optional[LyricsResult]:
    q = urllib.parse.quote(f"{title} {artist}".strip())
    search_url = f"https://lrc.red/search.json?q={q}"
    code, data = http_request(search_url)
    if code != 200:
        return None
    try:
        parsed = json.loads(data.decode("utf-8", "ignore"))
        hits = parsed.get("hits", [])
        if not hits:
            return None
        isrc = hits[0].get("isrc")
        if not isrc:
            return None
        lrc_url = f"https://lrc.red/s/{isrc}.lrc"
        c, lrc_bytes = http_request(lrc_url)
        if c == 200:
            lrc_text = lrc_bytes.decode("utf-8", "ignore")
            lines = parse_lrc(lrc_text)
            if lines:
                return LyricsResult("BetterLyrics (lrc.red)", True, lrc_text, lines)
    except Exception:
        pass
    return None


# ==================== 4. NetEase Cloud Music ====================
def fetch_netease(title: str, artist: str = "") -> Optional[LyricsResult]:
    q = urllib.parse.quote(f"{title} {artist}".strip())
    search_url = f"https://music.163.com/api/search/get?s={q}&type=1&offset=0&limit=1"
    code, data = http_request(search_url, headers={"Referer": "https://music.163.com"})
    if code != 200:
        return None
    try:
        parsed = json.loads(data.decode("utf-8", "ignore"))
        songs = parsed.get("result", {}).get("songs", [])
        if not songs:
            return None
        song_id = songs[0].get("id")
        lyric_url = f"https://music.163.com/api/song/lyric?os=pc&id={song_id}&lv=-1&kv=-1&tv=-1"
        c, lrc_bytes = http_request(lyric_url, headers={"Referer": "https://music.163.com"})
        if c == 200:
            l_parsed = json.loads(lrc_bytes.decode("utf-8", "ignore"))
            lrc_text = l_parsed.get("lrc", {}).get("lyric", "")
            if lrc_text:
                lines = parse_lrc(lrc_text)
                return LyricsResult("NetEase", True, lrc_text, lines)
    except Exception:
        pass
    return None


# ==================== 5. KuGou ====================
def fetch_kugou(title: str, artist: str = "", duration: int = 0) -> Optional[LyricsResult]:
    keyword = urllib.parse.quote(f"{artist} - {title}".strip(" -"))
    search_url = f"http://lyrics.kugou.com/search?ver=1&man=yes&client=pc&keyword={keyword}&duration={duration * 1000}&hash="
    code, data = http_request(search_url)
    if code != 200:
        return None
    try:
        parsed = json.loads(data.decode("utf-8", "ignore"))
        candidates = parsed.get("candidates", [])
        if not candidates:
            return None
        first = candidates[0]
        cid = first.get("id")
        access_key = first.get("accesskey")
        down_url = f"http://lyrics.kugou.com/download?ver=1&client=pc&id={cid}&accesskey={access_key}&fmt=lrc&charset=utf8"
        c, down_bytes = http_request(down_url)
        if c == 200:
            down_parsed = json.loads(down_bytes.decode("utf-8", "ignore"))
            b64_content = down_parsed.get("content", "")
            if b64_content:
                lrc_text = base64.b64decode(b64_content).decode("utf-8", "ignore")
                lines = parse_lrc(lrc_text)
                return LyricsResult("KuGou", True, lrc_text, lines)
    except Exception:
        pass
    return None


# ==================== 6. PetitLyrics ====================
def fetch_petitlyrics(title: str, artist: str = "") -> Optional[LyricsResult]:
    url = "https://api.petitlyrics.com/api/getLyrics"
    payload = urllib.parse.urlencode({
        "key_title": title,
        "key_artist": artist,
        "terminalType": "10",
        "clientAppId": "socaline_app"
    }).encode("utf-8")
    req = urllib.request.Request(
        url,
        data=payload,
        headers={"User-Agent": USER_AGENT, "Content-Type": "application/x-www-form-urlencoded"}
    )
    try:
        with urllib.request.urlopen(req, timeout=8) as resp:
            data = resp.read()
            text = data.decode("utf-8", "ignore")
            # PetitLyrics returns XML with base64 lyrics
            match = re.search(r'<lyricsData>([^<]+)</lyricsData>', text)
            if match:
                raw = base64.b64decode(match.group(1)).decode("utf-8", "ignore")
                lines = parse_lrc(raw)
                return LyricsResult("PetitLyrics", True, raw, lines)
    except Exception:
        pass
    return None


# ==================== 7. Genius (Plain Lyrics Scraper) ====================
def fetch_genius(title: str, artist: str = "") -> Optional[LyricsResult]:
    q = urllib.parse.quote(f"{title} {artist}".strip())
    search_url = f"https://genius.com/api/search/multi?q={q}"
    code, data = http_request(search_url)
    if code != 200:
        return None
    try:
        parsed = json.loads(data.decode("utf-8", "ignore"))
        sections = parsed.get("response", {}).get("sections", [])
        song_url = None
        for sec in sections:
            if sec.get("type") == "song":
                hits = sec.get("hits", [])
                if hits:
                    song_url = hits[0].get("result", {}).get("url")
                    break
        if not song_url:
            return None
        c, page_bytes = http_request(song_url)
        if c == 200:
            html = page_bytes.decode("utf-8", "ignore")
            # Extract lyrics containers
            containers = re.findall(r'<div[^>]+data-lyrics-container="true"[^>]*>(.*?)</div>', html, re.DOTALL)
            if containers:
                full_text = "\n".join(containers)
                full_text = re.sub(r'<br\s*/?>', '\n', full_text)
                full_text = re.sub(r'<[^>]+>', '', full_text)
                lines = [{"time_ms": -1, "text": l.strip()} for l in full_text.splitlines() if l.strip() and not l.strip().startswith("[")]
                return LyricsResult("Genius", False, full_text, lines)
    except Exception:
        pass
    return None


class LyricsOrchestrator:
    """Cascade resolver: tries providers in priority order until lyrics are found."""
    def __init__(self):
        self.providers = [
            ("LRCLIB", fetch_lrclib),
            ("Musixmatch", fetch_musixmatch),
            ("BetterLyrics (lrc.red)", fetch_lrcred),
            ("NetEase", fetch_netease),
            ("KuGou", fetch_kugou),
            ("PetitLyrics", fetch_petitlyrics),
            ("Genius", fetch_genius),
        ]

    def resolve(self, title: str, artist: str = "", duration: int = 0) -> Optional[LyricsResult]:
        for name, provider_fn in self.providers:
            try:
                res = provider_fn(title, artist, duration) if name == "Musixmatch" else provider_fn(title, artist)
                if res and res.lines:
                    return res
            except Exception:
                continue
        return None
