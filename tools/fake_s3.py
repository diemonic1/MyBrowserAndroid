"""Поддельное хранилище S3 для проверок синхронизации (docs/agents/SYNC.md). Только 127.0.0.1, данные в памяти, подпись проверяется.

python tools/fake_s3.py файл-настроек порт   — ключи: key, secret, bucket, region
Управление (без подписи): /_ls — файлы, /_log — журнал и его очистка, /_mode?... — сбои: fail=код или drop (оборвать), after=сколько
запросов ещё пропустить, only=метод, delay=секунды на запрос; без параметров — всё в порядке. /_exit — остановить.
"""
import datetime, hashlib, hmac, os, sys, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qsl, quote, unquote, urlsplit
from xml.sax.saxutils import escape

conf = dict(l.strip().split('=', 1) for l in open(sys.argv[1], encoding='utf-8') if '=' in l)
files, log, mode, lock = {}, [], {}, threading.Lock()


def sign(method, path, query, headers, amz, scope_date):
    names = 'host;x-amz-content-sha256;x-amz-date'
    canonical = '\n'.join([method, path, query, *(f'{n}:{headers.get(n, "")}' for n in names.split(';')), '', names, headers.get('x-amz-content-sha256', '')])
    scope = f'{scope_date}/{conf["region"]}/s3/aws4_request'
    text = f'AWS4-HMAC-SHA256\n{amz}\n{scope}\n{hashlib.sha256(canonical.encode()).hexdigest()}'
    key = ('AWS4' + conf['secret']).encode()
    for part in (scope_date, conf['region'], 's3', 'aws4_request'):
        key = hmac.new(key, part.encode(), hashlib.sha256).digest()
    return f'AWS4-HMAC-SHA256 Credential={conf["key"]}/{scope}, SignedHeaders={names}, Signature={hmac.new(key, text.encode(), hashlib.sha256).hexdigest()}'


class Handler(BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'

    def log_message(self, *a): pass

    def reply(self, status, body=b'', **headers):
        self.send_response(status)
        for k, v in headers.items(): self.send_header(k, v)
        if status not in (204, 304): self.send_header('Content-Length', str(len(body)))
        self.end_headers()
        if status not in (204, 304): self.wfile.write(body)

    def error(self, status, code):
        self.reply(status, f'<?xml version="1.0"?><Error><Code>{code}</Code><Message>{code}</Message></Error>'.encode())

    def control(self, url):
        global mode
        q = dict(parse_qsl(url.query))
        if url.path == '/_ls': text = '\n'.join(f'{len(v)} {k}' for k, v in sorted(files.items()))
        elif url.path == '/_log':
            text = '\n'.join(log)
            log.clear()
        elif url.path == '/_mode':
            mode = {**q, 'after': int(q.get('after', 0))}
            text = str(mode)
        elif url.path == '/_exit':
            threading.Thread(target=self.server.shutdown).start()
            text = 'bye'
        else: return self.reply(404)
        self.reply(200, (text + '\n').encode())

    def handle_all(self):
        url = urlsplit(self.path)
        body = self.rfile.read(int(self.headers.get('Content-Length', 0)))
        if url.path.startswith('/_'): return self.control(url)
        m = mode
        if 'delay' in m: time.sleep(float(m['delay']))
        with lock:
            trouble = ('fail' in m or 'drop' in m) and m.get('only', self.command) == self.command
            if trouble and m['after'] > 0:
                m['after'] -= 1
                trouble = False
        name = unquote(url.path)
        stamp = datetime.datetime.now().strftime('%H:%M:%S.%f')[:-3]
        line = f'{stamp} {self.command} {name[len(conf["bucket"]) + 2:]}{"?" + url.query if url.query else ""} {len(body)}'
        if trouble:
            log.append(line + ' СБОЙ')
            if 'drop' in m:
                self.close_connection = True
                return self.connection.close()
            return self.error(int(m['fail']), 'InternalError')
        amz = self.headers.get('x-amz-date', '')
        auth = self.headers.get('Authorization', '')
        if f'Credential={conf["key"]}/' not in auth: status = self.error(403, 'InvalidAccessKeyId') or 403
        elif auth != sign(self.command, url.path, url.query, self.headers, amz, amz[:8]) or self.headers.get('x-amz-content-sha256') != hashlib.sha256(body).hexdigest():
            status = self.error(403, 'SignatureDoesNotMatch') or 403
        elif not (name + '/').startswith(f'/{conf["bucket"]}/'): status = self.error(404, 'NoSuchBucket') or 404
        else: status = self.serve(name[len(conf['bucket']) + 2:], dict(parse_qsl(url.query)), body)
        log.append(f'{line} → {status}')

    def serve(self, key, query, body):
        if self.command == 'PUT':
            files[key] = body
            self.reply(200, ETag=f'"{hashlib.md5(body).hexdigest()}"')
            return 200
        if self.command == 'DELETE':
            files.pop(key, None)
            self.reply(204)
            return 204
        if not key:
            found = ''.join(f'<Contents><Key>{escape(k)}</Key></Contents>' for k in sorted(files) if k.startswith(query.get('prefix', '')))
            self.reply(200, f'<?xml version="1.0"?><ListBucketResult><IsTruncated>false</IsTruncated>{found}</ListBucketResult>'.encode())
            return 200
        data = files.get(key)
        if data is None:
            self.error(404, 'NoSuchKey')
            return 404
        etag = f'"{hashlib.md5(data).hexdigest()}"'
        if self.headers.get('If-None-Match') == etag:
            self.reply(304, ETag=etag)
            return 304
        self.reply(200, data, ETag=etag)
        return 200

    do_GET = do_PUT = do_DELETE = handle_all


ThreadingHTTPServer(('127.0.0.1', int(sys.argv[2])), Handler).serve_forever()
