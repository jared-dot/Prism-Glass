# Prism Glass reconstruction

Read [the master specification](docs/windows-rebuild/MASTER-SPEC.md) and [the current handoff](docs/windows-rebuild/HANDOFF.md) before coding. Use the handoff's next unfinished task and verify its affected source, tests and call sites. Check the working tree, active branch, remotes and new commits first. Preserve concurrent work. Reuse completed audits and implementation.

Develop on `windows-reconstruction` in `jared-dot/Prism-Glass`. Push reconstruction changes only to this fork. Never push or open a PR against `Yigder/Prism`. Keep draft PR #1 open. Merging into main or removing the reconstruction branch requires the owner's approval.

Preserve Android phone and tablet behavior, the tablet Search morph and independent adjacent panes, the approved three-pane Windows design, existing identity, icon, signing, upgrade UUID, versions and user data. Prefer the existing Prism engine and real application entry points. Verify migrations against old data and test relevant platform callers.

After each meaningful milestone update the relevant parity rows, architecture, progress, validation, blockers and HANDOFF. Record the implementation commit or identifiable verification baseline, executed tests, runtime gaps and exact next task. Prepare coherent source and evidence; the owner reviews, commits and pushes local deliveries. Do not push, commit, switch branches, merge or reset automatically. Run targeted regressions during development. Follow the existing signed Android and Windows packaging workflows for device-test revisions.

## Owner source delivery contract

For every local development delivery, provide one lightweight changed-files-only ZIP with root Apply-Prism-Update.cmd, PowerShell helper, manifest with exact baseline and original Git blob hashes, payload SHA-256, explicit removals and offline recovery. Default repository is `G:\GitHub Repos\Prism-Glass`; no manual path entry. Verify origin and windows-reconstruction, exact HEAD, tracked cleanliness, destination conflicts and reparse points; show counts and ask Y/N, back up outside repo and restore on error. Preserve unrelated files, credentials, signing, .git and branches. No automatic Git write or internet needed. Keep public README unchanged. Always include suggested commit summary and description. Update CODEX-FINAL-VERIFICATION.md, preserve master specification and approved image.
