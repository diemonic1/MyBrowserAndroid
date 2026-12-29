// In-place page translation, a copy of Core/Translation/page-translate.js of the PC version. Lives in a separate "world" of the page: the site
// does not see it and cannot break it. The program takes the phrases itself (next) and returns the translation (apply), see web/PageTranslation.kt. Only
// the text of nodes changes, the site's markup and handlers stay in place.
(() => {
  if (globalThis.__mbTranslate) return;

  const SKIP = new Set(['SCRIPT', 'STYLE', 'NOSCRIPT', 'TEMPLATE', 'TEXTAREA', 'INPUT', 'SELECT', 'SVG', 'MATH', 'CANVAS', 'IFRAME',
    'OBJECT', 'VIDEO', 'AUDIO', 'PRE', 'MYBROWSER-SELECTION']);
  const KEEP = new Set(['CODE', 'KBD', 'SAMP', 'VAR', 'TT']);
  const ICONS = /(^|\s)(material-icons|material-symbols|google-symbols|notranslate|skiptranslate)/;
  const LETTER = /\p{L}/u;
  const tag = (e) => e.tagName.toUpperCase();

  function off(e) { // the site asks not to translate, an input field, icon letters
    if (SKIP.has(tag(e)) || e.isContentEditable) return true;
    const t = e.getAttribute('translate');
    if (t === 'no') return true;
    const c = e.getAttribute('class');
    return !!c && ICONS.test(c);
  }
  const inline = (e) => { const d = getComputedStyle(e).display; return d === 'inline' || d === 'contents' || d === 'ruby'; };
  const parentOf = (n) => n.parentElement || (n.getRootNode() instanceof ShadowRoot ? n.getRootNode().host : null);

  let on = false;
  let done = new WeakMap();      // node → { o: original, t: translation }
  let waiting = new WeakMap();   // node → the text being translated now
  let units = new WeakMap();     // block → phrases waiting for the block to show up
  let queue = [], sent = new Map(), nextId = 1, wake = null, timer = 0;
  let io = null, mo = null, dirty = new Set();

  // ───────── collecting phrases: the text of a block with its nested links and highlights is one phrase ─────────

  function collect(root) {
    const blocks = new Map();
    let group = [];
    const flush = (block) => {
      const nodes = group;
      group = [];
      if (!nodes.some((p) => !p.keep && LETTER.test(source(p.n)))) return;
      if (nodes.every((p) => p.keep || !LETTER.test(source(p.n)) || fresh(p.n))) return;
      // The translator does not need empty nodes at the edges of a phrase.
      while (nodes.length && !source(nodes[0].n).trim()) nodes.shift();
      while (nodes.length && !source(nodes[nodes.length - 1].n).trim()) nodes.pop();
      if (!nodes.length) return;
      if (!blocks.has(block)) blocks.set(block, []);
      blocks.get(block).push(nodes);
    };
    const walk = (node, block, keep) => {
      for (let c = node.firstChild; c; c = c.nextSibling) {
        if (c.nodeType === 3) {
          if (c.nodeValue || done.has(c)) group.push({ n: c, keep, bare: c.parentNode === block });
          continue;
        }
        if (c.nodeType !== 1) continue;
        const name = tag(c);
        if (name === 'BR' || name === 'HR') { flush(block); continue; }
        if (off(c)) {
          if (inline(c) && !SKIP.has(name) && c.textContent.length < 200) walk(c, block, true);
          else if (!inline(c)) flush(block);
          continue;
        }
        if (KEEP.has(name) && inline(c)) { walk(c, block, true); continue; }
        if (c.shadowRoot) { flush(block); walk(c.shadowRoot, c, keep); flush(c); observe(c.shadowRoot); }
        if (inline(c)) walk(c, block, keep);
        else { flush(block); walk(c, c, keep); flush(c); }
      }
    };
    const start = root instanceof ShadowRoot ? root.host : root;
    walk(root, start, false);
    flush(start);
    for (const [block, list] of blocks) {
      units.set(block, list);
      io.unobserve(block);
      io.observe(block);
    }
  }

  const source = (n) => { const d = done.get(n); return d && d.t === n.nodeValue ? d.o : n.nodeValue; };
  const fresh = (n) => { const d = done.get(n); return !!d && d.t === n.nodeValue || waiting.get(n) === n.nodeValue; };

  function seen(entries) {
    for (const e of entries) {
      if (!e.isIntersecting) continue;
      io.unobserve(e.target);
      const list = units.get(e.target);
      units.delete(e.target);
      if (list) for (const nodes of list) {
        for (const p of nodes) if (!p.keep) waiting.set(p.n, p.n.nodeValue);
        queue.push(nodes);
      }
    }
    pump();
  }

  function pump() {
    if (!wake || !queue.length || timer) return;
    timer = setTimeout(() => {
      timer = 0;
      if (!wake || !queue.length) return;
      const batch = [];
      let size = 0;
      while (queue.length && batch.length < 60 && size < 4000) {
        const nodes = queue.shift();
        if (!nodes.every((p) => p.n.isConnected)) { for (const p of nodes) waiting.delete(p.n); continue; }
        const pre = getComputedStyle(parentOf(nodes[0].n) || document.body).whiteSpace.startsWith('pre');
        const parts = nodes.map((p) => {
          const text = source(p.n);
          size += text.length;
          return { t: pre ? text.replace(/[^\S\n]+/g, ' ') : text.replace(/\s+/g, ' '), b: p.bare, k: p.keep };
        });
        batch.push({ nodes: nodes.map((p) => ({ n: p.n, keep: p.keep, was: p.n.nodeValue, o: source(p.n) })), parts });
      }
      if (!batch.length) return;
      const id = nextId++;
      sent.set(id, batch);
      const w = wake;
      wake = null;
      w(JSON.stringify({ id, phrases: batch.map((b) => b.parts) }));
    }, 25);
  }

  // ───────── the page changes by itself: feed, chat, menu ─────────

  const options = { subtree: true, childList: true, characterData: true };
  const watched = new WeakSet();
  function observe(root) {
    if (watched.has(root)) return;
    watched.add(root);
    mo.observe(root, options);
  }

  function blockOf(n) {
    let e = n.nodeType === 1 ? n : parentOf(n);
    while (e && e !== document.body && inline(e)) e = parentOf(e);
    return e;
  }

  let dirtyTimer = 0;
  function changed(records) {
    for (const r of records) {
      if (r.type === 'characterData') { if (!fresh(r.target)) dirty.add(r.target); }
      else for (const n of r.addedNodes) if (n.nodeType === 1 || n.nodeType === 3) dirty.add(n);
    }
    if (dirty.size && !dirtyTimer) dirtyTimer = setTimeout(rescan, 80);
  }

  function rescan() {
    dirtyTimer = 0;
    if (!on) return;
    const roots = new Set();
    for (const n of dirty) {
      if (!n.isConnected) continue;
      const b = blockOf(n);
      if (!b) continue;
      let skip = false;
      for (let e = b; e && !skip; e = parentOf(e)) skip = off(e) || KEEP.has(tag(e));
      if (!skip) roots.add(b);
    }
    dirty.clear();
    for (const b of roots) {
      let inside = false;
      for (let e = parentOf(b); e && !inside; e = parentOf(e)) inside = roots.has(e);
      if (!inside) { if (b.shadowRoot) { collect(b.shadowRoot); observe(b.shadowRoot); } collect(b); }
    }
  }

  function textNodes(root, visit) {
    const w = document.createTreeWalker(root, NodeFilter.SHOW_TEXT | NodeFilter.SHOW_ELEMENT);
    for (let n = w.nextNode(); n; n = w.nextNode()) {
      if (n.nodeType === 3) visit(n);
      else if (n.shadowRoot) textNodes(n.shadowRoot, visit);
    }
  }

  function restore() {
    on = false;
    if (io) io.disconnect();
    if (mo) mo.disconnect();
    clearTimeout(timer); clearTimeout(dirtyTimer);
    timer = dirtyTimer = 0;
    if (document.body) textNodes(document.body, (n) => {
      const d = done.get(n);
      if (d && d.t === n.nodeValue) n.nodeValue = d.o;
    });
    done = new WeakMap(); waiting = new WeakMap(); units = new WeakMap();
    queue = []; sent.clear(); dirty.clear();
    if (wake) { wake(''); wake = null; }
  }

  globalThis.__mbTranslate = {
    /** The longest strings of the page: the program determines the language from them (on the device, without network). */
    sample() {
      if (on) restore(); // the page came back from the back/forward cache translated
      const root = document.documentElement;
      const no = root.getAttribute('translate') === 'no' || root.classList.contains('notranslate')
        || !!document.querySelector('meta[name="google"][content="notranslate"], meta[name="google"][value="notranslate"]');
      const found = [];
      let steps = 0;
      if (document.body) {
        const w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT | NodeFilter.SHOW_ELEMENT, (n) =>
          n.nodeType === 1 ? (off(n) || KEEP.has(tag(n)) ? NodeFilter.FILTER_REJECT : NodeFilter.FILTER_SKIP) : NodeFilter.FILTER_ACCEPT);
        for (let n = w.nextNode(); n && steps < 6000; n = w.nextNode()) {
          steps++;
          const t = n.nodeValue.replace(/\s+/g, ' ').trim();
          if (t.length < 3 || !LETTER.test(t)) continue;
          const p = n.parentElement;
          if (p && p.checkVisibility && !p.checkVisibility()) continue;
          found.push(t);
        }
      }
      // Short labels (menu, buttons) as one piece: their language cannot be determined one by one.
      const long = found.filter((t) => t.length >= 25).sort((a, b) => b.length - a.length).slice(0, 25).map((t) => t.slice(0, 300));
      const short = found.filter((t) => t.length < 25).slice(0, 60).join(', ');
      if (short) long.push(short.slice(0, 600));
      return JSON.stringify({ lang: root.lang || '', no, chunks: long });
    },
    start() {
      restore();
      on = true;
      io = new IntersectionObserver(seen, { rootMargin: '600px 200px' });
      mo = new MutationObserver(changed);
      if (!document.body) return;
      observe(document.body);
      collect(document.body);
    },
    /** Waits until untranslated text appears on screen; an empty string means translation is off. */
    next() {
      if (!on) return Promise.resolve('');
      return new Promise((r) => { if (wake) wake(''); wake = r; pump(); });
    },
    apply(id, texts) {
      const batch = sent.get(id);
      sent.delete(id);
      if (!on || !batch) return;
      batch.forEach((u, i) => u.nodes.forEach((p, j) => {
        if (p.keep) return;
        waiting.delete(p.n);
        // While the phrase was being translated the site changed it: the new text is already queued (mutation observer).
        if (p.n.nodeValue !== p.was) { if (p.n.isConnected && !fresh(p.n)) changed([{ type: 'characterData', target: p.n }]); return; }
        const t = texts[i][j];
        done.set(p.n, { o: p.o, t });
        if (t !== p.was) p.n.nodeValue = t;
      }));
    },
    restore,
  };
})();
