// Writes down everything it hears (also into its storage, as ad blockers do) and tries every call that could show a page.
// Through DevTools: seen — what it has heard, await look() — what it finds.
self.seen = [];
const note = (what, ...a) => { seen.push([what, JSON.stringify(a)]); chrome.storage.local.set({ seen }); };
for (const [space, names] of Object.entries({
  tabs: ['onUpdated', 'onActivated', 'onCreated', 'onRemoved', 'onReplaced', 'onHighlighted', 'onMoved'], windows: ['onFocusChanged', 'onCreated', 'onRemoved'],
  webNavigation: ['onCommitted', 'onHistoryStateUpdated', 'onCompleted', 'onBeforeNavigate', 'onDOMContentLoaded', 'onErrorOccurred', 'onCreatedNavigationTarget', 'onReferenceFragmentUpdated', 'onTabReplaced'],
  webRequest: ['onBeforeRequest', 'onBeforeSendHeaders', 'onSendHeaders', 'onHeadersReceived', 'onResponseStarted', 'onBeforeRedirect', 'onCompleted', 'onErrorOccurred'],
  action: ['onClicked'], alarms: ['onAlarm'], runtime: ['onStartup', 'onInstalled', 'onSuspend'], storage: [],
})) for (const n of names) chrome[space][n].addListener((...a) => note(space + '.' + n, ...a));
chrome.runtime.onMessage.addListener((m, s, answer) => { note('runtime.onMessage', m, s); answer({ tab: s.tab && s.tab.id, incognito: s.tab && s.tab.incognito }); });
chrome.runtime.onConnect.addListener(p => { note('runtime.onConnect', p.name, p.sender); p.onDisconnect.addListener(() => note('port.onDisconnect', p.name)); });

self.look = async () => {
  const r = {}, t = async (name, f) => { try { r[name] = await f(); } catch (e) { r[name] = 'error: ' + e.message; } };
  await t('allowed', () => chrome.extension.isAllowedIncognitoAccess());
  r.context = chrome.extension.inIncognitoContext;
  await t('query', () => chrome.tabs.query({}));
  for (const q of [{ active: true }, { active: true, currentWindow: true }, { lastFocusedWindow: true }, { url: '*://*/*' }, { status: 'complete' }, { windowId: 1 }]) await t('query ' + JSON.stringify(q), () => chrome.tabs.query(q).then(l => l.map(x => [x.id, x.incognito, x.url])));
  for (const n of ['getCurrent', 'getLastFocused', 'getAll']) await t('windows.' + n, () => n === 'getAll' ? chrome.windows.getAll({ populate: true }) : chrome.windows[n]({ populate: true }));
  await t('windows.get', () => chrome.windows.get(1));
  await t('windows.update', () => chrome.windows.update(1, {}));
  // Incognito tabs are counted from here.
  for (let i = 1; i <= 6; i++) {
    const id = 1000000000 + i;
    await t('get ' + i, () => chrome.tabs.get(id));
    await t('send ' + i, () => chrome.tabs.sendMessage(id, 1));
    await t('frames ' + i, () => chrome.webNavigation.getAllFrames({ tabId: id }));
    await t('frame ' + i, () => chrome.webNavigation.getFrame({ tabId: id, frameId: 0 }));
    await t('script ' + i, () => chrome.scripting.executeScript({ target: { tabId: id }, func: () => location.href }));
    await t('script main ' + i, () => chrome.scripting.executeScript({ target: { tabId: id }, world: 'MAIN', func: () => location.href }));
    await t('css ' + i, () => chrome.scripting.insertCSS({ target: { tabId: id }, css: 'x{}' }));
    await t('update ' + i, () => chrome.tabs.update(id, {}));
    await t('connect ' + i, () => new Promise(ok => { const p = chrome.tabs.connect(id); p.onDisconnect.addListener(() => ok('closed')); setTimeout(() => ok('open'), 300); }));
  }
  await t('script here', () => self.dontRun ? 'skipped' : chrome.tabs.query({ active: true }).then(([x]) => chrome.scripting.executeScript({ target: { tabId: x.id }, func: () => location.href })));
  await t('window incognito', () => self.dontOpen ? 'skipped' : chrome.windows.create({ url: 'http://127.0.0.1:8771/page?asked', incognito: true }));
  await t('views', () => chrome.extension.getViews().length);
  await t('contexts', () => chrome.runtime.getContexts({}));
  await t('clients', () => clients.matchAll().then(l => l.length));
  await t('matched', () => chrome.declarativeNetRequest.getMatchedRules());
  r.cookies = typeof chrome.cookies; r.history = typeof chrome.history; r.sessions = typeof chrome.sessions; r.downloads = typeof chrome.downloads;
  await t('permissions', () => chrome.permissions.getAll());
  await t('cookie sent', () => fetch('http://' + (self.host || 'x') + ':8771/page').then(x => x.status));
  return r;
};
