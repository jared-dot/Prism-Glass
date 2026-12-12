# Shared Prism Glass Core — actual consumers and remaining gaps

Baseline efa39eb3. Current priority update source only; 68 canonical allowlisted JVM files plus existing KMP shared module. Original MASTER-SPEC remains authority. A shared file is not proof of complete parity.

| Subsystem | Canonical source and actual Android / PC consumer | Status and remaining dependency |
|---|---|---|
| Account | Android original PrismAccount/InnerTube; both use original catalogue matching, PC DesktopYouTubeAccount reuses Pkce with official Data API | Partial; credential/session repositories not canonical, private YTM capability unavailable via official Data API. |
| Canvas | ClipGate, CanvasGrid, CanvasBars, FrameJudge and original music-video matching; Android ClipFinder/Storyboard/VideoCanvas, PC DesktopOnlineCanvas/DesktopCanvasArtwork | Shared judge/gate and matching; separate native decoders and discovery orchestration, authorization/cache/immersive gaps. |
| Device transport | HandoffProtocol, HandoffPeer, LinkCrypto, BringTransfer, together Protocol; Android Handoff and Windows DesktopPeerLink | Shared encrypted wire and validation; Android Keystore/Media3, PC DPAPI/JCA/PCM adapters. PC initiator only; legacy Android X25519 compatibility remains. |
| Sync | PeerLibraryBatch/HandoffPeer; Handoff.exchangeLibrary Room, DesktopPeerLink.batch/merge JDBC+preferences | Shared bounded additive semantics; full common repository, event journal and tombstone resolution missing. |
| Playback | HandoffSnapshot.safe/SafeMove/SafePull and HandoffPeer; Android Handoff, PC DesktopPlayerConnection | Shared ordering/queue validation; real engine adapters; no global ownership lease or mode parity. |
| Audio | Canonical Tempo, AudioAnalysis, MixMoves, FxScript, DjSequencer, MusicKey; Android MixEngine, PC DesktopMixPlan/TrackPcm | Original algorithm reuse; variable-rate clock, full transition previews and native parity remain. |
| Karaoke | Canonical original Spleeter/Fft/StemStore; Android Sing, desktop progressive PCM path | Shared inference algorithms; GPU/seek-first scheduling/cache lifecycle partial. |
| Library | KMP PlaylistFolders/SmartRules/TagNames; Android Room/LibraryRepository, PC DesktopLibrary/SmartQuery | Shared rules not complete repositories; data models, account semantics, RSS and backup parity remain. |
| Lyrics | Canonical lyric core, original providers, timing and sync; Android repository, PC DesktopLyricsEngine | Original algorithms shared; complete languages, backup, appearance and motion remain. |
| Appearance | Original PrismGlassAppearance/GlassMaterialPolicy/PrismMotionPolicy used by platform surfaces | Shared policies not identical renderer. Preserve approved workspace; physical optical/animation validation needed. |
| Persistence and settings | KMP settings/model subset and portable backup models; Room and JDBC/preference DB | Incremental compatible migrations only; common reactive state, event and account contracts remain. |
| Native services | Existing Android services and Windows native bridge | Intentionally separate native adapters; SMTC/device/tray/lifecycle/accessibility parity incomplete. |

Actual validation: baseline CI passed. New pure Kotlin original crypto/frame judge and validation fixture passed; PSI parse passed; Gradle, socket integration tests, live provider and device tests not executed here. See CODEX-FINAL-VERIFICATION for paths and required checks.
