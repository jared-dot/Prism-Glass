# Prism Glass — Final Tablet UI Refinement

Target: the successful Android/Windows Build 7 commit
`152e637e19d6c0aeeb5abcb53ada3066b19d1d4f` (v1.0.6 / versionCode 7).

This is a **source-change ZIP**, not a replacement full repository or an APK. It is designed for the existing tracked-source Git repository. The application ID, app icon, signing, version fields, workflows, desktop sources and playback/integration code are not edited. Do not upload the ZIP or its payload directly into the repository.

## Apply on Windows

1. Extract this ZIP into a separate folder, e.g. Downloads\Prism-Tablet-Refinement.
2. Open PowerShell in your existing Prism-Glass Git clone. Ensure it is on the verified main commit and has no outstanding tracked edits.
3. Run (replace the example path if needed):

```powershell
py "$HOME\Downloads\Prism-Tablet-Refinement\apply.py" --check
py "$HOME\Downloads\Prism-Tablet-Refinement\apply.py"
git diff --check
git status --short
```

The first command checks the baseline and all source anchors without writing. The second modifies exactly four Kotlin files. If the baseline or a source hash differs, the script refuses to change anything. Do not force the patch on a newer source snapshot.

Review and commit only the intended files:

```powershell
git add app/src/main/java/com/prism/music/MainActivity.kt app/src/main/java/com/prism/music/TabletWorkspace.kt app/src/main/java/com/prism/music/TabletSearchMorph.kt app/src/test/java/com/prism/music/TabletSearchMorphTest.kt
git commit -m "Refine tablet pane interaction and integrated search morph"
git push origin main
```

If Python is installed as `python` rather than `py`, use that command instead. The script never pushes or triggers a workflow itself.

## Scope

- Landscape account/settings preview no longer adds the full-area restoration overlay or marks the visible browsing workspace as covered. The existing portrait preview, pane geometry, pane state and rounded clipping are retained.
- Additional hit-test clipping at the tablet player viewport; don't compose the collapsed player window at zero progress. The existing compact mini-player is unchanged.
- Tablet Search is an equal-width cell in the same selection track as Home, Library and Podcasts, including lens dragging. Hamburger remains in the same capsule. The lens travels to Search first, then the field grows inside the original capsule. One moving Search icon, fading tab labels, spring/reduced-motion settings, shared query session, staged navigation and keyboard focus, and reverse/predictive Back are retained or coordinated. Search dismissal pops the existing navigation entry; keyboard dismissal alone does not clear the query.
- No phone/Windows code path or glass material implementation is replaced. The tablet-only route uses its spring rather than the phone route-exit tween.

## Verification status

Verified in this chat:
- GitHub baseline source blob SHAs: MainActivity `0dba53c7a76facda9d9e1d9493d0a1f8faddd58b`, TabletWorkspace `7a00c058cbdad73850ae4a08c52090b38f5a0d8a`.
- All ten MainActivity anchors and four TabletWorkspace anchors occur exactly once in the retrieved baseline.
- Python patcher compiles.
- Pure Kotlin geometry compiled and passed a standalone JVM regression harness (six pane widths, five track sizes, 101 forward and reverse frames; lens/stage/alpha endpoints).
- A JUnit geometry test is included for the project.

Not verified in this chat: applying against a full checkout, Android Compose compilation, Android/Windows builds, the actual Gradle test suite, Android UI/device hit testing, render/refraction quality, IME or predictive Back behavior, scroll restoration on real navigation, or phone/Windows runtime regression checks. The execution environment could not resolve GitHub to clone the repository and has no Android SDK or Gradle dependency cache. Treat this as an unbuilt source patch until your workflow succeeds; the prior build success is not evidence that this revision compiles.

## Build/test after applying

Run the existing Build Prism Glass APK and Build Prism Glass Windows GitHub workflows with their unchanged inputs. On a configured Android checkout, run the app's unit test task (and specifically `com.prism.music.TabletSearchMorphTest`), then instrumentation tests on a connected tablet. Use the variant and test tasks configured in the repository. Do not change signing or version compatibility for these tests.

Device acceptance checklist:
- Landscape: start playing a song, expand Now Playing, scroll the browsing pane, select songs, enter albums and navigate back while playback stays expanded. Open account/settings and repeat in the still-visible browsing area. Interact independently in each visible pane, including adjacent edges and gaps; collapse the side pane and confirm the former area is interactive. Verify the player peek still restores correctly.
- Search: tap the integrated Search item with Now Playing expanded, verify the selection lens moves before the field morph, results stay within browsing, and IME focus appears after the morph. Try queries, history, filters, suggestions, voice, and clear. Hide the keyboard without closing Search. Press Back to dismiss; verify previous destination and scroll. Repeat with rapid tap/dismiss, canceled predictive Back, resizing, orientation changes and reduce motion.
- Tablet portrait: verify the existing pane geometry, keyboard and search transition. Android phone: verify original standalone Search and gestures. Windows: verify startup and its existing interface.
