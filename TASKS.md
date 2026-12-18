# TASKS — CloudStream TV Lite

Goal: a lightweight CloudStream build for low-end Android TV.
- Movies and TV series only (anime/cartoon/live/etc. trimmed where possible)
- Remote (D-pad) friendly UI everywhere
- Lower CPU and memory use, smaller APK
- Remove downloads and most settings (account/security etc.)
- Keep the in-app updater, rewired to the user's own GitHub repository
- Must stay compatible with the plugins from the Phisher repo:
  `https://raw.githubusercontent.com/phisher98/cloudstream-extensions-phisher/refs/heads/builds/repo.json`

Findings are logged in the order they were found. Nothing has been changed yet.
Each entry: **where** · **what** · **proposed change** · **gain** (CPU / MEM / UI / SIZE) · **risk**.

---

## A. Plugin compatibility constraints (found from the compiled `.cs3` files)

The plugin repo ships only compiled `.cs3` files; its `master` branch holds no source. All 96 plugins were
downloaded and their `classes.dex` searched for `com/lagradost/...` class references. These references set
what the app must keep: if a class is removed, any plugin that uses it crashes on load (`NoClassDefFoundError`).

### F1 · Core API used by all 96 plugins: keep as is
- **where:** `library/` module (plus `app` classes `CommonActivity`, `MainActivityKt`, `CloudStreamApp`)
- **what:** every plugin references `CommonActivity`, `MainActivityKt`, `CloudStreamApp(+Companion)`,
  `ParCollectionsKt`, `MainPageRequest`, `utils/DataStore`, `utils/AppUtils`, `utils/ExtractorApi(+Kt)`,
  `ExtractorLink(+Type)`, `M3u8Helper`, `JsUnpacker`, `Qualities`, `api/Log`, and nicehttp `Requests/NiceResponse`.
- **change:** none. Treat these as a frozen public API. Note in code comments that they are plugin API.
- **gain:** n/a · **risk:** high if touched.

### F2 · The "account" classes are plugin API too: stub them, don't delete them
- **where:** `syncproviders/AccountManager`, `syncproviders/providers/AniListApi`, `syncproviders/SyncAPI`,
  `SyncRepo`, `SyncIdName`, `AuthUser`, `AuthData`, `SubtitleAPI`, `SubtitleRepo`, `providers/Addic7ed`,
  `utils/DataStoreHelper` (incl. `$Account`, `$ResumeWatchingResult`)
- **what:** StreamPlay, TorraStream, Anichi, AnimeSubs, Kickassanime, Reanime use `syncproviders/*`
  (AniList ID lookups, `AccountManager`). Ultima uses `DataStoreHelper$Account`.
- **change:** remove the account/sync **UI** (login screens, settings pages, account switcher) but keep these
  classes and their method signatures. Logged-in features can return empty/no-op values.
- **gain:** SIZE, MEM (no sync work at startup) · **risk:** medium; must keep the signatures exact.

### F3 · `SettingsJson` used by 12 plugins: keep
- **where:** `com.lagradost.cloudstream3.SettingsJson` (library)
- **what:** Anichi, KisskhProvider, MovieBoxProvider, MovieNestBD, OneTouchTV, RingZ, ShowBox, StreamPlay,
  StremioAddon, StremioX, SuperStream, TorraStream.
- **change:** keep it.

### F4 · Plugins that reach into app UI and the player (Ultima, WatchParty, StreamBoost)
- **where:** `ui/player/*` (`CS3IPlayer`, `GeneratorPlayer`, `AbstractPlayerFragment`, `IPlayer`, `CSPlayerEvent`,
  `PlayerEventSource`, `SubtitleData`, `PreviewGenerator`, `PlayerSubtitleHelper`, `CurrentTracks`, `ExtractorUri`),
  `ui/home/HomeViewModel`, `ui/settings/extensions/RepositoryData`, `ui/subtitles/SaveCaptionStyle`,
  `utils/UIHelper`, `utils/AppContextUtils`, `MainActivity(+Companion)`, `plugins/RepositoryManager`
- **what:** these three plugins are tightly coupled to app internals. Ultima (homepage aggregator / sync) and
  WatchParty hook player events and the home view model.
- **change:** decide per plugin. Options: (a) keep these classes and signatures, which limits how far the player
  and home can be slimmed; (b) drop support for Ultima, WatchParty and StreamBoost, which frees the player
  and home for a rewrite. **Needs a decision from the owner.** Recommendation: (b) for WatchParty and StreamBoost,
  and decide on Ultima separately since it is a home-screen aggregator.
- **gain:** large refactor freedom if dropped · **risk:** those plugins break if (b).

### F5 · `metaproviders/TmdbProvider` and `TraktProvider` are plugin API
- **where:** `library/.../metaproviders/`
- **what:** StreamPlay, StremioAddon, StremioX, SuperStream, TorraStream subclass or use them.
- **change:** keep them, even though the app no longer lists them as sources.

### F6 · Third-party libraries that plugins load from the app classpath
- **what:** checked against all 96 `classes.dex` files:
  - used by **all 96**: `okhttp3`, `com.fasterxml` (Jackson), `org.jsoup`, `kotlinx.serialization`,
    `androidx.compose`, `androidx.fragment`, `androidx.appcompat`, `com.google.android.material`, `android.webkit.WebView`
  - used by some: `com.google.gson` (14), `io.ktor` (20, check whether bundled), `com.fleeksoft.ksoup`
    (6: AnimePahe, Animexin, Cinemacity, Donghuastream, Hdmovie2, StreamPlay), `androidx.media3` (StreamBoost only)
  - used by **none**: `me.xdrop.fuzzywuzzy`, `org.schabi` (NewPipe), `app.cash.zipline`, `org.mozilla` (Rhino, directly),
    `coil`, `androidx.preference`, `androidx.navigation`, `androidx.work`, `androidx.tvprovider`, `org.conscrypt`
- **change:** libraries in the "none" group may be removed if the app itself no longer needs them (see later
  findings). Keep everything in the first two groups, and keep their classes unobfuscated (see F8).

## B. Build configuration (`app/build.gradle.kts`)

### F7 · Remove `fuzzywuzzy`; Gson is still needed
- **where:** `app/build.gradle.kts` dependencies (`me.xdrop:fuzzywuzzy:1.4.0`, `gson:2.11.0`)
- **what:** marked "deprecated, kept for extensions". No Phisher plugin references fuzzywuzzy. 14 use Gson.
- **change:** remove fuzzywuzzy. Keep Gson.
- **gain:** SIZE · **risk:** low (plugins outside the Phisher repo may break; out of scope).

### F8 · R8 minify and resource shrinking are off in release
- **where:** `buildTypes.release { isMinifyEnabled = false; isShrinkResources = false }`
- **what:** the full app plus every library ships unshrunk. This means a larger APK, more dex to verify/JIT
  on first start, and higher RAM for class metadata on low-end devices.
- **change:** turn on `isMinifyEnabled = true` and `isShrinkResources = true` with **no obfuscation**
  (`-dontobfuscate`) and keep rules for everything plugins load at runtime: `-keep class com.lagradost.** { *; }`,
  `okhttp3.**`, `com.fasterxml.**`, `org.jsoup.**`, `kotlinx.serialization.**`, `kotlinx.coroutines.**`, `kotlin.**`,
  `androidx.compose.**`, `androidx.fragment.**`, `androidx.appcompat.**`, `com.google.android.material.**`,
  `com.google.gson.**`, `com.fleeksoft.ksoup.**`, `io.ktor.**`, `androidx.media3.**`, `androidx.core.**`, `androidx.lifecycle.**`.
  R8 then removes only unreachable code from other libraries (NewPipe, unused Material parts, etc.).
- **gain:** SIZE (large), MEM, startup CPU · **risk:** medium. Test plugin loading after the change.

### F9 · No ABI split: every native library ships for every CPU type
- **where:** `android { }` has no `splits { abi { } }`. Native libs come from `nextlib` (FFmpeg),
  `torrentserver`, `libass`, `conscrypt`.
- **what:** low-end Android TV boxes are almost all `armeabi-v7a` (32-bit user space, even on 64-bit SoCs)
  or `arm64-v8a`. x86/x86_64 copies are dead weight.
- **change:** add `splits { abi { isEnable = true; reset(); include("armeabi-v7a", "arm64-v8a"); isUniversalApk = false } }`
  and publish one APK per ABI. The updater (see later) must then pick the APK for the device ABI.
- **gain:** SIZE (big, FFmpeg is several MB per ABI) · **risk:** low.

### F10 · `useLegacyPackaging = true` costs RAM and startup time
- **where:** `packaging { jniLibs { useLegacyPackaging = true } }`
- **what:** native libs are compressed and extracted to disk at install, using extra storage. With F9 the
  APK size gain is smaller. On TV boxes with ~8 GB eMMC, storage matters too.
- **change:** keep it as is if storage is the tighter limit; otherwise set it to `false` so libs are mmapped
  from the APK. Measure both once F9 is done.
- **gain:** storage vs. APK size trade-off · **risk:** low.

### F11 · Application id, flavors and Simkl/MAL/AniList keys
- **where:** `defaultConfig.applicationId = "com.lagradost.cloudstream3"`, `productFlavors { stable, prerelease }`,
  `buildConfigField SIMKL_*, MAL_KEY, ANILIST_KEY`
- **what:** same id as the official app, so the two cannot be installed side by side, and plugin data would mix.
  The sync keys only serve account features being removed.
- **change:** use a new `applicationId` (e.g. `com.<you>.cloudstream.tvlite`) but **keep the Kotlin package
  `com.lagradost.cloudstream3`** (plugins need it; `namespace` stays). Drop the `prerelease` flavor, or keep only one.
  Remove the SIMKL/MAL/ANILIST build fields once F2's stubs don't need them.
- **gain:** clean install, simpler build · **risk:** low.

### F12 · Dependencies that only serve features being removed
- **where:** `app/build.gradle.kts` dependencies
- **what / change:**
  - `libs.anime.db` ("Anime-db for filler"): anime only → remove.
  - `libs.newpipeextractor` (trailers) + `desugar.jdk.libs.nio` (only needed for NewPipe): remove trailers,
    or keep only if you want trailers on TV. Big library.
  - `libs.biometric`: fingerprint/PIN lock → remove (account & security removed).
  - `libs.overlappingpanels`: phone swipe gestures → remove on a TV-only build.
  - `libs.shimmer`: animated loading skeleton, costs CPU on every load → replace with a static placeholder.
  - `libs.palette.ktx`: extracts colors from posters on the CPU → remove (see later UI finding).
  - `libs.colorpicker`: subtitle color picker (touch UI) → replace with a fixed list of colors.
  - `libs.previewseekbar.media3`: seek thumbnails; preview generation decodes video frames → remove.
  - `libs.qrcode.kotlin`: QR for PIN auth on TV → remove with account login.
  - `libs.work.runtime.ktx`: used for downloads and the plugin auto-update worker → check, may go with downloads.
  - `libs.zipline`, `libs.rhino`: no plugin uses them directly → check app/library use before removing.
  - `libs.kotlinx.io.core` ("Logcat parser"): debug log viewer → remove.
  - `libs.tvprovider`: Android TV home-screen channels; keep only if you want "continue watching" on the launcher.
- **gain:** SIZE, MEM, CPU · **risk:** low to medium, depends on each removal.

### F13 · Compose is in the app; keep its use to a minimum
- **where:** `libs.bundles.compose`, `activity.compose`, `compose.multiplatform` plugin, `:shared` module, `COMPOSE.md`
- **what:** the app mixes XML views and Compose. All 96 plugins reference `androidx.compose` classes, so the runtime
  must stay. Compose on low-end TV is noticeably heavier than plain views (more memory, slower first frame).
- **change:** keep the Compose runtime for plugins, but don't move more screens to Compose. Check which app screens
  use Compose (later finding).
- **gain:** MEM, CPU · **risk:** n/a.

### F14 · `desktopApp` and `docs` modules aren't needed for the Android TV build
- **where:** `settings.gradle.kts` `include(":app", ":shared", ":library", ":docs", ":desktopApp")`
- **change:** drop `:desktopApp` and `:docs` from the build (faster builds, less to maintain). Keep `:library`
  and `:shared`.
- **gain:** build time · **risk:** none for the APK.

## C. Android manifest (`app/src/main/AndroidManifest.xml`)

### F15 · Launcher goes through `AccountSelectActivity2` first
- **where:** `.ui.account.AccountSelectActivity2` holds the `MAIN`/`LAUNCHER`/`LEANBACK_LAUNCHER` filters and all
  deep-link filters. `MainActivity` is `exported="false"` "to prevent bypassing the AccountSelectActivity".
- **what:** every cold start creates an extra activity (inflate, theme, account check) before `MainActivity`.
- **change:** move the launcher + deep-link filters to `MainActivity` (exported), delete `AccountSelectActivity2`
  and its layouts. Keep the single default account internally (`DataStoreHelper` keys, see F2).
- **gain:** CPU/startup, MEM, UI (one less screen) · **risk:** low.

### F16 · Download-related components and permissions
- **where:** `DownloadedPlayerActivity`, `receivers.VideoDownloadRestartReceiver`, `services.VideoDownloadService`,
  `services.DownloadQueueService`, `READ/WRITE_EXTERNAL_STORAGE`, `ACCESS_NETWORK_STATE` ("probs downloads"),
  `FOREGROUND_SERVICE_DATA_SYNC`
- **change:** remove the download services and receiver. `DownloadedPlayerActivity` also plays external
  `content://`/`magnet:` intents; drop it unless you want "open with" support on TV (rare).
  Keep `ACCESS_NETWORK_STATE` if the player or plugins check connectivity.
- **gain:** SIZE, MEM, fewer permission prompts · **risk:** low.

### F17 · `MANAGE_EXTERNAL_STORAGE` ("Plugin API")
- **what:** all-files access is a scary prompt and not needed when plugins live in internal app storage.
- **change:** confirm plugins are stored under `filesDir` (check `PluginManager`), then remove the permission.
- **gain:** UI (no prompt) · **risk:** low; must verify the plugin path first.

### F18 · Phone-only permissions and features
- **where:** `MODIFY_AUDIO_SETTINGS` (vertical swipe volume), `USE_BIOMETRIC`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`,
  `POST_NOTIFICATIONS` (downloads/updates), `READ_EPG_DATA`, `QUERY_ALL_PACKAGES` + the long `<queries>` list
  (external players, torrent clients, Aniyomi)
- **change:** remove biometric, battery-optimization and swipe-volume permissions. Keep `QUERY_ALL_PACKAGES`
  only if "open in external player" (VLC/MX/Kodi) is kept; on TV, VLC/Kodi are useful, so trim the
  `<queries>` list to VLC, mpv, Kodi, Just Player, Nova.
- **gain:** UI, small SIZE · **risk:** low.

### F19 · `android:largeHeap="true"`
- **where:** `<application android:largeHeap="true">` ("Without the large heap ExoPlayer buffering gets reset due to OOM")
- **what:** on 1–2 GB TV boxes, a large heap lets the app grow until the system kills other apps or this one
  (LMK). The real fix is bounding the player buffer (see the player findings).
- **change:** keep `largeHeap` for now, but cap the ExoPlayer buffer by device RAM (`ActivityManager.isLowRamDevice`,
  `memoryClass`), and re-evaluate removing `largeHeap` after that.
- **gain:** MEM, fewer LMK kills · **risk:** medium.

### F20 · `supportsPictureInPicture`, `resizeableActivity`, orientation handling
- **where:** `MainActivity` and `DownloadedPlayerActivity`
- **what:** PiP and multi-window are rarely usable on low-end TV and pull in PiP code paths in the player.
- **change:** set `supportsPictureInPicture="false"` and remove the PiP code in the player (later finding).
  Force landscape (`screenOrientation="landscape"`) for a TV build.
- **gain:** CPU, simpler code · **risk:** low.

### F21 · Chromecast options provider and `ControllerActivity`
- **where:** `meta-data ... CastOptionsProvider`, `.ui.ControllerActivity`
- **what:** casting from a TV makes no sense. The Cast framework is heavy (play-services-cast).
- **change:** remove the Cast meta-data, `ControllerActivity`, `CastOptionsProvider` and the cast dependency
  (check the version catalog / bundles for `play-services-cast` or `mediarouter`).
- **gain:** SIZE, MEM, startup (Cast context init) · **risk:** low.

### F22 · `profileable shell="true"` and `allowBackup`
- **change:** keep `profileable` while optimizing (useful for profiling on device), remove it for release.
  `allowBackup` + backup rules: fine to keep.

### F23 · `media3` bundle pulls Cast and Cronet
- **where:** `gradle/libs.versions.toml` bundle `media3` = `media3-cast`, `media3-datasource-cronet`, `media3-session`, ...
  Cronet is used in `ui/player/CS3IPlayer.kt` (`tryCreateEngine`, `cronetEngine`, ~L700–800) with a 60 s
  delayed shutdown and a disk cache.
- **what:** `media3-cast` brings play-services-cast. Cronet adds a second network stack (native lib, own threads,
  own disk cache) next to OkHttp; on GMS-less TV boxes it may not even load.
- **change:** drop `media3-cast` (F21). Drop `media3-datasource-cronet` and use the existing OkHttp data source
  (`createOnlineSource`) for all playback. Keep `media3-session` only if remote media keys need it (they mostly
  arrive as `KeyEvent`s anyway; check).
- **gain:** SIZE, MEM (one HTTP stack, one connection pool), CPU · **risk:** low to medium; test HLS/DASH speed.

### F24 · Compose tooling ships in release
- **where:** `libs.versions.toml` bundle `compose` includes `compose-ui-tooling` and `compose-ui-tooling-preview`;
  `app/build.gradle.kts` does `implementation(libs.bundles.compose)`.
- **change:** move `compose-ui-tooling` to `debugImplementation`. Keep `-preview` (annotations only) or move it too.
- **gain:** SIZE · **risk:** none.

### F25 · `nextlib-mediainfo` only feeds an optional "show media info" overlay
- **where:** bundle `nextlib`; `GeneratorPlayer.kt` `showMediaInfo` (L182, L2049, L2083, L2444); setting in
  `ui/settings/SettingsPlayerScreen.kt:336`
- **change:** remove the overlay and the `nextlib-mediainfo` dependency. Keep `nextlib-media3ext` (FFmpeg audio
  decoders for AC3/EAC3/DTS, which many TV boxes lack in hardware).
- **gain:** SIZE (native lib) · **risk:** low.

## D. Player (`app/src/main/java/com/lagradost/cloudstream3/ui/player/`, ~17k lines)

### F26 · Player sources that only serve removed features
- **where:** `DownloadedPlayerActivity.kt`, `DownloadFileGenerator.kt`, `OfflinePlaybackHelper.kt` (downloads);
  `PlayerPipHelper.kt` (PiP); `PlayerGestureHelper.kt` (1218 lines, touch gestures); `PreviewGenerator.kt`
  (555 lines, seek thumbnails); `DynamicRangeCompressor.kt` (audio DRC in software)
- **change:** remove downloads, PiP and seek previews. Keep `PreviewGenerator`/`IPreviewGenerator` as no-op
  stubs if Ultima/WatchParty stay (F4). Remove touch-gesture handling on TV (keep only D-pad handling).
  Make DRC opt-in, default off.
- **gain:** CPU (preview generation decodes frames in the background during playback!), MEM, SIZE · **risk:** medium.

### F27 · Back buffer keeps 30 s of already-played video in RAM
- **where:** `CS3IPlayer.kt` ~L1320–1342, `DefaultLoadControl.Builder().setBackBuffer(30000, true)`
- **what:** at 1080p/8–15 Mbps that is roughly 30–55 MB held only to make rewinding faster. It comes on top of the
  forward buffer.
- **change:** on low-RAM devices (`ActivityManager.isLowRamDevice()` or `memoryClass <= 256`), set the back buffer to
  0–5 s. Optionally scale it by memory class.
- **gain:** MEM (big), fewer OOM/LMK kills · **risk:** low (rewind re-downloads a few seconds).

### F28 · Forward buffer uses ExoPlayer defaults (50 s max) unless the user changes a setting
- **where:** `CS3IPlayer.kt` ~L1322–1341 (`setTargetBufferBytes`, `setBufferDurationsMs`); values come from
  `PlayerView.kt:413–418` (`video_buffer_size_key`, `video_buffer_disk_key`, `video_buffer_length_key`, default 0 = ExoPlayer default)
- **what:** with `largeHeap` (F19) the default target buffer can grow large on high-bitrate streams.
- **change:** compute device-aware defaults when the setting is 0: e.g. low-RAM: target bytes 32–48 MB,
  max buffer 30 s; normal TV: 64 MB / 50 s. Remove the three settings from the UI (fewer settings) or keep one
  "buffer size: small/normal/large" option.
- **gain:** MEM · **risk:** low.

### F29 · Player disk cache (`SimpleCache`) is wiped and rebuilt every session
- **where:** `CS3IPlayer.kt:883` `getCache()` deletes `cacheDir/exoplayer` on exit (`deleteFileOnExit`) and
  creates a `StandaloneDatabaseProvider` (SQLite) each time. Cronet also wipes its own `cacheDir/CronetEngine`
  on every engine build (L806–807).
- **what:** disk I/O + SQLite on every playback start, for a cache that is never reused. Slow eMMC on TV boxes
  makes this visible.
- **change:** disable the disk cache by default (`simpleCacheSize = 0`) on TV, or keep one small cache created
  once per process. Removing Cronet (F23) removes the second cache.
- **gain:** CPU/IO at playback start, storage · **risk:** low.

### F30 · Max video height not capped to the display
- **where:** `CS3IPlayer.kt:914` `getTrackSelector()` uses `setMaxVideoSize(Int.MAX_VALUE, maxVideoHeight ?: Int.MAX_VALUE)`;
  `maxVideoHeight` comes from a setting at L1492.
- **what:** on HLS/DASH, a 1080p (or 720p) TV box may pick a 4K variant it cannot decode smoothly, wasting
  bandwidth and buffer RAM.
- **change:** default to `setViewportSizeToPhysicalDisplaySize(context, true)` plus `setExceedRendererCapabilitiesIfNecessary(false)`;
  keep the user setting as an override.
- **gain:** CPU (decoder), MEM, network · **risk:** low.

### F31 · Decoder mode: keep TV on hardware video decoding, FFmpeg only for audio
- **where:** `CS3IPlayer.kt` ~L1162–1192 (`audioSoftwareDecoding`, `videoSoftwareDecoding`, `CustomRenderersFactory`)
- **what:** the "Automatic" default already keeps video on hardware on TV. Software video decoding on a weak SoC is
  never usable. Audio FFmpeg (AC3/EAC3/DTS) is useful.
- **change:** remove the video software-decoding setting entirely on TV (hardware only); keep audio as
  `EXTENSION_RENDERER_MODE_ON` (fallback). This lets you build/ship an FFmpeg with audio decoders only, if you
  later replace nextlib with a smaller build.
- **gain:** fewer settings, SIZE later · **risk:** low.

### F32 · Dynamic range compressor builds a custom audio sink path
- **where:** `CS3IPlayer.kt` ~L1155–1210, `DynamicRangeCompressor.kt`
- **what:** when enabled it processes every audio sample on the CPU.
- **change:** remove the feature (and its settings) for the lite build.
- **gain:** CPU, SIZE · **risk:** low.

### F33 · Player overlay fades run on many views at once
- **where:** `FullScreenPlayer.kt` L290–300 (`ObjectAnimator` translateX/Y), L340–360 and L1008–1031
  (`AlphaAnimation` started on ~10 views separately), L212/L221 and L1683 (`animate()` 300–500 ms)
- **what:** each show/hide of the controls starts ~10 separate view animations over a live video surface.
  On weak GPUs this causes frame drops in the video while the controls fade.
- **change:** put all controls in one container and toggle `visibility` (no animation), or one alpha fade on
  the container (≤150 ms). Remove the translate animations. Honor the "reduce animations" switch everywhere (later finding).
- **gain:** CPU/GPU, smoother video · **risk:** low.
- **not done (2026-12-18):** this changes `FullScreenPlayer.kt`, and the owner asked to keep the official player code.

### F34 · Paused "metadata scrim" (logo/backdrop) after 8 s
- **where:** `FullScreenPlayer.kt` ~L185–230 (`metadataScrim`, 8000 ms `postDelayed`, 500 ms fade); it is TV-only
  (`isLayout(PHONE)` returns early)
- **what:** loads and shows a large backdrop/logo image over a paused video: an extra bitmap in RAM.
- **change:** remove it, or show only text (title/episode) with no image.
- **gain:** MEM · **risk:** none.

### F35 · Media notification asks the preview generator for a thumbnail (up to 10 tries, 1 s apart)
- **where:** `GeneratorPlayer.kt` ~L360–395 (`PlayerNotificationManager` + `getPreview(0.5f)` in `repeat(10)`)
- **what:** on TV there is no notification shade. Building the notification and the bitmap costs CPU and RAM,
  and keeps `PreviewGenerator` work alive.
- **change:** don't create `PlayerNotificationManager` on TV. Keep a plain `MediaSession` only if needed for
  remote media keys (F23).
- **gain:** CPU, MEM · **risk:** low.

### F36 · Torrent stats poll every second
- **where:** `CS3IPlayer.kt` ~L1080–1106 (`while` loop with `delay(1000)` reading torrent status)
- **what:** this only matters for torrent links (`Torrent.kt`, `libs.torrentserver`). Torrent plugins in your
  set: StremioAddon, TorraStream, YTS (+ some Stremio sources).
- **change:** **decision needed**: keep torrents or not. If not: remove `Torrent.kt`, the poll loop and
  `torrentserver` (a large native/Go library, the biggest APK saving after FFmpeg). If yes: poll only while the
  stats overlay is visible.
- **gain:** SIZE (big), CPU · **risk:** those 3 plugins lose torrent playback if removed.

### F37 · Held D-pad LEFT/RIGHT fires one real seek per key repeat
- **where:** `FullScreenPlayer.kt` ~L1269–1290 (`player.seekTime(±androidTVInterfaceOffSeekTime)` on every `ACTION_DOWN`, repeats included)
- **what:** holding the button sends ~20 key repeats a second. Each one flushes the buffers and starts a new HTTP
  range request. On slow boxes and networks this stalls playback and wastes CPU.
- **change:** while the key repeats, only move a "pending seek" position shown on the seek bar (speed up as
  `repeatCount` grows). Do one `seekTo` on `ACTION_UP` (or after ~400 ms of no input). This is how TV remotes
  are expected to seek.
- **gain:** CPU, network, UI (much better remote seeking) · **risk:** low.

### F38 · Player key handling is good; keep it, but drop the keyboard-only shortcuts
- **where:** `FullScreenPlayer.kt` `handleKeyDownEvent` L1172–1325
- **what:** already handles DPAD_CENTER/ENTER, media keys, CHANNEL_UP/DOWN (next/prev episode), MENU (episodes).
  Also maps keyboard letters (`D`, `A`, `N`, `B`, `P`, `SPACE`, `NUMPAD_*`), which are harmless.
- **change:** keep. Add: `KEYCODE_INFO`/`KEYCODE_GUIDE` → show controls; `KEYCODE_CAPTIONS` → subtitle picker;
  `KEYCODE_MEDIA_AUDIO_TRACK` → audio track picker. These buttons exist on many TV remotes.
- **gain:** UI · **risk:** none.

## E. Images and networking

### F39 · Coil builds a second OkHttp client that shares the same `http_cache` folder
- **where:** `utils/ImageModuleCoil.kt:61` `OkHttpNetworkFetcherFactory(callFactory = { buildDefaultClient(context) })`;
  `network/RequestsHelper.kt:36–82` (`Cache(File(cacheDir, "http_cache"), 50 MiB)`)
- **what:** images get their own `OkHttpClient`: a second connection pool, dispatcher and thread pool. Both clients
  open an OkHttp `Cache` on the same directory, which OkHttp says must not be done (two `DiskLruCache`s on one
  folder can corrupt the journal and waste I/O). Coil also has its own disk cache, so images are cached twice.
- **change:** pass `app.baseClient.newBuilder().cache(null).build()` to Coil. That shares the pool and dispatcher
  and avoids the double cache.
- **gain:** MEM, threads, I/O · **risk:** low.

### F40 · Conscrypt provider is inserted on every client build
- **where:** `RequestsHelper.kt:37` `safe { Security.insertProviderAt(Conscrypt.newProvider(), 1) }`
- **what:** runs for each `buildDefaultClient` call (app client, ignoreSSL client, Coil client). Conscrypt is only
  needed on old Android versions (TLS 1.3 / modern ciphers on API < 29).
- **change:** do it once in `CloudStreamApp.onCreate` and only when `SDK_INT < 29`. Many low-end TV boxes run
  Android 9 (API 28), so keep the library.
- **gain:** small CPU at start · **risk:** none.

### F41 · Image crossfade on every poster
- **where:** `ImageModuleCoil.kt:42` `.crossfade(200)`
- **what:** each poster runs a 200 ms fade. When fast-scrolling a row with the D-pad, dozens fade at once.
- **change:** `crossfade(false)` on TV (or when the "reduce animations" setting is on).
- **gain:** CPU/GPU, faster-feeling scroll · **risk:** none.

### F42 · Image memory and disk cache sizes
- **where:** `ImageModuleCoil.kt:46–56` memory cache = 10 % of heap (with `largeHeap` this can be ~50 MB),
  disk cache up to 512 MB / 4 % of storage
- **change:** memory cache: 10 % of the **normal** `memoryClass` (not largeHeap), capped at ~24 MB on low-RAM devices.
  Disk cache: 100–150 MB max. Use `Bitmap.Config.RGB_565` for posters/backdrops where `allowHardware` is false
  (half the bytes per pixel; posters don't need alpha).
- **gain:** MEM, storage · **risk:** low.

### F43 · Make sure poster requests are sized to the view
- **where:** `ImageModuleCoil.kt` `loadImageInternal` (no explicit `size()`)
- **what:** Coil sizes ImageView requests to the view after layout, but views with `wrap_content` or 0 size
  decode at full resolution (backdrops can be 1920×1080 = 8 MB each in ARGB).
- **change:** check every layout that shows backdrops/posters; give fixed sizes, or set `size(ViewSizeResolver)`
  / an explicit max (e.g. 1280×720 for backdrops, 300×450 for posters).
- **gain:** MEM (big for backdrops) · **risk:** none.

## F. Focus / remote navigation (global)

### F44 · Custom focus search works around hidden phone views in shared layouts
- **where:** `CommonActivity.kt` ~L295–525 (`dispatchKeyEvent` → `getNextFocus` → `continueGetNextFocus` → `localLook`)
- **what:** every D-pad press does `findViewById` from the activity root, then walks up to 15 parents, and can
  recurse 10 levels. The comment says why: "this application has a lot of invisible views that messes with some
  tv devices". The layouts are shared phone/TV layouts with views hidden at runtime.
- **change:** make TV-only layouts with no hidden phone views (or remove the phone variants, since this is a TV
  build). Then standard Android focus search plus explicit `nextFocus*` ids works, and this workaround can be cut
  down to the few special cases (`ChipGroup`, `NavigationRailView`).
- **gain:** CPU per key press, UI (more predictable focus) · **risk:** medium (touches many layouts).

### F45 · No visible focus standard
- **where:** global (checked further under the UI findings)
- **change:** one focus style for all focusable items: a 2–3 dp outline or a slight scale (1.05, no elevation
  animation) via a single `selector` drawable/`StateListAnimator`. Every screen must show clearly where focus is,
  and focus must land on a sensible first item when a screen opens (`requestFocus` on the first row/button).
- **gain:** UI · **risk:** none.
- **partly (2026-12-18):** checked with the remote on setup, home, details, dialogs and settings: every screen shows a white outline on the focused item. Opening focus fixed on setup (F118), the plugin screen, the provider picker and selection lists (F106). No new global style added. After BACK from a settings page, focus returns to the settings search box, not the page you came from.

## G. Startup (`MainActivity.onCreate`, `MainActivity.kt` ~L1190–1420)

### F46 · Two OkHttp clients are built on the main thread before `super.onCreate`
- **where:** `MainActivity.kt:1191–1193` `app.initClient(this)` and `insecureApp.initClient(this, ignoreSSL = true)`
- **what:** each build reads prefs, installs Conscrypt (F40), creates a cache. Done on the UI thread before the
  first frame.
- **change:** build `app` once in `CloudStreamApp.onCreate` (or lazily on first use). Build `insecureApp` lazily
  from `app.baseClient.newBuilder()` (shares the pool) only when something asks for it.
- **gain:** startup CPU, MEM · **risk:** low.

### F47 · Cast framework starts on every launch
- **where:** `MainActivity.kt:1209–1216` `CastContext.getSharedInstance`, plus `onResume`/`onPause` session listeners (L651–673),
  `CommonActivity.getCastSession`
- **change:** remove (see F21). Delete `mSessionManager`, `mSessionManagerListener`, `CastHelper.kt`.
- **gain:** startup CPU, MEM (Cast keeps Google Play services binder + threads) · **risk:** low.

### F48 · Biometric / app-lock check at startup
- **where:** `MainActivity.kt` ~L1312–1330 (`isAuthEnabled`, `startBiometricAuthentication`, `BiometricCallback` interface on the class)
- **change:** remove with the security settings (user request). Also drop `BiometricCallback` from `MainActivity`.
- **gain:** SIZE, simpler startup · **risk:** none.

### F49 · GitHub connectivity test on first launch (jsDelivr fallback)
- **where:** `MainActivity.kt` ~L1333–1356 `checkGithubConnectivity()` → `jsdelivr_proxy_key`
- **what:** runs once (only while the key is null) on `main { }`. Harmless, but tied to the official repo URLs.
- **change:** keep the idea, but point it at your own update repo (see the updater section), and run it on IO, not main.
- **gain:** small · **risk:** none.

### F50 · Every launch updates **all** online plugins, then loads all of them
- **where:** `MainActivity.kt` ~L1361–1410: `loadSinglePlugin(homeApi)` first, then
  `___DO_NOT_CALL_FROM_A_PLUGIN_updateAllOnlinePluginsAndLoadThem` (default `auto_update_plugins_key = true`),
  then `loadAllLocalPlugins`
- **what:** each launch fetches `repo.json` + `plugins.json`, compares versions, downloads changed `.cs3`s and loads
  every installed plugin into its own `DexClassLoader` (classes + `MainAPI` objects held in memory for the whole
  session). With many plugins installed this is the biggest RAM and CPU cost at startup. StreamPlay alone is a 6.4 MB dex.
- **change:**
  1. Install only the plugins you really use (Movies/TV ones from the list in section A).
  2. Throttle the plugin update check to once every 12–24 h (store a timestamp), not on every launch.
  3. Load the home provider first (already done), then the rest **lazily or one by one at low priority**
     after the home page has rendered.
  4. Remember the OAT note at L1228–1234 (`deleteAllOatFiles` on app update): fine, keep it.
- **gain:** startup CPU, MEM, network · **risk:** medium (search uses all loaded providers; lazy loading must
  finish before search runs, or search shows partial results).

### F51 · `centerView` logs `view.toString()` on every focus change
- **where:** `MainActivity.kt:432–447` `centerView()` → `Log.v(TAG, "centerView: $view")`, called from the
  global focus listener at ~L1263–1281
- **what:** builds a long string for each D-pad move, even in release builds (`Log.v` still formats the argument).
- **change:** remove the log line (or guard with `BuildConfig.DEBUG`). Search the app for other `Log.v/d` with
  string templates in hot paths (adapters, focus, player position) and do the same.
- **gain:** CPU per key press · **risk:** none.

### F52 · Main screen hosts a Compose view (`MainActivityScreen.Content()`)
- **where:** `MainActivity.kt` ~L1300 `composeView.setContent { CloudStreamThemeAppSettings { MainActivityScreen.Content() } }`;
  `MainActivityScreen.kt` (265 lines)
- **what:** the Compose runtime, theme and recomposer start with the first screen, on top of the XML views.
- **change:** check what `MainActivityScreen` draws (next finding). If it is only dialogs/overlays, create the
  `ComposeView` lazily the first time it is needed.
- **gain:** startup CPU, MEM · **risk:** low.

## H. In-app updater (keep it, point it at your repo)

### F53 · Two updaters exist; the new one is the Compose `GithubViewModel`
- **where:** new: `MainActivityScreen.kt` (`githubViewModel()`, `GithubView`) → `shared/.../cloudstream4/viewmodels/GithubViewModel.kt`
  + `ui/settings/GithubReleases.kt` + `ApkUpdater`/`utils/PackageInstaller.kt`/`services/PackageInstallerService.kt`.
  Old: `utils/InAppUpdater.kt` (372 lines, own `GITHUB_USER_NAME`/`GITHUB_REPO` constants), still called from
  `SettingsUpdates.kt:233/249` and `SettingsUpdatesScreen.kt:95/111` (`runAutoUpdate`, `installPreReleaseIfNeeded`).
- **change:** keep only the new `GithubViewModel` path. Make the "check for update" settings button call
  `GithubViewModel.onAction(...)` and delete `InAppUpdater.kt`.
- **gain:** SIZE, one code path · **risk:** low.

### F54 · Rewire the update source to your repository
- **where:** `ui/settings/GithubReleases.kt:45–48` `APK_USERNAME = "recloudstream"`, `APK_REPOSITORY = "cloudstream"`,
  `APK_PRERELEASE = "pre-release"`; `InAppUpdater.kt:41–42` (to delete, F53)
- **change:** move these to `buildConfigField`s in `app/build.gradle.kts` (`UPDATE_GH_USER`, `UPDATE_GH_REPO`) so
  forks can change them without code edits. Drop the pre-release channel (F11), or keep it only if you plan to
  publish pre-releases. Also update `dokka.sourceLink`, the README, `fastlane/` and `discoverium.yml`, which point at upstream.
- **gain:** requirement · **risk:** none.

### F55 · Stable-update check compares the APK file name with `versionName`
- **where:** `GithubViewModel.kt:294` `if (!prerelease && release.displayName == versionName)`; `GithubReleases.kt`
  `displayName = foundAsset.name.substringBeforeLast(".")` and asset pick = first asset with APK content type
- **what:** the release asset must be named exactly `<versionName>.apk`. With per-ABI APKs (F9) there are several
  assets and the first one may be the wrong ABI.
- **change:** compare the release `tag_name` with `versionName` (e.g. tag `v1.2.0` ↔ `1.2.0`) instead of the file name.
  Pick the asset whose name contains `Build.SUPPORTED_ABIS[0]` (fallback: `armeabi-v7a`, then universal).
  Verify the `digest` (sha256) that GitHub already returns before installing.
- **gain:** correctness with split APKs · **risk:** low.

### F56 · Update check runs on every app start
- **where:** `MainActivityScreen.kt:74` `AutoSearchForUpdate` once per session (also the source of F52's Compose start-up cost)
- **change:** check at most once per 24 h (store a timestamp). Create the `ComposeView` only when there is a dialog to show
  (or rewrite the dialog as a plain `AlertDialog`, which is lighter and handles D-pad focus by default).
- **gain:** startup CPU/MEM · **risk:** low.

### F57 · Signing for your own updates
- **where:** `app/build.gradle.kts` `signingConfigs` (only `prerelease`, env-var based); `stable` has no signing config
- **what:** Android installs an update only if it is signed with the same key. Your fork needs its own keystore for
  release builds, and the GitHub Action (if any) must use it.
- **change:** add a `release` signing config read from env vars / `local.properties`, used by the single remaining flavor.
  Add a GitHub Actions workflow that builds the per-ABI APKs and uploads them to a release on your repo.
- **gain:** requirement · **risk:** none.

## I. Settings (trim to the minimum)

### F58 · Settings exist twice: dead XML preference fragments next to the live Compose screens
- **where:** live (wired in `res/navigation/mobile_navigation.xml` L140–359): `SettingsFragment2`, `SettingsGeneral2`,
  `SettingsPlayer2`, `SettingsUI2`, `SettingsProviders2`, `SettingsUpdates2`, `SettingsAccount2` → the `*Screen.kt`
  Compose files. Dead / half-dead: `SettingsFragment.kt`, `SettingsGeneral.kt` (455 lines), `SettingsPlayer.kt` (330),
  `SettingsUI.kt` (252), `SettingsProviders.kt`, `SettingsUpdates.kt` (297), `SettingsAccount.kt` (497) and
  `res/xml/settings_*.xml`. A few helpers in them are still used (`SettingsGeneral.CustomSite` in `MainActivity.kt:824`,
  `SettingsGeneral.pickDownloadPath` in `ResultFragmentPhone.kt:74`, static helpers in `SettingsFragment` used by
  `BaseFragment`, `PluginsFragment`, `ExtensionsFragment`, `TestFragment`).
- **change:** move the few used helpers into a small `SettingsUtils.kt`, then delete the old fragments and the
  `settings_*.xml` files.
- **gain:** SIZE, less code · **risk:** low.

### F59 · Compose settings screens: decide Compose or XML for a low-end TV
- **where:** all `*Screen.kt` settings + `shared/.../com/mihon/presentation/settings/*`
- **what:** Compose screens use more RAM and start slower on weak devices. But they are already written, and
  plugins pull in the Compose runtime anyway (F13).
- **change:** keep them Compose (cheapest path), but make sure every item is reachable with the D-pad and shows a
  clear focus state (check `Modifier.focusable`/`clickable` + focus indication in the mihon preference widgets).
  Note: you could rewrite the remaining few settings as one XML `PreferenceFragmentCompat`, but that's optional.
- **gain:** UI · **risk:** low.
- **done (2026-12-19):** Settings is now one two-pane TV screen (owner approved the mockup):
  `shared/.../settings/TvSettings.kt` draws the categories (General, Player, Subtitles, Look and feel, Updates and
  Backup, Extensions, About) and the selected category's settings, reusing each `*Screen.getPreferences()` unchanged.
  One focus target; rows are tracked by index, so UP/DOWN move one row, LEFT/BACK go back one step, LEFT/RIGHT change
  sliders in place, lists open in a side panel. Search was dropped from Settings (still used by Extensions). The old
  per-category fragments stay in the nav graph but nothing opens them.

### F60 · Settings to remove (user request + not useful on a lite TV build)
- **Account category** (`SettingsAccountScreen.kt`, 8 entries): remove from the menu entirely (AniList/MAL/Simkl/
  OpenSubtitles logins, account switcher, PIN/biometric lock). Keep the classes for plugins (F2).
- **General** (`SettingsGeneralScreen.kt`, 25 entries) remove: downloads (`download_path_pref`, `parallel_downloads`,
  `concurrent_connections`), battery-optimization dialog, add custom site (`add_site_pref`) unless you use clones,
  links section (GitHub, light novel, Discord, wiki, "benene", legal). Keep: app language, provider language,
  preferred media (set to Movies + TV), DNS-over-HTTPS, jsDelivr proxy, NSFW toggle (or remove too).
- **UI** (`SettingsUIScreen.kt`, 33 entries) remove: app layout picker (force TV layout, F62), trailers, Kitsu,
  fillers (anime), random button, sub/dub badges (anime), poster-size picker, theme/primary-color pickers (ship one
  dark theme), search suggestions. Keep: overscan, clock, confirm-before-exit, show rating/title.
- **Player** (`SettingsPlayerScreen.kt`, 48 entries) remove: PiP, gestures, swipe volume/brightness, preview
  seekbar, media info, DRC (F32), video software decoding (F31), buffer sizes (F28: replace with auto), mobile-data
  quality, chromecast. Keep: preferred quality, subtitle style (simplified), seek step, autoplay next, audio
  decoding, tunneling, external player.
- **Updates** (`SettingsUpdatesScreen.kt`, 20 entries) remove: backup/restore via file picker (or keep, it's
  handy), logcat viewer (`ui/settings/logcat`, `LogcatAdapter.kt`, `kotlinx-io`), pre-release install, "testing"
  (`ui/settings/testing`). Keep: check for app update, plugin auto-update toggle, clear image cache.
- **Providers** (4 entries): keep.
- **gain:** SIZE, UI (short menus are much easier with a remote) · **risk:** low; remove preference *UI* but keep
  read sites working with defaults.
- **done (2026-12-18):** removed from the menus: General downloads, battery and links sections and "benene"; Player PiP, hold-to-speed-up, rotation, preview seekbar, video software decoding, extra brightness, gestures and buffer sizes; Layout app-layout picker, Kitsu, fillers, random button, sub/dub, poster size and dub/sub badges; Providers sub/dub and test extensions; Updates test extensions. Kept: theme/colour pickers, trailers toggle, backup/restore. The settings keep their default values.

## J. Layouts and resources

### F61 · 182 `isLayout(...)` branches: phone, TV and emulator paths everywhere
- **where:** 182 calls across `app/src/main/java` (`ui/settings/Globals.kt` decides PHONE/TV/EMULATOR from the
  `app_layout_key` setting or `isAutoTv`)
- **change:** hard-wire `layoutId = TV` for this build and delete the layout picker (F60). Then, screen by screen,
  delete the PHONE/EMULATOR branches and the phone-only layouts (`activity_main.xml` vs `activity_main_tv.xml`,
  `fragment_home.xml` vs `fragment_home_tv.xml`, `fragment_result*.xml`, `fragment_search*.xml`,
  `fragment_player*.xml`, `fragment_library*.xml`, `layout-port/`). Keep `isLayout()` as a function (plugins
  don't call it, but internal code does) returning `TV`.
- **gain:** SIZE, CPU (less branching, smaller view trees), fixes the hidden-view focus problem (F44) · **risk:** medium.
- **partly (2026-12-18):** the layout is fixed to TV (`Globals.updateTv`) and the picker is gone (F60). The PHONE/EMULATOR branches and phone layouts are not deleted (medium risk, little gain now).

### F62 · ~80 translation folders
- **where:** `app/src/main/res/values-*` (≈2.8 MB of source XML) plus translated strings in `library`/`shared`
- **change:** `androidResources { localeFilters += listOf("en", "<your language(s)>") }` in `app/build.gradle.kts`.
  **Need from owner:** which languages to keep.
- **gain:** SIZE (resources.arsc shrinks a lot), a bit of MEM · **risk:** none.

### F63 · 3.6 MB of bundled fonts, mostly for the subtitle-font picker
- **where:** `res/font/` (26 files). UI uses `google_sans` (20 refs) / `productsans_*` (12 weights, 1 ref each).
  Subtitle picker offers comic_sans, consola, futura, gotham, lucida_grande, netflix_sans, open_sans, poppins,
  stix_general, times_new_roman, trebuchet_ms, ubuntu, verdana (2 refs each).
- **what:** several of these are proprietary fonts (Netflix Sans, Gotham, Comic Sans, Verdana, Trebuchet,
  Times New Roman, Lucida Grande, Futura); shipping them in your own release is a licensing risk as well as weight.
- **change:** keep one UI font family (regular + medium/bold) and 2–3 free subtitle fonts (system default, Open Sans,
  Ubuntu/Poppins). Delete the rest and their picker entries.
- **gain:** SIZE (~3 MB) · **risk:** none.

### F64 · Large drawables
- **where:** `res/drawable/subtitles_preview_background.jpg` (1.6 MB), `profile_bg_*.jpg` (5 files, ~390 KB,
  account avatars), `example_poster.jpg` (56 KB)
- **change:** delete `profile_bg_*` with accounts. Replace the subtitle preview background with a small (≤100 KB)
  WebP or a plain gradient. Use WebP for remaining bitmaps.
- **gain:** SIZE, MEM when the subtitle settings open (1.6 MB JPEG decodes to ~8 MB) · **risk:** none.

### F65 · Phone-era layout sets to delete with their features
- **where:** `res/layout/`: `account_*` (8), `activity_account_select.xml`, `add_account_input.xml`, `cast_item.xml`,
  `chromecast_subtitle_settings.xml`, `download_*` (6), `fragment_*downloads*.xml`, `fragment_download_queue.xml`,
  `loading_downloads.xml`, `fragment_easter_egg_monke.xml` (+ `ui/EasterEggMonkeFragment.kt`), `fragment_testing.xml`,
  `provider_test_item.xml`, `view_test.xml`, `item_logcat.xml`, `logcat.xml`, `result_sync.xml`,
  `fragment_setup_layout.xml` (layout picker step)
- **change:** delete them with their Kotlin classes (`ui/account`, `ui/download`, `ui/settings/testing`,
  `ui/settings/logcat`, `MiniControllerFragment.kt`, `ControllerActivity.kt`). `R8 shrinkResources` (F8) would catch some of
  these, but deleting them keeps the code base small.
- **gain:** SIZE · **risk:** low; watch for leftover references from `result`/`home` code.

### F66 · Screen transition animations
- **where:** `res/anim/` (`enter_anim`, `exit_anim`, `go_left`, `go_right`, `pop_enter`, `pop_exit`, `rotate_*`) used by
  navigation actions in `res/navigation/mobile_navigation.xml`
- **change:** for the TV build, use no fragment transition animations (or a single 120 ms fade). Remove `rotate_*`
  (loading spinners) in favor of a static/indeterminate system progress bar.
- **gain:** CPU/GPU, faster-feeling navigation · **risk:** none.
- **done (2026-12-18):** `enter_anim`, `exit_anim`, `pop_enter` and `pop_exit` are a 120 ms fade only (the 0.9 scale is gone). The `rotate_*` loading spinners are unchanged.

## K. Home screen (`ui/home/`)

### F67 · Home rows wait for 3 full detail-page loads (hero carousel)
- **where:** `HomeViewModel.kt` `load()` ~L319–410 → `updatePreviewResponses(..., 3)` (~L285–309) calls
  `repo.load(url)` for 3 random items (`amap`, in parallel) **before** `_page.postValue(Resource.Success(expandable))`
- **what:** the main page is already fetched, but the rows aren't shown until three extra provider `load()` calls
  finish (each one scrapes a detail page, and for StreamPlay-type plugins also hits TMDB/other APIs). Each swipe
  in the hero carousel (`loadMoreHomeScrollResponses`) runs another full `load()`.
- **change:** post `_page` first, then fill the hero in the background. Better for low-end: drop the `load()` calls
  and build the hero from the `SearchResponse` already on the page (poster + title), or remove the hero carousel and
  show a static header with the focused item's info.
- **gain:** much faster first paint, CPU, network, MEM (3+ `LoadResponse` objects with episode lists held in memory) ·
  **risk:** low.

### F68 · Hero carousel page transformer re-lays out pages every scroll frame
- **where:** `HomeScrollTransformer.kt` `transformPage()` calls `page.setPadding(...)` per frame; used by the
  `ViewPager2` in `HomeParentItemAdapterPreview.kt:513`
- **what:** `setPadding` triggers `requestLayout()` → measure + layout of the whole page (big backdrop image, logo,
  text) on every animation frame.
- **change:** remove the transformer (default slide) or use `translationX` (no layout pass). Better: remove the
  carousel (F67).
- **gain:** CPU/GPU during hero scroll · **risk:** none.

### F69 · Shimmer skeletons on home and hero
- **where:** `HomeFragment.kt` ~L855–922 (`homeLoadingShimmer`), `HomeParentItemAdapterPreview.kt` ~L313, L668–710
  (`homePreviewShimmer`); also elsewhere (search for `ShimmerFrameLayout`)
- **what:** shimmer animates a gradient over the whole placeholder each frame until loading ends; on slow
  providers this runs for seconds while the CPU is busy loading.
- **change:** replace with static grey placeholders (or a small progress bar) and drop `libs.shimmer` (F12).
- **gain:** CPU/GPU during loading · **risk:** none.

### F70 · Account avatar in home header
- **where:** `HomeParentItemAdapterPreview.kt:545–550` (`headProfilePic`, `currentAccount?.image`), hidden on TV
- **change:** remove the views and code (accounts are gone; hidden views also hurt focus, F44).
- **gain:** small · **risk:** none.

### F71 · Palette color extraction with an unbounded cache
- **where:** `utils/UIHelper.kt:332–345` `createPaletteAsyncCache: HashMap<String, Palette>` (never trimmed) +
  `createPaletteAsync`; `ui/player/source_priority/ProfilesAdapter.kt:100`; `SearchResultBuilder.kt:53`
  `colorCallback: ((Palette) -> Unit)?` (no caller outside the file passes it)
- **what:** Palette runs a color quantizer over a bitmap on a worker thread; the map keeps every result for the whole
  session.
- **change:** remove Palette use and the `palette-ktx` dependency (F12). `UIHelper` is referenced by Ultima and
  WatchParty (F4), so keep the class and only remove members no plugin uses. Checked: no plugin references
  `createPaletteAsync`, so it can go.
- **gain:** CPU, MEM · **risk:** low.

### F72 · Poster bind reads settings through a cache keyed by `getString()` on every bind
- **where:** `ui/search/SearchResultBuilder.kt` ~L38–90 (`showCache[context.getString(R.string.show_*_key)]` ×6 per bind)
- **what:** 6 resource lookups per poster bind; cheap individually but runs for every item scrolled into view.
- **change:** resolve the six booleans once into a small data object (refresh on settings change), and with F60 most
  of them (sub/dub/HD/episode text) go away.
- **gain:** small CPU on scroll · **risk:** none.

### F73 · Focused poster triggers no preview; good. Add a focus visual
- **where:** `SearchResultBuilder.kt:163–174`, `240` (`itemView.setOnFocusChangeListener` → `SEARCH_ACTION_FOCUSED`;
  `HomeViewModel.click` L419 ignores it)
- **what:** focus is cheap today, but posters rely on the default card foreground for the focus state.
- **change:** give poster cards a clear focus state (F45): stroke + 1.05 scale via `StateListAnimator` (hardware-layer
  only, no re-layout). Show the focused item's title/year in a fixed header line on TV (no extra network).
- **gain:** UI · **risk:** none.

## L. Search (`ui/search/`)

### F74 · Search hits every provider at once with no limit
- **where:** `SearchViewModel.kt` `search()` ~L198–252: `repos.filter{...}.amap { a.search(query, 1) }` inside
  `withContext(Dispatchers.IO)`; `amap` = `map { async { f(it) } }` (`library/.../ParCollections.kt:36`)
- **what:** with N plugins installed, N scrapers run together (HTTP + Jsoup parsing + JS unpacking), on up to 64 IO
  threads. On a 4-core A53 box this pegs the CPU and makes the UI stutter, and memory spikes with N parsed HTML documents.
- **change:** cap concurrency (e.g. `Semaphore(3)` on low-RAM devices, 5 otherwise), and search only providers that
  support Movie/TvSeries (`supportedTypes`) by default. Add a per-provider timeout (~15 s) so one slow site doesn't
  hold resources.
- **gain:** CPU, MEM, UI smoothness · **risk:** low (results arrive a bit more gradually).

### F75 · Search results map is written from many coroutines and re-posted after each provider
- **where:** `SearchViewModel.kt` ~L236–243: `expandableSearches[a.name] = ...` then `_currentSearch.postValue(expandableSearches)`
  from inside `amap` (concurrent IO coroutines)
- **what:** `expandableSearches` is a plain `mutableMapOf()` (`SearchViewModel.kt:65`, confirmed), so concurrent writes are a data race (lost results or a
  `ConcurrentModificationException` while the UI reads it). Every provider finishing also re-renders the whole
  result list on the UI thread.
- **change:** use a `ConcurrentHashMap` (or collect results in a `Channel`/`Mutex`) and post at most every ~300 ms
  (conflate), plus once at the end.
- **gain:** correctness, CPU on UI thread · **risk:** low.

### F76 · Search suggestions call an external API while typing
- **where:** `SearchViewModel.fetchSuggestions` (300 ms debounce) → `SearchSuggestionApi.kt`; `SearchSuggestionAdapter.kt`;
  setting `search_suggestions` (F60)
- **what:** on a TV, typing is slow (on-screen keyboard), so each pause sends a request and re-renders a list.
- **change:** remove the feature (and the setting) for the lite build, or keep it off by default. Keep search history
  (local and cheap; make it D-pad friendly).
- **gain:** network, CPU, SIZE · **risk:** none.

## M. Details screen (`ui/result/`)

### F77 · Trailers are extracted every time a details page opens
- **where:** `ResultViewModel2.kt:2615–2695` `load(..., loadTrailers = true)` → `loadTrailers()` L2441 → `getTrailers()`
  runs `loadExtractor()` for up to 3 trailers (YouTube via NewPipe) in the background; `ResultFragmentTv.kt:548–560`
  observes it; `ResultTrailerPlayer.kt` (257 lines) plays them
- **what:** each details page opens a burst of YouTube extraction (NewPipe JS deobfuscation is CPU-heavy) that
  most users never watch.
- **change:** remove trailers from the lite build (and NewPipe, F12). If you want to keep them: extract only when
  the trailer button is pressed.
- **gain:** CPU, network, MEM, SIZE · **risk:** none.

### F78 · Anime tracker lookups (AniList / MAL / Kitsu, fillers) in the details load path
- **where:** `ResultViewModel2.kt` ~L1712–1790 (`APIHolder.getTracker`, `AccountManager.kitsuApi.getAnimeIdByTitle`,
  `Kitsu.getEpisodesDetails`), L1839 `FillerEpisodeCheck.getFillerEpisodes`, fillers state L479–482
- **what:** only runs for `AnimeLoadResponse`, so movies/TV are not slowed, but it is dead weight for a Movies/TV build.
- **change:** remove these branches and `FillerEpisodeCheck` (+ `anime-db`, F12). Keep `AccountManager.*Api`
  classes for plugins (F2).
- **gain:** SIZE, simpler code · **risk:** low.

### F79 · Details backdrop is loaded at full size, with a random account background as the error image
- **where:** `ResultFragmentTv.kt` ~L879–915 (`resultPoster.loadImage`, `backgroundPoster.loadImage(d.posterBackgroundImage)`,
  error = random `R.drawable.profile_bg_*`), plus `animate().alpha` / `animate().translationX` at L210/L228
- **change:** load the backdrop at screen size or smaller (e.g. 1280×720, F43), maybe darkened by a static
  gradient overlay instead of runtime effects. Use a plain color on error (drop `profile_bg_*`, F64). Remove the
  translate animation, keep at most a short fade.
- **gain:** MEM (~8 MB per backdrop at 1080p ARGB), GPU · **risk:** none.

### F80 · Phone details screen (`ResultFragmentPhone.kt`, 1502 lines) and sync UI
- **where:** `ResultFragmentPhone.kt`, `SyncViewModel.kt` (308 lines), `layout/result_sync.xml`; `ResultFragment.kt`
  picks phone vs TV
- **change:** delete the phone variant (TV-only build, F61). Remove sync UI (accounts removed). Note:
  `pickDownloadPath` is imported from `SettingsGeneral` here; it goes away with downloads.
- **gain:** SIZE · **risk:** low.

## N. Storage (`utils/DataStore.kt`, `utils/DataStoreHelper.kt`)

### F81 · All app data lives in one SharedPreferences file that is rewritten on every change
- **where:** `DataStore.kt:26` `PREFERENCES_NAME = "rebuild_preference"`; `setKey` (L173) does `edit { putString(path, json) }`;
  `getKey` (L183) parses JSON on every read; `getKeys` (L126) copies the whole map (`.all`) and filters it (20 call sites)
- **what:** watch positions for every episode ever played, watch states, bookmarks, search history, result caches and
  plugin settings all sit in one XML file. Android loads the whole file into RAM at first access, and **every**
  `apply()` rewrites the whole file. After months of use this file reaches several MB: more RAM held for the whole
  session, slow cold start, and I/O spikes on every save (position saves during playback, F82).
- **change (plugin-safe):** keep the `DataStore` API (all 96 plugins use it, F1) but:
  1. Move high-churn data (`VIDEO_POS_DUR`, `VIDEO_WATCH_STATE`, resume/last-watched, search history, result
     header caches) into a separate prefs file or a small SQLite table, behind the same helper functions.
  2. Prune old entries (e.g. positions not touched for 6 months, search history > 50 items).
  3. Replace `getKeys(folder)` scans with per-folder index keys where hot.
- **gain:** MEM, startup, I/O · **risk:** medium (data migration; do it once at first launch of the new version).

### F82 · Position saves during playback write the big prefs file
- **where:** `GeneratorPlayer.kt:1746–1797` `playerPositionChanged` → `DataStoreHelper.setViewPosAndResume` (L714) →
  `setViewPos` + `setLastWatched`; fired from `CS3IPlayer.updatedTime()` on seeks, pause/resume and state changes
  (`CS3IPlayer.kt` L618–1797)
- **what:** each event rewrites the whole `rebuild_preference.xml` (F81). Seeking with the remote can produce many
  events in a row (made worse by F37).
- **change:** throttle saves (at most every ~10 s, plus on pause/stop/exit), and store positions separately (F81).
- **gain:** I/O, CPU during playback · **risk:** low.

### F83 · Episode list reads position + watch state per episode, each a JSON parse
- **where:** `ResultViewModel2.kt:1876–1891` `getEpisodes()` → `getViewPos(it.id)` + `getVideoWatchState(it.id)` per
  episode in the visible range; also `getMovie()` L1869
- **what:** fine for one season of 10–20 episodes; a long show with large ranges means hundreds of JSON parses on the
  thread that builds the list.
- **change:** read positions for a whole show once into a map (after F81 this is one query), and build ranges from it.
- **gain:** CPU when opening long series · **risk:** low.

## O. Plugin manager (`plugins/PluginManager.kt`, `RepositoryManager.kt`)

### F84 · All plugins are loaded in parallel
- **where:** `PluginManager.kt:463–480` `loadAllOnlinePlugins` → `getPluginsOnline().toList().amap { loadPlugin(...) }`;
  `loadPlugin` L593+ creates one `PathClassLoader` per plugin, reads `manifest.json`, instantiates the plugin,
  and for `requiresResources` plugins builds a new `AssetManager` + `Resources` (L645–660)
- **what:** on first launch after install/update, ART verifies/compiles each dex. Running N of these together on a
  4-core weak SoC spikes CPU and RAM at the exact moment the home page is loading (StreamPlay's dex is 6.4 MB).
- **change:** load the home provider first (already done in `MainActivity`), then the rest with limited
  concurrency (1–2) on `Dispatchers.Default`-friendly low priority, after the first frame. See also F50.
- **gain:** startup CPU, MEM peak · **risk:** low.

### F85 · Local plugin folder on shared storage needs all-files access
- **where:** `PluginManager.kt:187` `LOCAL_PLUGINS_PATH = Environment.getExternalStorageDirectory() + "/Cloudstream3/"`,
  `loadAllLocalPlugins` L506–570 (copies files to `getExternalFilesDir/plugins`); called on every start from
  `MainActivity` (~L1401). Online plugins live in `filesDir/<ONLINE_PLUGINS_FOLDER>` (L754), which needs no permission.
- **change:** drop local (side-loaded) plugin support in the lite build: remove the call at startup and the
  `MANAGE_EXTERNAL_STORAGE` permission (resolves F17). Keep `hotReloadAllLocalPlugins` only in debug builds if you
  develop plugins.
- **gain:** startup I/O, no permission prompt · **risk:** none for repo plugins.

### F86 · Plugin update notification on TV
- **where:** `PluginManager.kt` ~L330–336 `createNotification(activity, uitext, updatedPlugins)`; `createNotificationChannel` L901+
- **change:** replace with a short toast/snackbar (TV launchers rarely show notifications), or nothing.
- **gain:** small · **risk:** none.

### F87 · Pre-add the Phisher repository and limit what the extension list shows
- **where:** `RepositoryManager.kt:100` `PREBUILT_REPOSITORIES` (reads a key, empty by default); extension UI in
  `ui/settings/extensions/` (`ExtensionsFragment`, `PluginsFragment`, `PluginDetailsFragment`), Compose
  `shared/.../ExtensionsViewModel2.kt`
- **change:** ship `https://raw.githubusercontent.com/phisher98/cloudstream-extensions-phisher/refs/heads/builds/repo.json`
  as a prebuilt repo. In the plugin list, show by default only plugins whose `tvTypes` include `Movie`, `TvSeries` or
  `AsianDrama` (filter on the manifest data in `plugins.json`); hide anime/cartoon/live/audiobook ones behind a toggle.
  From the manifest, the Movie/TV-capable plugins are: AllMovieLandProvider, BanglaPlex, Cinefreak, Cinemacity, Coflix,
  Desicinemas, DudeFilms, Fibwatch, Film4K, Fivemovierulz, FourKHDHub, Goojara, HDhub4u, Hdmovie2, Hindmoviez,
  IdlixProvider, IStreamFlare, Jellyfin, Kimera, KisskhProvider, LayarKacaProvider, Microtv, MovieBoxProvider,
  MovieNestBD, Movies4u, MoviesDrive, Moviesmod, MultiMoviesProvider, Netcinez, ObejrzyjTo, OHLI24, OneTouchTV,
  Pencurimovie, Pinoymoviepedia, Pmsm, ShowBox, StreamPlay, StremioAddon, StremioX, SuperStream, TamilMV, Topstreamfilm,
  TorraStream, UHDmoviesProvider, VegaMovies, XDMovies, XonProvider, YTS, ZDKSerials, Zinkmovies (+ Ultima/WatchParty: "All").
- **gain:** UI, fewer plugins installed → MEM/CPU (F50) · **risk:** none.

### F88 · Plugin voting API
- **where:** `plugins/VotingApi.kt` (101 lines), used only by `PluginDetailsFragment.kt` (`getVotes`, `vote`, `canVote`, `hasVoted`)
- **what:** network calls to a voting service each time plugin details open.
- **change:** remove it and the vote UI.
- **gain:** small network/SIZE · **risk:** none.

## P. Background work (`services/`, `receivers/`)

### F89 · Subscription worker every 6 h loads **all** plugins in the background
- **where:** `services/SubscriptionWorkManager.kt` (periodic 6 h, `NetworkType.CONNECTED`, foreground service with a
  notification); `doWork()` ~L101–150 calls `loadAllOnlinePlugins` + `loadAllLocalPlugins`, then `api.load(url)` for every
  subscribed show (`amap`, all in parallel). Enqueued from `MainActivity.kt:1482`, `ResultFragmentTv.kt:648`, `ResultFragmentPhone.kt:628`.
- **what:** every 6 h the box spins up a foreground service, loads every plugin dex and scrapes every subscribed
  show, even while the user is watching something.
- **change:** remove subscriptions (the bell button on the details page + the worker) from the lite build. If you want
  "new episode" info, compute it when the user opens the app/library instead.
- **gain:** background CPU/MEM, fewer interruptions during playback · **risk:** none.

### F90 · Backup worker
- **where:** `services/BackupWorkManager.kt` (periodic), enqueued from `SettingsUpdatesScreen.kt:151` (+ old `SettingsUpdates.kt:98`)
- **change:** keep only manual backup/restore (if at all). Remove the periodic automatic backup. Note `MainActivity`
  ~L1222–1234 already runs `backup(this)` once on every app version change; keep that, it's cheap insurance.
- **gain:** background I/O · **risk:** none.

### F91 · Download services, receiver and `work-runtime`
- **where:** `services/VideoDownloadService.kt`, `services/DownloadQueueService.kt`, `receivers/VideoDownloadRestartReceiver.kt`,
  `utils/downloader/*` (`VideoDownloadManager`, `DownloadObjects`), `ui/download/*`, `ui/player/DownloadFileGenerator.kt`,
  `OfflinePlaybackHelper.kt`, download buttons in `EpisodeAdapter.kt` (L21–34, L74–76, L159)
- **change:** remove all of it (user request). With F89 and F90 gone, `androidx.work` is only needed if something
  else still schedules work; then drop `libs.work.runtime.ktx` and the `SystemForegroundService` manifest entry.
  Keep `PackageInstallerService` + `PackageInstallerStatusReceiver` (used by the app updater).
- **gain:** SIZE, MEM · **risk:** medium (many references; remove step by step and compile after each).

## Q. First-run setup wizard (`ui/setup/`)

### F92 · Five-step setup wizard
- **where:** `ui/setup/SetupFragmentLanguage`, `SetupFragmentExtensions`, `SetupFragmentProviderLanguage`,
  `SetupFragmentMedia`, `SetupFragmentLayout`; started from `MainActivity.kt:2036` when `HAS_DONE_SETUP_KEY` is false;
  nav graph `mobile_navigation.xml` ~L591–640
- **change:** cut it to one TV-friendly screen: app language + "install recommended plugins" (the Movie/TV list from
  F87, pre-selected). Drop the layout step (TV only, F61) and the media step (fixed to Movies + TV series). Set the
  preferred-media default to `Movie, TvSeries` so the home and search filters work without asking.
- **gain:** UI · **risk:** none.
- **done (2026-12-18):** setup is the language screen and the plugin screen. The provider language, media type and layout steps and their layouts are deleted. Preferred media defaults to Movie + TV series + Asian drama (F93).

## R. Movies + TV series focus

### F93 · Preferred media defaults to every type except NSFW
- **where:** `utils/AppContextUtils.kt:448–475` `filterProviderByPreferredMedia()`: default = `TvType.values()` minus NSFW,
  read from `prefer_media_type_key`
- **what:** home provider list, search and the provider picker all include anime/cartoon/live/music providers by default.
- **change:** default to `{Movie, TvSeries, AsianDrama}` (AsianDrama covers K-drama sources such as KisskhProvider,
  OneTouchTV), and with F60 remove the picker. Search only these providers (F74).
- **gain:** UI, CPU (fewer providers queried) · **risk:** none; plugins still load.
- **done (2026-12-18):** on first launch `MainActivity` sets `prefer_media_type_key_2` to Movie, TvSeries, AsianDrama when unset (changeable in General settings). "Download all" (`PluginsViewModel.downloadAll`) installs only plugins whose repo types match the preferred media and never Ultima/WatchParty/StreamBoost: 57 of 96 Phisher plugins. Anime providers that also claim Movie in code (Animekhor and others) no longer reach the lists.

### F94 · Media-type chips on home/search list 11 types
- **where:** `HomeFragment.kt:295–304` (Movie, TvSeries, Anime/AnimeMovie/OVA, AsianDrama, Cartoon, Documentary, Live,
  Torrent, NSFW, Others); `res/layout/tvtypes_chips.xml` (11 chips), `tvtypes_chips_scroll.xml`; `SearchFragment.kt:175`
- **change:** keep only Movies / TV Series (and optionally Asian Drama). Fewer focus stops in the D-pad path between
  the nav rail and the content.
- **gain:** UI · **risk:** none.
- **done (2026-12-18):** `HomeFragment.getPairList(header)` hides every chip except Movies, TV Series and Asian Dramas (home picker and search).

## S. Library, quick search and main navigation

### F95 · Library uses the same layout-thrashing page transformer as the home hero
- **where:** `ui/library/LibraryScrollTransformer.kt` (`findViewById` + `setPadding` on the page `RecyclerView` every frame)
- **change:** remove the transformer (same fix as F68).
- **gain:** CPU/GPU on tab switch · **risk:** none.

### F96 · Library is built on sync accounts (`AccountManager.syncApis`)
- **where:** `ui/library/LibraryViewModel.kt:48` `AccountManager.syncApis.filter { it.isAvailable }`, `ViewpagerAdapter.kt`,
  `PageAdapter.kt` (`SyncAPI.Page`, `SyncAPI.LibraryItem`), `library_menu.xml`
- **what:** with accounts removed (F2/F60), only the local bookmark "sync API" remains. The ViewPager with one tab per
  watch status (Watching, Plan to watch, Completed, ...) is many focus stops for little value on TV.
- **change:** replace the library with a simple local "My List" (bookmarks) + "Continue watching" grid, or fold both
  into the home screen as the first two rows and drop the library tab.
- **gain:** UI, SIZE · **risk:** low.

### F97 · Navigation menu still has Downloads
- **where:** `res/menu/bottom_nav_menu.xml` (home, search, library, **downloads**, settings); also `cast_expanded_controller_menu.xml`,
  `download_queue.xml`
- **change:** remove `navigation_downloads` and the two menus. TV nav rail: Home, Search, My List, Settings.
- **gain:** UI · **risk:** none.

### F98 · Quick search
- **where:** `ui/quicksearch/QuickSearchFragment.kt` (312 lines), opened from home/result
- **what:** a second search screen next to the main search. On TV both paths need the on-screen keyboard.
- **change:** keep one search screen (the main one); remove quick search, or route it to the main search.
- **gain:** SIZE, UI · **risk:** low.

## T. Sync and subtitle providers (`syncproviders/`)

### F99 · All sync/subtitle provider objects are created eagerly in `AccountManager`
- **where:** `syncproviders/AccountManager.kt` ~L21–32: `MALApi()`, `KitsuApi()`, `AniListApi()`, `SimklApi()`, `LocalList()`,
  `OpenSubtitlesApi()`, `Addic7ed()`, `SubDlApi()`, `SubSourceApi()`, `AnimeSkipAuth()` as companion `val`s
- **what:** first touch of `AccountManager` (plugins do this, F2) builds all of them.
- **change:** keep the public `val`s (plugin API) but make the anime/tracker ones `by lazy`, and hide MAL/Kitsu/AniList/
  Simkl/AnimeSkip from the UI. **Check first** that plugins access them as `getMalApi()`-style getters (Kotlin
  companion `val` → static getter), so `by lazy` keeps binary compatibility. It does for `val` properties, but verify
  against the `.cs3` method refs.
- **gain:** MEM, startup · **risk:** low–medium.

### F100 · Online subtitle search: keep one or two providers
- **where:** `syncproviders/providers/OpenSubtitlesApi.kt`, `Subdl.kt`, `SubSource.kt`, `Addic7ed.kt` (Addic7ed is used by
  AnimeSubs plugin, F2); player subtitle picker
- **what:** useful for movies/TV, but OpenSubtitles needs an account login (removed with accounts).
- **change:** keep SubDL and SubSource (no login) in the player's "search subtitles" dialog, make it TV-friendly
  (big list, focus on first result). Keep the other classes for plugin compatibility but hide them.
- **gain:** UI, small MEM · **risk:** low.

## U. Shared library hot paths (plugin API: change internals only, never signatures)

### F101 · `loadExtractor` falls back to fuzzy matching against every extractor
- **where:** `library/src/commonMain/kotlin/com/lagradost/cloudstream3/utils/ExtractorApi.kt` ~L930–980: first loop does
  `extractor.mainUrl.replace(schemaStripRegex, "")` for each of ~325 built-in extractors (+ plugin-registered ones) per
  call; if nothing matches, a second loop runs `Levenshtein.partialRatio(extractor.mainUrl, currentUrl)` against **all** of them
- **what:** Movie/TV plugins (StreamPlay, MoviesDrive, VegaMovies, HDhub4u, ...) call `loadExtractor` for dozens of
  links per play. Every unknown host costs ~325 fuzzy-string comparisons plus ~325 regex replaces, on the CPU, while
  the user waits for links.
- **change (internal only):** cache each extractor's stripped `mainUrl` (computed once, refreshed when the list changes);
  match on host first (`host == x || host.endsWith(".$x")`) via a `HashMap<host, extractor>`; run the Levenshtein
  fallback only against the host part, only for hosts with the same second-level name, and cache misses per host for the session.
- **gain:** CPU during link loading (noticeable on weak SoCs) · **risk:** low if signatures stay; test link loading
  with StreamPlay and two other plugins.

### F102 · ~325 extractor objects are created when `ExtractorApiKt` is first touched
- **where:** `ExtractorApi.kt:984` `val extractorApis = atomicListOf(Mp4Upload(), StreamTape(), ...)` (~325 entries);
  all 96 plugins reference `ExtractorApiKt` (F1)
- **what:** many of these are anime/other-region hosts never used by your plugins; each instance has fields (name,
  mainUrl, sometimes `Regex`es) built at class init, on whatever thread touches it first (often main, during plugin load).
- **change:** keep the list and every class (plugins may call them directly or subclass them), but make sure the first
  touch happens on a background thread (e.g. warm it up in `ioSafe` after start). Optional: a lighter host→factory
  table that instantiates an extractor on first match.
- **gain:** startup CPU, a little MEM · **risk:** medium for the lazy-factory variant; low for warm-up.

### F103 · Reading the WebView user agent creates a full WebView that is never destroyed
- **where:** `library/src/androidMain/.../network/WebViewResolver.android.kt:52–63` `getWebViewUserAgent()`:
  `runBlocking { mainWork { WebView(ctx).settings.userAgentString } }`
- **what:** creating a `WebView` starts the Chromium renderer (tens of MB, hundreds of ms on a weak SoC) only to read a
  string, and the instance is never `destroy()`ed. If this is ever called on the main thread, `runBlocking` + `mainWork`
  can deadlock.
- **change:** use `WebSettings.getDefaultUserAgent(ctx)` (no view created, safe off the main thread). Keep the function
  name and `@JvmName` (plugin API).
- **gain:** MEM (big, one-time), CPU · **risk:** low.

### F104 · WebView resolver default timeout is 60 s
- **where:** `WebViewResolver.android.kt:49` `DEFAULT_TIMEOUT = 60_000L`; WebView destroyed at L115; used by
  `app/.../network/CloudflareKiller.kt:129` and plugins
- **what:** a headless Chromium kept alive up to 60 s per resolve; on a 1–2 GB box this is the single largest RAM user
  after the player.
- **change:** keep the default for plugin compatibility, but make `CloudflareKiller` use ~20–30 s. Make sure only one
  resolver WebView exists at a time (serialize with a `Mutex`), so parallel plugin calls don't start several Chromiums.
- **gain:** MEM peaks · **risk:** low.

### F105 · Release builds keep debug logging
- **where:** 185 `Log.d/v/i` calls in `app/src/main/java`, 39 `println` in `app` + `library/commonMain`; `app/proguard-rules.pro`
  is the default template (no rules)
- **what:** string templates are built even when nobody reads logcat; some sit in hot paths (F51, player position,
  plugin loading).
- **change:** with R8 on (F8), add `-assumenosideeffects class android.util.Log { public static int v(...); public static int d(...); public static int i(...); }`
  (this removes the calls in the app's own code; the strings still get built for arguments with side effects, so also
  fix the hot ones by hand). Leave `com.lagradost.api.Log` (plugin API) alone.
- **gain:** CPU, SIZE · **risk:** none.

## V. Dialogs and pop-ups

### F106 · Selection lists open as phone bottom sheets
- **where:** `utils/SingleSelectionHelper.kt:292–400` (`showBottomDialog`, `showBottomDialogInstant`, `showBottomDialogText`
  use `BottomSheetDialog`); 12 `BottomSheetDialog(` uses in total (`HomeFragment` ×2, `SearchFragment`, `ResultFragmentTv`,
  `FullScreenPlayer`, `MainActivity`, `ResultFragmentPhone`, `AccountHelper`)
- **what:** bottom sheets are made for touch: they animate up with drag behavior, half-expanded states can hide items
  below the screen edge, and the D-pad focus doesn't always start on the selected item.
- **change:** on TV, route all of these through the centered `showDialog` (`AlertDialog`) path that already exists
  (L98/L257), with the list scrolled to and focused on the selected item. Remove the sheet animation.
- **gain:** UI, a little CPU · **risk:** low.
- **done (2026-12-18):** `SingleSelectionHelper` lists and the details page's loading box use a centered `AppCompatDialog` (`tvDialog()`); the list focuses the selected item. The home provider picker focuses the current provider. The home/search provider pickers stay full-screen sheets (already expanded).

### F107 · Home "popup" for a provider list and the home provider picker
- **where:** `HomeFragment.kt` (2 bottom sheets: provider/main-page picker and expanded list popup), `home_select_mainpage.xml`
- **change:** show the provider picker as a simple focused list dialog; put the current provider name in the nav rail
  header so it's one D-pad press away.
- **gain:** UI · **risk:** none.

## W. Main TV layout (`res/layout/activity_main_tv.xml`)

### F108 · The TV main layout creates the Cast mini-controller fragment and other hidden views at startup
- **where:** `activity_main_tv.xml` L75–92: `<fragment class="...ui.MyMiniControllerFragment">` inside
  `cast_mini_controller_holder` (a `<fragment>` tag is always instantiated, even with `visibility="gone"`);
  L60–65 hidden `BottomNavigationView` (`nav_view`); L101–114 `focus_outline` `ImageView` (only used when
  `ANIMATED_OUTLINE = true`, which is `false` at `MainActivity.kt:204`)
- **what:** every start creates a Cast fragment (pulls in the Cast SDK, F21/F47), a bottom nav with its menu, and an
  unused overlay.
- **change:** delete the cast holder + fragment, the bottom nav (TV uses the rail), and the focus outline + `TvFocus`
  code. This needs `ActivityMainBinding.bind(...)` (MainActivity ~L1283) to stop expecting these ids; simplest is to use
  only `ActivityMainTvBinding`.
- **gain:** startup CPU, MEM · **risk:** low.

### F109 · Overdraw: window, root and fragment all paint full-screen backgrounds
- **where:** theme `windowBackground` (`values/styles.xml:461` `?attr/primaryBlackBackground`; `splash_background` at L4),
  `fragment_result_tv.xml:21` `android:background="?attr/primaryBlackBackground"`, nav rail background, plus
  full-screen backdrop images
- **what:** each full-screen layer is a full fill on the GPU; low-end Mali-400/450 GPUs are fill-rate limited at 1080p.
- **change:** set the window background once and remove matching full-screen backgrounds from fragment roots
  (or set `windowBackground` to `@null` after the splash). Check with "Debug GPU overdraw" on the device.
- **gain:** GPU, smoother scrolling · **risk:** none.

### F110 · Consider rendering the UI at 720p on 1080p TVs with weak GPUs
- **where:** n/a (device-level idea)
- **what:** many cheap boxes run their UI at 1080p on a GPU that can barely fill it; video playback goes through its
  own hardware overlay and is unaffected by the UI resolution.
- **change:** optional and experimental: don't do this in app code. Note it as a device tip (some box firmwares let you
  set UI resolution to 720p while video stays 1080p/4K).
- **gain:** GPU · **risk:** n/a.

## X. Memory pressure

### F111 · The app never reacts to low memory and never checks for a low-RAM device
- **where:** no `onTrimMemory`, `onLowMemory`, `ComponentCallbacks2`, `isLowRamDevice` or `memoryClass` anywhere in `app/` or `library/`
- **what:** when the system asks apps to trim, nothing is released, so the OS kills the app (or the launcher) sooner.
  Low-end defaults (F27, F28, F42, F74, F84) need one central "is this a low-RAM device?" check.
- **change:** add a small `DeviceProfile` object (computed once: `isLowRamDevice`, `memoryClass`, `largeMemoryClass`, CPU
  cores, `Build.SUPPORTED_ABIS`) and use it for all defaults. In `CloudStreamApp.onTrimMemory(level)`:
  `>= TRIM_MEMORY_UI_HIDDEN` → clear the Coil memory cache, drop cached home/hero `LoadResponse`s, release the Cronet engine
  (if kept), trim `RecycledViewPool`s; `>= TRIM_MEMORY_RUNNING_LOW` → also clear search results and suggestion caches.
- **gain:** MEM, fewer kills · **risk:** low.

## Y. Extensions screens (`ui/settings/extensions/`)

### F112 · Repository screen is new Compose (1921 lines); plugin list is old XML; old repo fragment is dead
- **where:** nav graph: `ExtensionsFragment2` → `ExtensionsScreen.kt` (Compose, 1921 lines, uses `animateItem()` on list
  items L651/L777, `animateScrollToItem` L580, `AnimatedVisibility` L1495, `AsyncImage` L1531, 69 focus-related lines);
  `PluginsFragment` (XML, `PluginAdapter.kt`, `PluginsViewModel.kt`). `ExtensionsFragment.kt` (346 lines) + `RepoAdapter.kt`
  + `ExtensionsViewModel.kt` seem to be the old version; check that nothing navigates to them, then delete.
- **change:** delete the old repo fragment. In `ExtensionsScreen`, drop `animateItem()` and fade animations (honor a
  global "reduce motion" flag). Test every action (add repo, open repo, install, delete) with the D-pad only.
- **gain:** SIZE, CPU on the extensions screen · **risk:** low.

### F113 · Plugin list: show size and types, install in one click
- **where:** `PluginAdapter.kt`, `PluginsFragment.kt`, `PluginsViewModel.kt`
- **change:** for each plugin show `tvTypes` and `fileSize` from `plugins.json` (StreamPlay is 2.4 MB compressed / 6.4 MB dex,
  most are ~0.2 MB), so the user can avoid heavy ones on a low-end box. Default filter = Movie/TV (F87).
- **gain:** UI, indirect MEM · **risk:** none.

## Z. `shared` module

### F114 · Third HTTP stack: Ktor client + Coil Ktor fetcher in `shared`
- **where:** `shared/build.gradle.kts:36` `coil-network-ktor3`, L45 `ktor-client-android` (L50/L55 darwin/java for other
  targets); `library/build.gradle.kts:65` `ktor-http`
- **what:** the APK carries OkHttp (app + plugins), Cronet (player, F23) and the Ktor client (Compose images). With both
  `coil-network-okhttp` (app) and `coil-network-ktor3` (shared) on the classpath, Coil registers two network fetchers.
  Plugins (20 of them, e.g. StreamPlay, HDhub4u, StremioX) only use **`io.ktor.http`** (`Url`, `Parameters`, `URLProtocol`,
  `CodecsKt`), which comes from `ktor-http` in `library`, not from the client. Checked: none of them bundles its own Ktor.
- **change:** in `shared` androidMain use `coil-network-okhttp` (same as app) and drop `ktor-client-android` and
  `coil-network-ktor3` from the Android target. **Keep `ktor-http`** in `library`.
- **gain:** SIZE, MEM (one client) · **risk:** low.

### F115 · `shared` targets more than Android
- **where:** `shared/build.gradle.kts` (darwin/java/jvm source sets), `desktopApp` (F14)
- **change:** for this fork, build only the Android target of `shared` and `library` (keep `library`'s JVM target only if you
  need `makeJar` for plugin development). Faster builds, less to maintain.
- **gain:** build time · **risk:** none for the APK.

## AA. Plugin API check by member name (from the `.cs3` string tables)

### F116 · Members plugins do use, and what that means for the tasks above
- **method:** searched every plugin's `classes.dex` string table for app member names (a name appears there only if the
  dex references a method/field with that name; same-named members elsewhere can give false positives, never false negatives).
- **used, keep exactly:**
  - `getSharedPrefs`, `getKey`, `setKey`, `removeKey`, `getActivity` → **all 96**. Plugins read and write the
    `rebuild_preference` file directly through `getSharedPrefs()`. So for F81: plugin keys must stay in that file;
    only move the app's **own** high-churn keys (positions, watch states, history) out of it.
  - `getKeys` → AnimeSubs, StreamPlay. `showToast` → 25 plugins. `navigate` → 9. `loadResult` → StreamPlay, Ultima, WatchParty.
    `openBrowser` → Film4K. `getDub` → 7 anime plugins.
  - Ultima only: `getAccounts`, `getDefaultSharedPrefs`, `loadSinglePlugin`, `getRepoPlugins` (see F4).
- **not used by any plugin, free to change or remove:** `getCastSession`, `isPipDesired`, `onColorSelectedEvent`,
  `afterPluginsLoadedEvent`, `bookmarksUpdatedEvent`, `reloadHomeEvent`, `mainPluginsLoadedEvent`, `getAllResumeStateIds`,
  `getViewPos`, `setViewPos`, `getVideoWatchState`, `getResultWatchState`, `setResultWatchState`, `getAllBookmarkedData`,
  `currentAccount`, `selectedKeyIndex`, `setAccount`, `colorFromAttribute`, `dismissSafe`, `hideKeyboard`,
  `createPaletteAsync`, `loadImage`, `setImage`, `isLayout`, `isTrailersEnabled`, `filterProviderByPreferredMedia`,
  `getApiProviderLangSettings`, `getApiSettings`, `get/setSubscribedData`, `get/setLastWatched`, `VideoDownloadManager`,
  `downloadEpisode`, `loadStamps`.
- **effect on earlier tasks:** F47 (Cast), F61 (`isLayout`), F71 (Palette), F81/F82/F83 (positions and watch state),
  F89 (subscriptions), F91 (downloads) are confirmed plugin-safe. F2 still holds for the `syncproviders` **classes**
  (referenced by type).
- **before each removal:** re-run the same check for the member being removed, e.g.
  `grep -l -a -w -F <name> dex/*.dex` over the extracted plugin dex files.

### F117 · Keep a plugin smoke test for every change
- **change:** add a short manual test list (or an instrumented test) that installs these plugins from the Phisher repo and,
  for each: loads the home page, searches "Avengers", opens a details page, and resolves links for one movie and one
  episode: StreamPlay, MoviesDrive, VegaMovies, HDhub4u, MovieBoxProvider, StremioX, KisskhProvider. Run it after every
  removal step (especially F2, F8, F91, F101).
- **gain:** catches plugin breakage early · **risk:** none.

## AB. Found while testing on the TV emulator (API 36, 1080p, leanback)

### F118 · Setup wizard opens with nothing focused
- **where:** `ui/setup/SetupFragmentLanguage.kt` (first screen after install).
- **problem:** no view has focus at start; the first remote press focuses the top item ("Afrikaans"), not the current
  language, so the user has to scroll the whole list to get back to it.
- **change:** request focus on the checked language row (or on **Next**) when the list is shown.
- **gain:** first launch usable with the remote · **risk:** none.
- **done (2026-12-18):** the language list focuses the current language; RIGHT goes to Next.

### F119 · Home after "Skip setup" with no plugins is a black page
- **where:** `MainActivity` setup routing, `ui/home/HomeFragment.kt`.
- **problem:** skipping setup with no plugins installed shows an empty home with only a "None" button; the plugin
  install screen appears only on the next launch.
- **change:** when no plugins are installed, go to the extensions setup page right away (the Phisher repo is already
  added), or show a clear "Install plugins" button on the empty home.
- **gain:** obvious next step for a non-technical user · **risk:** none.
- **done (2026-12-18):** Skip with no plugins opens the plugin screen. On the plugin screen the download-all button has focus and DOWN goes to Done. Home picks StreamPlay on a fresh install (waits while it loads; otherwise a movie provider without anime), so it is never an empty page.

### F120 · Keep the upstream anti-ad-injection check; never add an ad SDK
- **where:** `AppContextUtils.loadCache()` → `JsUnpacker.String.load()` + `FillerEpisodeCheck.toClassDir()/calc()`.
- **what:** if Google Mobile Ads or Facebook Audience Network classes are in the app, a thread freezes the main
  thread 6–10 minutes after start (protection against repackaged builds with ads). This fork has neither, so it
  never fires; the cost is two failed `Class.forName` lookups.
- **change:** none. Keep `FillerEpisodeCheck.toClassDir` when trimming fillers (F78), and do not add ad libraries.
- **gain:** — · **risk:** app freezes if an ad SDK is ever added.

### F121 · Source order ignores what the device can decode
- **where:** link sorting / source priority (`ui/player/source_priority/`, `GeneratorPlayer` auto-select).
- **seen:** on the emulator, "Bad Day" (4K HDHUB) started with a 4 GB H.265 10-bit source, failed with
  `MediaCodec CodecException 0xe`, then fell back to an AV1 source. Low-end TV boxes often lack AV1 and 10-bit HEVC
  decoders, and 4K files waste bandwidth on a 1080p screen.
- **change:** at link-sort time, rank down sources whose name says AV1 / 10bit / HEVC / x265 / 2160p / 4K when
  `MediaCodecList` has no matching hardware decoder (checked once and cached), and prefer H.264 1080p/720p.
  Keep the user's manual source choice.
- **gain:** fewer failed starts, less buffering · **risk:** low (ordering only).
- **done (2026-12-18):** `ui/player/source_priority/DecodeRank.kt` is the first sort key in
  `PlayerGeneratorViewModel.sortLinks`, ahead of the official priority. It reads codec / 10-bit / HDR / Dolby Vision /
  resolution from the source name (the name's "1080p" wins over the link quality, as HubCloud defaults unknown
  quality to 2160) and compares it with the hardware decoders and screen height, read once. A manual pick in the
  Sources list is not changed. With `SourceHealthCheck` (skips sources that play badly without an error), the
  emulator went from ~20 failed 4K sources before playback to the first source playing, on both "Bad Day" and
  "Spider-Man: Brand New Day".

---

## Decisions (owner, 2026-12-18)
1. **Ultima, WatchParty, StreamBoost: dropped.** F4 option (b). The player and home can be slimmed freely;
   only the members other plugins use (F116) must stay. Their player/home hooks no longer constrain F26, F33–F35, F67.
2. **Torrents: removed.** F36: delete `Torrent.kt`, the stats poll and `libs.torrentserver`; magnet intent filters and torrent
   clients in `<queries>` go too. StremioAddon / TorraStream / YTS lose torrent links (their HTTP links still work).
3. **Languages: keep all.** F62 is cancelled (no `localeFilters`).
4. **Trailers: load only on button press.** F77 becomes "extract on click"; NewPipe stays (F12 trailer line cancelled).
5. **Updates come from `github.com/CeeSmag/cloudstream-tv-lite` (public).** F54: stable channel only, no pre-release.
6. **Minimum Android version: unknown.** Keep `minSdk 23`, keep Conscrypt (F40) and the hardware-bitmap checks (F42).

## Original open questions (answered above)
1. **Ultima, WatchParty, StreamBoost** (F4): keep them (limits how far the player and home can be slimmed) or drop them?
2. **Torrents** (F36): keep torrent playback (StremioAddon, TorraStream, YTS) or remove `torrentserver` (big APK saving)?
3. **Languages** (F62): which UI languages to keep besides English?
4. **Trailers** (F77): remove entirely, or keep with on-demand extraction?
5. **Your GitHub repo** for updates (F54): owner/name, and whether you want a pre-release channel.
6. **Minimum Android version** of your TV boxes (affects Conscrypt, F40, and `allowHardware` image decoding, F42).
