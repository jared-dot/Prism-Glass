# Windows feature parity

Each entry is a Windows reconstruction requirement from the original specification. Rows with several features share a status and source boundary. Read the full specification for behavioral details and acceptance conditions. The policy and process sections are included so handoffs preserve all 23 sections.

**Status vocabulary** — NOT STARTED, IN PROGRESS, PARTIALLY IMPLEMENTED, IMPLEMENTED IN SOURCE, COMPILED, AUTOMATED TESTS PASSED, RUNTIME VERIFIED, EXTERNALLY BLOCKED, COMPLETE. NOT STARTED means the ledger has no identified Windows integration for the requirement. IN PROGRESS includes requirements still being assessed. COMPILED and AUTOMATED TESTS PASSED describe the named implementation only. See VALIDATION.md for the test boundaries. Device and end-to-end acceptance remain open.

| Feature slice | Engine and UI | Persistence | Desktop evidence | Android evidence |
|---|---|---|---|---|
| Playlist folders | Shared membership policy, desktop folder management and backup | SQLite and ZIP round trip | AUTOMATED TESTS PASSED | COMPILED; existing tablet tests passed |
| Replay | Indexed events, original bucket/habits engines, chart and playable rankings | Local/online listening history; device paths excluded from portable history | AUTOMATED TESTS PASSED | AUTOMATED TESTS PASSED for bucket/habit calculations |
| Spotify recording review | Provider matcher, candidate dialog, confirmed recordings used by import | Per account and URI in schema 3 | AUTOMATED TESTS PASSED using controlled lookup; live auth and review open | Canonical matcher retained; live cross-platform comparison open |
| Neural Sing | Paired decode, separation, current/next preparation and PCM controls | Local model/stem caches | COMPILED; inference/device validation open | Original Android engine retained |
| Native transport | Player to WASAPI/SMTC/tray | Desktop settings and playback session | COMPILED; direct device validation open | Android media integration remains platform-specific |

## 1. Baseline and preservation

Baseline 152e637e, fork repair 6e5eb88c, draft PR #1. Phone, tablet, signing and migration acceptance remain open.

| Status | Requirement |
|---|---|
| COMPLETE | Identify the latest stable Android and Windows commits · Create a dedicated development branch for the reconstruction · Record the baseline commit and existing build status |
| PARTIALLY IMPLEMENTED | Preserve any concurrent tablet refinements · Existing user data · Established Android layouts · Existing Liquid Glass appearance · Existing working functionality and animations |
| IN PROGRESS | Inventory all Android features, settings, engines, integrations, screens, animations and platform dependencies · Inspect the actual implementation and call paths rather than relying exclusively on README files or previous feature reports · Application ID · Existing app icon · Signing identity · Update compatibility |

## 2. Reference implementations

Prism is the functional authority. Inspect relevant Metrolist and FocalSonic source before adopting changes. Apple Music is a visual reference. Preserve license notices.

| Status | Requirement |
|---|---|
| IN PROGRESS | Prism source reuse, Metrolist integration reference, FocalSonic desktop reference and Apple Music visual reference |

## 3. Unified application architecture

Canonical sources in shared/ and desktop/PORTABLE-SOURCES.txt. Platform adapters and repositories are still split.

| Status | Requirement |
|---|---|
| PARTIALLY IMPLEMENTED | Domain models and application state · Networking and stream resolution · Library repositories and database · Playback orchestration and queue management · Audio analysis and processing algorithms · Lyrics and Canvas · Settings and appearance · Backup and synchronization · Design tokens and reusable UI components · Animation and motion policies |
| IN PROGRESS | Authentication and account management · Recommendations and personalization |

## 4. Database and persistence reconstruction

DesktopLibrary schemas 1–3, DesktopStore, DesktopLyricDatabase, DesktopSession and DesktopBackup. Android Room remains independent.

| Status | Requirement |
|---|---|
| PARTIALLY IMPLEMENTED | Songs, artists and albums · Favorites and bookmarks · Playlists and nested playlist folders · Smart playlists and tags · Play counts and listening statistics · Replay and historical recaps · Lyrics and translations · Per-song audio adjustments · Downloads and cache metadata · Playback sessions and queues |
| AUTOMATED TESTS PASSED | Listening history |
| NOT STARTED | Artwork and Canvas metadata · Audio analysis and transition metadata · Podcasts and episode progress · Account-specific library state · Recommendation preferences |

## 5. Authentication and online services

DesktopCatalog, DesktopSpotify, SpotifySettingsPanel, SpotifyImportMatches, LastFmSettings; Android PrismAccount, SpotifyPlaylists, DiscordPresence. Account tests require authorized sessions.

| Status | Requirement |
|---|---|
| NOT STARTED | Secure sign-in · Account switching · Session restoration · Personalized Home · Account library · Liked songs and playlists · Playlist editing · Uploaded music · Search suggestions and history · Recommendations and radio · Music videos · Nested playlist folders · Existing synchronization behavior · Spotify Canvas · Existing playlist editing and queue integration where authorized · Discord Rich Presence |
| PARTIALLY IMPLEMENTED | Artist, album and playlist browsing · Public and authorized account-specific playback · Complete pagination and continuation loading · Liked songs · Last.fm authorization, scrobbling and listening events |
| COMPILED | Secure account authentication · Existing PKCE authorization where applicable · Browser-based authorization and validated loopback callbacks · Token refresh · Library and playlist import · Recently played and top tracks · Protected platform credential storage |
| AUTOMATED TESTS PASSED | Track matching |

## 6. Complete playback architecture

DesktopPlayerConnection, DesktopSession, TrackPcm, FfmpegDecoder, native/bridge.cpp, PcmOutput. Native/jvm CI evidence in VALIDATION. Device behavior remains open.

| Status | Requirement |
|---|---|
| COMPILED | Playback state · Track preparation · Playback clocks · FFmpeg decoding · JavaCPP integration · Sonic time stretching and pitch processing · miniaudio · WASAPI · Native PCM ring buffer · Existing C++ audio bridge · Play, pause, previous and next · Playback history |
| PARTIALLY IMPLEMENTED | Queue management · Audio source resolution · Buffering · Seeking · Transition scheduling · Audio processing · Recovery and session restoration · Queue editing and reordering · Play next and add to queue · Shuffle modes · Repeat modes · Session restoration · Seek and scrubbing · Local and online playback · Offline playback · Podcasts and episode progress · Stream caching · Network recovery · Device recovery · Playback diagnostics · Background playback |
| NOT STARTED | Audio analysis · Autoplay and radio · Audio quality selection |

## 7. Advanced audio engine parity

Compare Android Mix, MixTempo, MixMoves, DjMode and DjSequencer with desktop PcmTransitions, TrackPcm and PrismDspChain. Gain curves and native DSP do not establish intelligent scheduling.

| Status | Requirement |
|---|---|
| PARTIALLY IMPLEMENTED | Gapless playback · Crossfade · Headphone equalization · Spatial audio · Existing audio effects · All other Android audio settings |
| AUTOMATED TESTS PASSED | Original transition curves |
| NOT STARTED | Intelligent AutoMix · DJ Mode · Beat matching · Tempo matching · Harmonic key matching · Energy-aware transition selection · Skip blending · Transition preview · Existing transition effects · Equalizer presets · Loudness normalization · Audio meters · Waveforms · Key and BPM analysis · Nerd statistics |
| COMPILED | Next-track preparation · Independent speed and pitch · Per-song adjustment persistence · Parametric equalization |

## 8. Neural karaoke and stem separation

DesktopKaraoke, DesktopKaraokeControls, DesktopStemMix and TrackPcm. Paired decoded mix/stems integrate before DSP. Model inference and GPU/device behavior still need execution.

| Status | Requirement |
|---|---|
| PARTIALLY IMPLEMENTED | Model installation and validation · Vocal and instrumental separation · Stem caching · Playback synchronization · Vocal and instrumental controls · Karaoke playback modes · Existing speed and pitch interactions · Seeking and track changes · Memory management · Cache management · Progressive processing, GPU acceleration and CPU fallback |
| COMPILED | Audio decoding · Background inference · Cancellation · Next-track preparation · Progress and error reporting |

## 9. Full lyrics engine

DesktopLyricsEngine, CatalogPage, DesktopLyricDatabase and Android data/lyrics/. Complete dictionary, presentation and provider parity remains open.

| Status | Requirement |
|---|---|
| COMPILED | Plain lyrics · Line-synchronized lyrics · Word-by-word synchronized lyrics · Instrumental gaps · Existing provider selection · User-provided lyrics · Lyrics editing · Embedded local lyrics · Timing adjustment · Sidebar lyrics |
| PARTIALLY IMPLEMENTED | Romanization · Translation · Lyrics search · Original animated lyric presentation · Fullscreen lyrics · Existing lyric appearance controls |
| NOT STARTED | Seek by lyric line |

## 10. Canvas, video and artwork

DesktopCatalog, DesktopPlayerConnection and Main display static artwork; compare Android data/canvas and ui/player/CanvasPlayer.

| Status | Requirement |
|---|---|
| NOT STARTED | Animated album artwork · Spotify Canvas where authorized · Immersive Canvas · Music video playback · Dynamic artwork-derived colors · Mesh gradients · Original Now Playing backgrounds · Artwork shared-element transitions · Visibility-aware video rendering · Canvas prefetching · Cache management |
| PARTIALLY IMPLEMENTED | Static artwork fallback · Album and artist artwork |

## 11. Complete library and personalization

Main, PlaylistFoldersView, DesktopReplayView, DesktopLibrary, DesktopBackup and DesktopCatalog. Artist/album grouping currently uses saved metadata.

| Status | Requirement |
|---|---|
| COMPILED | Recently played · Recently added · Saved songs · Artists · Albums · Playlists · Favorites · Smart playlists · Downloads · Local audio · Search within collections · Episode downloads |
| PARTIALLY IMPLEMENTED | Nested playlist folders · Offline library · Local metadata · Embedded artwork · Sorting and filtering · Statistics and Replay · Podcasts · Existing import and export functionality |
| NOT STARTED | Pinned content · Playlist artwork · Tags · Duplicate management · Multi-selection · Discover · For You · Made For You · Release Radar · Seasonal mixes · Personalized recommendations · RSS feeds · Music recognition · All other library features identified during the source audit |
| AUTOMATED TESTS PASSED | Listening history |

## 12. Approved Windows workspace

Main, DesktopWorkspacePolicy, CatalogPage and PlaylistFoldersView. Visual parity requires rendered checks at multiple window sizes.

| Status | Requirement |
|---|---|
| COMPILED | Integrated Search · Home · Library · Podcasts · Recently added · Artists · Albums · Songs · Downloads · Playlists · Favorites · Settings · Now Playing · Track information · Lyrics · Queue · Current track artwork · Track and artist information · Previous, play/pause and next · Seek bar and playback times · Volume |
| PARTIALLY IMPLEMENTED | Playlist folders · Other relevant library destinations · Relevant playback actions · Shuffle and repeat · Favorite action · Queue and lyrics access · Audio output controls · Additional playback options · Center browsing workspace · Native window and multi-monitor behavior |
| NOT STARTED | Animated artwork and Canvas · Artist information |

## 13. Liquid Glass and appearance parity

DesktopDesign, Main, Haze glass/blur and shared appearance policies. Rendered Android/Windows comparison remains open.

| Status | Requirement |
|---|---|
| COMPILED | Regular and Clear glass materials · Tint · Blur · Wash · Highlights · Shadows · Rounded geometry |
| PARTIALLY IMPLEMENTED | Refraction · Transparency · Adaptive contrast · Inner optical borders · Scroll-edge effects · Frosted menus · Existing appearance settings and defaults |
| NOT STARTED | Dynamic color · Mesh gradients |

## 14. Complete animation parity

DesktopDesign, Main, CatalogPage and original Android motion policies. The Android tablet Search geometry suite passed; full Windows interaction/interruptibility coverage is open.

| Status | Requirement |
|---|---|
| PARTIALLY IMPLEMENTED | Navigation selection lens · Search expansion and dismissal · Now Playing expansion and collapse · Sidebar transitions · Menu dismissal · Track changes · Lyrics scrolling and highlighting · Playback control animations · Library interactions · Hover and press effects |
| NOT STARTED | Shared-element artwork flight · Popup expansion from originating buttons · Dynamic background changes · Queue transitions · Artwork expansion · Settings transitions · Drag-and-drop feedback |

## 15. Native Windows integration

DesktopTray, OutputDeviceSelector, DesktopPlayerConnection and desktop/native/MediaSession.cpp. Device switching, flyout and focus need device checks.

| Status | Requirement |
|---|---|
| COMPILED | Windows System Media Transport Controls · Hardware media keys · Right-click context menus · Audio output device enumeration and selection · System tray · Background playback |
| PARTIALLY IMPLEMENTED | Media flyout metadata and artwork · Mouse hover · Trackpad scrolling · File and folder drag-and-drop · Default audio device changes · Device disconnection recovery · High-DPI scaling · Window snapping compatibility · Accessible keyboard navigation |
| NOT STARTED | Configurable keyboard shortcuts · Touchscreen support · Ctrl and Shift multi-selection · Native notifications · Sleep and resume recovery · Multi-monitor behavior · Persistent window geometry · Screen-reader semantics · Supported file associations and deep links |

## 16. Cross-device functionality

Portable ZIP subsets and DesktopSession exist; pairing, linked device identity, synchronization and remote transport remain open.

| Status | Requirement |
|---|---|
| NOT STARTED | Playing on phone · Playing on tablet · Playing on PC · Other supported linked playback devices · Authenticated device discovery, pairing and revocation · Playback handoff and queue/position ownership · Remote playback control · Library and history synchronization, conflicts and deletion |
| PARTIALLY IMPLEMENTED | Portable backup |

## 17. Performance engineering

Profile in a representative Windows process. Record workload, hardware, timings and deltas. Existing bounds/caches are source-level evidence only.

| Status | Requirement |
|---|---|
| IN PROGRESS | Startup time · Memory consumption · Idle CPU usage · GPU usage · Frame pacing · Playback latency · Audio underruns · Seek latency · Track transitions · Artwork decoding · Canvas decoding · Database queries · Network requests · Neural inference · Large playlists · Large libraries · Window resizing |

## 18. Windows packaging

desktop/build.gradle.kts, desktop/native/CMakeLists.txt and build-windows.yml. Historical distributions exist; current installer measurements and upgrades need testing.

| Status | Requirement |
|---|---|
| PARTIALLY IMPLEMENTED | Windows EXE installer · Windows MSI installer · Portable distribution · Java runtime modules · FFmpeg classifiers · JavaCPP binaries · ONNX Runtime · Native audio libraries · Optional neural model resources |
| IN PROGRESS | Duplicate dependencies · Installer upgrade, uninstallation, clean install, size measurements and offline portable launch |

## 19. Implementation execution strategy

Implement through real engine, UI and store call sites. Submit incremental tested changes on the reconstruction branch.

| Status | Requirement |
|---|---|
| IN PROGRESS | Implementation sequence, integration, incremental compilation and regression checks |

## 20. Context and usage efficiency

Root AGENTS.md and HANDOFF link to these records. Record source/test/runtime evidence on each meaningful milestone.

| Status | Requirement |
|---|---|
| IN PROGRESS | Commit and push source, evidence and next task at meaningful milestones |

## 21. Mandatory feature parity audit

This ledger is the master-spec checklist. Add newly identified Android features and finer-grained evidence during implementation. Exhaustive source inventory remains in progress.

| Status | Requirement |
|---|---|
| IN PROGRESS | Map Android engine, UI, persistence and platform coverage to Windows |

## 22. Mandatory validation

See VALIDATION for scope and SHA. An existing test case does not establish full acceptance of a broad category.

| Status | Requirement |
|---|---|
| PARTIALLY IMPLEMENTED | Database migrations · Queue behavior · Playback restoration · Crossfade · Library operations · Portable backup round trips |
| IN PROGRESS | Authentication and session lifecycle · Catalogue parsing · Stream resolution · Network recovery · Offline playback · Decoder correctness · Gapless transitions · AutoMix · DJ Mode · DSP output · Independent speed and pitch · Neural stem separation · Lyrics synchronization · Canvas timing · Device pairing · Playback handoff · Remote controls · Synchronization conflicts · Windows media integration · Audio device changes · Responsive desktop layout · Animation interruption · Input handling · Installation and upgrades |

## 23. Final acceptance criteria

Final acceptance requires all master-spec capabilities, device validation, signed distributions and owner approval.

| Status | Requirement |
|---|---|
| IN PROGRESS | All existing portable Android features have functional Windows equivalents · All approved additional cross-device features are implemented · The approved Windows workspace is faithfully reproduced · Every visible control performs its intended function · Every supported setting affects the actual corresponding engine · All portable algorithms have a canonical shared implementation where practical · Existing Android phone and tablet behavior remains intact · All platform-appropriate animations are implemented · Native Windows services function correctly · Existing user data survives migration · Playback and audio processing are reliable · Installation and upgrades work correctly · Relevant automated tests pass · Required runtime behavior has been verified · Remaining external restrictions and genuine platform exceptions are explicitly documented |

## Subsequent library organization update (source status)

| Capability | New evidence / remaining boundary |
|---|---|
| Nested playlist folders | Parent relationships, cycle checks, persistent desktop tree, move and removal behavior; Android flat UI unchanged. Source integrated; new runtime unverified. |
| Tags | Shared cleanup, SQLite storage, desktop editing/filtering and portable backup import/export including Android restore. Source integrated; full platform round trip unverified. |
| Smart playlists | Original shared rules and SQL; desktop candidate projection uses real favorites/downloads/local tracks/tags/history/artist/album. Supported rules and sorts exposed; genre, audio analysis and added-date rules remain unsupported. Imported unsupported definitions retained rather than simulated. |
| Replay | Actual listening-duration artist/album groups with playable queues where metadata exists; complete personalization and upstream Replay parity remain partial. |
| Downloads | Storage reporting and removal via existing cache and download path; broader parity remains partial. |
| Lyrics | Original Kana romanization, no seeking on untimed lines; full romanization, appearance, translation and animation parity remain partial. |

Standalone rule and folder fixtures and actual SmartQuery SQL fixtures passed; full Compose, Room, serialization and JDBC integration require CI and runtime verification. All previous acceptance requirements remain in force.

## Post-c502ede6 incremental status (source only)

- Spotify linked playlists: PARTIALLY IMPLEMENTED — explicit linking, stable account-scoped identifiers, observed/accepted snapshots, complete page checks, original matching/manual review, periodic refresh, backoff, deletion tombstones, separate copies. Live provider behavior, remote removals, account-specific library visibility, liked-song synchronization, two-way writes, portable mirror metadata and complete scheduling remain open.
- Mix/DJ: PARTIALLY IMPLEMENTED — original tempo/beat/edge, loudness, key, energy and shape analysis; cache; real bounded DJ queue ordering; automatic BLEND placement with same-rate overlap and conservative fallback. Pure fixture passed; real FFmpeg, PCM transition timing, tempo ramps, all transition effects, automatic DJ continuation and native playback verification remain open.
- Smart library: source-integrated measured BPM/energy/loudness/key/goes-with filters, BPM/energy sorts, tag rename/merge. Genre and added-date still unavailable. JDBC regressions added but not run here.
- Shared algorithms: six additional canonical allowlist paths; duplicate Tempo/MixMoves removed, FxScript definitions shared. Not a complete common repository/state/persistence migration. Other previous parity rows unchanged; no claim of completed reconstruction.

## Advanced media increment — source only

- AutoMix: PARTIALLY IMPLEMENTED — all original BASS_SWAP, FILTER_OUT, ECHO_OUT, BLEND and CUT scripts/gains connected to safely reserved same-rate PCM overlap. Pure render fixture passed. Tempo/pitch ramps, skip blending, transition previews and full runtime clock/recovery remain missing or unverified.
- DJ: PARTIALLY IMPLEMENTED — opt-in related-track continuation, original measured ordering, queue-safe append, persisted flow/strength. Continuous scheduling through slow analysis/EOF, broader candidate selection and actual native playback verification remain open.
- Sing: PARTIALLY IMPLEMENTED — exact paired mix, progressive CPU vocal prefix publication, dry fallback, gain ramp and bounded disk admission. Full inference and native alignment unverified; seek-first, accelerator backend and adaptive cache lifecycle incomplete.
- Video: PARTIALLY IMPLEMENTED — real local file video surface driven by audio state, visible lifetime, no second audio. Native playback unverified. Online Canvas and authorized music video retrieval/clip caching are missing.
- Spotify: PARTIALLY IMPLEMENTED — linked read-only Liked Songs list via strict two-pass complete reads, original matching and atomic publication. Local Favorites unchanged. Actual two-way sync, provider mutations, complete account visibility/isolation and portable link metadata missing. All previous master requirements remain.

## Priority update — source-only after efa39eb3

- Google/YouTube account: PARTIAL, official read-only OAuth Data API library + public local copy; private YouTube Music account catalogue remains missing.
- Canvas: PARTIAL, public video discovery/original frame judge, metadata cache, online animated Now Playing surface; native/live playback unverified, offline media cache/Spotify/immersive/full video still missing.
- Secure device links: PARTIAL, canonical original encrypted peer and PC-initiated private-LAN pairing/requests, protected keys; no PC listener/discovery or audit yet.
- Sync: PARTIAL, manual explicitly approved bounded additive Favorites/history exchange, real repositories; durable change journal, conflict and deletion semantics and other categories missing.
- Handoff: PARTIAL, two-direction PC-initiated prepare-pause-commit, actual player adapters and remote Android controls; native verification, persistent ownership, PC receiver and full modes missing.
- Original parity requirements retained. See CODEX-FINAL-VERIFICATION and SHARED-CORE-PARITY for exact integration and outstanding boundaries.

