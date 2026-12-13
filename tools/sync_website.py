#!/usr/bin/env python3
"""Download CineJoy's publicly served static frontend, never media or user data."""
import concurrent.futures,datetime,hashlib,json,pathlib,re,urllib.parse,sys,subprocess,tempfile
BASE='https://cinejoy.pk'
ROOT=pathlib.Path(__file__).resolve().parents[1]/'app/src/main/assets/site'
ROOT.mkdir(parents=True,exist_ok=True)
def get(path):
    if not path.startswith('/') or '..' in path.split('/'):raise ValueError(path)
    with tempfile.NamedTemporaryFile() as tmp:
        subprocess.run(['curl','-fsSL','--connect-timeout','12','--max-time','60','--retry','1','--retry-max-time','85',BASE+path,'-o',tmp.name],check=True,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
        data=pathlib.Path(tmp.name).read_bytes()
        if len(data)>15*1024*1024:raise ValueError('Static asset unexpectedly large')
        return data
original_html=get('/');html=original_html.decode();sw=get('/service-worker.js').decode()
# The Svelte worker names its cache with the deployment time in milliseconds.
deployment=re.search(r'="([0-9]{13})",\w+=`cache-\$\{',sw)
paths=set(re.findall(r'"(/_app/[^"?]+)"',sw))
paths.update(re.findall(r'"(/[^"?]+\.(?:woff2?|ttf|otf|svg|png|gif|webp|ico|css|json|wasm))"',sw))
paths.update(['/manifest.json','/favicon.svg','/favicon.ico','/apple-touch-icon.png','/pwa-192.png','/pwa-512.png'])
paths.update(re.findall(r'["\'](/_app/[^"\']+)["\']',html))
# Preserve original scripts/layout; native asset interception replaces the site's service worker.
needle="if ('serviceWorker' in navigator) {"
start=html.find(needle)
if start<0:raise RuntimeError('Service worker bootstrap changed: review the HTML before updating')
pos=start+len(needle);depth=1
while depth and pos<len(html):
    if html[pos]=='{':depth+=1
    if html[pos]=='}':depth-=1
    pos+=1
html=html[:start]+html[pos:]
# Unregister a worker left by this app's live-website mode.
cleanup="<script>if('serviceWorker' in navigator){navigator.serviceWorker.getRegistrations().then(rs=>rs.forEach(r=>r.unregister())).catch(()=>{});}</script>"
html=html.replace('</head>',cleanup+'</head>')
(ROOT/'index.html').write_text(html)
(ROOT/'upstream-index.html.txt').write_bytes(original_html)
(ROOT/'upstream-service-worker.js.txt').write_text(sw)
errors=[];results={};done=set()
def download(path):
    if not path.startswith('/') or '..' in path.split('/'):raise ValueError(path)
    out=ROOT/path.lstrip('/');out.parent.mkdir(parents=True,exist_ok=True)
    data=out.read_bytes() if out.exists() and path.startswith('/_app/immutable/') else get(path)
    out.write_bytes(data)
    return path,data
while paths-done:
    pending=sorted(paths-done)
    with concurrent.futures.ThreadPoolExecutor(max_workers=10) as pool:
        futures={pool.submit(download,p):p for p in pending}
        for f in concurrent.futures.as_completed(futures):
            p=futures[f];done.add(p)
            try:
                path,data=f.result();results[path]={'sha256':hashlib.sha256(data).hexdigest(),'bytes':len(data)}
                if path.endswith(('.css','.js')):
                    text=data.decode()
                    if path.endswith(".js"):
                        text=re.sub(r'''(?<![A-Za-z0-9_])["']\.\./assets/ratings/[a-z0-9-]+\.svg["'](?=\s*:)''', '""', text)
                    references=re.findall(r'''["']((?:\./|\.\./|/)[^"'\s]+\.(?:js|css|json|woff2?|ttf|otf|svg|png|gif|webp|ico|wasm)(?:\?[^"'\s]*)?)["']''',text)
                    if path.endswith('.css'):
                        references+=re.findall(r'url\(["\']?([^\)"\']+)',text)
                    for asset in references:
                        # Embedded SVG fragment references are not standalone files.
                        if urllib.parse.unquote(asset).startswith(('#','data:')):continue
                        full=urllib.parse.urljoin(BASE+path,asset)
                        if urllib.parse.urlsplit(full).netloc=='cinejoy.pk': paths.add(urllib.parse.urlsplit(full).path)
                if len(results)%25==0:print('Downloaded',len(results),'assets',flush=True)
            except Exception as e:errors.append((p,str(e)));print('Failed',p,type(e).__name__,flush=True)
if errors:
    (ROOT/'download-errors.json').write_text(json.dumps(errors,indent=2));raise SystemExit('Asset snapshot incomplete: inspect download-errors.json')
for p in ROOT.rglob('*'):
    if p.is_file() and '/'+p.relative_to(ROOT).as_posix() not in results and p.name not in {'index.html','upstream-index.html.txt','upstream-service-worker.js.txt','snapshot.json'}:p.unlink()
(ROOT/'snapshot.json').write_text(json.dumps({'origin':BASE,'deployed_at_ms':int(deployment[1]) if deployment else 0,'captured_at':datetime.datetime.now(datetime.timezone.utc).isoformat(),'assets':results,'files':len(results),'bytes':sum(x['bytes'] for x in results.values())},indent=2))
icon=ROOT.parents[1]/'res/drawable-nodpi/site_icon.png'
icon.parent.mkdir(parents=True,exist_ok=True);icon.write_bytes((ROOT/'pwa-512.png').read_bytes())
print('Snapshot complete:',len(results),'files,',sum(x['bytes'] for x in results.values()),'bytes',flush=True)
