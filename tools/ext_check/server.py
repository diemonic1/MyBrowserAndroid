"""Pages and three own extensions (c is for incognito) for checking on the phone (docs/agents/EXTENSIONS.md). python tools/ext_check/server.py: a server on 8770;
with the argument build, only assemble the zips into .cache/ext/test (and show their ids and keys)."""
import base64, hashlib, http.server, os, sys, zipfile
HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, '..', '..', '.cache', 'ext', 'test')
KEYS = {n: ('mybrowser test extension ' + n).encode() for n in 'abc'}
IDS = {n: ''.join(chr(97 + int(c, 16)) for c in hashlib.sha256(k).hexdigest()[:32]) for n, k in KEYS.items()}

def build(version=None):
    os.makedirs(OUT, exist_ok=True)
    for n in 'abc':
        with zipfile.ZipFile(os.path.join(OUT, n + '.zip'), 'w', zipfile.ZIP_DEFLATED) as z:
            for d, _, files in os.walk(os.path.join(HERE, n)):
                for f in sorted(files):
                    p = os.path.join(d, f)
                    data = open(p, 'rb').read().replace(b'A_ID', IDS['a'].encode())
                    if version and f == 'manifest.json': data = data.replace(b'"version": "1.0"', b'"version": "%s"' % version.encode())
                    z.writestr(zipfile.ZipInfo(os.path.relpath(p, os.path.join(HERE, n)).replace('\\', '/')), data)
        print(n, IDS[n], base64.b64encode(KEYS[n]).decode())

class H(http.server.BaseHTTPRequestHandler):
    def answer(self, data, mime='text/html', code=200, **more):
        self.send_response(code)
        for k, v in {'Content-Type': mime + '; charset=utf-8', 'Content-Length': len(data), 'Cache-Control': 'no-store', **more}.items(): self.send_header(k.replace('_', '-'), str(v))
        self.end_headers(); self.wfile.write(data)
    def do_GET(self):
        p = self.path.split('?')[0]
        page = lambda n: open(os.path.join(HERE, 'pages', n), 'rb').read().replace(b'A_ID', IDS['a'].encode())
        if p in ('/a', '/skip'): self.answer(page('a.html'))
        elif p == '/csp': self.answer(page('a.html'), Content_Security_Policy="default-src 'self'; script-src 'self'; frame-src 'none'")
        elif p == '/report.js': self.answer(page('report.js'), 'text/javascript')
        elif p.startswith('/frame'): self.answer(page('frame.html'))
        elif p == '/perf': self.answer(page('perf.html'))
        elif p == '/hello': self.answer(b'hello', 'text/plain')
        elif p == '/redirect': self.answer(b'', code=302, Location='http://127.0.0.1:8770/hello')
        elif p == '/time': print('TIME', self.path.split('?')[1], flush=True); self.answer(b'')
        else: self.answer(b'', code=404)
    def do_POST(self):
        print(self.rfile.read(int(self.headers['Content-Length'])).decode(), flush=True); self.answer(b'')
    def log_message(self, *a): pass

if sys.argv[1:2] == ['build']: build(*sys.argv[2:3])
else: build(); http.server.ThreadingHTTPServer(('127.0.0.1', 8770), H).serve_forever()
