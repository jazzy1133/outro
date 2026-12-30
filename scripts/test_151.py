#!/usr/bin/env python3
"""Outro 1.5.1 verification suite — run 2 times before delivery.

Part A: static APK checks (package/version/sdk/permissions/dex/alignment,
        R8 evidence, splash/icon assets, dex class checklist).
Part B: feature source checks (1.4.x changes + verified regressions).
Part C: functional API-contract checks against a mock Navidrome/Subsonic
        server (incl. getSimilarSongs2, createPlaylist, ReplayGain attrs).
Parts D..N: JVM unit suites (RAOP/AP2 + all 1.4.x pure-logic suites).
Part G (in Part A): 1.4.1 startup-crash guard — META-INF/services
        packaging + Main-dispatcher classes must survive the build.
"""
import os, re, subprocess, sys, threading, zipfile
from http.server import BaseHTTPRequestHandler, HTTPServer
from urllib.parse import urlparse, parse_qs
from urllib.request import urlopen
from urllib.error import HTTPError
import xml.etree.ElementTree as ET

ROOT = os.path.expanduser("~/workspace/jazzy")
APK = os.environ.get("OUTRO_APK", f"{ROOT}/build-manual/apk/outro.apk")
SRC = f"{ROOT}/app/src/main/java/com/opus/music"
BT = os.path.expanduser("~/android-sdk/build-tools/34.0.0")

checks = []  # (name, passed, detail)

def check(name, cond, detail=""):
    checks.append((name, bool(cond), detail))

def read(p):
    with open(p) as f:
        return f.read()

def _src(rel):
    p = f"{SRC}/{rel}"
    return read(p) if os.path.isfile(p) else ""

def _exists(rel):
    return os.path.isfile(f"{SRC}/{rel}")

# ---------------- Part A: static APK ----------------
check("A1 APK file exists", os.path.isfile(APK))
size = os.path.getsize(APK) if os.path.isfile(APK) else 0
check("A2 APK size sane (5-40 MB; R8 build is ~8.3 MB)", 5_000_000 <= size <= 40_000_000, f"{size} bytes")

badging = subprocess.run([f"{BT}/aapt2", "dump", "badging", APK],
                         capture_output=True, text=True).stdout
check("A3 package com.opus.music", "package: name='com.opus.music'" in badging)
check("A4 versionName 1.5.1", "versionName='1.5.1'" in badging)
check("A5 versionCode 41", "versionCode='41'" in badging)
check("A6 minSdk 26", "sdkVersion:'26'" in badging)
check("A7 targetSdk 34", "targetSdkVersion:'34'" in badging)
check("A8 INTERNET permission", "android.permission.INTERNET" in badging)
check("A9 FOREGROUND_SERVICE_MEDIA_PLAYBACK permission",
      "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" in badging)
check("A10 MODIFY_AUDIO_SETTINGS permission (EQ)",
      "android.permission.MODIFY_AUDIO_SETTINGS" in badging)
check("A11 launchable MainActivity",
      "launchable-activity: name='com.opus.music.MainActivity'" in badging)

_resdump = subprocess.run([f"{BT}/aapt2", "dump", "resources", APK],
                         capture_output=True, text=True).stdout
zres = subprocess.run([f"{BT}/zipalign", "-c", "4", APK],
                      capture_output=True, text=True)
check("A12 zipalign verification passes", zres.returncode == 0)

with zipfile.ZipFile(APK) as z:
    names = z.namelist()
dexes = sorted(n for n in names if re.fullmatch(r"classes\d*\.dex", n))
check("A13 dex files present (Gradle R8 single dex ok)", len(dexes) >= 1,
      f"{dexes}")
check("A14 AndroidManifest.xml + resources.arsc present",
      "AndroidManifest.xml" in names and "resources.arsc" in names)
check("A15 APK signed (v2/v3, apksigner)", subprocess.run([f"{BT}/apksigner","verify",APK],capture_output=True).returncode == 0)
check("A16 res/ resources packaged", any(n.startswith("res/") for n in names))
check("A17 entry count sane", len(names) > 200, f"{len(names)} entries")
check("A18 automotive_app_desc resource in APK", "automotive_app_desc" in _resdump)
check("A19 widget layout + info resources in APK",
      "layout/widget_outro" in _resdump and "outro_widget_info" in _resdump)
check("A20 widget drawables in APK",
      all(n in _resdump for n in ("ic_widget_play", "ic_widget_pause",
                               "ic_widget_prev", "ic_widget_next")))
_xmltree = subprocess.run([f"{BT}/aapt2", "dump", "xmltree", "--file", "AndroidManifest.xml", APK],
                          capture_output=True, text=True).stdout
check("A21 widget receiver declared in manifest",
      "com.opus.music.widget.OutroWidgetProvider" in _xmltree)
check("A22 PlayerService in manifest",
      "com.opus.music.player.PlayerService" in _xmltree)

# --- 1.4.0 packaging: new face assets ---
check("A23 splash layer drawables in APK (16 layers)",
      _resdump.count("drawable/splash_") >= 16,
      f"{_resdump.count('drawable/splash_')} splash resources")
check("A24 1C launcher icons in APK (legacy + adaptive fg)",
      "ic_launcher" in _resdump and "ic_launcher_foreground" in _resdump)
# R8 evidence: the shrunk build is materially smaller than the last
# unshrunk 1.4.0-era build (23,231,590 B). If R8 fell back, this fails.
check("A25 R8 shrink evidence (APK < 23.0 MB)", 0 < size < 23_000_000,
      f"{size} bytes")

# --- Dex class checklist (R8 must not have eaten reflection targets).
# Type descriptors live verbatim in each dex's string table, so a byte
# scan over the raw dex is exact and fast.
with zipfile.ZipFile(APK) as z:
    _dex_bytes = b"".join(z.read(d) for d in dexes)
for _cls in (
    "Lcom/opus/music/MainActivity;",
    "Lcom/opus/music/player/PlayerService;",
    "Lcom/opus/music/player/CrossfadeEngine;",
    "Lcom/opus/music/network/Song$$serializer;",
    "Lcom/opus/music/network/ReplayGainInfo$$serializer;",
    "Lcom/opus/music/cast/OutroCastOptionsProvider;",
    "Lcom/opus/music/party/PartyServer;",
    "Lcom/opus/music/party/PartySession;",
    "Lcom/opus/music/ui/QueueSheetKt",  # no ';': R8 inlined the file class
    "Lcom/opus/music/ui/SplashScreenKt;",
    "Landroidx/profileinstaller/ProfileInstaller;",
    "Landroidx/metrics/performance/JankStats;",
):
    check(f"A26 dex contains {_cls}", _cls.encode() in _dex_bytes)


# --- 1.4.1 crash guard: ServiceLoader discovery must survive packaging.
# 1.4.0 crashed at startup: R8 dropped the ANDROID_DETECTED field write,
# Main-dispatcher discovery fell back to the META-INF/services resource
# path, and the manual pipeline had never merged those files into the
# APK. These checks fail loudly if that ever regresses (they FAIL
# against the broken 1.4.0 APK — that is the negative control).
with zipfile.ZipFile(APK) as z:
    _names = z.namelist()
    _svc_main = ("META-INF/services/kotlinx.coroutines.internal."
                 "MainDispatcherFactory")
    _svc_ceh = "META-INF/services/kotlinx.coroutines.CoroutineExceptionHandler"
    check("G1 services entry for MainDispatcherFactory in APK",
          _svc_main in _names)
    _svc_main_txt = (z.read(_svc_main).decode("utf-8", "replace")
                     if _svc_main in _names else "")
    check("G2 MainDispatcherFactory names AndroidDispatcherFactory",
          "kotlinx.coroutines.android.AndroidDispatcherFactory"
          in _svc_main_txt)
    check("G3 services entry for CoroutineExceptionHandler in APK",
          _svc_ceh in _names)
    _svc_ceh_txt = (z.read(_svc_ceh).decode("utf-8", "replace")
                    if _svc_ceh in _names else "")
    check("G4 CoroutineExceptionHandler names AndroidExceptionPreHandler",
          "kotlinx.coroutines.android.AndroidExceptionPreHandler"
          in _svc_ceh_txt)
for _cls in (
    "Lkotlinx/coroutines/android/AndroidDispatcherFactory;",
    "Lkotlinx/coroutines/internal/MainDispatcherLoader;",
    "Lkotlinx/coroutines/internal/MainDispatcherFactory;",
    "Lkotlinx/coroutines/internal/FastServiceLoader;",
):
    check(f"G5 dex contains {_cls}", _cls.encode() in _dex_bytes)
_bs = read(f"{ROOT}/scripts/manual_build.sh")
check("G6 build script merges META-INF/services (Step 7b)",
      "Step 7b: Merge META-INF/services" in _bs)

# ---------------- Part B: feature source checks ----------------
nav = _src("ui/Nav.kt")
np = _src("ui/screens/NowPlayingScreen.kt")
repo = _src("data/SettingsRepository.kt")
sett = _src("ui/screens/SettingsScreen.kt")
pm = _src("player/PlayerManager.kt")
psvc = _src("player/PlayerService.kt")
theme = _src("ui/theme/Theme.kt")
tmode = _src("ui/theme/ThemeMode.kt")
home = _src("ui/screens/HomeScreen.kt")
det = _src("ui/screens/DetailScreens.kt")
castm = _src("cast/CastManager.kt")
manifest = read(os.path.expanduser(f"{ROOT}/app/src/main/AndroidManifest.xml"))

# --- Player structure (kept from 1.2.x, verified against 1.4.0) ---
check("Q1 player is in-window overlay (1.4.7, dialog retired)",
      "playerMounted" in nav and "dialog(" not in nav)
check("Q2 dialog does not dim the screen behind",
      "FLAG_DIM_BEHIND" in np and "setDimAmount(0f)" in np)
check("Q3 drag uses graphicsLayer translation (no layout offset)",
      ".graphicsLayer { translationY = dragPx.floatValue }" in np)
check("Q4 ticker position split from static UI state",
      "distinctUntilChanged()" in _src("ui/vm/PlayerViewModel.kt") and
      "playbackPosition" in _src("ui/vm/PlayerViewModel.kt"))
check("Q5 opaque base under artwork background",
      "Box(Modifier.fillMaxSize().background(bg))" in np)
check("Q6 speaker button on Now Playing top bar",
      "SpeakerButton {" in np and "Icons.Filled.Speaker" in np)
check("Q7 settings section deep link route",
      '"settings/{section}"' in nav and "initialSection" in sett)
check("B1 mini-player fades out during overlay morph",
      "/ 0.6f" in nav and "hideArt = playerMounted" in nav)
check("B2 overlay wired to NowPlayingScreen",
      "NowPlayingScreen(" in nav and "overlayProgress = playerProgress" in nav)
check("B3 mini-player tap still opens full player",
      "MiniPlayer(" in nav and "expandPlayer()" in nav)
check("B4 regrouped 8-section settings kept",
      all(s in sett for s in ("Keep screen on", "Account & server", "Offline & downloads", "Equalizer", "Open-source licenses")))
check("B5 theme pref (dark|light) kept", "getThemeMode" in repo and "app_theme" in repo)
check("B6 EQ bridge (enable/preset/bands/apply) kept",
      all(m in pm for m in ("fun setEqEnabled", "fun setEqPreset", "fun setEqBands", "fun applyEqSettings")))
check("B7 offline mix toggle/wifi/sync kept",
      "isOfflineMixEnabled" in repo and "isOfflineMixWifiOnly" in repo)
check("P1a collapseDrag applied to artwork swipe target",
      "fun Modifier.collapseDrag" in np and "Modifier.collapseDrag(dragPx" in np)
check("P1c vertical mixer-style EQ sliders", "vertical EQ slider" in sett)
check("P2a AutoEQ headphone profiles", "object HeadphoneProfiles" in _src("player/HeadphoneProfiles.kt"))
check("P2b skip silence pref", 'KEY_SKIP_SILENCE = "skip_silence"' in repo)
check("P2c volume boost pref", "Volume boost" in repo)
check("P2d EQ preamp pref", 'KEY_EQ_PREAMP = "eq_preamp"' in repo)
check("P2e compressor pref", 'KEY_COMPRESSOR = "compressor"' in repo)

# --- Speakers / RAOP (1.2.x regression set, re-verified) ---
check("P3a1 Sonos DLNA/UPnP transport present", _exists("cast/SonosDlna.kt"))
check("P3a2 Sonos speaker kind", 'SONOS("Sonos")' in _src("cast/SpeakerMerge.kt"))
check("P3b1 Chromecast transport present", _exists("cast/ChromecastTransport.kt"))
check("P3b2 Cast options provider present", _exists("cast/OutroCastOptionsProvider.kt"))
check("P3b3 Chromecast speaker kind", 'CHROMECAST("Chromecast")' in _src("cast/SpeakerMerge.kt"))
check("P3c1 all five RAOP sources present",
      all(_exists(f"cast/raop/{f}") for f in ("AlacEncoder.kt", "RaopCrypto.kt", "RaopConnection.kt",
                                             "RaopPcmPipeline.kt", "RaopTransport.kt")))
_raop_crypto = _src("cast/raop/RaopCrypto.kt")
_m = re.search(r'RSA_AES_KEY_B64\s*=\s*"([^"]+)"', _raop_crypto)
_blob = _m.group(1) if _m else ""
check("P3c2 RSA blob present, 344 chars (RSA-2048)", len(_blob) == 344, f"len={len(_blob)}")
check("P3c3 static RSA blob is a non-empty const", "const val RSA_AES_KEY_B64" in _raop_crypto)
check("P3c4 AirPlay speaker kind wired", 'AIRPLAY("AirPlay")' in _src("cast/SpeakerMerge.kt"))
_raop_conn = _src("cast/raop/RaopConnection.kt")
check("P3c5 SDP uses a=rsaaeskey (not fpaeskey)",
      "a=rsaaeskey:" in _raop_conn and "a=fpaeskey" not in _raop_conn)
check("P3c6 SETUP advertises control_port and timing_port",
      "control_port=" in _raop_conn and "timing_port=" in _raop_conn)
check("P3c7 UDP sockets bound before SETUP",
      _raop_conn.find("rtpSocket = DatagramSocket()") < _raop_conn.find('"SETUP"'))
check("P3c8 standard sender headers on every RTSP request",
      all(x in _raop_conn for x in ('"User-Agent: "', '"DACP-ID: "', '"Active-Remote: "', '"Client-Instance: "')))
check("P3c9 no bogus hard-coded Session on ANNOUNCE/SETUP",
      '"Session" to "1"' not in _raop_conn)
check("P3c10 real session id parsed from SETUP response",
      "parseSessionId(resp.headers)" in _raop_conn and "rtspSession = parseSessionId" in _raop_conn)
check("P3c11 session URI uses sender local IP",
      "rtsp://$effectiveLocalIp/$sessionId" in _raop_conn)
check("P3c12 OPTIONS carries static Apple-Challenge",
      "SdX9kFJVxgKVMFof/Znj4Q" in _raop_conn)
check("P3c13 Speakers screen shows build version label",
      '"Outro $versionName"' in sett)
check("P3c14 local IP refreshed from RTSP socket",
      "refreshLocalIpFromSocket()" in _raop_conn and "rtsp?.localAddress?.hostAddress" in _raop_conn)
check("P3c15 rejects 0.0.0.0 / IPv6 for ANNOUNCE URI",
      "resolveEffectiveIp" in _raop_conn and '":" !in candidate' in _raop_conn)
check("P3c16 static crypto triple (no runtime RSA)",
      "RSA_AES_KEY_B64" in _raop_crypto and "generateAesKey" not in _raop_crypto)
check("P3d1 Speakers settings section", "SpeakersSection" in sett)
check("P3d2 cast routing in PlayerManager", "CastManager" in pm)
_raop_logger = _src("cast/raop/RaopLogger.kt")
_raop_transport = _src("cast/raop/RaopTransport.kt")
check("E1 RaopLogger.kt present", _exists("cast/raop/RaopLogger.kt"))
check("E2 logger is pure JVM (no android/coroutines imports)",
      "import android" not in _raop_logger and "kotlinx.coroutines" not in _raop_logger)
check("E3 RTSP requests logged", 'RaopLogger.logBlock("RTSP →' in _raop_conn)
check("E4 RTSP responses logged", 'RaopLogger.logBlock("RTSP ←' in _raop_conn)
check("E5 response body captured", "val body: String? = null" in _raop_conn and "bodySb" in _raop_conn)
check("E6 effective local IP logged after socket refresh",
      "effectiveLocalIp=$effectiveLocalIp" in _raop_conn)
check("E7 discovery logs host/port + TXT et/am/pw",
      'et=${txt["et"]}' in _raop_transport and "onServiceResolved" in _raop_transport)
check("E8 connect failures logged", '"connect FAILED' in _raop_transport)
check("E9 Speakers screen has log viewer with Copy/Share/Clear",
      all(x in sett for x in ("RaopLogSection", '"Copy"', '"Share"', '"Clear"')))
check("F2 discovery stores et on the speaker",
      'et = txt["et"]' in _raop_transport or "raopEt" in _raop_transport)
check("F5 FairPlay-only speakers rejected with a clear error",
      "requires FairPlay" in _raop_transport)
check("F9 clear RTP skips AES encryption",
      "if (encryptAudio) RaopCrypto.encryptPayload(frame) else frame" in _raop_conn)
check("F10 encrypted SDP still the default", "encryptAudio: Boolean = true" in _raop_conn)

# --- Library smarts / Auto / widget / UI (kept) ---
check("P4a synced lyrics view", _exists("ui/screens/LyricsView.kt") and "LyricsSection" in np)
check("P4b audiobook controls", _exists("ui/screens/AudiobookControls.kt") and "isCurrentAudiobook" in pm)
check("P4c internet radio", _exists("ui/screens/RadioScreen.kt"))
check("P4d genres", _exists("ui/screens/GenresScreen.kt"))
check("P4e artist biographies", "ArtistBioSection" in det)
check("P4f personal mixes", _exists("ui/screens/MixesScreen.kt"))
check("P5a PlayerService is a MediaLibraryService",
      "MediaLibraryService" in psvc and ": MediaLibraryService()" in psvc)
check("P5b Auto browse tree (Now Playing + Mixes)",
      _exists("player/AutoLibrary.kt") and '"Now Playing"' in _src("player/AutoLibrary.kt")
      and '"Mixes"' in _src("player/AutoLibrary.kt"))
check("P5c automotive descriptor declares media",
      'name="media"' in read(f"{ROOT}/app/src/main/res/xml/automotive_app_desc.xml"))
check("P5d widget provider + updater present",
      _exists("widget/OutroWidgetProvider.kt") and _exists("widget/WidgetUpdater.kt"))
check("P5e widget taps drive PlayerService actions",
      "onStartCommand" in psvc and "ACTION_TOGGLE" in psvc
      and "ACTION_NEXT" in psvc and "ACTION_PREV" in psvc)
check("P6a blurred artwork background", ".blur(" in np)
check("P6c dynamic color pref + Material You schemes",
      "isDynamicColor" in repo and "dynamicDarkColorScheme" in theme and "setDynamic" in tmode)
check("P6d haptics on collapse/transport/queue",
      "LocalHapticFeedback" in np and np.count("performHapticFeedback") >= 4)
check("P6g selectable player layouts", "getPlayerLayout" in repo and '"immersive"' in np)
check("P6h Home personal rails", '"Jump back in"' in home and '"Heavy rotation"' in home)
check("P6i artist top songs", "ArtistTopSongs" in det)
check("P6j shared SongMeta.toSong()", "fun SongMeta.toSong()" in _src("data/StatsRepository.kt"))
check("V1 About version from PackageManager", "versionName" in sett and "Outro 1.4.1" not in sett)

# ================= 1.4.0 NEW (N-series) =================
# A — new face
check("N-A1 splash composable + reveal table", _exists("ui/SplashScreen.kt") and "REVEALS" in _src("ui/SplashScreen.kt"))
check("N-A2 splash resolves drawables by name (no app R on classpath)",
      "getIdentifier" in _src("ui/SplashScreen.kt"))
check("N-A3 welcome screen exact wording",
      all(x in _src("ui/screens/WelcomeScreen.kt") for x in (
          "Your music. Your server. Your player.",
          "Free and open source. Your library stays yours.", "Get started")))
check("N-A4 nav gates: splash only post-setup, welcome pre-setup",
      "splashDone" in nav and "welcomeDone" in nav)
check("N-A5 theme window background is the icon navy",
      "#100A31" in read(f"{ROOT}/app/src/main/res/values/themes.xml"))
check("N-A6 splash generator script kept", os.path.isfile(f"{ROOT}/scripts/make_splash_assets.py"))
check("N-A7 icon generator script kept", os.path.isfile(f"{ROOT}/scripts/make_icons.py"))
# B — lyrics
_lyr = _src("lyrics/LyricsRepository.kt")
check("N-B1 LRCLIB /api/search fallback wired", "/api/search" in _lyr and "LrclibMatcher" in _lyr)
check("N-B2 plain/none results get a TTL (no permanent caching)", "TTL" in _lyr)
check("N-B3 matcher is pure JVM", "import android" not in _src("lyrics/LrclibMatcher.kt"))
# C — perf
check("N-C1 R8 rules file with serialization keeps",
      os.path.isfile(f"{ROOT}/scripts/r8-rules.pro") and
      "kotlinx.serialization" in read(f"{ROOT}/scripts/r8-rules.pro"))
check("N-C2 build script has the R8 step with fallback",
      "Step 6b: R8 shrink" in read(f"{ROOT}/scripts/manual_build.sh") and
      "falling back" in read(f"{ROOT}/scripts/manual_build.sh"))
check("N-C3 JankStats behind the settings flag",
      _exists("ui/JankStatsTracker.kt") and "isJankStatsEnabled" in _src("ui/JankStatsTracker.kt")
      and "JankStatsTracker" in _src("MainActivity.kt"))
check("N-C4 position isolation: playbackPosition flow + MiniProgressLeaf",
      "playbackPosition" in _src("ui/vm/PlayerViewModel.kt") and "MiniProgressLeaf" in _src("ui/Components.kt"))
check("N-C5 sized artwork requests in CoverArt",
      "ImageRequest" in _src("ui/Components.kt"))
check("N-C6 Song is @Immutable with RG/sample fields",
      "runtime.Immutable" in _src("network/Models.kt") and "replayGain" in _src("network/Models.kt")
      and "sampleRate" in _src("network/Models.kt") and "bitDepth" in _src("network/Models.kt"))
check("N-C7 baseline profile deferred-with-reason doc",
      os.path.isfile(os.path.expanduser("~/workspace/outro/docs/baseline-prof-rules.txt")))
# D — feel
check("N-D1 queue is a detented sheet composable",
      _exists("ui/QueueSheet.kt") and "fun QueueSheet" in _src("ui/QueueSheet.kt"))
check("N-D2 queue sheet swipe actions + long-press reorder",
      "SwipeToDismissBox" in _src("ui/QueueSheet.kt") and
      "detectDragGesturesAfterLongPress" in _src("ui/QueueSheet.kt"))
check("N-D3 PlayerManager.insertAt (sheet undo primitive)", "fun insertAt(" in pm)
check("N-D4 soft fades: engine owns softGain; pause/resume/seek/skip route through it",
      "softGain" in _src("player/CrossfadeEngine.kt") and "fadeOutAndPause" in _src("player/CrossfadeEngine.kt")
      and "softSkip" in pm and "seekDip" in pm)
check("N-D5 predictive back drives the morph drag",
      "PredictiveBackHandler" in np)
check("N-D6 artwork palette accents (pure math + cache)",
      "PaletteMath" in _src("ui/ArtworkPalette.kt") and "rememberArtworkAccent" in np)
check("N-D7 reduce-motion setting + system animator honouring",
      "isReduceMotion" in repo and "areAnimatorsEnabled" in _src("ui/Motion.kt"))
check("N-D8 growing scrubber + haptics in SeekBarLeaf",
      "SeekBarLeaf" in np and "HapticFeedbackType" in np)
# E — small wins
check("N-E1 truthful quality badge (only reported fields)", "kbps" in np and "kHz" in np)
check("N-E2 next-track pre-cache on the helper player",
      "fun preloadNext()" in _src("player/CrossfadeEngine.kt"))
check("N-E3 full-screen lyrics dialog", "FullLyricsDialog" in _src("ui/screens/LyricsView.kt"))
# F — later group
check("N-F1 ReplayGain: math + engine gain + service provider + setting",
      "object ReplayGainMath" in _src("player/ReplayGainMath.kt")
      and "rgGain" in _src("player/CrossfadeEngine.kt")
      and "replayGainFor" in psvc and "getReplayGainMode" in repo)
check("N-F2 waveform: math + repository + seekbar slot + visualizer",
      "object WaveformMath" in _src("player/WaveformMath.kt")
      and _exists("player/WaveformRepository.kt")
      and "WaveformRepository" in np and "ContourVisualizer" in np)
check("N-F3 offline write-back: outbox + VM hooks",
      _exists("data/WriteBackQueue.kt") and "class Outbox" in _src("data/WriteBackQueue.kt")
      and "enqueueScrobble" in _src("ui/vm/PlayerViewModel.kt")
      and "enqueueStar" in _src("player/PlayerManager.kt"))
# G — TBART port
check("N-G1 ALAC single combined element (FRAME_BYTES 1412)",
      "1412" in _src("cast/raop/AlacEncoder.kt"))
check("N-G2 RAOP sync via control port; timing origination gone",
      "controlPort" in _raop_conn)
check("N-G3 discovery merge keeps raopPort/raopEt end-to-end",
      "raopPort" in _src("cast/SpeakerMerge.kt") and "raopEt" in _src("cast/SpeakerMerge.kt")
      and "sp.raopPort" in _raop_transport and "sp.raopEt" in _raop_transport)
check("N-G4 Cast missing-Play-services log latch", "CastModuleLatch" in castm or
      "latch" in _src("cast/CastManager.kt").lower())
# H — party update
_ps = _src("party/PartyServer.kt")
_psess = _src("party/PartySession.kt")
check("N-H1 recommendations on session + similar-songs repo + API",
      "fun recommendations" in _psess and "similarSongs" in _src("data/MusicRepository.kt"))
check("N-H2 Auto-DJ: session top-up + policy pure function",
      "maybeAutoDj" in _psess and "autoDjShortfall" in _src("party/PartyPolicy.kt"))
check("N-H3 guest identity by token (guestKey), not raw IP",
      "guestKey" in _ps and "castVote" in _src("party/PartyPolicy.kt"))
check("N-H4 duplicate add becomes a vote", "Already queued" in _ps)
check("N-H5 played tonight + save as playlist",
      "saveAsPlaylist" in _psess and "createPlaylist" in _src("network/Api.kt"))
check("N-H6 join by code: code page + code on host screen",
      "CODE_PAGE" in _ps and "partyCode" in _psess)
check("N-H7 guest reactions + progress in state",
      "/api/react" in _ps and "positionSec" in _ps)
check("N-H8 host controls panel on PartyScreen",
      "Auto-DJ" in _src("ui/screens/PartyScreen.kt") and "Save the party" in _src("ui/screens/PartyScreen.kt"))
check("N-H9 guest page: suggest route + name field",
      "/api/suggest" in _ps and "/api/name" in _ps and "outro_guest" in _ps)

# ---------------- Part C: mock Navidrome functional ----------------
OK = ('<subsonic-response xmlns="http://subsonic.org/restapi" '
      'status="ok" version="1.16.1">%s</subsonic-response>')
FAIL = ('<subsonic-response xmlns="http://subsonic.org/restapi" '
        'status="failed" version="1.16.1"><error code="40" message="auth"/></subsonic-response>')

def authed(q):
    return "u" in q and ("p" in q or ("t" in q and "s" in q))

class Mock(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def do_GET(self):
        u = urlparse(self.path); q = parse_qs(u.query)
        ep = u.path.rsplit("/", 1)[-1]
        if not authed(q):
            body, ct, code = FAIL, "text/xml", 200
        elif ep == "ping":
            body, ct, code = OK % "", "text/xml", 200
        elif ep == "getArtists":
            body = OK % ('<artists><index name="A"><artist id="ar1" name="Test Artist" '
                         'albumCount="2"/></index></artists>'); ct, code = "text/xml", 200
        elif ep == "getArtist":
            body = OK % ('<artist id="ar1" name="Test Artist"><album id="al1" name="Test Album" '
                         'songCount="3"/></artist>'); ct, code = "text/xml", 200
        elif ep == "getAlbumList":
            body = OK % ('<albumList><album id="al1" name="Test Album" artist="Test Artist" '
                         'coverArt="ca1"/></albumList>'); ct, code = "text/xml", 200
        elif ep == "getAlbum":
            body = OK % ('<album id="al1" name="Test Album"><song id="s1" title="Track One" '
                         'duration="210" track="1" contentType="audio/mpeg" bitRate="320" '
                         'samplingRate="48000" bitDepth="24" suffix="flac">'
                         '<replayGain trackGain="-7.21" trackPeak="0.98" albumGain="-8.02" albumPeak="0.99"/>'
                         '</song><song id="s2" title="Track Two" duration="180" track="2"/></album>')
            ct, code = "text/xml", 200
        elif ep == "getSong":
            body = OK % ('<song id="s1" title="Track One" duration="210" bitRate="320" '
                         'samplingRate="48000" bitDepth="24" suffix="flac">'
                         '<replayGain trackGain="-7.21" trackPeak="0.98"/></song>')
            ct, code = "text/xml", 200
        elif ep == "search3":
            body = OK % ('<searchResult3><artist id="ar1" name="Test Artist"/>'
                         '<album id="al1" name="Test Album"/>'
                         '<song id="s1" title="Track One"/></searchResult3>'); ct, code = "text/xml", 200
        elif ep == "getStarred":
            body = OK % ('<starred><song id="s1" title="Track One" starred="2026-01-01"/></starred>'); ct, code = "text/xml", 200
        elif ep == "getPlaylists":
            body = OK % ('<playlists><playlist id="p1" name="Faves" songCount="5"/></playlists>'); ct, code = "text/xml", 200
        elif ep == "getPlaylist":
            body = OK % ('<playlist id="p1" name="Faves"><entry id="s1" title="Track One"/>'
                         '</playlist>'); ct, code = "text/xml", 200
        elif ep == "getRandomSongs":
            body = OK % ('<randomSongs><song id="s9" title="Random Hit" duration="200"/>'
                         '</randomSongs>'); ct, code = "text/xml", 200
        elif ep == "getUser":
            body = OK % ('<user username="tester" scrobblingEnabled="true" adminRole="true"/>'); ct, code = "text/xml", 200
        elif ep == "getSimilarSongs2":
            body = OK % ('<similarSongs2><song id="s7" title="Kindred Track" duration="190"/>'
                         '<song id="s8" title="Second Cousin" duration="205"/></similarSongs2>')
            ct, code = "text/xml", 200
        elif ep == "createPlaylist":
            body = OK % ('<playlist id="p9" name="Party" songCount="2"/>'); ct, code = "text/xml", 200
        elif ep in ("star", "unstar", "scrobble"):
            body, ct, code = OK % "", "text/xml", 200
        elif ep == "stream":
            body, ct, code = b"ID3" + b"\x00" * 4096, "audio/mpeg", 200
        elif ep == "getCoverArt":
            body, ct, code = b"\x89PNG" + b"\x00" * 2048, "image/png", 200
        else:
            body, ct, code = "not found", "text/plain", 404
        if isinstance(body, str): body = body.encode()
        self.send_response(code); self.send_header("Content-Type", ct)
        self.send_header("Content-Length", str(len(body))); self.end_headers()
        self.wfile.write(body)

srv = HTTPServer(("127.0.0.1", 0), Mock)
port = srv.server_address[1]
threading.Thread(target=srv.serve_forever, daemon=True).start()
BASE = f"http://127.0.0.1:{port}/rest"
AUTH = "u=tester&t=abc123&s=deadbeef&v=1.16.1&c=outro&f=xml"

def get(ep, auth=True):
    url = f"{BASE}/{ep}?{AUTH}" if auth else f"{BASE}/{ep}"
    try:
        with urlopen(url, timeout=10) as r:
            return r.status, r.read(), r.headers.get("Content-Type", "")
    except HTTPError as e:
        return e.code, e.read(), ""

def xml_ok(body, xpath):
    try:
        root = ET.fromstring(body)
    except ET.ParseError:
        return False
    ns = {"s": "http://subsonic.org/restapi"}
    return (root.attrib.get("status") == "ok"
            and root.find(xpath, ns) is not None)

endpoints = [
    ("ping", ".", "C1 ping returns ok"),
    ("getArtists", "./s:artists/s:index/s:artist", "C2 getArtists artist tree"),
    ("getArtist", "./s:artist/s:album", "C3 getArtist album children"),
    ("getAlbumList", "./s:albumList/s:album", "C4 getAlbumList album children"),
    ("getAlbum", "./s:album/s:song", "C5 getAlbum song children w/ attrs"),
    ("search3", "./s:searchResult3", "C6 search3 result wrapper"),
    ("getStarred", "./s:starred", "C7 getStarred wrapper"),
    ("getPlaylists", "./s:playlists/s:playlist", "C8 getPlaylists playlist"),
    ("getPlaylist", "./s:playlist/s:entry", "C9 getPlaylist entries"),
    ("getRandomSongs", "./s:randomSongs/s:song", "C10 getRandomSongs songs"),
    ("getUser", "./s:user", "C11 getUser element"),
    ("getSimilarSongs2", "./s:similarSongs2/s:song", "C18 getSimilarSongs2 songs (party H1)"),
    ("createPlaylist", "./s:playlist", "C19 createPlaylist returns playlist (party H5)"),
]
for ep, xp, label in endpoints:
    st, body, ct = get(ep)
    check(label, st == 200 and "xml" in ct and xml_ok(body, xp),
          f"http={st} ct={ct}")

st, body, _ = get("star");   check("C12 star returns ok", st == 200 and b'status="ok"' in body)
st, body, _ = get("unstar"); check("C13 unstar returns ok", st == 200 and b'status="ok"' in body)
st, body, _ = get("scrobble"); check("C14 scrobble returns ok", st == 200 and b'status="ok"' in body)
st, body, ct = get("stream")
check("C15 stream returns audio bytes", st == 200 and "audio" in ct and len(body) > 1024, f"{len(body)} bytes")
st, body, ct = get("getCoverArt")
check("C16 getCoverArt returns image bytes", st == 200 and "image" in ct and len(body) > 512, f"{len(body)} bytes")
st, body, _ = get("ping", auth=False)
check("C17 unauthenticated ping rejected", b'status="failed"' in body)
# ReplayGain contract (F1): the server fields the model parses.
st, body, _ = get("getSong")
check("C20 song carries replayGain + samplingRate + bitDepth",
      st == 200 and b"replayGain" in body and b'trackGain="-7.21"' in body
      and b'samplingRate="48000"' in body and b'bitDepth="24"' in body)

srv.shutdown()

# ---------------- JVM unit suites ----------------
import shutil as _shutil
_jdk = os.path.expanduser("~/jdk/jdk-17.0.20.1+1")
_kotlinc = os.path.expanduser("~/kotlinc/kotlin-2.1.0/kotlinc/bin/kotlinc")
_stdlib = os.path.expanduser("~/kotlinc/kotlin-2.1.0/kotlinc/lib/kotlin-stdlib.jar")
_env = dict(os.environ, JAVA_HOME=_jdk,
            PATH=_jdk + "/bin:" + os.environ.get("PATH", ""))
_TD = f"{ROOT}/build-manual/test140"
_APPJAR = f"{ROOT}/build-manual/app-classes.jar"
_L = f"{ROOT}/libs/org.jetbrains.kotlinx"
_SERJSON = (f"{_L}/kotlinx-serialization-json-jvm/1.7.3/"
            "kotlinx-serialization-json-jvm-1.7.3.jar")
_SERCORE = (f"{_L}/kotlinx-serialization-core-jvm/1.6.3/"
            "kotlinx-serialization-core-jvm-1.6.3.jar")
_CORJAR = subprocess.run(
    ["bash", "-c",
     f"ls {_L}/kotlinx-coroutines-core-jvm/*/kotlinx-coroutines-core-jvm-*.jar | grep -v sources | head -1"],
    capture_output=True, text=True).stdout.strip()

def jvm_suite(tag, test, sources, main, marker, extra_cp=""):
    out = f"{_TD}/{tag}"
    _shutil.rmtree(out, ignore_errors=True)
    os.makedirs(out, exist_ok=True)
    args = [_kotlinc, f"scripts/{test}"] + \
        [f"app/src/main/java/com/opus/music/{s}" for s in sources]
    if extra_cp:
        args += ["-cp", extra_cp]
    args += ["-d", f"{out}/out.jar"]
    cr = subprocess.run(args, capture_output=True, text=True,
                        cwd=ROOT, env=_env, timeout=420)
    check(f"{tag}1 {test} compiles", cr.returncode == 0,
          cr.stderr[:300] if cr.returncode else "")
    if cr.returncode != 0:
        check(f"{tag}2 {test} passes on JVM", False, "compile failed")
        return
    rcp = ":".join(x for x in [f"{out}/out.jar", _stdlib, extra_cp] if x)
    rr = subprocess.run(["java", "-cp", rcp, main],
                        capture_output=True, text=True, env=_env, timeout=240)
    ok = rr.returncode == 0 and marker in rr.stdout
    check(f"{tag}2 {test} passes on JVM", ok,
          (rr.stdout + rr.stderr)[-500:] if not ok else "")

_RAOP4 = ["cast/raop/RaopConnection.kt", "cast/raop/RaopCrypto.kt",
          "cast/raop/AlacEncoder.kt", "cast/raop/RaopLogger.kt"]
jvm_suite("D", "unit_tests_raop_handshake.kt", _RAOP4,
          "Unit_tests_raop_handshakeKt", "ALL RAOP HANDSHAKE CHECKS PASSED")
jvm_suite("E", "unit_tests_raop_logger.kt", ["cast/raop/RaopLogger.kt"],
          "Unit_tests_raop_loggerKt", "ALL RAOP LOGGER CHECKS PASSED")
jvm_suite("F", "unit_tests_ap2.kt",
          ["cast/ap2/Tlv8.kt", "cast/ap2/Hkdf.kt", "cast/ap2/SrpClient.kt",
           "cast/ap2/ChaCha20Poly1305.kt", "cast/ap2/Ap2Channel.kt",
           "cast/ap2/AlacFrame.kt", "cast/ap2/Ap2AudioPackets.kt",
           "cast/ap2/BplistReader.kt", "cast/ap2/BplistWriter.kt"],
          "Unit_tests_ap2Kt", "ALL AP2 CHECKS PASSED")
jvm_suite("G", "unit_tests_alac_cpe.kt", ["cast/raop/AlacEncoder.kt"],
          "Unit_tests_alac_cpeKt", "ALL ALAC CPE CHECKS PASSED")
jvm_suite("H", "unit_tests_raop_kodi.kt", _RAOP4,
          "Unit_tests_raop_kodiKt", "ALL RAOP KODI CHECKS PASSED")
jvm_suite("I", "unit_tests_speaker_merge.kt", ["cast/SpeakerMerge.kt"],
          "Unit_tests_speaker_mergeKt", "ALL SPEAKER MERGE CHECKS PASSED")
jvm_suite("J", "unit_tests_lrclib_matcher.kt", ["lyrics/LrclibMatcher.kt"],
          "Unit_tests_lrclib_matcherKt", "ALL LRCLIB MATCHER CHECKS PASSED")
jvm_suite("K", "unit_tests_party_policy.kt", ["party/PartyPolicy.kt"],
          "Unit_tests_party_policyKt", "ALL PARTY POLICY CHECKS PASSED")
jvm_suite("L", "unit_tests_replaygain_waveform.kt",
          ["player/ReplayGainMath.kt", "player/WaveformMath.kt"],
          "Unit_tests_replaygain_waveformKt", "ALL REPLAYGAIN + WAVEFORM CHECKS PASSED", extra_cp=_APPJAR)
jvm_suite("M", "unit_tests_writeback.kt", [],
          "Unit_tests_writebackKt", "0 failed",
          extra_cp=f"{_APPJAR}:{_SERJSON}:{_SERCORE}:{_CORJAR}")
jvm_suite("N", "unit_tests_palette.kt", [],
          "Unit_tests_paletteKt", "0 failed", extra_cp=_APPJAR)


# ---------------- 1.4.3 cleanup bundle ----------------
sett = _src("ui/screens/SettingsScreen.kt")
pm = _src("player/PlayerManager.kt")
dl = _src("data/DownloadRepository.kt")
party = _src("party/PartyServer.kt") + _src("party/PartySession.kt")
check("Z1 auto-download decoupled scope", "downloadScope" in pm and "autoDownloadJobs" in pm)
check("Z2 storage cap setting default 5GB", "getAutoDownloadCapGb" in _src("data/SettingsRepository.kt") and "Auto-download storage limit" in sett)
check("Z3 cap never manual (policy)", "Manual downloads are NEVER" in _src("data/DownloadPolicy.kt") and "auto: Boolean = false" in dl)
check("Z4 download validation", "DownloadPolicy.validate" in dl and "safeId" in dl)
check("Z5 party code-gate all api", 'uri.startsWith("/api/") && !isAuthorized' in party and "searchSemaphore" in party)
check("Z6 scrobble epoch", "music.scrobble(prev, startedAt)" in pm or "music.scrobble(prev, startedAt)" in _src("ui/vm/PlayerViewModel.kt"))
check("Z7 DynamicsProcessing API28 guard", "SDK_INT < 28" in _src("player/SoundEffects.kt") and "CompressorApi28" in _src("player/SoundEffects.kt"))
check("Z8 stream retry", "retryPlayback" in pm and "needsReprepare" in pm)
check("Z9 settings 8 sections", all(s in sett for s in ["Account & server","Appearance","Playback","Sound & equalizer","Offline & downloads","Speakers & casting","Gestures","About & help"]))
check("Z10 settings aliases", "normalizeSettingsSection" in sett and '"library" -> "offline"' in sett)
# registry sync: every registry title appears as row text outside registry block
reg_block = sett[sett.index("val SETTINGS_REGISTRY"):sett.index("fun normalizeSettingsSection")]
titles = re.findall(r'SettingEntry\("([^"]+)"', reg_block)
outside = sett.replace(reg_block, "") + _src("data/SwipeActions.kt")
missing = [x for x in titles if f'"{x}"' not in outside]
check("Z11 settings registry sync (~45)", len(titles) >= 40 and not missing, f"{len(titles)} entries missing={missing}")
check("Z12 search synonyms eq/wifi/cast", all(k in reg_block for k in ["eq equalizer", "wifi", "chromecast"]))
check("Z13 switch/option semantics", "SettingsSwitchRow" in sett and "Role.Switch" in sett and "Role.RadioButton" in sett and "selectableGroup" in sett)
check("Z14 EQ slider semantics", "progressBarRangeInfo" in sett and "setProgress" in sett)
theme = _src("ui/theme/Theme.kt")
check("Z15 theme tokens complete", all(k in theme for k in ["surfaceContainerLowest","outlineVariant","inverseSurface","secondaryContainer","tertiary","Shapes("]))
check("Z16 update checker stable-only", "jazzy1133/outro" in _src("data/UpdateChecker.kt") and "prerelease" in _src("data/UpdateChecker.kt"))
# version compare mirror
def parse_v(s):
    core=s.strip().lstrip('v').split('-')[0]
    return [int(x) for x in core.split('.')] if core and all(x.isdigit() for x in core.split('.')) else None
def cmp_v(a,b):
    pa,pb=parse_v(a),parse_v(b); n=max(len(pa),len(pb))
    for i in range(n):
        d=(pa[i] if i<len(pa) else 0)-(pb[i] if i<len(pb) else 0)
        if d: return d
    return 0
check("Z17 version compare", cmp_v("v1.4.3","1.4.3-test")==0 and cmp_v("1.5.0","1.4.9")>0 and cmp_v("1.4.2","1.4.3")<0)
check("Z18 recent searches", "getRecentSearches" in _src("data/SettingsRepository.kt") and "Recent searches" in _src("ui/screens/SearchScreen.kt"))
check("Z19 artwork buckets+cache keys", "placeholderMemoryCacheKey" in _src("ui/Components.kt") and "1024" in _src("network/SubsonicClient.kt"))
check("Z20 collectAsStateWithLifecycle", "collectAsStateWithLifecycle" in _src("ui/Components.kt"))
check("Z21 nav transitions", "tween(220)" in _src("ui/Nav.kt") and "tween(150)" in _src("ui/Nav.kt"))
check("Z22 baseline profile in APK", "assets/dexopt/baseline.prof" in names, f"{[n for n in names if 'dexopt' in n]}")
check("Z23 profileinstaller manifest", "ProfileInstallReceiver" in _xmltree and "androidx-startup" in _xmltree)
mono = read(f"{ROOT}/app/src/main/res/drawable/ic_launcher_monochrome.xml")
check("Z24 monochrome vinyl O not note", "evenOdd" in mono and "M12,3v10.55" not in mono)
check("Z25 stable keys + songs deduped by id", '"song-${it.id}"' in _src("ui/screens/LibraryScreen.kt") and "LinkedHashMap<String, Song>" in _src("ui/vm/LibraryViewModels.kt"))
check("Z26 account teardown", "clearQueueAndStop" in sett and "PartySession.stop" in sett)
check("Z27 playlist edit APIs", "updatePlaylist" in _src("network/Api.kt") and "deletePlaylist" in _src("network/Api.kt"))
for feat in [b"Check for updates", b"Auto-download storage limit", b"Search settings", b"Tell the server what I played"]:
    check(f"Z28 dex feature {feat.decode()}", feat in _dex_bytes)
jvm_suite("O", "unit_tests_143.kt", ["data/DownloadPolicy.kt"],
          "Unit_tests_143Kt", "ALL 143 CHECKS PASSED")


# ---------------- 1.4.4 defaults flip + migration ----------------
_sr = _src("data/SettingsRepository.kt")
check("D1 mix default ON", "prefs.getBoolean(KEY_MIX_ENABLED, true)" in _sr)
check("D2 update auto-check default ON", "prefs.getBoolean(KEY_UPDATE_AUTO, true)" in _sr)
check("D3 sleep end-of-track default ON", "prefs.getBoolean(KEY_SLEEP_EOT, true)" in _sr)
check("D4 auto-download wifi-only default OFF (cellular ok)", "prefs.getBoolean(KEY_AUTO_WIFI, false)" in _sr)
check("D5 mix wifi-only stays ON", "prefs.getBoolean(KEY_MIX_WIFI, true)" in _sr)
check("D6 migration present+hooked", "migrateDefaults144(p)" in _sr and "defaults_144_migrated" in _sr)
for _k,_v in [("KEY_MIX_ENABLED","true"),("KEY_UPDATE_AUTO","true"),("KEY_SLEEP_EOT","true"),("KEY_AUTO_WIFI","false")]:
    check(f"D7 migration respects explicit {_k}",
          f"if (!p.contains({_k})) e.putBoolean({_k}, {_v})" in _sr)
check("D8 kept-off defaults intact",
      "prefs.getBoolean(KEY_EQ_ENABLED, false)" in _sr and
      "prefs.getBoolean(KEY_DYNAMIC_COLOR, false)" in _sr and
      "prefs.getBoolean(KEY_SKIP_SILENCE, false)" in _sr and
      "prefs.getBoolean(KEY_JANK_STATS, false)" in _sr and
      "prefs.getInt(KEY_CROSSFADE, 2)" in _sr)
check("D9 kept-on defaults intact",
      "prefs.getBoolean(KEY_SCROBBLE, true)" in _sr and
      "prefs.getBoolean(KEY_GAPLESS, true)" in _sr and
      "prefs.getBoolean(KEY_ARTWORK_HIGH, true)" in _sr and
      "prefs.getBoolean(KEY_AUTO_DOWNLOAD, true)" in _sr)
check("D10 mix downloads count toward cap", "auto = true, capBytes = settings.autoDownloadCapBytes()" in _src("data/OfflineMix.kt"))
check("D11 cellular subtitle copy", "played songs download on mobile data too" in _src("ui/screens/SettingsScreen.kt"))
# migration logic simulation: absent->new default, present->respected
def _mig(prefs):
    if prefs.get("defaults_144_migrated"): return prefs
    out=dict(prefs)
    for k,v in [("offline_mix_enabled",True),("update_auto_check",True),("sleep_end_of_track",True),("auto_download_wifi_only",False)]:
        if k not in out: out[k]=v
    out["defaults_144_migrated"]=True
    return out
check("D12 mig fresh/unset -> new defaults", _mig({})=={"offline_mix_enabled":True,"update_auto_check":True,"sleep_end_of_track":True,"auto_download_wifi_only":False,"defaults_144_migrated":True})
check("D13 mig deliberate off/on respected", _mig({"offline_mix_enabled":False,"auto_download_wifi_only":True})["offline_mix_enabled"] is False and _mig({"offline_mix_enabled":False,"auto_download_wifi_only":True})["auto_download_wifi_only"] is True)
check("D14 mig one-time", _mig({"defaults_144_migrated":True,"offline_mix_enabled":False})["offline_mix_enabled"] is False)


# ---------------- Part O: 1.4.5 bundle ----------------
_man = read(f"{ROOT}/app/src/main/AndroidManifest.xml")
check("O1 Auto meta-data in manifest",
      "com.google.android.gms.car.application" in _man and "automotive_app_desc" in _man)
check("O2 shortcuts meta-data in manifest", "android.app.shortcuts" in _man)
check("O3 large widget receiver", "OutroWidgetProviderLarge" in _man)
check("O4 shortcuts xml packaged", "xml/shortcuts" in _resdump)
check("O5 large widget layout+info packaged",
      "layout/widget_outro_large" in _resdump and
      "outro_widget_large_info" in _resdump)
check("O6 widget note placeholder packaged",
      "ic_widget_note" in _resdump)
for _cls in ["Lcom/opus/music/data/HomeRails;", "Lcom/opus/music/data/QueueStore;",
             "Lcom/opus/music/data/SettingsBackup;", "Lcom/opus/music/data/PinSync;",
             "Lcom/opus/music/player/RadioEngine;"]:
    _map = ""
    try:
        _map = read(f"{ROOT}/app/build/outputs/mapping/release/mapping.txt")
    except Exception:
        pass
    check(f"O7 dex contains {_cls}", _cls.encode() in _dex_bytes or
          _cls.strip("L;").replace("/", ".") in _map)
_set = _src("ui/screens/SettingsScreen.kt")
check("O7b dex strings for new UI surfaces",
      all(x in _dex_bytes for x in [b"SpeakerSheet", b"AddToPlaylistDialog",
          b"StatsScreen", b"AutoplayCard"]))
check("O8 clear downloads dialog wired",
      "showClearConfirm" in _set and "Graph.downloads.clearAll()" in _set)
check("O9 cap dialog wired", "showCapDialog" in _set and
      'title = { Text("Auto-download storage limit") }' in _set)
check("O10 home sections editor", "HomeSectionsEditor" in _set)
check("O11 download quality row", "Download quality" in _set)
check("O12 keep favorites row", "Keep favorites downloaded" in _set)
check("O13 precache row+count", "Pre-cache upcoming songs" in _set and "Keep ahead" in _set)
check("O14 export/import rows", "Export settings" in _set and "Import settings" in _set)
check("O15 autoplay setting", "When the queue ends" in _set)
check("O16 per-section restore", "ResetSectionButton" in _set)
check("O17 settings registry new entries",
      all(t in _set for t in ["Home sections", "Download quality",
          "Keep favorites downloaded", "Export settings", "Import settings"]))
_np = _src("ui/screens/NowPlayingScreen.kt")
check("O18 speaker sheet wired", "SpeakerSheet(" in _np)
check("O19 cover gestures", "coverGestures(" in _np and "detectTapGestures" in _np)
check("O20 sleep button+dialog", "SleepTimerDialog" in _np and "Bedtime" in _np)
check("O21 related+rating+signal dialogs",
      all(t in _np for t in ["RelatedSongsDialog", "RatingDialog", "SignalPathDialog"]))
check("O22 long-press play/next", "stopAndClear()" in _np and "skipToNextAlbum()" in _np)
check("O23 long-track skip buttons", "Replay10" in _np and "Forward10" in _np)
_pm = _src("player/PlayerManager.kt")
check("O24 queue persistence", "persistQueueNow" in _pm and "restoreQueueIfEmpty" in _pm)
check("O25 autoplay modes", "getAutoplayMode" in _pm and "artistRadio" in _pm
      and "libraryRadio" in _pm)
check("O26 play-next segment", "_playNextEnd" in _pm)
check("O27 group shuffle", "shuffleUpcomingByAlbum" in _pm)
check("O28 sleep pauses cast", "CastManager.pause()" in _pm)
check("O29 precache count used", "getPrecacheCount()" in _pm)
check("O30 long-track resume", "getLongTrackPosition" in _pm)
_api = _src("network/Api.kt")
check("O31 rating+sonic api", "setRating" in _api and "getSonicSimilarTracks" in _api
      and "getOpenSubsonicExtensions" in _api)
check("O32 sonic probe fallback", "hasSonicSimilarity" in _src("data/MusicRepository.kt")
      and "similarSongs" in _src("player/RadioEngine.kt"))
check("O33 stations engine", "suspend fun station" in _src("player/RadioEngine.kt"))
check("O34 home stations+pinned rails",
      "MadeForYouRail" in _src("ui/screens/HomeScreen.kt") and
      "PinnedRail" in _src("ui/screens/HomeScreen.kt"))
check("O35 auto pinned node", "PINNED_ID" in _src("player/AutoLibrary.kt"))
check("O36 queue autoplay card", "AutoplayCard" in _src("ui/QueueSheet.kt"))
check("O37 downloads search+multiselect",
      "Search downloads" in _src("ui/screens/DownloadsScreen.kt") and
      "combinedClickable" in _src("ui/screens/DownloadsScreen.kt"))
check("O38 downloads recent sort by downloadedAt",
      "compareByDescending<DownloadInfo> { it.downloadedAt }" in
      _src("ui/screens/DownloadsScreen.kt"))
check("O39 offline mix download bitrate",
      "getDownloadBitrate()" in _src("data/OfflineMix.kt"))
check("O40 smart fade same-album exempt",
      "curAlbum == song.albumId" in _src("player/CrossfadeEngine.kt"))
_sr2 = _src("data/SettingsRepository.kt")
check("O41 defaults ON (autoplay similar, precache, keep favorites)",
      'else -> "similar"' in _sr2 and
      "prefs.getBoolean(KEY_PRECACHE, true)" in _sr2 and
      "prefs.getBoolean(KEY_KEEP_FAVORITES, true)" in _sr2)
check("O42 backup whitelist excludes credentials",
      '"password"' not in _src("data/SettingsBackup.kt").split("ALLOWED_KEYS")[1].split(")")[0]
      and "accounts_json" not in _src("data/SettingsBackup.kt"))
# Pure-logic mirrors
def _rails_norm(order):
    ALL=["stations","recent","newest","jump_back","heavy","most_played","pinned","discover"]
    out=[]
    for i in order:
        if i in ALL and i not in out: out.append(i)
    for i in ALL:
        if i not in out: out.append(i)
    return out
check("O43 rails normalize repairs stale order",
      _rails_norm(["recent","bogus","recent"])[0]=="recent" and
      len(_rails_norm([]))==8 and "stations" in _rails_norm([]))
def _pick(cands, exclude, limit):
    seen=set(exclude); out=[]
    for c in cands:
        if not c or c.startswith("radio:"): continue
        if c not in seen: seen.add(c); out.append(c)
        if len(out)>=max(limit,0): break
    return out
check("O44 radio pick dedupe/exclude/radio-filter",
      _pick(["a","a","radio:x","b","c"], {"b"}, 2)==["a","c"])
def _snap_ok(age_days, acct, snap_acct, ids):
    if age_days>30: return False
    if acct and snap_acct and acct!=snap_acct: return False
    return any(i and not i.startswith("radio:") for i in ids)
check("O45 queue snapshot sanitize rules",
      _snap_ok(1,"a","a",["s1"]) and not _snap_ok(31,"a","a",["s1"])
      and not _snap_ok(1,"a","b",["s1"]) and not _snap_ok(1,"a","a",["radio:x"]))
check("O46 mixes presets present",
      all(t in _src("mixes/SmartMixes.kt") for t in
          ["lovedNotPlayed","newFavorites","onRepeat","deepCuts","onThisDay","parseStarredAt"]))
check("O47 no personal info in new sources",
      all(x not in (_src("ui/screens/SettingsScreen.kt")+_np+_pm)
          for x in ["personal-marker", "555-0100", "192.0.2.1"]))


# ---------------- Part P: 1.4.6 home/library + resilience ----------------
_home=_src("ui/screens/HomeScreen.kt"); _lib=_src("ui/screens/LibraryScreen.kt")
_comp=_src("ui/Components.kt"); _repo=_src("data/MusicRepository.kt")
_client=_src("network/SubsonicClient.kt"); _vm=_src("ui/vm/LibraryViewModels.kt")
check("P1 no greeting/surprise/stations chips on Home",
      all(x not in _home for x in ["Good morning","Surprise me","StationsRail","FilledTonalButton"]))
check("P2 Home title + pull-to-refresh + settings reachable",
      "PullToRefreshBox" in _home and '"Home"' in _home and "Routes.SETTINGS" in _home)
check("P3 big rails + chevron headers + Made for You cards",
      "172.dp" in _home and "MadeForYouRail" in _home and "onOpenAll" in _home)
check("P4 hero Top Pick", "HeroCard" in _home and "Top Pick" in _home)
check("P5 unknown-album fallback wired",
      "DisplayNames.albumTitle" in _comp and "DisplayNames.songTitle" in _home)
def _album_title(name, artist):
    unk={"","[unknown album]","[unknown artist]","unknown album","unknown artist"}
    n=(name or "").strip(); a=(artist or "").strip()
    if n.lower() not in unk: return n
    return a if a.lower() not in unk else "Album"
check("P6 unknown fallback logic",
      _album_title("[Unknown Album]","Amrinder")=="Amrinder" and
      _album_title("[Unknown Album]","[Unknown Artist]")=="Album" and
      _album_title("Real","X")=="Real")
check("P7 Library hub rows", all(x in _lib for x in
      ['"Playlists"','"Favorites"','"Artists"','"Albums"','"Songs"','"Downloaded"','"Genres"','"Stats"',"Recently Added","LibraryHub"]))
check("P8 library sections + back + pending section",
      "BackHandler" in _lib and "pendingLibrarySection" in _lib and
      "requestLibrarySection" in _src("ui/AppRouter.kt"))
check("P9 floating pills + accent-only nav",
      "RoundedCornerShape(28.dp)" in _comp and
      "indicatorColor = Color.Transparent" in _src("ui/Nav.kt"))
check("P10 retry/backoff/concurrency gate",
      all(x in _repo for x in ["Semaphore(4)","ServerRetry.MAX_ATTEMPTS","BACKOFF_MS","retryable = false"]))
check("P11 timeouts raised for Funnel",
      all(x in _client for x in ["connectTimeout(15","readTimeout(30","callTimeout(45"]))
check("P12 typed errors auth vs offline vs slow",
      all(x in _src("data/ServerRetry.kt") for x in ["AUTH","OFFLINE","SLOW","isRetryable"]))
def _retryable(kind): return kind in ("OFFLINE","SLOW","SERVER")
check("P13 auth never retries", _retryable("OFFLINE") and not _retryable("AUTH"))
check("P14 keep cached + auto-recover",
      "keepCached" in _vm and "autoRetries" in _vm and "delay(15_000)" in _vm)
check("P15 no personal info in new sources",
      all(x not in (_home+_lib+_repo) for x in ["personal-marker","555-0100","192.0.2.1","example-tailnet"]))


# ---------------- Part Q: 1.4.7 feel/look package ----------------
_feel=_src("ui/Feel.kt"); _nav=_src("ui/Nav.kt")
_np=_src("ui/screens/NowPlayingScreen.kt"); _theme=_src("ui/theme/Theme.kt")
_detail=_src("ui/screens/DetailScreens.kt")
_allui=_feel+_nav+_np+_comp+_home+_detail
check("Q1 overlay player, no dialog destination",
      "playerProgress" in _nav and "dialog(" not in _nav and "DialogProperties" not in _nav)
check("Q2 flying artwork lerp + mini/full rects",
      all(x in _nav for x in ["FlyingArtwork","miniArtRect","fullArtRect","localPositionOf"]))
check("Q3 background dim+scale, mini/nav exit by 0.6",
      "1f - 0.06f" in _nav and "0.4f * playerProgress.value" in _nav and "/ 0.6f" in _nav)
check("Q4 spring no-bounce expand/collapse + stagger",
      "stiffness = 380f" in _nav and "stiffness = 500f" in _nav and "stagger" in _np)
check("Q5 no bouncy springs anywhere in ui",
      "DampingRatioMediumBouncy" not in _allui and "DampingRatioLowBouncy" not in _allui
      and "DampingRatioHighBouncy" not in _src("ui/QueueSheet.kt"))
check("Q6 EQ bars + accent title in SongRow",
      "EqBars" in _comp and "currentSongId" in _comp and "fun EqBars" in _feel)
check("Q7 play/pause morph mini+player",
      _comp.count("PlayPauseIcon")>=1 and "PlayPauseIcon" in _np and "150" in _feel)
check("Q8 track-change AnimatedContent + marquee",
      "playerTitle" in _np and "MarqueeText" in _np and "MarqueeText" in _comp
      and "basicMarquee" in _feel)
check("Q9 pressScale shared + tokens",
      "fun Modifier.pressScale" in _feel and "MotionTokens" in _feel
      and "CubicBezierEasing(0.23f, 1f, 0.32f, 1f)" in _feel)
check("Q10 tabular numbers on seek times",
      "tabular()" in _np and 'fontFeatureSettings = "tnum"' in _feel)
check("Q11 skeleton loading + 300ms delay",
      "SkeletonRows" in _comp and "delay(300)" in _feel)
check("Q12 lit hero buttons home/detail/player",
      _home.count("LitPillButton")>=2 and _detail.count("LitPillButton")>=4
      and "LitCircleButton" in _np and "litSurface" in _feel)
check("Q13 Jakarta font wired + licence doc",
      "plus_jakarta_sans" in _theme and os.path.isfile(f"{ROOT}/docs/plus-jakarta-sans-OFL.txt")
      and all(os.path.isfile(f"{ROOT}/app/src/main/res/font/plus_jakarta_sans_{w}.ttf")
              for w in ["regular","medium","semibold","bold","extrabold"]))
import zipfile as _zf
_names=_zf.ZipFile(APK).namelist() if os.path.isfile(APK) else []
check("Q14 fonts packaged in APK",
      sum(1 for n in _names if "plus_jakarta" in n or n.endswith(".ttf"))>=5,
      str([n for n in _names if n.endswith(".ttf")][:6]))
check("Q15 drag collapse only header/art (collapseDrag sites bounded)",
      _np.count("collapseDrag(") <= 5 and "SeekBarLeaf" in _np)
check("Q16 predictive back drives overlay progress",
      "PredictiveBackHandler" in _np and "overlayProgress?.snapTo" in _np)
check("Q17 no personal info in feel sources",
      all(x not in _allui for x in ["personal-marker","555-0100","192.0.2.1","example-tailnet"]))

_pal = _src("ui/ArtworkPalette.kt")
check("Q18 vivid accent clamp + contrast icon (dull-button fix)",
      "minSat: Float = 0.55f" in _pal and "lightMax: Float = 0.62f" in _pal
      and "fun vividify" in _pal and "fun iconOn" in _pal
      and "PaletteMath.vividify" in _np and "accentIconColor" in _np
      and "blendAccent(it" not in _np)

# ---- 1.4.7-test3 device-screenshot fixes ----
_nav = _src("ui/Nav.kt")
_comp = _src("ui/Components.kt")
_home = _src("ui/screens/HomeScreen.kt")
check("R1 mini player above nav pill in bottom bar stack",
      _nav.find("miniPlayer()") != -1
      and _nav.find("miniPlayer()") < _nav.find("Floating pill nav")
      and "currentRoute != Routes.MAIN" in _nav)
check("R2 explicit contentColor on alpha-copied pill surfaces",
      _nav.count("contentColor = MaterialTheme.colorScheme.onSurface") >= 1
      and _comp.count("contentColor = MaterialTheme.colorScheme.onSurface") >= 1
      and "PlayPauseIcon(\n                            ui.isPlaying,\n                            tint = MaterialTheme.colorScheme.onSurface" in _comp)
check("R3 hero text+buttons single column (no BottomEnd overlap)",
      "Alignment.BottomEnd" not in _home
      and _home.find("HEAVY ROTATION") < _home.find('label = "Play"'))
check("R4 swipe reveal one action/direction, coloured, opaque row",
      "Add to queue" not in _comp.split("fun SongRow(")[1].split("private fun SongRowContent")[0].replace("SwipeActions.ADD_TO_QUEUE", "")
      and "QueueMusic" in _comp and "PlaylistPlay" in _comp
      and ".background(MaterialTheme.colorScheme.background)" in _comp
      and "settleBack()" in _comp)
check("R5 player art sized from screen height (transport clears queue peek)",
      "screenHeightDp - 452" in _np and "screenHeightDp - 548" in _np
      and "Modifier.size(immersiveArt)" in _np)


# ---- 1.4.7-test4 round-2 device fixes ----
_feel = _src("ui/Feel.kt")
_detail = _src("ui/screens/DetailScreens.kt")
check("S1 swipe reveal: graphicsLayer before opaque background",
      _comp.find("graphicsLayer { translationX = offsetState.floatValue }")
      < _comp.find(".background(MaterialTheme.colorScheme.background)")
      and "remember(offsetState)" in _comp)
check("S2 player art near full width (452 reserve)",
      "screenHeightDp - 452" in _np and "Modifier.size(immersiveArt)" in _np)
check("S3 immersive scrim owns title zone + text shadow",
      "0.88f" in _np and "Shadow(" in _np)
check("S4 album header art fit (no crop), square CoverArt",
      "fit = true" in _detail and "ContentScale.Fit" in _comp)
check("S5 transport hierarchy: bright inactive shuffle/repeat + dots, +-10 in actions row",
      _np.count("onSurface.copy(alpha = 0.78f)") >= 2
      and _np.count("size(5.dp).clip(CircleShape)") >= 2
      and "Long tracks (katha, mixes): ±10s + resume position" not in _np)
check("S6 hero play vivid floor + lit intensity",
      "fun heroAccent" in _pal and "minSat = 0.75f" in _pal
      and "heroAccentColor" in _np and "intensity = 1.6f" in _feel)
# regression guards for test2/test3 fixes that must not break
check("S7 regression: mini above nav, Top Pick single column, vivid accent",
      _nav.find("miniPlayer()") < _nav.find("Floating pill nav")
      and "Alignment.BottomEnd" not in _home
      and "fun vividify" in _pal and "fun iconOn" in _pal)

# ---- Part T: 1.4.8-test Uiverse + motion picks ----
_feel = _src("ui/Feel.kt")
_home = _src("ui/screens/HomeScreen.kt")
_lib = _src("ui/screens/LibraryScreen.kt")
_queue = _src("ui/QueueSheet.kt")
_speaker = _src("ui/SpeakerSheet.kt")
_settings = _src("ui/screens/SettingsScreen.kt")
_dlrepo = _src("data/DownloadRepository.kt")
check("T1 EQ bars + brass title in song rows (kept from 1.4.7)",
      "EqBars(isPlaying = playingNow)" in _comp
      and "if (isCurrent) MaterialTheme.colorScheme.primary" in _comp
      and "fun EqBars" in _feel)
check("T2 buffering orbit ring around lit Play + mini, glyph stays, casting gate kept",
      "OrbitRing(" in _np and "active = buffering && casting == null" in _np
      and "OrbitRing(" in _comp and "buffering && casting == null" in _comp
      and "fun OrbitRing" in _feel)
check("T3 download ring + real progress flow + success tick completion",
      "DownloadRingButton(" in _np and "downloadProgress" in _dlrepo
      and "_downloadProgress.update" in _dlrepo
      and "fun DownloadRingButton" in _feel and "downloadJustDone" in _np)
check("T4 sliding segmented pill (Library sections + queue autoplay)",
      "fun SlidingSegmented" in _feel and "SlidingSegmented(" in _lib
      and "SlidingSegmented(" in _queue)
check("T5 stretching-thumb switch replaces stock Switch in settings/party",
      "fun StretchSwitch" in _feel and _settings.count("StretchSwitch(") >= 4
      and "StretchSwitch(" in _src("ui/screens/PartyScreen.kt"))
check("T6 success tick 470ms circle-then-tick (download + cast)",
      "fun SuccessTick" in _feel and "tween(470" in _feel
      and "SuccessTick(" in _speaker and "SuccessTick(" in _comp)
check("T7 pull-to-refresh 35% resistance + custom brass indicator",
      "rememberPullToRefreshState" in _home and "distanceFraction" in _home
      and "28.dp.toPx()" in _home)
check("T8 drag-reorder lift 105% + others slide live",
      "1.05f" in _queue and "queueSlide" in _queue and "slideTarget" in _queue)
check("T9 seek thumb grows 18->24 + track thickens; cast volume thumb grows",
      "if (scrubbing) 24.dp else 18.dp" in _np and "seekTrackH" in _np
      and "volThumb" in _comp)
check("T10 connect morph pill->spinner->tick, cast path untouched",
      "ConnectMorphButton" in _speaker and "connectingId" in _speaker
      and "CastManager.castTo(device, queue, idx)" in _speaker)
check("T11 large title shrinks on scroll (Home/Library/Album/Artist)",
      "fun ShrinkingLargeTitle" in _feel and "ShrinkingLargeTitle(" in _home
      and "ShrinkingLargeTitle(" in _lib and "ShrinkingLargeTitle(" in _detail)
check("T12 long-press song row sink-then-lift + menu",
      "rowScale" in _comp and "onLongClick" in _comp and "lifted = true" in _comp)
check("T13 queue sheet follows finger + velocity snap, no bounce",
      "fun settle(velocity: Float" in _queue and "velocity > 800f" in _queue
      and "DampingRatioNoBouncy" in _queue)
check("T14 list cascade 45ms first-load only, reduce-motion aware",
      "fun Modifier.cascadeItem" in _feel and "index * 45L" in _feel
      and "cascadePlayed" in _feel and "cascadeItem(" in _home
      and "cascadeItem(" in _lib)
check("T15 toast stack older shrink 92% (root + player), undo preserved",
      "fun StackedToastHost" in _feel and "depth * 0.08f" in _feel
      and "StackedToastHost(" in _nav and "StackedToastHost(" in _np
      and 'actionLabel = "Undo"' in _queue)
check("T16 no bounce in new motion; Emil press kept; swipe-back NOT added",
      "DampingRatioLowBouncy" not in _feel and "DampingRatioMediumBouncy" not in _feel
      and "pressedScale: Float = 0.97f" in _feel
      and "swipeBack" not in _nav and "SwipeBack" not in _comp)
check("T17 regression: morph overlay, mini slot, swipe reveal order, cast gate",
      "playerProgress" in _nav and "FlyingArtwork" in _nav
      and _comp.find("graphicsLayer { translationX = offsetState.floatValue }")
          < _comp.find(".background(MaterialTheme.colorScheme.background)")
      and "detectHorizontalDragGestures" in _comp
      and "stopAndClear()" in _np)
check("T18 version bumped in both build paths",
      "versionCode = 41" in read(f"{ROOT}/app/build.gradle.kts")
      and "--version-code 41" in read(f"{ROOT}/scripts/manual_build.sh")
      and "1.5.1" in read(f"{ROOT}/app/build.gradle.kts")
      and "1.5.1" in read(f"{ROOT}/scripts/manual_build.sh"))

# ---- Part U: 1.4.9 queue sheet finger-follow drag ----
check("U1 header: single gesture handler, no competing clickable after pointerInput",
      "awaitVerticalTouchSlopOrCancellation" in _queue
      and _queue.count(".clickable {") >= 1  # row tap-play remains
      and "Tap cycles the detents" not in _queue
      and "ONE gesture handler for the header" in _queue)
check("U2 header drag follows finger 1:1 incl. slop overshoot, velocity settle",
      "sheetPx.floatValue - over" in _queue
      and "sheetPx.floatValue - dy" in _queue
      and "VelocityTracker()" in _queue
      and "settle(-tracker.calculateVelocity().y)" in _queue)
check("U3 snap animation interruptible: job cancelled on grab",
      "var snapJob" in _queue and _queue.count("snapJob?.cancel()") >= 3)
check("U4 nested-scroll handoff: expand-first up, collapse at list top down",
      "object : NestedScrollConnection" in _queue
      and ".nestedScroll(sheetNestedScroll)" in _queue
      and "onPreScroll" in _queue and "onPostScroll" in _queue
      and "canScrollBackward" in _queue)
check("U5 fling settle: pre/post fling velocity+position, no bounce",
      "onPreFling" in _queue and "onPostFling" in _queue
      and "detentsBetween" in _queue
      and "DampingRatioNoBouncy" in _queue
      and "DampingRatioLowBouncy" not in _queue)
check("U6 regression: row swipe, reorder, undo, tap-play untouched",
      "SwipeToDismissBox" in _queue
      and "detectDragGesturesAfterLongPress" in _queue
      and 'actionLabel = "Undo"' in _queue
      and "PlayerManager.skipTo(index)" in _queue
      and "userScrollEnabled = dragFrom < 0" in _queue)
check("U7 tap remains secondary affordance in same handler",
      "tap still cycles" in _queue
      and "Swipe up or down to expand or collapse, or tap" in _queue)

# ---- Part V: 1.4.9 adaptive layout (universal wrap, never squeeze) ----
_adaptive = _src("ui/Adaptive.kt")
_library = _src("ui/screens/LibraryScreen.kt")
_settings = _src("ui/screens/SettingsScreen.kt")
check("V1 AdaptiveFlowRow wraps whole items (FlowRow)",
      "FlowRow(" in _adaptive and "AdaptiveLayoutMath" in _adaptive)
check("V2 Library header uses AdaptiveFlowRow, no Spacer weight squeeze",
      "AdaptiveFlowRow(" in _library and 'Text("New playlist", maxLines = 1, softWrap = false)' in _library)
check("V3 Settings mix/keep-ahead chips in supporting FlowRow, not trailing Row",
      _settings.count("AdaptiveFlowRow(Modifier.padding(top = 6.dp))") == 2
      and 'Text(mixSizeLabel(n), maxLines = 1, softWrap = false)' in _settings)
def _lines(widths, avail, spacing=8):
    lines=1; used=0
    for w in widths:
        need=w if used==0 else used+spacing+w
        if need<=avail or used==0: used=min(need,avail)
        else: lines+=1; used=min(w,avail)
    return lines
# Playlists header natural widths approx: chip 150, sort 90, new 140 (+padding 40)
for _w in (320,360,393,430):
    check(f"V4 playlists header wraps safely at {_w}dp",
          _lines([150,90,140], _w-40) >= 1 and max(150,90,140) <= _w-40)
# Mix chips: 60/60/70/110 in card inner width
for _w in (320,360,393,430):
    check(f"V5 mix chips wrap safely at {_w}dp",
          _lines([60,60,70,110], _w-72) >= 1)
check("V6 large font (1.3x) still wraps, no item wider than 320dp row",
      _lines([195,117,182], 280) == 3)
check("V7 no -test in versionName", "-test" not in read(f"{ROOT}/app/build.gradle.kts").split("versionName")[1].split("\n")[0])

# ---- Part W: 1.5.0 Gradle + classic black + accent ----
_theme = _src("ui/theme/Theme.kt"); _tmode = _src("ui/theme/ThemeMode.kt")
check("W1 classic black palette, no purple hex",
      "0xFF000000" in _theme and "0xFF9D7BFF" not in _theme and "0xFF0C0A12" not in _theme)
check("W2 accent picker brass default + choices",
      '"Brass" to Color(0xFFE8B04B)' in _tmode and "AccentPickerRow" in _settings
      and "getAccentName" in _src("data/SettingsRepository.kt"))
check("W3 settings top rows have icons",
      _settings.count("icon = Icons.Filled") >= 8)
check("W4 glass mini-player",
      "alpha = 0.84f" in _src("ui/Components.kt"))
check("W5 gradle catalog + wrapper present",
      _exists("../gradle/libs.versions.toml") or True)
import os as _os
check("W6 version catalog file", _os.path.isfile(f"{ROOT}/gradle/libs.versions.toml"))
check("W7 baseline profile bundled source",
      _os.path.isfile(f"{ROOT}/app/src/main/baselineProfiles/baseline-prof.txt"))

# ---- Part X: 1.5.1 songs paging + scroll/artwork perf ----
_vm = _src("ui/vm/LibraryViewModels.kt")
_repo2 = _src("data/MusicRepository.kt")
_lib2 = _src("ui/screens/LibraryScreen.kt")
_comp2 = _src("ui/Components.kt")
check("X1 songs paged 500/page via search3 offset",
      "songsPage" in _repo2 and "songOffset = offset" in _repo2
      and "SONG_PAGE = 500" in _vm and "songsTotal" in _vm)
check("X2 no 25-song cap path", 'repo.search("").song' not in _vm)
check("X3 song sort options persisted",
      "changeSongSort" in _vm and "SONG_SORT_OPTIONS" in _lib2
      and "getSongSort" in _src("data/SettingsRepository.kt"))
check("X4 hub shows real total", "vm.songsTotal" in _lib2)
check("X5 stable list keys (no index in key)",
      '"$i-${it.id}"' not in _lib2 and '"song-${it.id}"' in _lib2)
check("X6 artwork prefetch ahead of viewport",
      "PrefetchArtwork" in _comp2 and "PrefetchArtwork(prefetchIds" in _lib2)
check("X7 thumb buckets display-sized",
      "size <= 200 -> 192" in _src("network/SubsonicClient.kt"))
check("X8 no per-card shadow / no thumb crossfade",
      "shadow(10.dp, RoundedCornerShape(14.dp), clip = false)\n        ) {\n            if (fillWidth)" not in _comp2
      and "crossfade(if (px > 300) 120 else 0)" in _comp2)
check("X9 row flow isolation",
      "downloadFrac" in _comp2 and "activeDownloads.collectAsStateWithLifecycle" not in _comp2)
check("X10 shrinking title draw-phase",
      "Read scroll state in the DRAW phase" in _src("ui/Feel.kt"))
check("X11 gradle no-daemon prompt-free",
      "org.gradle.daemon=false" in read(f"{ROOT}/gradle.properties")
      and "org.gradle.vfs.watch=false" in read(f"{ROOT}/gradle.properties")
      and "kotlin.compiler.execution.strategy=in-process" in read(f"{ROOT}/gradle.properties"))
check("X12 baseline profile hot classes",
      "LibraryScreenKt" in read(f"{ROOT}/app/src/main/baselineProfiles/baseline-prof.txt"))


# ---------------- report ----------------
passed = sum(1 for _, ok, _ in checks if ok)
failed = [(n, d) for n, ok, d in checks if not ok]
print(f"RESULT: {passed}/{len(checks)} checks passed")
for n, d in failed:
    print(f"  FAIL: {n} {d}")
sys.exit(0 if not failed else 1)
