# Final verification handoff (post-c502ede6 source)

Baseline `c502ede630a55e0bb879e75e8402ec390dea180b`. The update has not been committed or compiled with the full toolchain. See VALIDATION for executed tests and ARCHITECTURE for source call paths. Preserve original 23-section master spec.

| Area | New code / integration | Verification and missing work |
|---|---|---|
| Spotify | Android SpotifyApiLibrary/SpotifyParse strict complete-page reads; DesktopSpotify refreshLink/autoRefresh/linkSelected; SpotifyLinkedPlaylist, DesktopLibrary.acceptSpotifyLink schema 5; SpotifySettingsPanel/Main linked status + copy import | Run DesktopSpotifyMirrorTest and SpotifyImportMatchesTest; exercise real multi-page, changed snapshot, 429, deletion while refreshing, logout/account switch, manual review. No two-way writes, remote removal sync or linked metadata backup yet; existing provider permissions apply. |
| Canonical audio | Tempo.kt, AudioAnalysis.kt, MixLengths.kt, FxScript.kt, MixMoves.kt; Android MixTempo/VideoSync/Mix delegate; desktop PORTABLE-SOURCES, desktop TransitionFx adapter retained | Compile Android and desktop; run original MixTempoTest/LoudnessTest/MixMovesTest/DjSequencerTest/KeyDetectorTest. Pure algorithms tested separately. Verify no ABI/visibility break in original Android callers. |
| DJ and playback | DesktopTrackAnalysis.kt FFmpeg scan, DesktopMixPlan.kt, DesktopMixControls.kt, DesktopPlayerConnection.runTrack, TrackPcm.prime, Main opt-in scan | Run DesktopMixAnalysisTest. Native PCM boundary timing unverified: check pause, seek, repeat, queue edits, duration mismatch, short read, decoder seek precision, device recovery, cancellation, loudness. Auto BLEND only same-rate / no pitch; full original pick/scripts, bass swap/filter/echo/cut, tempo release/ramp and DJ auto continuation are **missing implementation**, not just tests. Existing desktop TransitionFx can be connected to per-track source-frame clock in TrackPcm before Sonic. |
| Library persistence | DesktopLibrary schema 6 / analysisIdentity, measured song_traits, DesktopSmartLibrary, DesktopLibraryEditors, Main tag rename | Run DesktopLibraryOrganizationTest including v3/v4 upgrades; check unknown traits exclusion, cached stale local track and tag rename merging. No genre or added-date rules until underlying data present. |
| CI | settings.gradle.kts same-version KMP mapping; reconstruction-validation.yml includes original algorithm tests | Marker error may persist if Kotlin implementation artifact also unavailable. Inspect resolution logs; do not downgrade on assumption. |
| Other major areas | Prior implementation unchanged in this increment | Complete cross-device and YTM secure authorization before exposing commands/session, progressive stems/GPU and Canvas/video clocks, advanced native services, lyrics/metadata/Replay/RSS, renderer parity and full profiling. Use existing original implementations and handoff records. |

## Exact commands for verifier (owner environment)

```powershell
.\gradlew.bat -p desktop compileKotlin
.\gradlew.bat -p desktop test --tests '*DesktopSpotifyMirrorTest' --tests '*SpotifyImportMatchesTest' --tests '*DesktopMixAnalysisTest' --tests '*DesktopLibraryOrganizationTest' -x processResources
.\gradlew.bat :app:testDebugUnitTest --tests '*MixTempoTest' --tests '*LoudnessTest' --tests '*MixMovesTest' --tests '*DjSequencerTest' --tests '*KeyDetectorTest' --tests '*SpotifyParseTest' --tests '*TabletSearchMorphTest'
```

Then run full regression workflow and signed Android/Windows packaging on reconstruction branch. Native CMake/ctest commands and installer identity in HANDOFF. Validate actual provider login, native decoder/output, and physical UI separately. No credentials in logs/portable backups. Next engineering task after compiler fixes: wire the original MixMoves non-blend FX to the PCM source timeline and add tempo-ramp scheduling and interruption regression cases, then complete Spotify account/library reconciliation. See CONTINUATION-BLOCKERS for remaining scope.
