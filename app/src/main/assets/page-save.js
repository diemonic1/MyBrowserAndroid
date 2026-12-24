// Сохранение страницы на телефон (web/PageSaver.kt). Живёт в отдельном «мире» страницы, запускается только по просьбе пользователя.
// kind() — игра это (сохранять вместе со скриптами) или обычная страница; collect() — отдаёт программе все её файлы.
(() => {
  if (globalThis.__mbSave) return;
  const port = mybrowserSave, PART = 1 << 20, AT_ONCE = 6, MAX_FILES = 6000, MAX_MISSES = 400;
  const waits = new Map();
  let nextId = 0, stopped = false;

  // Вопрос программе; ответ приходит, когда она записала.
  const ask = (what, more, data) => new Promise(done => {
    const id = ++nextId;
    waits.set(id, done);
    port.postMessage(JSON.stringify({ what, id, ...more }));
    if (data) port.postMessage(data);
  });
  const answered = id => { const w = waits.get(id); waits.delete(id); w && w(); };

  // Файлы идут по одному, по частям: память телефона не бесконечна.
  let line = Promise.resolve();
  const send = (urls, type, headers, data) => (line = line.then(async () => {
    if (stopped) return;
    await ask('file', { urls, type, headers });
    for (let i = 0; i < data.byteLength && !stopped; i += PART) await ask('part', {}, data.slice(i, i + PART));
    if (!stopped) await ask('end', {});
  }));

  const loaded = () => performance.getEntriesByType('resource');
  const cached = async () => {
    const all = [];
    try { for (const name of await caches.keys()) for (const r of await (await caches.open(name)).keys()) if (r.method === 'GET') all.push(r.url); } catch { }
    return all;
  };

  const GAME = /\.(glb|gltf|obj|fbx|wasm|unityweb|pck|mp3|ogg|wav)(\?|$)/i;
  async function kind() {
    const area = innerWidth * innerHeight;
    const canvas = [...document.querySelectorAll('canvas')].some(c => { const r = c.getBoundingClientRect(); return r.width * r.height >= area / 4; });
    const files = new Set([...loaded().map(e => e.name), ...await cached()].filter(u => GAME.test(u)));
    return { app: area >= screen.width * screen.height / 4 && (canvas || files.size >= 3) };
  }

  const EXT = 'js|mjs|cjs|css|json|wasm|png|jpe?g|webp|avif|gif|svg|ico|bmp|ktx2?|basis|dds|tga|hdr|exr|glb|gltf|bin|obj|mtl|fbx|dae|stl|ply|drc|mp3|ogg|oga|wav|m4a|aac|opus|flac|mp4|webm|ttf|otf|woff2?|eot|fnt|atlas|skel|plist|xml|txt|csv|glsl|vert|frag|wgsl|data|mem|unityweb|pck|br|gz|zip|dat|html?|webmanifest|tmx|tsx|ldtk|spine|lottie|riv|moc3';
  const NAMED = new RegExp('["\'`(]([^"\'`()<>\\s\\\\{}$,;]{1,300}?\\.(?:' + EXT + ')(?:\\?[^"\'`()<>\\s\\\\{}]{0,200})?)["\'`)]', 'gi');

  async function collect(app, main) {
    const base = location.href.split('#')[0], seen = new Set(), queue = [], origins = new Set([location.origin]);
    let running = 0, misses = 0;
    // sure — страница это уже загружала; иначе имя найдено в её файлах и может оказаться чем угодно.
    const add = (address, sure, from = document.baseURI) => {
      let u; try { u = new URL(address, from); } catch { return; }
      if (!/^https?:$/.test(u.protocol)) return;
      u.hash = '';
      if (!sure && !origins.has(u.origin) || seen.has(u.href) || seen.size >= MAX_FILES) return;
      seen.add(u.href);
      queue.push([u.href, sure]);
    };
    const scan = (text, from) => {
      for (const [, name] of text.matchAll(NAMED)) {
        add(name, false, from);
        // Скрипты грузят файлы и относительно самой страницы.
        if (!/^(\/|https?:)/i.test(name)) add(name, false);
      }
    };
    const headersOf = r => { const h = {}; for (const [k, v] of r.headers) h[k] = v; return h; };

    async function take(url, sure) {
      if (!sure && misses >= MAX_MISSES) return;
      const own = new URL(url).origin === location.origin;
      let r, data;
      try {
        r = await fetch(url, { cache: 'force-cache', credentials: own ? 'include' : 'omit', signal: AbortSignal.timeout(90000) });
        if (r.ok) data = await r.arrayBuffer();
      } catch {
        // Чужой сайт не даёт читать свои файлы скрипту — их скачает сама программа.
        if (sure && !stopped) await ask('need', { url });
        return;
      }
      const type = r.headers.get('content-type') || '';
      const page = /^text\/html/i.test(type);
      if (!r.ok || page && !sure && !/\.html?($|\?)/i.test(url)) { misses++; return; }
      if (!app && /html|javascript|json/i.test(type)) return;
      const urls = r.redirected ? [url, r.url.split('#')[0]] : [url];
      if (app && data.byteLength < 30e6 && (page || /javascript|css|json|manifest|xml/i.test(type) || /\.(m?js|css|json|html?|atlas|fnt|mtl|gltf)($|\?)/i.test(url))) scan(new TextDecoder().decode(data), urls[urls.length - 1]);
      if (!app && /css/i.test(type) && loaded().length >= 250) for (const [, u] of new TextDecoder().decode(data).matchAll(/url\(\s*["']?([^"')]+)["']?\s*\)/g)) add(u, true, r.url);
      await send(urls, type, headersOf(r), data);
    }

    if (app) {
      for (const e of document.querySelectorAll('script[src]')) origins.add(new URL(e.src, document.baseURI).origin);
      add(base, true);
      for (const e of loaded()) if (e.initiatorType !== 'beacon' && e.initiatorType !== 'iframe') add(e.name, true);
      for (const u of await cached()) add(u, true);
      for (const e of document.querySelectorAll('[src],link[href]')) if (e.nodeName !== 'IFRAME') add(e.src || e.href, true);
      try { for (const s of await navigator.serviceWorker.getRegistrations()) add((s.active || s.waiting || s.installing).scriptURL, true); } catch { }
      scan(document.documentElement.outerHTML, base);
    } else {
      const { html, files } = picture();
      seen.add(base);
      await send([base], 'text/html; charset=utf-8', {}, new TextEncoder().encode(html).buffer);
      for (const u of files) add(u, true);
      for (const e of loaded()) if (['img', 'css', 'link', 'other', 'image', 'input'].includes(e.initiatorType) && !/\.m?js($|\?)/i.test(e.name)) add(e.name, true);
    }

    await Promise.all(Array.from({ length: AT_ONCE }, async () => {
      while (!stopped) {
        const next = queue.shift();
        if (next) { running++; try { await take(...next); } catch { } finally { running--; } }
        else if (!running) return;
        else await new Promise(r => setTimeout(r, 50));
      }
    }));
    await line;
    if (!stopped) port.postMessage(JSON.stringify({ what: 'finish', id: 0 }));
  }

  // Страница такой, какая она сейчас на экране, без скриптов.
  function picture() {
    const out = document.implementation.createHTMLDocument(''), files = new Set();
    const rules = s => { try { return [...s.cssRules].map(r => r.cssText).join('\n'); } catch { return ''; } };
    const style = text => { const e = out.createElement('style'); e.textContent = text; return e; };
    const drawn = (e, w, h) => { try { const c = document.createElement('canvas'); c.width = w; c.height = h; c.getContext('2d').drawImage(e, 0, 0); return c.toDataURL('image/webp', 0.9); } catch { return ''; } };
    const DROP = new Set(['SCRIPT', 'NOSCRIPT', 'IFRAME', 'FRAME', 'OBJECT', 'EMBED', 'BASE', 'TEMPLATE']);

    function copy(n) {
      if (n.nodeType === 3) return out.createTextNode(n.data);
      if (n.nodeType !== 1 || DROP.has(n.nodeName)) return null;
      const name = n.nodeName;
      if (name === 'META' && n.httpEquiv) return null;
      if (name === 'LINK') {
        if (!/stylesheet|icon/i.test(n.rel)) return null;
        if (/^(blob|data):/i.test(n.href) && n.sheet) return style(rules(n.sheet));
        files.add(n.href);
      }
      if (name === 'SOURCE') return null;
      let e = out.importNode(n, false);
      for (const a of [...e.attributes]) if (/^on/i.test(a.name)) e.removeAttribute(a.name);
      if (name === 'STYLE') { e.textContent = n.sheet && rules(n.sheet) || n.textContent; return e; }
      if (name === 'IMG') {
        const later = n.dataset.src || n.dataset.lazySrc || n.dataset.original;
        let src = n.currentSrc || n.src;
        if (later && (!src || n.naturalWidth <= 1)) try { src = new URL(later, document.baseURI).href; } catch { }
        if (/^blob:/i.test(src)) src = drawn(n, n.naturalWidth, n.naturalHeight);
        for (const a of ['srcset', 'sizes', 'loading', 'crossorigin', 'integrity']) e.removeAttribute(a);
        if (src) { e.setAttribute('src', src); files.add(src); }
      } else if (name === 'CANVAS') {
        const c = e, r = n.getBoundingClientRect();
        e = out.createElement('img');
        for (const a of c.attributes) e.setAttribute(a.name, a.value);
        e.setAttribute('width', r.width); e.setAttribute('height', r.height);
        e.setAttribute('src', drawn(n, n.width, n.height));
        return e;
      } else if (name === 'VIDEO' || name === 'AUDIO') {
        e.removeAttribute('src'); e.removeAttribute('autoplay');
        if (n.poster) files.add(n.poster);
      } else if (name === 'INPUT') {
        if (/^(password|hidden)$/i.test(n.type)) e.removeAttribute('value');
        else if (/^(checkbox|radio)$/i.test(n.type)) e.toggleAttribute('checked', n.checked);
        else if (n.type !== 'file') e.setAttribute('value', n.value);
      } else if (name === 'TEXTAREA') { e.textContent = n.value; return e; }
      else if (name === 'OPTION') e.toggleAttribute('selected', n.selected);
      else if (name === 'image' && n.href) files.add(new URL(n.href.baseVal, document.baseURI).href);
      e.removeAttribute('nonce'); e.removeAttribute('integrity');
      if (n.shadowRoot) {
        const t = out.createElement('template');
        t.setAttribute('shadowrootmode', 'open');
        for (const s of n.shadowRoot.adoptedStyleSheets) t.content.append(style(rules(s)));
        inside(n.shadowRoot, t.content);
        e.append(t);
      }
      inside(n, e);
      return e;
    }
    function inside(from, to) { for (const c of from.childNodes) { const e = copy(c); if (e) to.append(e); } }

    const root = copy(document.documentElement), head = root.querySelector('head') || root.insertBefore(out.createElement('head'), root.firstChild);
    const first = [];
    const put = (tag, attrs) => { const e = out.createElement(tag); for (const k in attrs) e.setAttribute(k, attrs[k]); first.push(e); };
    put('meta', { charset: 'utf-8' });
    put('meta', { 'http-equiv': 'Content-Security-Policy', content: "script-src 'none'; object-src 'none'; frame-src 'none'" });
    put('base', { href: document.baseURI });
    head.prepend(...first);
    for (const s of document.adoptedStyleSheets) head.append(style(rules(s)));
    // Свои элементы сайта без скриптов так и остались бы спрятанными.
    head.append(style(':not(:defined){visibility:visible!important;opacity:1!important}'));
    return { html: (document.compatMode === 'BackCompat' ? '' : '<!DOCTYPE html>') + root.outerHTML, files };
  }

  globalThis.__mbSave = {
    kind, answered,
    collect(app, main) { stopped = false; collect(app, main).catch(e => { if (!stopped) port.postMessage(JSON.stringify({ what: 'broken', id: 0, why: String(e) })); }); },
    stop() { stopped = true; waits.clear(); line = Promise.resolve(); },
  };
})();
