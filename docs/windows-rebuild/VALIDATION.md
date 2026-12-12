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
