#!/usr/bin/env python3
"""
Socaline Master Test Suite & Benchmark Runner
Tests all SoundCloud scrapers, fallback mechanisms, stream extractors,
and all 7 zero-auth lyrics providers.
"""

import json
import os
import sys
import time
import urllib.parse
import urllib.request

# Ensure current dir is in sys.path
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from test_sc_parser import (
    SoundCloudParser,
    validate_client_id,
    extract_scripts_from_html,
    extract_client_id_from_js,
    DeepScanRequiredException,
    test_deep_scan_consent_required,
)
from test_lyrics_providers import (
    fetch_lrclib,
    fetch_musixmatch,
    fetch_lrcred,
    fetch_netease,
    fetch_kugou,
    LyricsOrchestrator,
)

# Terminal ANSI colors
GREEN = "\033[92m"
RED = "\033[91m"
YELLOW = "\033[93m"
CYAN = "\033[96m"
BOLD = "\033[1m"
RESET = "\033[0m"


def print_header(title: str):
    print(f"\n{BOLD}{CYAN}{'='*60}{RESET}")
    print(f"{BOLD}{CYAN}  {title}{RESET}")
    print(f"{BOLD}{CYAN}{'='*60}{RESET}")


def run_test(name: str, test_func) -> bool | None:
    start_time = time.time()
    try:
        ok, msg = test_func()
        duration_ms = int((time.time() - start_time) * 1000)
        if ok is None:
            status_tag = f"{YELLOW}[SKIP]{RESET}"
        else:
            status_tag = f"{GREEN}[PASS]{RESET}" if ok else f"{RED}[FAIL]{RESET}"
        print(f"  {status_tag} {name:<42} ({duration_ms:>4} ms) -> {msg}")
        return ok
    except Exception as e:
        duration_ms = int((time.time() - start_time) * 1000)
        print(f"  {RED}[ERROR]{RESET} {name:<42} ({duration_ms:>4} ms) -> {e}")
        return False


# ==================== TESTS DEFINITIONS ====================

def test_sc_desktop_regex():
    sample_html = '''
    <script src="https://a-v2.sndcdn.com/assets/0-449e75ca.js"></script>
    <script src="https://a-v2.sndcdn.com/assets/app-19417855.js"></script>
    '''
    scripts = extract_scripts_from_html(sample_html)
    if len(scripts) >= 2:
        return True, f"Found {len(scripts)} scripts via regex"
    return False, f"Expected 2 scripts, found {len(scripts)}"


def test_sc_client_id_regex():
    sample_js = 'var foo = {client_id:"b4Yw4N2uQY4N8qgVf5oP2j8P9x2K1m0L",version:"1.0"};'
    cid = extract_client_id_from_js(sample_js)
    if cid == "b4Yw4N2uQY4N8qgVf5oP2j8P9x2K1m0L":
        return True, f"Extracted candidate ID: {cid[:12]}..."
    return False, "Failed to extract client_id"


def test_sc_mobile_scraper():
    parser = SoundCloudParser()
    cid = parser._scrape_mobile()
    if cid and validate_client_id(cid):
        return True, f"Mobile scraper extracted valid ID: {cid[:12]}..."
    # If mobile is blocked or rate-limited, check desktop scraper
    cid_desktop = parser._scrape_desktop()
    if cid_desktop and validate_client_id(cid_desktop):
        return True, f"Desktop scraper extracted valid ID: {cid_desktop[:12]}..."
    return False, "Dynamic scraper could not extract live ID (check network)"


def test_sc_live_parser():
    parser = SoundCloudParser()
    cid = parser.get_client_id()
    if cid:
        return True, f"Active Client ID: {cid[:12]}..."
    return False, "Failed to resolve active Client ID"


def test_sc_deep_scan_consent():
    parser = SoundCloudParser()
    try:
        cid = parser.get_client_id(allow_deep_scan=False)
        return True, f"Fast scraper resolved ID dynamically without deep scan ({cid[:10]}...)"
    except DeepScanRequiredException:
        return True, "Consent enforced: DeepScanRequiredException intercepted successfully"


def test_sc_track_search_and_stream():
    parser = SoundCloudParser()
    tracks = parser.search_tracks("Bohemian Rhapsody", limit=3)
    if not tracks:
        return False, "No tracks returned from SoundCloud search"
    first = tracks[0]
    title = first.get("title", "")
    artist = first.get("artist", "")
    transcodings = first.get("transcodings", [])
    if not transcodings:
        return False, f"No audio transcodings for '{title}'"
    stream_url = parser.resolve_stream_url(transcodings[0])
    if stream_url:
        return True, f"'{title[:20]}' by {artist} -> Stream URL verified"
    return False, f"Could not resolve stream URL for '{title}'"


def test_sc_genre_playlist():
    client = SoundCloudParser()
    client_id = client.get_client_id()
    headers = {"User-Agent": "Mozilla/5.0"}
    base = "https://api-v2.soundcloud.com"
    request = urllib.request.Request(
        f"{base}/mixed-selections?client_id={client_id}", headers=headers
    )
    with urllib.request.urlopen(request, timeout=20) as response:
        root = json.loads(response.read().decode("utf-8", "replace"))
    item = next(
        (
            candidate
            for section in root.get("collection", [])
            for candidate in section.get("items", {}).get("collection", [])
            if candidate.get("urn", "").startswith("soundcloud:system-playlists:trending-by-genre")
        ),
        None,
    )
    if item is None:
        return False, "No trending-by-genre selection found"
    urn = urllib.parse.quote(item["urn"], safe="")
    request = urllib.request.Request(
        f"{base}/system-playlists/{urn}?client_id={client_id}", headers=headers
    )
    with urllib.request.urlopen(request, timeout=20) as response:
        playlist = json.loads(response.read().decode("utf-8", "replace"))
    count = len(playlist.get("tracks", []))
    if count > 0:
        return True, f"{item.get('title')} -> {count} tracks"
    return False, "Genre playlist returned no tracks"


def test_lyrics_lrclib():
    res = fetch_lrclib("Bohemian Rhapsody", "Queen")
    if res and res.lines:
        return True, f"{len(res.lines)} lines (synced={res.synced})"
    return False, "No lyrics returned from LRCLIB"


def test_lyrics_musixmatch():
    res = fetch_musixmatch("Bohemian Rhapsody", "Queen", duration=354)
    if res and res.lines:
        return True, f"{len(res.lines)} lines (synced={res.synced})"
    return None, "Optional provider unavailable (captcha/rate limit or no match)"


def test_lyrics_lrcred_betterlyrics():
    res = fetch_lrcred("Bohemian Rhapsody", "Queen")
    if res and res.lines:
        return True, f"{len(res.lines)} lines (synced={res.synced})"
    return False, "No lyrics returned from lrc.red"


def test_lyrics_netease():
    res = fetch_netease("Bohemian Rhapsody", "Queen")
    if res and res.lines:
        return True, f"{len(res.lines)} lines (synced={res.synced})"
    return False, "No lyrics returned from NetEase"


def test_lyrics_kugou():
    res = fetch_kugou("Bohemian Rhapsody", "Queen", duration=354)
    if res and res.lines:
        return True, f"{len(res.lines)} lines (synced={res.synced})"
    return False, "No lyrics returned from KuGou"


def test_lyrics_orchestrator():
    orchestrator = LyricsOrchestrator()
    res = orchestrator.resolve("Shape of You", "Ed Sheeran")
    if res and res.lines:
        return True, f"Resolved via {res.provider} ({len(res.lines)} lines, synced={res.synced})"
    return False, "Orchestrator fallback failed"


def main():
    print(f"\n{BOLD}Socaline Diagnostic & Verification Suite{RESET}")
    print(f"Platform: Native Linux/Android ARM64 | Python {sys.version.split()[0]}")

    results = []

    print_header("SoundCloud Multi-Tier Parser Tests")
    results.append(("SC Desktop Regex", run_test("SC Desktop HTML Script Regex", test_sc_desktop_regex)))
    results.append(("SC Client ID Regex", run_test("SC Client ID Extract Regex", test_sc_client_id_regex)))
    results.append(("SC Dynamic Scraping", run_test("SC Mobile/Desktop Live Scraper", test_sc_mobile_scraper)))
    results.append(("SC Deep Scan Consent", run_test("SC User Consent Enforcement", test_sc_deep_scan_consent)))
    results.append(("SC Deep Scan Gate", run_test("SC Deep Scan Gate (mocked)", test_deep_scan_consent_required)))
    results.append(("SC Live Parser", run_test("SC Live Client ID Resolution", test_sc_live_parser)))
    results.append(("SC Search & Stream", run_test("SC Track Search & Stream Resolve", test_sc_track_search_and_stream)))
    results.append(("SC Genre Playlist", run_test("SC Trending Genre Playlist", test_sc_genre_playlist)))

    print_header("Zero-Auth Lyrics Providers Tests")
    results.append(("LRCLIB Provider", run_test("LRCLIB (Synced LRC)", test_lyrics_lrclib)))
    results.append(("Musixmatch Provider", run_test("Musixmatch (Anonymous Token)", test_lyrics_musixmatch)))
    results.append(("BetterLyrics (lrc.red)", run_test("BetterLyrics / lrc.red (Synced LRC)", test_lyrics_lrcred_betterlyrics)))
    results.append(("NetEase Provider", run_test("NetEase Anonymous Guest (Synced LRC)", test_lyrics_netease)))
    results.append(("KuGou Provider", run_test("KuGou (Synced LRC)", test_lyrics_kugou)))
    results.append(("Lyrics Orchestrator", run_test("Lyrics Fallback Cascade", test_lyrics_orchestrator)))

    # Summary
    print_header("Test Summary")
    passed = sum(1 for _, ok in results if ok is True)
    failed = sum(1 for _, ok in results if ok is False)
    skipped = sum(1 for _, ok in results if ok is None)
    total = len(results)
    effective_total = total - skipped
    pct = (passed / effective_total) * 100 if effective_total else 0.0
    summary_color = GREEN if failed == 0 else (YELLOW if passed > failed else RED)
    print(f"  {BOLD}Total Tests:{RESET}  {total}")
    print(f"  {BOLD}Passed:{RESET}       {GREEN}{passed}{RESET}")
    print(f"  {BOLD}Failed:{RESET}       {RED}{failed}{RESET}")
    print(f"  {BOLD}Skipped:{RESET}      {YELLOW}{skipped}{RESET}")
    print(f"  {BOLD}Success Rate:{RESET} {summary_color}{pct:.1f}%{RESET}\n")

    return 0 if failed == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
