# Reconstruction milestones

| Fork commit | Implementation |
|---|---|
| `152e637e` | Original stable baseline for this reconstruction. |
| `51cb0ac9` | Applied reconstruction source, shared playback policies, tablet refinements, desktop workspace, playlist/preferences databases, portable user lyrics and tray. |
| `82d0d84d` | Connected lyrics translation and WASAPI output selection/recovery. |
| `dc8775f2` | Connected queued Sing stem preparation and shared adjustment keys. |
| `39912b2c`, `ecc9f3b8` | Bound native media transport to playback, connected Last.fm auth/listening events and selected C++20 for WinRT. |
| `6e5eb88c` on main | Reverted the accidental package upload `8fe1123e`. Entire tree verified identical to `152e637e`. This was a stable-branch repair. |
| `65c31fdd` | Recovered unfinished Work changes. Shared PlaylistFolders, desktop folder UI, SQLite migration, backup membership merging and two-profile ZIP tests. Android local builds now select the same API 37.0 as CI. |
| `9154e932` | DesktopReplayView, DesktopLibrary.replay and DesktopPlayerConnection playback-state observations in Main connect listening intervals, calendar charts, ranked playback and streaks. Shared Android ListeningHabits and ReplayBuckets. Local paths excluded from portable listening history. |
| `4092e282` | SpotifyImportMatches, DesktopSpotify, SpotifySettingsPanel and DesktopLibrary schema 3 persist recording candidates, manual confirmations and retry timing. Confirmed recordings enter the current import and are reused on later imports. |

Use [HANDOFF](HANDOFF.md) for current work, [FEATURE-PARITY](FEATURE-PARITY.md) for remaining requirements and [VALIDATION](VALIDATION.md) for test evidence. Git history retains historical package-stage reports.

## Normal ChatGPT update after ac2bdcd8

- Integrated nested folder management, original smart rules, tags, playable Replay groupings, download removal/storage, and Kana romanization in source.
- Added schema 4 migrations and focused desktop/Android regression cases. The original spec and workspace reference remain unchanged.
- Removed obsolete tracked split source archive, unreferenced promotional media and historical delivery package; retained referenced assets, source, dependencies and attribution. Updated ignore rules.
- New revision not committed or pushed by ChatGPT. Targeted standalone Kotlin, SQLite and syntax checks passed; full Gradle and platform tests remain unverified. See VALIDATION and NORMAL-CHAT-CONTINUATION.

## Post-c502ede6 owner update

Source implemented: account-scoped Spotify linked playlist snapshot publication + refresh/review; persisted original audio analysis, original DJ queue sequencing and bounded same-rate automatic blend placement in desktop PCM producer; schema 5/6; measured smart rules and transactional tag rename. Canonical source allowlist expanded to 58 files, redundant desktop algorithm copies removed. Same-version KMP module resolution workaround, expanded Android regression selection. Tests and exact gaps in VALIDATION.md and CODEX-FINAL-VERIFICATION.md. No remote write, build artifact or version bump. Original MASTER-SPEC and workspace retained unchanged.

## Advanced media increment from verified b925c573

Integrated original equal-rate AutoMix moves/effects, frame-clocked desktop FX, opt-in DJ continuation, progressive paired PCM karaoke, local video view and guarded Spotify Liked Songs mirror. No version/schema/dependency changes, no remote commits. Standalone 960,000-sample fixture passed; Kotlin PSI syntax check passed. Full Gradle blocked before compilation by distribution DNS. See VALIDATION and CODEX-FINAL-VERIFICATION. Baseline CI attempt 2 passed both platform regression jobs. New increment remains source-only.

## Priority increment after efa39eb3

Added actual official Google OAuth account library, online public Canvas rendering, canonical encrypted Connect protocol with protected pairing keys, opt-in local favorites/history exchange, and acknowledged PC-initiated transfers/remote Android control. 68 canonical desktop paths. Baseline CI passed; new code syntax and portable fixtures checked; full compilation/native verification not yet performed. No schema/version/signing/renderer changes. See updated handoff and verification ledgers.

