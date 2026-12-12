# Prism Glass development handoff

**Repository** [jared-dot/Prism-Glass](https://github.com/jared-dot/Prism-Glass), active branch `windows-reconstruction`, stable branch `main`, [draft PR #1](https://github.com/jared-dot/Prism-Glass/pull/1). Use the user's GitHub Desktop checkout when available. The original complete [master specification](MASTER-SPEC.md) and [approved design](APPROVED-WORKSPACE.webp) govern acceptance.

**Verified source baseline** `4092e282` passed seven local desktop regression tests. Android compiled and passed eleven focused tests on `9154e932`; the subsequent Spotify change is desktop-only. Review [validation](VALIDATION.md) for hosted evidence per SHA.

**Work in progress** is Spotify library synchronization. Desktop currently imports independent local playlist copies. Account-scoped recording matches, candidate review, Replay, folder management and portable folder backups are already implemented. The full reconstruction remains in progress.

## Resume here

1. Fetch the fork, inspect branch status and compare HEAD to the verified SHA above. Preserve any newer work. The shared module and source allowlist are already integrated. Work directly on this branch.
2. Implement opt-in refresh of a selected Spotify playlist. Start with Android `app/src/main/java/com/prism/music/data/spotify/SpotifyPlaylists.kt` (`refreshOne`, `apply`, local deletion handling), and `SpotifyApiLibrary.kt` (`playlistSnapshot`, `playlistItems`). Desktop `DesktopSpotify.importSelected` currently assigns new UUIDs. Preserve explicit copy import and add a distinct linked-playlist action.
3. Persist the source account, Spotify playlist ID, last accepted snapshot, ordered source tracks and stable Prism ID in `DesktopLibrary.kt`. Reuse `SpotifyImportMatches.resolve` for matching/review. Update the mirror and the local playlist transactionally. A failed read must preserve the last good playlist. A deleted local mirror must stay deleted. Wire refresh to opening a linked playlist and the account UI, and cover unchanged snapshots, reordering, unresolved tracks, account switching, deletion and interrupted refresh in JDBC tests.
4. Continue the [parity ledger](FEATURE-PARITY.md) and [remaining integration work](CONTINUATION-BLOCKERS.md). Follow the master specification through actual device validation and signed distributions.

## Local build and verification

Use JDK 21, a full checkout, the checked-in Gradle wrapper and the installed Android SDK. Windows local verification used Microsoft OpenJDK 21 and Android SDK platform `android-37.0`. Set `JAVA_HOME` and `ANDROID_HOME` to the corresponding installations. Kotlin/Compose and Gradle dependency versions are pinned in the builds.

```powershell
.\gradlew.bat -p desktop compileKotlin
.\gradlew.bat -p desktop test --tests '*DesktopLibraryDatabaseTest' --tests '*SpotifyImportMatchesTest' -x processResources
.\gradlew.bat :app:testDebugUnitTest --tests '*ReplayBucketsTest' --tests '*ReplayStatsTest' --tests '*TabletSearchMorphTest'
```

The resource exclusion is only for the isolated tests above. For native verification use Visual Studio x64 C++ tools, Windows SDK with WinRT, CMake and a JDK with JNI headers. Run from the repository root.

```powershell
cmake -S desktop/native -B desktop/build/native -A x64
cmake --build desktop/build/native --config Release --parallel
ctest --test-dir desktop/build/native -C Release --output-on-failure
cmake --install desktop/build/native --config Release --prefix "$PWD/desktop/build/generated/prismNative"
.\gradlew.bat -p desktop test
```

Branch pushes trigger `.github/workflows/reconstruction-validation.yml`. For a device-test revision dispatch `build-apk.yml` (persistent release signing) and `build-windows.yml` on this branch, inspect results and deliver artifact links. Packaging and upgrade identity remain at 1.0.6/build 7. Never merge before owner approval.

## Keep intact

The main repair is finished on `6e5eb88c`. Do not reapply patch packages, reset history, repeat the revert or abandon accumulated commits. Never push or create a PR against Yigder/Prism. Preserve signing, app ID, icon, installer upgrade identity and existing user data. Keep Android phone behavior and the tablet's independent browsing pane and integrated Search morph. On Windows preserve the left navigation, independent center and contextual pane, and full-width transport. See [architecture](ARCHITECTURE.md) and [commit history](PROGRESS.md) for source boundaries.

## Normal ChatGPT continuation — library organization and cleanup

The next delivery is based on `ac2bdcd8f492b96e601cf931eeb05defe08cb2c4`. Apply the lightweight manifest-driven update on `windows-reconstruction` only. Do not apply old cumulative ZIPs or repeat the main-branch repair. See [NORMAL-CHAT-CONTINUATION.md](NORMAL-CHAT-CONTINUATION.md) for new APIs, tests, boundaries and next tasks. This delivery is source-integrated, not yet a new successful Gradle or device build.

## Current handoff — Spotify links and original Mix/DJ analysis

Owner baseline `c502ede630a55e0bb879e75e8402ec390dea180b` (library and cleanup update). GitHub still has this HEAD; Windows job succeeded, Android job failed at compile/test, with the reported KMP marker resolution error. New source is uncommitted in the owner update package. Use `Apply-Prism-Update.cmd` outside the checkout, which automatically targets `G:\GitHub Repos\Prism-Glass`. Do not apply earlier packages or push automatically.

The next priority is compile/test the new source, then finish AutoMix transition scheduling: `DesktopPlayerConnection.runTrack`, `TrackPcm`, the existing desktop `TransitionFx`, and original Android `MixMoves.pick/scripts/gains`. Add frame-clocked FX and tempo-ramp release/cancellation on the native PCM path; test seeks, short decode, queue edits, device changes and repeat. Linked Spotify snapshots now have source implementation; verify live pagination, account change, rate limits, pending reviews and local removal, then add account-scoped liked-song and supported two-way reconciliation. See CODEX-FINAL-VERIFICATION.md for precise coverage and gaps. Continue the remaining original master requirements rather than restarting architecture.

## Current handoff — advanced media increment from b925c573

Verified owner HEAD `b925c5733982829a6461f0880cab819d83d8ce8d`: [CI attempt 2](https://github.com/jared-dot/Prism-Glass/actions/runs/48920992817/attempts/2) Android and Windows regression jobs both succeeded; previous Robolectric HTTP 429 did not recur. This is evidence for the baseline only. Apply this changed-files package once, not earlier deliveries. No remote write. New code needs fresh CI. Next task: complete variable-rate Sonic clock and release in TrackPcm/DesktopPlayerConnection; test actual five-move timing, seek and queue interruption; then finish progressive seek-first stems and authorized online clip retrieval. See CODEX-FINAL-VERIFICATION for concrete boundaries. The owner applies via root CMD and reviews/commits/pushes.

## Current source handoff — priority neglected features

Owner baseline efa39eb3003ab9299c6f0e1e5f3b80d124193367, both CI jobs passed attempt 2. New priority delivery adds real official YouTube OAuth library, public online Canvas, encrypted PC-initiated LAN communication, opt-in Favorites/history exchange, safe two-direction playback handoff. These are partial source integrations, not final parity. Read the latest CODEX-FINAL-VERIFICATION.md and SHARED-CORE-PARITY.md. Verify new CI first; fix exact compiler/test failures. Then test authenticated native playback and extend sync journal/PC receiver and Canvas repository, rather than repeating older engine refinements. Use root CMD updater only; no Git writes.

