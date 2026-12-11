#!/usr/bin/env python3
"""Apply the accumulated tablet + Windows reconstruction source revision in one transaction.
Supports the verified baseline or its exact prior tablet/Checkpoint 1 modifications.
No credentials, remote writes, Git commits, or signing changes.
"""
import argparse, hashlib, importlib.util, os, subprocess, sys, tempfile
from pathlib import Path
import checkpoint1 as cp
import extend as ex
import continuation as more
ROOT=Path(__file__).resolve().parent
PAYLOAD=ROOT/'payload'
BASE=cp.BASE
spec=importlib.util.spec_from_file_location('prism_tablet_apply',ROOT/'tablet/apply.py')
tablet=importlib.util.module_from_spec(spec);spec.loader.exec_module(tablet)

def git(repo,*args):
    return subprocess.check_output(['git','-C',str(repo),*args],stderr=subprocess.PIPE)

def baseline_and_plan(repo):
    required={**cp.EXPECTED,**ex.EXPECTED,**tablet.EXPECTED,**more.EXPECTED}
    canonical=[line.split() for line in (PAYLOAD/'canonical.tsv').read_text().splitlines() if line.strip()]
    for rel,sha in canonical:
        required[cp.AND/rel]=sha;required[cp.DESK/rel]=sha
    baseline={}
    for p,sha in required.items():
        data=git(repo,'show',f'{BASE}:{p.as_posix()}')
        if cp.sha(data)!=sha:raise ValueError(f'Unexpected baseline Git object for {p}')
        baseline[p]=data
    with tempfile.TemporaryDirectory(prefix='prism-baseline-') as tmp:
        tmp=Path(tmp)
        for p,data in baseline.items():
            file=tmp/p;file.parent.mkdir(parents=True,exist_ok=True);file.write_bytes(data)
        old=Path.cwd()
        try:
            os.chdir(tmp)
            old_writes,old_deletes=cp.plan()
            tablet_writes={p.relative_to(tmp):data for p,data in tablet.prepare(tmp).items()}
        finally:os.chdir(old)
    # Keep original checkpoint byte representations available to recognize already applied local revisions.
    writes=dict(old_writes);writes.update(tablet_writes);deletes=set(old_deletes)
    def put(path,value):writes[path]=value.encode('utf-8') if isinstance(value,str) else value
    def raw(path):return baseline[path].decode('utf-8')
    put(ex.D/'Main.kt',ex.main_source(writes[ex.D/'Main.kt'].decode('utf-8')))
    put(ex.D/'DesktopPlayerConnection.kt',ex.player_source(raw(ex.D/'DesktopPlayerConnection.kt')))
    put(ex.D/'audio/PcmTransitions.kt',ex.transitions_source(raw(ex.D/'audio/PcmTransitions.kt')))
    put(ex.D/'DesktopStore.kt',ex.preferences_source(writes[ex.D/'DesktopStore.kt'].decode('utf-8')))
    android_lyrics,core=ex.shared_lyrics(raw(ex.LYRIC_ANDROID))
    put(ex.LYRIC_ANDROID,android_lyrics);put(ex.LYRIC_CORE,core)
    put(cp.MANIFEST,writes[cp.MANIFEST].decode()+'data/lyrics/LyricCore.kt\n')
    deletes.add(ex.OLD_MODELS)
    snapshot_sha=writes[cp.SHA].decode()
    put(cp.SHA,''.join(line for line in snapshot_sha.splitlines(keepends=True) if not line.rstrip().endswith('src/main/kotlin/com/prism/music/data/lyrics/SharedLyricModels.kt')))
    put(cp.SNAP,'''# Portable source boundary (reconstruction)

33 previously identical source pairs plus the extracted canonical lyric core now compile from the Android tree through the allowlisted generated Kotlin source root. Windows remains independently buildable without AGP or the Android SDK; the full checkout is required. Platform-specific adapted files are still tracked separately and listed in the remaining snapshot checksum file. This is not a completed KMP module migration.
''')
    put(ex.D/'CatalogPage.kt',ex.catalog_page(raw(ex.D/'CatalogPage.kt')))
    put(ex.D/'DesktopCatalog.kt',ex.catalog_source(raw(ex.D/'DesktopCatalog.kt')))
    put(ex.D/'audio/FfmpegDecoder.kt',ex.decoder_source(raw(ex.D/'audio/FfmpegDecoder.kt')))
    put(ex.PORTABLE_TEST,ex.portable_test(raw(ex.PORTABLE_TEST)))
    for name in ('DesktopPreferencesDatabase.kt','DesktopQueuePolicy.kt','DesktopWorkspacePolicy.kt','DesktopLyrics.kt'):
        put(ex.D/name,(PAYLOAD/name).read_bytes())
    for name in ('DesktopWorkspaceRegressionTest.kt','DesktopPreferencesDatabaseTest.kt','DesktopCrossfadeCurveTest.kt'):
        put(Path('desktop/src/test/kotlin/com/prism/desktop')/name,(PAYLOAD/name).read_bytes())
    instructions=writes[Path('desktop/BUILD.md')].decode()
    instructions=instructions.replace('other desktop settings and collections still use the existing properties store.','desktop settings and ordered library collections use a separate versioned SQLite preferences database. Legacy desktop.properties is retained unchanged.')
    put(Path('desktop/BUILD.md'),instructions)
    for path in (ROOT/'docs/windows-rebuild').iterdir():put(Path('docs/windows-rebuild')/path.name,path.read_bytes())
    put(Path('.github/workflows/reconstruction-validation.yml'),(PAYLOAD/'reconstruction-validation.yml').read_bytes())
    prior_integrated=dict(writes)
    for path in (ROOT/'prior-integrated-records').iterdir():prior_integrated[Path('docs/windows-rebuild')/path.name]=path.read_bytes()
    more.apply(writes,deletes,baseline)
    previous=dict(old_writes);previous.update(tablet_writes)
    for p in old_deletes:previous[p]=None
    affected=set(writes)|deletes
    # Check all untouched canonical dependencies as well as every changed path.
    for p in sorted(set(required)|affected):
        if p not in baseline:
            exists=subprocess.run(['git','-C',str(repo),'cat-file','-e',f'{BASE}:{p.as_posix()}'],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL).returncode==0
            if exists:raise ValueError(f'Unexpected baseline path (refusing to overwrite): {p}')
        file=repo/p
        actual=file.read_bytes() if file.is_file() else None
        accepted=[baseline.get(p)]
        if p in previous:accepted.append(previous[p])
        if p in prior_integrated:accepted.append(prior_integrated[p])
        if p in writes:accepted.append(writes[p])
        elif p in deletes:accepted.append(None)
        normalized=lambda b:b.replace(b'\r\n',b'\n') if b is not None and p.suffix not in ('.webp',) else b
        if not any(normalized(actual)==normalized(candidate) for candidate in accepted):
            raise ValueError(f'{p} contains unexpected changes; refusing to overwrite them')
    return writes,deletes

def main():
    ap=argparse.ArgumentParser(description=__doc__);ap.add_argument('--check',action='store_true');ap.add_argument('--repo',type=Path,default=Path.cwd());args=ap.parse_args()
    repo=args.repo.resolve()
    if Path(git(repo,'rev-parse','--show-toplevel').decode().strip()).resolve()!=repo:raise ValueError('Run at Prism Glass repository root')
    if git(repo,'branch','--show-current').decode().strip()!='windows-reconstruction':raise ValueError('Use the dedicated windows-reconstruction branch')
    subprocess.check_call(['git','-C',str(repo),'merge-base','--is-ancestor',BASE,'HEAD'])
    if git(repo,'status','--porcelain','--untracked-files=no').strip():raise ValueError('Commit or stash existing tracked changes first')
    writes,deletes=baseline_and_plan(repo)
    print(f'Validated baseline and source anchors: {len(writes)} writes, {len(deletes)} duplicate removals.')
    if args.check:return
    backup={p:(repo/p).read_bytes() for p in set(writes)|deletes if (repo/p).is_file()}
    try:
        for p,data in writes.items():
            path=repo/p;path.parent.mkdir(parents=True,exist_ok=True);path.write_bytes(data)
        for p in deletes:
            path=repo/p
            if path.exists():path.unlink()
    except BaseException:
        for p in writes:
            path=repo/p
            if p not in backup and path.exists():path.unlink()
        for p,data in backup.items():
            path=repo/p;path.parent.mkdir(parents=True,exist_ok=True);path.write_bytes(data)
        raise
    print('Combined source changes applied. No commits, remote changes, or signing changes were made.')

if __name__=='__main__':
    try:main()
    except (ValueError,OSError,subprocess.CalledProcessError) as e:print(f'Not applied: {e}',file=sys.stderr);sys.exit(1)
