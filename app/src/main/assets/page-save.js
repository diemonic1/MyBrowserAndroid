// Saving a page to the phone (web/PageSaver.kt). Lives in a separate "world" of the page, runs on the user's request or by itself (auto):
// then quietly, the snapshot only, with size limits, and on metered internet (cheap) without repeated requests for pictures.
// kind(): whether this is a game (save with scripts) or an ordinary page; collect(): gives the program all its files.
(() => {
  if (globalThis.__mbSave) return;
  const port = mybrowserSave, PART = 1 << 20, AT_ONCE = 6, MAX_FILES = 6000, MAX_MISSES = 400;
  const AUTO_FILES = 300, AUTO_FILE = 4e6, AUTO_ALL = 20e6, AUTO_MS = 20000;
  const waits = new Map();
  // Every save has its own number: leftovers of an interrupted one do not mix with the new one.
  let nextId = 0, run = 0;

  // A question to the program; the answer comes once it has written.
  const ask = (what, more, data) => new Promise(done => {
    const id = ++nextId;
    waits.set(id, done);
    port.postMessage(JSON.stringify({ what, id, run, ...more }));
    if (data) port.postMessage(data);
  });
  const answered = id => { const w = waits.get(id); waits.delete(id); w && w(); };

  // Files go one by one, in parts: phone memory is not infinite.
  let line = Promise.resolve();
  const send = (mine, urls, type, headers, data) => (line = line.then(async () => {
    if (run !== mine) return;
    await ask('file', { urls, type, headers });
    for (let i = 0; i < data.byteLength && run === mine; i += PART) await ask('part', {}, data.slice(i, i + PART));
    if (run === mine) await ask('end', {});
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
    // The program itself does not remember a page where a password is typed.
    return { app: area >= screen.width * screen.height / 4 && (canvas || files.size >= 3), secret: !!document.querySelector('input[type=password]') };
  }

  const EXT = 'js|mjs|cjs|css|json|wasm|png|jpe?g|webp|avif|gif|svg|ico|bmp|ktx2?|basis|dds|tga|hdr|exr|glb|gltf|bin|obj|mtl|fbx|dae|stl|ply|drc|mp3|ogg|oga|wav|m4a|aac|opus|flac|mp4|webm|ttf|otf|woff2?|eot|fnt|atlas|skel|plist|xml|txt|csv|glsl|vert|frag|wgsl|data|mem|unityweb|pck|br|gz|zip|dat|html?|webmanifest|tmx|tsx|ldtk|spine|lottie|riv|moc3';
  const NAMED = new RegExp('["\'`(]([^"\'`()<>\\s\\\\{}$,;]{1,300}?\\.(?:' + EXT + ')(?:\\?[^"\'`()<>\\s\\\\{}]{0,200})?)["\'`)]', 'gi');

  async function collect({ app, main, auto, cheap }) {
    const mine = run;
    let all = 0;
    const styles = new Set();
    const base = location.href.split('#')[0], seen = new Set(), queue = [], origins = new Set([location.origin]);
    let running = 0, misses = 0;
    // sure: the page has already loaded it; otherwise the name was found in its files and may turn out to be anything.
    const add = (address, sure, from = document.baseURI) => {
      let u; try { u = new URL(address, from); } catch { return; }
      if (!/^https?:$/.test(u.protocol)) return;
      u.hash = '';
      if (!sure && !origins.has(u.origin) || seen.has(u.href) || seen.size >= (auto ? AUTO_FILES : MAX_FILES)) return;
      seen.add(u.href);
      queue.push([u.href, sure]);
    };
    const scan = (text, from) => {
      for (const [, name] of text.matchAll(NAMED)) {
        add(name, false, from);
        // Scripts load files relative to the page itself too.
        if (!/^(\/|https?:)/i.test(name)) add(name, false);
      }
    };
    const headersOf = r => { const h = {}; for (const [k, v] of r.headers) h[k] = v; return h; };

    async function take(url, sure) {
      if (!sure && misses >= MAX_MISSES || auto && all >= AUTO_ALL) return;
      const own = new URL(url).origin === location.origin, saving = cheap && !styles.has(url);
      // Pictures of other sites will come from the cache when the copy is shown, if they are still there.
      if (saving && !own) return;
      let r, data;
      try {
        r = await fetch(url, { cache: saving ? 'only-if-cached' : 'force-cache', mode: saving ? 'same-origin' : 'cors', credentials: own ? 'include' : 'omit', signal: AbortSignal.timeout(auto ? 10000 : 90000) });
        if (r.ok) data = await r.arrayBuffer();
      } catch {
        // Another site does not let a script read its files: the program downloads them itself.
        if (sure && !saving && run === mine) await ask('need', { url });
        return;
      }
      const type = r.headers.get('content-type') || '';
      const page = /^text\/html/i.test(type);
      if (!r.ok || page && !sure && !/\.html?($|\?)/i.test(url)) { misses++; return; }
      if (!app && /html|javascript|json/i.test(type)) return;
      if (auto && (data.byteLength > AUTO_FILE || (all += data.byteLength) > AUTO_ALL)) return;
      const urls = r.redirected ? [url, r.url.split('#')[0]] : [url];
      if (app && data.byteLength < 30e6 && (page || /javascript|css|json|manifest|xml/i.test(type) || /\.(m?js|css|json|html?|atlas|fnt|mtl|gltf)($|\?)/i.test(url))) scan(new TextDecoder().decode(data), urls[urls.length - 1]);
      if (!app && /css/i.test(type) && loaded().length >= 250) for (const [, u] of new TextDecoder().decode(data).matchAll(/url\(\s*["']?([^"')]+)["']?\s*\)/g)) add(u, true, r.url);
      await send(mine, urls, type, headersOf(r), data);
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
      // By itself: when the page has nothing to do; copying a large page stops it for a moment.
      if (auto) await new Promise(r => requestIdleCallback(r, { timeout: 3000 }));
      if (run !== mine) return;
      const { html, files } = picture(auto, styles);
      seen.add(base);
      await send(mine, [base], 'text/html; charset=utf-8', {}, new TextEncoder().encode(html).buffer);
      for (const u of files) add(u, true);
      // By ourselves we do not repeat what cannot be seen on the page: those tend to be visit counters.
      for (const e of loaded()) if ((auto ? ['css'] : ['img', 'css', 'link', 'other', 'image', 'input']).includes(e.initiatorType) && !/\.m?js($|\?)/i.test(e.name)) add(e.name, true);
    }

    let late = false;
    const work = Promise.all(Array.from({ length: AT_ONCE }, async () => {
      while (run === mine && !late) {
        const next = queue.shift();
        if (next) { running++; try { await take(...next); } catch { } finally { running--; } }
        else if (!running) return;
        else await new Promise(r => setTimeout(r, 50));
      }
    }));
    // One stuck file must not ruin a copy that nobody asked for.
    if (auto) { await Promise.race([work, new Promise(r => setTimeout(r, AUTO_MS))]); late = true; } else await work;
    await line;
    if (run !== mine) return;
    port.postMessage(JSON.stringify({ what: 'finish', id: 0, run }));
    run = 0;
  }

  // The page as it is on screen now, without scripts.
  function picture(auto, styles) {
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
        if (/stylesheet/i.test(n.rel)) try { const u = new URL(n.href); u.hash = ''; styles.add(u.href); } catch { }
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
        if (src) { e.setAttribute('src', src); if (!auto || !n.complete || n.naturalWidth > 1) files.add(src); }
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
    // The site's own elements would stay hidden without scripts.
    head.append(style(':not(:defined){visibility:visible!important;opacity:1!important}'));
    return { html: (document.compatMode === 'BackCompat' ? '' : '<!DOCTYPE html>') + root.outerHTML, files };
  }

  globalThis.__mbSave = {
    answered,
    async kind(at) { const k = await kind(); port.postMessage(JSON.stringify({ ...k, run: at })); },
    collect(how) {
      const mine = run = how.run;
      waits.clear(); line = Promise.resolve();
      collect(how).catch(e => { if (run === mine) port.postMessage(JSON.stringify({ what: 'broken', id: 0, run, why: String(e) })); });
    },
    stop() { run = 0; waits.clear(); line = Promise.resolve(); },
  };
})();
