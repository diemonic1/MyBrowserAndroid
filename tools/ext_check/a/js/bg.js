importScripts('lib.js');
const add = async (k, n = 1) => { const v = (await chrome.storage.local.get(k))[k] || 0; await chrome.storage.local.set({ [k]: v + n }); return v + n; };
chrome.runtime.onInstalled.addListener(async d => { await add('installed-' + d.reason); chrome.alarms.create('tick', { delayInMinutes: 0.5, periodInMinutes: 0.5 }); });
chrome.runtime.onStartup.addListener(() => add('startups'));
chrome.alarms.onAlarm.addListener(a => add('alarm-' + a.name));
chrome.runtime.onConnect.addListener(p => p.onMessage.addListener(n => p.postMessage(n + 1)));
chrome.runtime.onMessage.addListener((m, s, answer) => { work(m, s).then(answer, e => answer({ error: String(e) })); return true; });
async function work(m, s) {
  if (m.stats) return { all: await chrome.storage.local.get(null), alarms: await chrome.alarms.getAll() };
  if (m.visit) {
    const r = { lib: self.lib, frame: s.frameId, url: s.url, visits: await add('visits') };
    if (m.visit !== '/a') return r;
    const get = (u, o) => fetch(u, o).then(async x => x.status + ' ' + (await x.text()).trim().slice(0, 40), e => 'refused');
    r.allowed = await get('http://localhost:8770/hello');
    r.redirect = await get('http://localhost:8770/redirect');
    r.local = await get('http://127.0.0.1:8770/hello');
    r.router = await get('http://192.168.0.1/');
    r.own = await get(chrome.runtime.getURL('secret.txt'));
    r.up = await get(chrome.runtime.getURL('x/%2e%2e/%2e%2e/%2e%2e/library.json'));
    const tab = s.tab.id;
    r.exec = (await chrome.scripting.executeScript({ target: { tabId: tab, allFrames: true }, func: a => typeof secretOfA + a + typeof pageVar, args: [1] })).map(x => x.result);
    r.execMain = (await chrome.scripting.executeScript({ target: { tabId: tab }, world: 'MAIN', func: () => typeof secretOfA + ',' + typeof pageVar })).map(x => x.result);
    await chrome.scripting.insertCSS({ target: { tabId: tab }, css: '.by-insert{display:none!important}' });
    r.ping = await chrome.tabs.sendMessage(tab, { ping: 7 });
    await chrome.scripting.unregisterContentScripts();
    await chrome.scripting.registerContentScripts([{ id: 'own', matches: ['http://localhost:8770/*'], js: ['js/own.js'], runAt: 'document_start' }]);
    return r;
  }
}
