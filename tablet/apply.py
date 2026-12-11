#!/usr/bin/env python3
"""Apply the tablet refinement to the verified Prism Glass Build 7 source.
No network, git push, version/signing changes, or destructive cleanup.
"""
from pathlib import Path
import argparse
import hashlib
import subprocess
import sys

BASE = '152e637e19d6c0aeeb5abcb53ada3066b19d1d4f'
PACKAGE = Path(__file__).resolve().parent / 'payload'
SOURCE = Path('app/src/main/java/com/prism/music')
TESTS = Path('app/src/test/java/com/prism/music')
EXPECTED = {
    SOURCE / 'MainActivity.kt': '0dba53c7a76facda9d9e1d9493d0a1f8faddd58b',
    SOURCE / 'TabletWorkspace.kt': '7a00c058cbdad73850ae4a08c52090b38f5a0d8a',
}

def blob_sha(raw):
    return hashlib.sha1(b'blob ' + str(len(raw)).encode() + b'\0' + raw).hexdigest()

def replace_once(src, old, new):
    count = src.count(old)
    if count != 1:
        raise ValueError(f'Expected one source anchor, got {count}: {old[:120]!r}')
    return src.replace(old, new, 1)

def patch_main(s):
    # Landscape is an adjacent workspace; keep the portrait Settings preview as it was.
    s = replace_once(s,
        'val tabletPreview = tabletLayout && tabletAccountOpen && !playerOpen',
        'val tabletPreview = tabletLayout && tabletPortrait && tabletAccountOpen && !playerOpen')
    # Do not blanket-disable the visible landscape browsing pane while the player is transitioning.
    s = replace_once(s, 'val underPlayer = Modifier.coveredByPlayer(covered)',
        'val underPlayer = Modifier.coveredByPlayer(covered && (!tabletLayout || tabletPortrait || immersiveProgress >= .98f))')
    # Keep route-exit tween on the phone, but don't jump a partially expanded tablet field to 100% on pop.
    s = replace_once(s, 'val searchProgress = remember(searchAnimated, searchBack) { derivedStateOf {\n            if (searchTracking) searchBack.value else searchRouteExit?.value ?: searchAnimated.value',
        'val searchProgress = remember(searchAnimated, searchBack, tabletLayout) { derivedStateOf {\n            if (searchTracking) searchBack.value else if (tabletLayout) searchAnimated.value else searchRouteExit?.value ?: searchAnimated.value')
    s = replace_once(s, 'PredictiveBackHandler(searchExpanded && !searchActive && !playerOpen && !keyboardVisible)',
        'PredictiveBackHandler(!tabletLayout && searchExpanded && !searchActive && !playerOpen && !keyboardVisible)')
    # Use the same stage-one action from any tablet Search selection, including lens drags.
    s = replace_once(s, 'if (searchActive) com.prism.music.ui.screens.SearchTabRetap.trigger()\n                else if (useRail) activateSearch(false)',
        'if (searchActive) com.prism.music.ui.screens.SearchTabRetap.trigger()\n                else if (tabletLayout) { searchExpanded = !searchExpanded }\n                else if (useRail) activateSearch(false)')
    s = replace_once(s, 'searchActive = searchActive, searchFraction = searchProgress.value, session = searchSession,\n                                        initialFocus = searchFocus, initialVoice = searchVoice,',
        'searching = searchChrome, searchActive = searchActive, searchFraction = searchProgress.value, session = searchSession,\n                                        activationAllowed = !searchTracking, initialFocus = searchFocus, initialVoice = searchVoice,')
    s = replace_once(s, 'onSelect = selectTab, onSearch = { activateSearch(false) }, onCloseSearch = closeSearch)',
        'onSelect = selectTab, onSearch = { if (searchChrome) closeSearch() else searchExpanded = true },\n                                        onOpenSearch = { voice -> if (!searchTracking) activateSearch(voice) }, onCloseSearch = closeSearch)')
    # The setting pane may be adjacent to search, but must not consume its Back action.
    s = replace_once(s, 'BackHandler(tabletAccountOpen && !playerOpen && !keyboardVisible)',
        'BackHandler(tabletAccountOpen && !playerOpen && !keyboardVisible && !searchChrome)')
    # Remove the player child entirely when its animated window is hidden. The compact mini remains separate.
    s = replace_once(s, 'else tabletDockedLogical || rightProgress > .025f || immersiveProgress > .025f))) && song != null,',
        'else rightProgress > .005f || immersiveProgress > .025f))) && song != null,')
    # Keep original rounded clip and padding; the tablet modifier clips the measured viewport as well.
    s = replace_once(s, '                com.prism.music.ui.player.CoverFlightLayer(song?.let { com.prism.music.data.PlaylistCovers.artOf(it) })',
        '''                // Register after the adjacent panes so their internal Back handlers cannot steal Search's Back.
                // The platform IME handles Back first while visible; dismissing it does not close the route.
                androidx.activity.compose.PredictiveBackHandler(tabletLayout && searchChrome && !playerOpen && !keyboardVisible) { events ->
                    searchBack.snapTo(searchAnimated.value.coerceIn(0f, 1f))
                    val startProgress = searchBack.value
                    searchTracking = true
                    val settle = if (settings.reduceMotion) snap<Float>() else spring<Float>(dampingRatio = .84f, stiffness = Spring.StiffnessMediumLow)
                    try {
                        events.collect { event -> if (!settings.reduceMotion) searchBack.snapTo(startProgress * (1f - event.progress.coerceIn(0f, 1f))) }
                        closeSearch()
                        searchBack.animateTo(0f, settle)
                        // Avoid handing back to the ordinary spring until it also reaches the endpoint.
                        kotlinx.coroutines.withTimeoutOrNull(700) {
                            while (searchAnimated.value > .015f) androidx.compose.runtime.withFrameNanos { }
                        }
                    } catch (cancel: kotlinx.coroutines.CancellationException) {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                            searchBack.animateTo(searchAnimated.value.coerceIn(0f, 1f), settle)
                        }
                        throw cancel
                    } finally { searchTracking = false }
                }
                com.prism.music.ui.player.CoverFlightLayer(song?.let { com.prism.music.data.PlaylistCovers.artOf(it) })''')
    return s

def patch_workspace(s):
    s = replace_once(s, 'import androidx.compose.ui.graphics.SolidColor\n',
        'import androidx.compose.ui.graphics.SolidColor\nimport androidx.compose.ui.graphics.graphicsLayer\n')
    s = replace_once(s, 'internal fun Modifier.tabletPaneBounds(dockedWidth: Dp, dockProgress: Float, immersiveProgress: Float): Modifier = layout { measurable, constraints ->',
        '''// The layer clips hit testing as well as drawing to the measured visible viewport,
// even though the stable child is still measured at its full height.
internal fun Modifier.tabletPaneBounds(dockedWidth: Dp, dockProgress: Float, immersiveProgress: Float): Modifier = clipToBounds().layout { measurable, constraints ->''')
    start = '/** Single optical capsule. Its elastic selection lens is a sibling of the capsule, not another source. */'
    end = '/** Temporary profile/category sidebar. Existing Settings pages remain the single owners of preferences. */'
    if s.count(start) != 1 or s.count(end) != 1:
        raise ValueError('TabletWorkspaceNavigation source boundaries differ')
    a, b = s.index(start), s.index(end)
    if b <= a:
        raise ValueError('Invalid function boundaries')
    return s[:a] + (PACKAGE / 'TabletWorkspaceNavigation.kt.fragment').read_text(encoding='utf-8') + s[b:]

def prepare(root):
    changes = {}
    for rel, expected in EXPECTED.items():
        path = root / rel
        data = path.read_bytes()
        normalized = data.replace(b'\r\n', b'\n')
        actual = blob_sha(normalized)
        if actual != expected:
            raise ValueError(f'{rel} does not match the verified baseline (got {actual}, expected {expected}). No files changed.')
        text = normalized.decode('utf-8')
        transformed = patch_main(text) if rel.name == 'MainActivity.kt' else patch_workspace(text)
        raw = transformed.encode('utf-8')
        changes[path] = raw.replace(b'\n', b'\r\n') if b'\r\n' in data else raw
    for rel, payload in [(SOURCE/'TabletSearchMorph.kt', 'TabletSearchMorph.kt'),(TESTS/'TabletSearchMorphTest.kt', 'TabletSearchMorphTest.kt')]:
        path = root / rel
        if path.exists():
            raise ValueError(f'{rel} already exists. No files changed.')
        changes[path] = (PACKAGE / payload).read_bytes()
    return changes

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--repo', type=Path, default=Path.cwd(), help='Existing Prism-Glass clone root')
    parser.add_argument('--check', action='store_true', help='Validate and prepare all changes without writing')
    args = parser.parse_args()
    root = args.repo.resolve()
    try:
        head = subprocess.check_output(['git','-C',str(root),'rev-parse','HEAD'], text=True).strip()
        if head != BASE:
            raise ValueError(f'HEAD is {head}; expected {BASE}. Use the verified source checkout; no files changed.')
        if subprocess.check_output(['git','-C',str(root),'status','--porcelain','--untracked-files=no'], text=True).strip():
            raise ValueError('Tracked working tree has changes. Commit/stash those separately; no files changed.')
        changes = prepare(root)
        if not args.check:
            for path, data in changes.items():
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_bytes(data)
        for path in changes:
            print(('CHECK ' if args.check else 'UPDATE ') + str(path.relative_to(root)))
        print('Baseline and all anchors verified.' if args.check else 'Applied four tablet-only files. Review git diff before committing.')
    except (OSError, ValueError, subprocess.CalledProcessError) as error:
        print(f'ERROR: {error}', file=sys.stderr)
        return 1
    return 0

if __name__ == '__main__':
    sys.exit(main())
