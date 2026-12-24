#!/usr/bin/env python3
"""Check actual APK contents, not just the source tree; AAPT can drop _app directories."""
import hashlib,json,pathlib,sys,zipfile
root=pathlib.Path(__file__).resolve().parents[1]
path=pathlib.Path(sys.argv[1]) if len(sys.argv)>1 else root/'app/build/outputs/apk/debug/app-debug.apk'
from verify_packaging import verify_packaging
verify_packaging(path)
snapshot=json.loads((root/'app/src/main/assets/site/snapshot.json').read_text())
with zipfile.ZipFile(path) as apk:
    assert apk.testzip() is None
    for name,meta in snapshot['assets'].items():
        assert hashlib.sha256(apk.read('assets/site'+name)).hexdigest()==meta['sha256'],name
    for script in ('android-site.js','android-debug.js','android-subtitles.js','android-ready.js'):
        assert apk.read('assets/'+script)==(root/'app/src/main/assets'/script).read_bytes()
    dex=b''.join(apk.read(name) for name in apk.namelist() if name.endswith('.dex'))
    # Catch a stale incremental DEX even when the new manifest/version was packaged.
    for cls in ('AuthPolicy','AuthSession','BrowserLinks','AuthWindow','ReleaseAnnouncement','SubtitleBridge','SubtitlePolicy','LogCoalescer','AppNetwork','AppDnsResolver','LocalDnsProxy','NetworkUi','SiteBridge','PublicResources','PublicResourcePolicy','PopupPolicy','RustCore','StartupGate','StartupSplash','HolidayLights','HolidayBackdrop','AppToolsPage','WinkingLogoView'):
        assert ('Lpk/cinejoy/app/'+cls+';').encode() in dex,'Missing compiled class: '+cls
    for marker in (b'stream-cast', b'stream-player', b'__cinejoyCastStatus', b'__cinejoyCastItem', b'__cinejoyCastPosition', b'__cinejoyStreamSubtitles'):
        assert marker in dex and marker in apk.read('assets/android-site.js'), 'Missing streaming Cast bridge'
    assert b'changelog.json' in dex and b'seen-install' in dex
    assert apk.read('assets/changelog.json') == (root/'app/src/main/assets/changelog.json').read_bytes()
    assert b'Lpk/cinejoy/app/LicenseCredits;' in dex
    assert apk.read('assets/licenses/CineJoy-MIT.txt') == (root/'LICENSE').read_bytes()
    for catalog in ('licenses/android.json', 'licenses/website.json', 'rust-licenses/inventory.json'):
        folder = str(pathlib.PurePosixPath(catalog).parent)
        for credit in json.loads(apk.read('assets/'+catalog)):
            assert credit['licenseFiles'], credit['name']
            for name in credit['licenseFiles']:
                assert apk.read(f'assets/{folder}/{name}').strip(), name
    assert b'Lpk/cinejoy/app/DownloadProbe;' in dex
    for cls in ('AppUpdateUi', 'GitHubUpdates'):
        assert ('Lpk/cinejoy/app/'+cls+';').encode() in dex, 'Missing compiled updater class: '+cls
    for cls in ('DownloadLibrary', 'DownloadMetadata', 'DownloadService', 'ManagedDownloads', 'DownloadRanges', 'DownloadRateLimit', 'DownloadMedia', 'DownloadTransfer', 'InternalPlayerActivity'):
        assert ('Lpk/cinejoy/app/'+cls+';').encode() in dex, 'Missing download playback class: '+cls
    for cls in ('Media3InternalPlayer', 'InternalVideoView', 'InternalPlayerControls', 'PlayerScreenCast', 'CineJoyCastOptions', 'DirectCast', 'CastFileServer', 'CastItem'):
        assert f'Lpk/cinejoy/app/{cls};'.encode() in dex
    assert all(label in dex for label in (b'Crop to fill', b'Stretch to fill', b'Screen brightness', b'Unlock controls'))
    assert b'Landroidx/media3/exoplayer/ExoPlayer;' in dex and b'Landroidx/media3/ui/SubtitleView;' in dex
    assert b'Lpk/cinejoy/app/FloatingMenu;' not in dex
    assert b'This link needs a browser or another app.' not in dex
    native=apk.read('lib/arm64-v8a/libcinejoy_core.so')
    for endpoint in (b'https://dns.adguard-dns.com/dns-query',b'https://freedns.controld.com/p2',b'https://dns.quad9.net/dns-query'):
        assert endpoint in native,'Missing resolver endpoint in Rust core'
    assert b'Lpk/cinejoy/app/PipBridge;' not in dex
    assert 'assets/android-pip.js' not in apk.namelist()
    assert b'Subtitle ready' in dex and b'Repeated ' in dex
    assert b'Finish sign-in' in dex and b'Use browser instead' in dex
    assert b'Opening links' in dex and b'Rejected unmatched, expired or already used' in dex
print(f'PASS: compiled auth/link handlers, APK ZIP integrity, adapter equality and all {len(snapshot["assets"])} packaged asset hashes')

import subprocess
subprocess.run([sys.executable,str(root/'tools/verify_native.py'),str(path)],check=True)
