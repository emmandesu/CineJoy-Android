#!/usr/bin/env python3
"""Verify the asset snapshot and URL boundary without an emulator or Gradle download."""
import sys,hashlib,json,pathlib,re,subprocess,tempfile,urllib.parse,xml.etree.ElementTree as ET,struct
ROOT=pathlib.Path(__file__).resolve().parents[1]
subprocess.run([sys.executable, ROOT/'tools/changelog.py', '--check'], check=True)
SITE=ROOT/'app/src/main/assets/site'
snapshot=json.loads((SITE/'snapshot.json').read_text())
assets=snapshot['assets']
assert snapshot['origin']=='https://cinejoy.pk'
assert len(assets)==snapshot['files']
assert sum(a['bytes'] for a in assets.values())==snapshot['bytes']
for path,meta in assets.items():
    assert path.startswith('/') and '..' not in path.split('/')
    data=(SITE/path[1:]).read_bytes()
    assert len(data)==meta['bytes'],path
    assert hashlib.sha256(data).hexdigest()==meta['sha256'],path
    if path.endswith(('.js','.css')):assert not data.lstrip().startswith(b'<!doctype'),path
# Check explicit static module and stylesheet dependencies, including lazy routes.
references=0
for file in list((SITE/'_app').rglob('*.js'))+list((SITE/'_app').rglob('*.css'))+[SITE/'index.html']:
    text=file.read_text()
    if file.suffix==".js":
        text=re.sub(r'''(?<![A-Za-z0-9_])["']\.\./assets/ratings/[a-z0-9-]+\.svg["'](?=\s*:)''', '""', text)
    strings=re.findall(r'''["']([^"'\s]+\.(?:js|css|woff2?|ttf|otf|png|svg))(?:\?[^"']*)?["']''',text)
    if file.suffix=='.css':strings+=re.findall(r'''url\(["']?([^\)"']+)''',text)
    for value in strings:
        if urllib.parse.unquote(value).startswith(('#','data:')):continue
        if not value.startswith(('.', '/')):continue
        path=urllib.parse.urlsplit(urllib.parse.urljoin('/'+file.relative_to(SITE).as_posix(),value)).path
        # Some social/favicon metadata may remain network supplied.
        if file.name=='index.html' and not path.startswith('/_app/'):continue
        assert path in assets,(file.name,path)
        references+=1
assert not re.search(r'serviceWorker\s*\.\s*register\s*\(', (SITE/'index.html').read_text())
icon=(ROOT/'app/src/main/res/drawable-nodpi/site_icon.png').read_bytes()
assert icon==(SITE/'pwa-512.png').read_bytes(),'Launcher artwork differs from upstream icon'
assert icon[:8]==b'\x89PNG\r\n\x1a\n'
assert struct.unpack('>II',icon[16:24])==(512,512)
for xml in (ROOT/'app/src/main').rglob('*.xml'):ET.parse(xml)
print(f'PASS: {len(assets)} assets, {references} static references, hashes, XML and official 512px icon')
from rust_host import setup,SOURCE
native=setup()
with tempfile.TemporaryDirectory() as temp:
    subprocess.run(['java','-m','jdk.compiler/com.sun.tools.javac.Main','--release','8','-d',temp,str(SOURCE),str(ROOT/'app/src/main/java/pk/cinejoy/app/NavigationPolicy.java'),str(ROOT/'tools/NavigationPolicyChecks.java'),str(ROOT/'app/src/main/java/pk/cinejoy/app/DownloadPolicy.java'),str(ROOT/'tools/DownloadPolicyChecks.java')],check=True)
    subprocess.run(['java',native,'-cp',temp,'pk.cinejoy.app.NavigationPolicyChecks'],check=True)


    subprocess.run(['java',native,'-cp',temp,'pk.cinejoy.app.DownloadPolicyChecks'],check=True)

ns='{http://schemas.android.com/apk/res/android}'
manifest=ET.parse(ROOT/'app/src/main/AndroidManifest.xml').getroot()
activity=manifest.find(f"application/activity[@{ns}name='.MainActivity']")
assert activity is not None, 'MainActivity is missing from the manifest'
assert {'screenSize','smallestScreenSize','screenLayout','orientation'} <= set(activity.get(ns+'configChanges').split('|'))
assert activity.get(ns+'launchMode')=='singleTask'
assert activity.get(ns+'supportsPictureInPicture') is None
print('PASS: PiP removed; fullscreen resize and single-activity declarations retained')
