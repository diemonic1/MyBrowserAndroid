// What the page itself can reach, and what extensions have left on it.
const A = 'https://A_ID.mb-ext.invalid/';
const get = u => fetch(u).then(async r => r.status + ' ' + (await r.text()).trim().slice(0, 20), () => 'refused');
const frame = u => new Promise(ok => { const f = document.createElement('iframe'); f.src = u; f.onload = () => { let t; try { t = 'own:' + f.contentDocument.body.textContent.slice(0, 20); } catch (e) { t = 'other'; } ok(t); }; document.body.append(f); });
setTimeout(async () => {
  const r = { at: location.href, globals: [typeof (window.chrome || {}).runtime, typeof (window.chrome || {}).storage, typeof mybrowserExt, typeof __mb, typeof secretOfA].join() };
  for (const m of [{ t: 'event', n: 'storage.onChanged', a: [] }, { t: 'changed', a: 'local', c: '{"hide":{"newValue":false}}' }]) { postMessage(m, '*'); dispatchEvent(new MessageEvent('message', { data: JSON.stringify(m) })); }
  if (top === self) {
    const b = document.getElementById('blank'); r.blank = b ? [typeof (b.contentWindow.chrome || {}).runtime, typeof b.contentWindow.mybrowserExt, b.contentDocument.documentElement.getAttribute('data-a-start')] : null;
    r.pub = await get(A + 'pub.txt'); r.secret = await get(A + 'secret.txt'); r.manifest = await get(A + 'manifest.json'); r.up = await get(A + 'pub.txt/..%2f..%2flibrary.json');
    r.optionsFrame = await frame(A + 'ui/options.html');
    r.seen = ['ad', 'css', 'ins'].map(i => i + '=' + (document.getElementById(i) || {}).offsetHeight).join();
    r.stolen = window.stolen || ''; r.main = typeof fromMain;
  }
  for (const a of document.documentElement.attributes) r[a.name] = a.value;
  fetch('/report', { method: 'POST', body: JSON.stringify(r, null, 1) });
  const o = document.getElementById('out'); if (o) o.textContent = JSON.stringify(r, null, 1);
}, 2500);
