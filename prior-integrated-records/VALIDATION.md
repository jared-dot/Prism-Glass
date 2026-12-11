# Validation — accumulated reconstruction

## Executed locally

- Verified repository commit and successful baseline CI runs through GitHub connector; they predate this revision.
- Retrieved baseline source and checked 33 Main.kt anchors and 19 further exact anchors across Android lyrics, desktop player/store/catalogue/decoder. All matched once. Checkpoint and tablet source transformations include additional fail-closed checks at application time. Full application against a cloned working tree has not run.
- Local Kotlin 1.9/JDK 21: 2,797 workspace/queue cases passed; LargePanePolicy.kt copied from inspected baseline and Git blob hash exactly verified (`d7f79a8a35d66e74d99152bd79697b8b8cd4d9ad`). Pure policy tests, not rendered UI.
- Local Kotlin 1.9/JDK 21: 34,856 PCM channel samples passed across 4 original crossfade curves, four fixture lengths and chunk boundaries. Baseline CrossfadeCurve and PcmTransitions Git blob hashes verified before transforming PCM mixer. Tests do not establish native device audio behavior.
- Python SQLite: exact playlist SQL schema/UPSERT rollback/retry, order, dedupe, cascade, timestamp conflict and reopen passed. Exact preferences SQL schema/list/scalar UPSERT rollback/restart passed. Python SQL tests do not prove Kotlin JDBC migration works.
- Python script syntax and validation workflow YAML parsing passed. Tablet patch previously tested pure geometry; not device verified.

## Unexecuted / blocked

GitHub `git ls-remote` failed: Could not resolve host github.com. No full clone or Gradle dependency retrieval, Android SDK, Windows OS/WASAPI device, signed-in test accounts, physical tablets or desktop graphics. New Android/Windows source has not been compiled or rendered. New Gradle/JDBC/Compose/native tests and full provider/runtime tests not executed. No source or build distributed as complete. No GitHub workflow was dispatched for this revision because it has not been pushed.

## CI

The new branch-only workflow `.github/workflows/reconstruction-validation.yml` will run focused Android regression tests (tablet search, original LRC/lyrics, embedded lyrics, glass defaults) and desktop native/JVM tests when branch is pushed. The existing independently triggered Android release APK and Windows EXE/MSI/portable workflows are retained unchanged. Use them on the reconstruction branch. On actual devices verify tablet touch and Search, Windows independent panes and animations, audio output/seek/queue, local lyrics, DB migration, installers and upgrades. Do not mistake successful compilation for full parity.
