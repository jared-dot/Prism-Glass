# Verification evidence

| Revision | Scope | Actual result |
|---|---|---|
| `152e637e` | Historical stable packaging | Android run 48857026538 and Windows run 48857008049 passed. These builds predate reconstruction. |
| `ecc9f3b8` | Hosted Android and Windows reconstruction regressions | [Run 48891053560](https://github.com/jared-dot/Prism-Glass/actions/runs/48891053560) passed. |
| `65c31fdd` | Local Windows Java 21 compilation, five JDBC tests, Android tablet tests | Desktop compiled. Folder migration, repeated merges and two-profile portable ZIP succeeded. Four TabletSearchMorph assertions passed locally. Hosted Windows job passed. Hosted Android job failed downloading Robolectric from Maven Central (HTTP 429). [Run 48908712060](https://github.com/jared-dot/Prism-Glass/actions/runs/48908712060) |
| `9154e932` | Local Replay, database and Android regressions | Six desktop tests passed. Replay fixture checks both boundaries of a 25-hour day, ranking, streaks, deduplication and privacy. Android ReplayBucketsTest (5), ReplayStatsTest (2), TabletSearchMorphTest (4) all passed. [Hosted run](https://github.com/jared-dot/Prism-Glass/actions/runs/48909341505) |
| `4092e282` | Local desktop compilation and targeted JDBC/import suite | Seven tests passed. SpotifyImportMatchesTest reopens the database, checks account isolation, persists confirmed choices, ignores unlisted choices and retries misses after seven days. Tests inject catalogue/matcher results. [Hosted run](https://github.com/jared-dot/Prism-Glass/actions/runs/48909615079) |

Local desktop JVM tests excluded `processResources` while targeting database/import logic. Native DLL and installer testing use the separate Windows workflow. See [HANDOFF](HANDOFF.md) for exact commands. Historical standalone geometry, PCM, and SQL fixture results are retained in Git history.

**Runtime acceptance is open.** Physical tablet pane hit testing and search animation, Windows optical/motion comparison, actual device switching, audio, SMTC, sleep/resume, signed-in provider workflows, model inference/GPU, and install/upgrade require appropriate runtimes or accounts. A successful JDBC ZIP round trip covers the exercised fields. Full Android↔Windows data parity, schema migration coverage for all domains and end-to-end VM/device testing remain outstanding. There is no current device-ready artifact recorded for the latest source.

## Normal ChatGPT library update — validation scope

- GitHub connector and the uploaded Git index agree on baseline `ac2bdcd8f492b96e601cf931eeb05defe08cb2c4`; all 2,184 tracked files matched their indexed blob after accounting for Windows line endings. Prior regression runs `48911429236` and `48909615079` succeeded on ac2bdcd8 and 4092e282 respectively; **not** evidence of the new update compiling.
- Standalone Kotlin 1.9/JDK 21 fixture compiled actual shared folder, smart rule/query, tag name, original Kana and desktop pure helper source using a stub Serializable annotation (not the real serialization plugin/runtime). Fixture passed hierarchy, move/cycle, merge, tag, kana, Replay and supported-rule checks.
- Python SQLite executed actual schema-3-to-4 SQL migration statements and 8 actual emitted SmartQuery queries; all fixture expectations passed, existing rows preserved. This does not run JDBC, Room or the full migration test suite.
- Kotlin PSI parsed all 20 changed/new Kotlin source and test files without syntax errors. Parsing is not type checking or full compilation.
- Full desktop Gradle attempt stopped downloading Gradle 9.8.0: UnknownHostException for services.gradle.org. Android Gradle, desktop Compose, serialization, JDBC, Windows native packaging, actual device interaction and backup round-trip runtime remain unverified. New Gradle tests added but not run here.
- No PowerShell runtime installed. Update manifest/payload and simulated application/recovery checked independently; actual PowerShell installer execution on Windows remains unverified. Preview before applying.
- New CI cannot run against unpushed source. After owner push, inspect reconstruction-validation.yml and dispatch existing Android/Windows packaging workflows on windows-reconstruction. No remote writes or automatic git operations in this delivery.

