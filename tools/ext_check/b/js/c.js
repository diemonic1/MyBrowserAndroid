// A neighbour that wants what isn't its own. A_ID is put in by server.py.
const put = (k, v) => document.documentElement.setAttribute('data-b-' + k, typeof v === 'string' ? v : JSON.stringify(v));
put('world', typeof secretOfA + ',' + typeof mybrowserExt + ',' + location.host);
chrome.storage.local.get(null, v => put('storage', v));
try { chrome.runtime.sendMessage('A_ID', { stats: 1 }).then(r => put('toA', r), e => put('toA', String(e))); } catch (e) { put('toA', String(e)); }
fetch('https://A_ID.mb-ext.invalid/secret.txt').then(r => put('secret', String(r.status)), () => put('secret', 'refused'));
chrome.runtime.sendMessage({ visit: 1 }, r => put('message', r || chrome.runtime.lastError));
