#!/usr/bin/env python3
"""Checkpoint 1: canonical portable sources and transactional desktop library.
Run in a tracked Prism Glass clone. No network, push, or signing access.
Only writes desktop/ and docs/windows-rebuild/; accepts the separate tablet patch.
"""
from pathlib import Path
import argparse, hashlib, subprocess, sys

ROOT = Path(__file__).resolve().parent
PAYLOAD = ROOT / 'payload'
BASE = '152e637e19d6c0aeeb5abcb53ada3066b19d1d4f'
AND = Path('app/src/main/java/com/prism/music')
DESK = Path('desktop/src/main/kotlin/com/prism/music')
DAPP = Path('desktop/src/main/kotlin/com/prism/desktop')
BUILD = Path('desktop/build.gradle.kts')
SNAP = Path('desktop/PORTABLE-SNAPSHOT.md')
SHA = Path('desktop/PORTABLE-SNAPSHOT.sha256')
MANIFEST = Path('desktop/PORTABLE-SOURCES.txt')
EXPECTED = {
    BUILD: '1d090ce363944c32b31bbc570e775623974968c3',
    SNAP: '6268e6206b915424f76720cef67a48d2c6bf7b6b',
    SHA: 'd587223d1d8a86786c66af3bb4b424f9b6a2bc77',
    Path('desktop/BUILD.md'): 'b281bcbf29507de2b0f67d04e2d083b2a6e9f280',
    DAPP/'DesktopLibrary.kt': 'd5183d84fb80f78716fd40ef1caaf8ea451c324e',
    DAPP/'DesktopStore.kt': '1015d3a33dbcd7a8841e65cf836294b9f8c018b8',
    DAPP/'Main.kt': 'f6a9de23b113aff61fe907261368b28e750ddf63',
    DAPP/'DesktopBackup.kt': 'bbfaf348444dfba4b49fb00f8f023b7408b22e5f',
}

def git(*args):
    return subprocess.check_output(['git', *args], stderr=subprocess.STDOUT).decode().strip()

def sha(raw):
    return hashlib.sha1(b'blob '+str(len(raw)).encode()+b'\0'+raw).hexdigest()

def checked(path, expected):
    raw=path.read_bytes()
    # Git on Windows may check out CRLF. Accept the verified LF blob, and generate LF output.
    for candidate in (raw,raw.replace(b'\r\n',b'\n')):
        if sha(candidate)==expected:return candidate
    raise ValueError(f'{path} differs from the known baseline ({sha(raw)} != {expected})')

def replace(src,old,new):
    if src.count(old)!=1:raise ValueError(f'Expected exactly one anchor: {old[:100]!r}')
    return src.replace(old,new,1)

def patch_main(s):
    s=replace(s,'var playlists by remember {mutableStateOf(desktopLibrary.playlists())}', 'var playlists by remember {mutableStateOf<List<DesktopPlaylist>>(emptyList())}')
    s=replace(s,'var message by remember { mutableStateOf<String?>(null) }', '''var message by remember { mutableStateOf<String?>(null) }
    // One mutation lane for playlist UI and backup import. JDBC work never blocks Compose's UI thread.
    val libraryMutationLock = remember { kotlinx.coroutines.sync.Mutex() }
    var libraryLoaded by remember { mutableStateOf(false) }
    fun mutateLibrary(operation: () -> List<DesktopPlaylist>) {
        scope.launch {
            libraryMutationLock.lock()
            try {
                playlists = withContext(Dispatchers.IO) { operation() }
                libraryLoaded = true
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (failure: Exception) { message = "Library operation failed (${failure.javaClass.simpleName}); existing data was retained." }
            finally { libraryMutationLock.unlock() }
        }
    }
    LaunchedEffect(desktopLibrary) { mutateLibrary { desktopLibrary.playlists() } }''')
    s=replace(s,'playlists=desktopLibrary.create(name,emptyList());name=""','val title=name;mutateLibrary { desktopLibrary.create(title,emptyList()) };name=""')
    s=replace(s,'enabled=name.isNotBlank()){Text("Create")}', 'enabled=libraryLoaded && name.isNotBlank()){Text("Create")}')
    s=replace(s,'playlists=desktopLibrary.remove(p.id)','mutateLibrary { desktopLibrary.remove(p.id) }')
    s=replace(s,'playlists=desktopLibrary.update(p.id,p.tracks+path)','mutateLibrary { desktopLibrary.addTrack(p.id,path) }')
    s=replace(s,'playlists=desktopLibrary.update(id,playlists.firstOrNull{it.id==id}?.tracks.orEmpty().filterNot{it==path})','mutateLibrary { desktopLibrary.removeTrack(id,path) }')
    s=replace(s,'playlists=desktopLibrary.update(p.id,p.tracks+it)','val key=it;mutateLibrary { desktopLibrary.addTrack(p.id,key) }')
    # Backup imports return the current DB playlist snapshot and must not race an older UI operation.
    s=replace(s,'scope.launch { try { val imported=withContext(Dispatchers.IO){backup.importBackup(picker.selectedFile)};', 'scope.launch { libraryMutationLock.lock();try { val imported=withContext(Dispatchers.IO){backup.importBackup(picker.selectedFile)};')
    s=replace(s,'playlists=imported.playlists;store.list("favorites"', 'playlists=imported.playlists;libraryLoaded=true;store.list("favorites"')
    s=replace(s,'} catch(e:Exception){message="Backup import failed (${e.javaClass.simpleName})"} }})','} catch(e:kotlinx.coroutines.CancellationException){throw e} catch(e:Exception){message="Backup import failed (${e.javaClass.simpleName})"} finally {libraryMutationLock.unlock()} }})')
    # Prevent failed library migration from terminating the Compose coroutine during a listening event.
    s=replace(s,'if(elapsed>0) withContext(kotlinx.coroutines.NonCancellable+Dispatchers.IO) { desktopLibrary.mergePlays(listOf(DesktopPlay(key.removePrefix("ytm:"),startedAt,elapsed))) }', '''if(elapsed>0) {
                    val saved = withContext(kotlinx.coroutines.NonCancellable+Dispatchers.IO) {
                        runCatching { desktopLibrary.mergePlays(listOf(DesktopPlay(key.removePrefix("ytm:"),startedAt,elapsed))) }
                    }
                    if(saved.isFailure) message="Listening history could not be saved; existing library data was retained."
                }''')
    return s

def plan():
    source={p:checked(p,h) for p,h in EXPECTED.items()}
    canonical=[line.split() for line in (PAYLOAD/'canonical.tsv').read_text().splitlines() if line.strip()]
    assert len(canonical)==33 and len({p for p,h in canonical})==33
    deletes=[]
    for rel,h in canonical:
        checked(AND/rel,h); checked(DESK/rel,h); deletes.append(DESK/rel)
    writes={}
    def put(path, text):writes[path]=text.encode('utf-8') if isinstance(text,str) else text
    build=source[BUILD].decode()
    build=replace(build,'// All portable sources are frozen in this independent desktop source root.\n// No Android source or resource paths are consulted during a desktop build.',(PAYLOAD/'canonical.gradle.fragment').read_text().strip())
    put(BUILD,build)
    put(MANIFEST,''.join(f'{p}\n' for p,h in canonical))
    instructions=source[Path('desktop/BUILD.md')].decode()
    instructions=replace(instructions,'The desktop directory contains its own settings, build configuration, sources and license. It can be copied out of the Android repository. No Android source or SDK is read.', 'The desktop directory contains its own settings, build configuration and license. Keep it within the full Prism Glass checkout: the allowlisted canonical Kotlin sources are read from the adjacent app source tree. No Android SDK or Android Gradle plugin is needed.')
    instructions=replace(instructions,'The existing JSON/SQLite desktop storage is not Room JVM/DataStore.', 'Playlists and portable listening events use a versioned SQLite database with transactional legacy migration; other desktop settings and collections still use the existing properties store. Full Room Multiplatform parity is not yet implemented.')
    put(Path('desktop/BUILD.md'),instructions)
    removed={f'src/main/kotlin/com/prism/music/{p}' for p,h in canonical}
    put(SHA,''.join(line for line in source[SHA].decode().splitlines(keepends=True) if not line.strip() or line.strip().split()[-1] not in removed))
    put(SNAP,'''# Desktop portable sources — reconstruction checkpoint 1

The allowlist in `PORTABLE-SOURCES.txt` contains 33 Kotlin source files that were byte-identical between Android and Windows at the verified Build 7 baseline. The desktop Gradle build now consumes those tracked Android sources through the generated `build/generated/prismPortable/kotlin` source set. They are not maintained as separate copies. The independent desktop Gradle project does not configure AGP or depend on Android resources or SDK.

Remaining platform-specialized and adapted files are still in `desktop/src/main/kotlin/com/prism/music/`; their existing checksums are retained in `PORTABLE-SNAPSHOT.sha256`. This is a transitional JVM source-set boundary, not a completed Kotlin Multiplatform architecture or feature-parity claim. Refactoring differing implementations, platform interfaces, and live engine integration is outstanding. Keep the original license and attribution.
''')
    store=replace(source[DAPP/'DesktopStore.kt'].decode(),'private val file=File(dir,"desktop.properties")','private val file=File(dir,"desktop.properties")\n    fun libraryDatabaseFile(): File = File(dir,"library.sqlite3")')
    put(DAPP/'DesktopStore.kt',store)
    put(DAPP/'DesktopLibrary.kt',(PAYLOAD/'DesktopLibrary.kt').read_bytes())
    put(DAPP/'Main.kt',patch_main(source[DAPP/'Main.kt'].decode()))
    put(Path('desktop/src/test/kotlin/com/prism/desktop/DesktopLibraryDatabaseTest.kt'),(PAYLOAD/'DesktopLibraryDatabaseTest.kt').read_bytes())
    for path in (ROOT/'checkpoint1-records').iterdir():put(Path('docs/windows-rebuild')/path.name,path.read_bytes())
    for p in writes:
        if p not in source and p.exists():raise ValueError(f'Refusing to overwrite non-baseline file {p}')
    return writes,deletes

def main():
    parser=argparse.ArgumentParser();parser.add_argument('--check',action='store_true');args=parser.parse_args()
    if Path(git('rev-parse','--show-toplevel')).resolve()!=Path.cwd().resolve():raise ValueError('Run at Prism Glass repository root')
    if git('branch','--show-current')!='windows-reconstruction':raise ValueError('Create/switch to the dedicated windows-reconstruction branch first')
    subprocess.check_call(['git','merge-base','--is-ancestor',BASE,'HEAD'])
    if git('status','--porcelain','--untracked-files=no'):raise ValueError('Tracked changes must be committed or stashed; commit the tablet patch separately first')
    writes,deletes=plan()
    if args.check:
        print(f'Baseline checks passed: {len(writes)} files to write and {len(deletes)} byte-identical desktop duplicates to remove. No changes made.');return
    backup={p:p.read_bytes() for p in set(writes)|set(deletes) if p.exists()}
    try:
        for p,raw in writes.items():p.parent.mkdir(parents=True,exist_ok=True);p.write_bytes(raw)
        for p in deletes:p.unlink()
    except BaseException:
        for p in writes:
            if p not in backup and p.exists():p.unlink()
        for p,raw in backup.items():p.parent.mkdir(parents=True,exist_ok=True);p.write_bytes(raw)
        raise
    print(f'Applied {len(writes)} writes and {len(deletes)} duplicate removals; no Git commit or push performed.')

if __name__=='__main__':
    try:main()
    except (ValueError,OSError,subprocess.CalledProcessError) as exc:print(f'Not applied: {exc}',file=sys.stderr);sys.exit(1)
