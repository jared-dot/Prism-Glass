# Validation — checkpoint 1

## Existing baseline evidence (not the new patch)

- Android Actions run 48857026538: success at `152e637e19d6c0aeeb5abcb53ada3066b19d1d4f`.
- Windows Actions run 48857008049: success at the same commit.
- 33 canonical source pairs were matched by Git blob identity using the actual Android and Windows trees. 12 exact Main.kt modification anchors were checked individually against the retrieved source. Other affected baseline hashes are checked by the installer before writing. Source pairs are rechecked locally when the patch is applied.

## Executable checks in this chat

- Python patch script syntax compiled.
- See included `validate_sql.py` for standalone SQLite fixture validation of extracted schema and UPSERT statements. This exercises SQL semantics, not the Kotlin/JDBC integration.
- New `DesktopLibraryDatabaseTest.kt` exercises first-open migration, order/duplicate preservation, reopening without remigration, foreign key cascade, timestamp conflict policy, track edits, event deduplication and malformed legacy rollback/retry. It has NOT been executed with Gradle here.

## Required next verification on a full checkout

From root: `py <extracted>/apply.py --check`, then apply, `git diff --check`, review and commit. Run both CI workflows explicitly on the reconstruction branch, not on main. The Windows workflow runs native CTest, Gradle JVM tests and creates EXE/MSI/portable outputs. The Android workflow assembles the APK; run Android unit and instrumentation tests separately. Use JDK 21, Gradle 9.7.0 for Windows, and existing Android SDK 37/workflow settings.

Run `gradle -p desktop test --tests com.prism.desktop.DesktopLibraryDatabaseTest --no-daemon --stacktrace` after building/installing the existing native DLL as directed by `desktop/BUILD.md`. Verify both platform builds actually use the correct source. Confirm that a change to one allowlisted source changes desktop generated source on the next Gradle invocation. Test a copy of a populated legacy desktop profile: migration, playlist ordering, listening events, deletion, restart, backup import/export, recovery after malformed JSON, UI responsiveness and new data on subsequent launches. Keep the original profile backed up; never downgrade by replacing the DB with the stale legacy properties.

## Blockers

The local sandbox could not resolve github.com for a full clone and lacks the Gradle distribution/dependency cache, Android SDK and Windows native toolchain/runtime. The connected GitHub read API supplied source metadata and selected text but cannot execute a local full build. The complete Gradle suite, Kotlin serialization/JDBC linkage, Android regressions, native Windows tests and real UI/audio behavior remain unverified. No claim that this revision compiles or implements full parity.
