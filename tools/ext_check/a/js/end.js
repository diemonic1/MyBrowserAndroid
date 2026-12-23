put('end', document.readyState + ',shared=' + typeof secretOfA);
put('i18n', chrome.i18n.getMessage('hi', 'Bob') + '|' + chrome.runtime.getManifest().name);
put('api', Object.keys(chrome).sort().join());
chrome.runtime.sendMessage({ visit: location.pathname }, r => put('message', r || chrome.runtime.lastError));
const p = chrome.runtime.connect({ name: 'line' });
p.onMessage.addListener(m => { put('port', m); p.disconnect(); });
p.postMessage(20);
fetch(chrome.runtime.getURL('pub.txt')).then(r => r.text()).then(t => put('pub', t.trim()), e => put('pub', String(e)));
fetch(chrome.runtime.getURL('secret.txt')).then(r => put('ownsecret', String(r.status)), e => put('ownsecret', String(e)));
