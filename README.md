# Prism Glass — integrated reconstruction continuation

**One cumulative source patch, not a completed Windows reconstruction.** Includes the previous tablet refinement and all Integrated Reconstruction changes, plus additional original Prism Spotify, lyrics and neural karaoke source integration. No separate earlier ZIP needs to be applied. The full master specification, approved layout, records, and exact implementation/validation gaps remain in `docs/windows-rebuild`.

Pinned baseline: `152e637e19d6c0aeeb5abcb53ada3066b19d1d4f`, v1.0.6/versionCode 7. The latest stable baseline builds passed before these changes, not after them. Existing signing, app identity, installer identity and Android UI are preserved in scope; regressions have not been ruled out by full builds.

## Apply once in your existing Git clone

Extract into `Downloads\Prism-Reconstruction`. Open PowerShell at the root of your Prism Glass clone with a clean tracked working tree:

```powershell
git switch windows-reconstruction
py "$HOME\Downloads\Prism-Reconstruction\apply.py" --check
py "$HOME\Downloads\Prism-Reconstruction\apply.py"
git diff --check
git add -A -- app desktop docs/windows-rebuild .github/workflows/reconstruction-validation.yml
git commit -m "Integrate original Spotify lyrics and neural karaoke engines"
git push -u origin windows-reconstruction
```

If the branch does not yet exist, replace the first command with `git switch -c windows-reconstruction` from the verified baseline branch. The patch accepts the exact previous integrated revision, checkpoint/tablet revisions, or pinned baseline. It obtains original Git object bytes from your local clone, checks their hashes and exact source anchors, refuses unexpected edits and attempts rollback on failed writes. It does not create commits, push, or change signing. Do not commit the ZIP itself or credential files. The automatic reconstruction regression workflow runs on branch push; run the existing Android APK and Windows installer workflows against the same branch. Do not merge to main until remaining implementation and tests are complete.

## New capabilities and limits

- Original official Spotify OAuth, browser callback, DPAPI-protected credentials, refresh, pagination, sure-match track import to library. A Spotify developer client ID and registered `http://127.0.0.1:43827/callback` are required; permission-dependent, manual imports only. No uncertain matching or invented listening times.
- Original Prism LyricsRepository and provider stack now behind desktop SQLite DAO and preference adapters, source selection, edit/paste, search-as, sync stamping, original selected romanizers and word/background lyric display. Translation, full appearance/motion and portable lyric backup not complete.
- Original Spleeter model checksum, streaming algorithm, resampler and stem cache, real Windows PCM track source and live gain control. Preparation uses complete paired audio; requires model download and compatible CPU ONNX runtime. Inference and native playback are unverified. No automatic next-track preparation or GPU backend in this revision.
- 49 allowlisted canonical source paths, not a complete Kotlin Multiplatform migration.

## Validation and remaining work

New local tests: 338,580 stereo channel samples passed gain/slew fixtures, new JDBC adapter and preference boundary compiled against JDK, actual lyric SQL executed using Python SQLite. Earlier SQLite checks rerun successfully; Python syntax and workflow YAML passed. Full patch application in actual clone, Android/Windows Gradle compilation, provider access, Windows native playback, DPAPI, neural model inference, actual visual/gesture testing remain unverified. New Gradle tests are included but not executed.

`docs/windows-rebuild/CONTINUATION-BLOCKERS.md` separates missing implementation (including intelligent AutoMix/DJ, Canvas/video, YTM auth, native services, sync/handoff, full library and animation parity) from genuine validation limitations, with affected files and required resolution. `VALIDATION.md` records test scope. No new APK or installer is included.
