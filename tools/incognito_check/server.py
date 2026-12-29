"""A page that leaves behind everything a site can leave (docs/agents/INCOGNITO.md). python tools/incognito_check/server.py: a server on 8771;
to the phone: adb reverse tcp:8771 tcp:8771. Addresses: http://<mark>.localhost:8771/page; search the program's files for the mark afterwards."""
import http.server, time
PAGE = b"""<!doctype html><title>TITLE-MARK</title><meta name=viewport content="width=device-width"><link rel=icon href="/icon.png">
<h1>MARK</h1><a href="/next">next</a> <a id=blank target=_blank href="/next">new</a><input id=f><img src="/pic.svg"><script src="/cached.js"></script><script>
window.left = (async () => {
  const m = 'MARK', out = {had: {cookie: document.cookie, local: localStorage.m || null}};
  out.had.caches = (await caches.keys()).join(); out.had.db = (await indexedDB.databases()).map(d => d.name).join();
  document.cookie = 'm=' + m + '; max-age=99999; path=/'; localStorage.m = m; sessionStorage.m = m;
  const db = await new Promise((ok, no) => { const r = indexedDB.open('db-' + m, 1); r.onupgradeneeded = () => r.result.createObjectStore('s'); r.onsuccess = () => ok(r.result); r.onerror = no; });
  await new Promise(ok => { const t = db.transaction('s', 'readwrite'); t.objectStore('s').put(m.repeat(50), 'k'); t.oncomplete = ok; });
  await (await caches.open('cache-' + m)).put('/kept', new Response(m.repeat(50)));
  try { const f = await (await navigator.storage.getDirectory()).getFileHandle('opfs-' + m, {create: true}); const w = await f.createWritable(); await w.write(m); await w.close(); out.opfs = 1; } catch (e) { out.opfs = '' + e; }
  try { await navigator.serviceWorker.register('/sw.js'); await navigator.serviceWorker.ready; out.sw = 1; } catch (e) { out.sw = '' + e; }
  document.body.append(' done ' + JSON.stringify(out)); window.result = JSON.stringify(out); return out;
})();
</script>"""

class H(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        mark = self.headers.get('Host', '').split('.localhost')[0]
        path, cookie = self.path.split('?')[0], self.headers.get('Cookie')
        more, mime, slow = {}, 'text/html', 0
        if path in ('/page', '/next'): data = PAGE.replace(b'MARK', mark.encode())
        # A dark page that is late: nothing white may be seen before it.
        elif path == '/dark': time.sleep(1.5); data = b'<!doctype html><title>dark</title><meta name=viewport content="width=device-width"><style>body{background:#111;color:#eee}a{display:block;padding:20px;font-size:20px}</style><h1>dark</h1><a href=/next>link <b>text</b></a><a href=/next><img src=/pic.svg></a><a href="tel:+123">call</a><a href="mailto:a@b.c">mail</a>'
        # For the small window: any clip with sound as .cache/site/v.mp4; it plays almost silently.
        # For tools/ext_check/c, which stops whatever has `spy-blocked` in its address: from the page, from a frame and from a service worker.
        elif path == '/ext': data = b'<!doctype html><title>TITLE-MARK</title><meta name=viewport content="width=device-width"><h1>MARK</h1><script src="/spy-blocked.js"></script><iframe src="/ext-frame"></iframe><script>navigator.serviceWorker.register("/ext-sw.js").then(()=>navigator.serviceWorker.ready).then(r=>{navigator.serviceWorker.onmessage=e=>{window.worker=e.data};r.active.postMessage(1)});window.page=window.got?"loaded":"blocked"</script>'.replace(b'MARK', mark.encode())
        elif path == '/ext-frame': data = b'<!doctype html>frame'
        elif path == '/ext-sw.js': data, mime = b"self.addEventListener('message', e => fetch('/spy-blocked-by-worker').then(r => r.ok ? 'loaded' : 'blocked', () => 'blocked').then(x => e.source.postMessage(x)))", 'text/javascript'
        elif path.startswith('/spy-blocked'): data, mime, more = b'window.got = 1', 'text/javascript', {'Cache-Control': 'no-store'}
        elif path == '/video': data = b'<!doctype html><title>video</title><meta name=viewport content="width=device-width"><video id=v src=/v.mp4 width=320 loop playsinline></video><br><button style="font-size:30px" onclick="v.volume=.01;v.play()">play</button><a href=/file download=note.txt style="display:block;margin:30px;font-size:24px">file</a>'
        elif path == '/v.mp4': mime = 'video/mp4'; data = open('.cache/site/v.mp4', 'rb').read()
        elif path == '/file': mime = 'application/octet-stream'; data = b'x' * 2000
        elif path == '/cached.js': data, mime, more = b'// cached ' + mark.encode() * 200, 'text/javascript', {'Cache-Control': 'max-age=99999'}
        elif path == '/sw.js': data, mime = b"self.addEventListener('fetch', () => {}) // " + mark.encode(), 'text/javascript'
        elif path == '/pic.svg': data, mime, more = b"<svg xmlns='http://www.w3.org/2000/svg' width='50' height='50'><circle r='25' cx='25' cy='25' fill='red'/></svg>", 'image/svg+xml', {'Cache-Control': 'max-age=99999'}
        elif path == '/file': data, mime, more = ('cookie: %s' % cookie).encode(), 'application/octet-stream', {'Content-Disposition': 'attachment; filename="mb-incognito-check.txt"'}
        elif path == '/slow': data, mime, more, slow = b'x' * 200, 'application/octet-stream', {'Content-Disposition': 'attachment; filename="mb-incognito-slow.txt"'}, 0.1
        else:
            print('404', mark, path, flush=True); self.send_response(404); self.send_header('Content-Length', '0'); self.end_headers(); return
        print(mark, path, 'cookie=%s' % cookie, 'referer=%s' % self.headers.get('Referer'), flush=True)
        self.send_response(200)
        for k, v in {'Content-Type': mime, 'Content-Length': len(data), 'Cache-Control': 'max-age=99999', **more}.items(): self.send_header(k, str(v))
        self.end_headers()
        for i in range(0, len(data), 1 if slow else len(data)): self.wfile.write(data[i:i + (1 if slow else len(data))]); self.wfile.flush(); time.sleep(slow)
    def log_message(self, *a): pass

http.server.ThreadingHTTPServer(('127.0.0.1', 8771), H).serve_forever()
