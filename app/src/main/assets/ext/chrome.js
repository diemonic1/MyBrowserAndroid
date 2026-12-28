// chrome.* for extensions: WebView has none (docs/agents/EXTENSIONS.md). The same script goes to the extension's own world on pages of sites
// (CFG.kind 'content'), to its windows ('page') and to its background ('background'). The app puts it into a call with CFG.
// Everything it can't do by itself is asked of the app through the port, which exists only in these places; the app decides what is allowed.
(CFG => {
'use strict';
if (self.__mb) return;
const port = self[CFG.port];
if (!port) return;
const post = port.postMessage.bind(port);
try { delete self[CFG.port]; } catch (e) { /* stays, no harm: this is the extension's own world */ }
const CONTENT = CFG.kind === 'content';
// What relative addresses start from: for a worker it is its script.
const PLACE = CFG.kind === 'background' && CFG.worker || location.href;
const hide = (name, value) => Object.defineProperty(self, name, { value, configurable: true });
const cid = Math.random().toString(36).slice(2) + Date.now().toString(36);
let seq = 0;
const waiting = new Map();

function call(m, ...a) {
  return new Promise((ok, no) => {
    const i = ++seq;
    waiting.set(i, [ok, no]);
    post(JSON.stringify({ c: cid, i, m, a }));
  });
}
const tell = (m, ...a) => post(JSON.stringify({ c: cid, i: 0, m, a }));
const text = v => { const t = JSON.stringify(v); return t === undefined ? null : t; };
const value = t => t == null ? undefined : JSON.parse(t);

// ───────── events ─────────
const events = new Map();
function event(name, quiet) {
  const list = [];
  const e = {
    list,
    api: {
      addListener(fn) { if (typeof fn !== 'function' || list.includes(fn)) return; list.push(fn); if (list.length === 1 && !quiet) tell('listen', name); },
      removeListener(fn) { const i = list.indexOf(fn); if (i >= 0) list.splice(i, 1); },
      hasListener: fn => list.includes(fn),
      hasListeners: () => list.length > 0,
    },
    fire(...a) { for (const fn of list.slice()) try { fn(...a); } catch (x) { console.error(x); } },
  };
  events.set(name, e);
  return e;
}
const on = (name, quiet) => event(name, quiet).api;

// ───────── callbacks and promises ─────────
let lastError;
function finish(cb, v, e) {
  lastError = e ? { message: String(e.message || e) } : undefined;
  try { if (e) cb(); else cb(v); } catch (x) { console.error(x); } finally { lastError = undefined; }
}
const api = fn => function (...a) {
  const cb = typeof a[a.length - 1] === 'function' ? a.pop() : null;
  while (a.length && a[a.length - 1] === undefined) a.pop();
  let p;
  try { p = Promise.resolve(fn(...a)); } catch (e) { p = Promise.reject(e); }
  if (!cb) return p;
  p.then(v => finish(cb, v), e => finish(cb, undefined, e));
};
const nothing = v => api(() => v);

// ───────── runtime ─────────
const url = path => CFG.base + String(path == null ? '' : path).replace(/^\/+/, '');
const manifest = JSON.parse(CFG.manifest);
const onMessage = event('runtime.onMessage', true), onConnect = event('runtime.onConnect', true);
const granted = p => CFG.permissions.includes(p);

function received(m) {
  if (!onMessage.list.length) return tell('reply', m.q, 'none', null);
  let done = false, later = false;
  const answer = v => { if (!done) { done = true; tell('reply', m.q, 'answer', text(v)); } };
  const msg = value(m.m);
  for (const fn of onMessage.list.slice()) {
    try {
      const r = fn(msg, m.s, answer);
      if (r === true) later = true;
      else if (r && typeof r.then === 'function') { later = true; r.then(answer, () => { if (!done) { done = true; tell('reply', m.q, 'done', null); } }); }
    } catch (e) { console.error(e); }
  }
  if (!done && !later) { done = true; tell('reply', m.q, 'done', null); }
}

const ports = new Map();
function makePort(id, name, sender) {
  const list = () => { const l = []; return { l, api: { addListener: f => { if (!l.includes(f)) l.push(f); }, removeListener: f => { const i = l.indexOf(f); if (i >= 0) l.splice(i, 1); }, hasListener: f => l.includes(f), hasListeners: () => l.length > 0 } }; };
  const got = list(), gone = list();
  let open = true;
  const p = {
    name, sender, onMessage: got.api, onDisconnect: gone.api,
    postMessage(v) { if (!open) throw new Error('Attempting to use a disconnected port object'); tell('port.post', id, text(v)); },
    disconnect() { if (open) { open = false; ports.delete(id); tell('port.close', id); } },
  };
  const run = (l, ...a) => { for (const f of l.slice()) try { f(...a); } catch (e) { console.error(e); } };
  ports.set(id, { message: t => run(got.l, value(t), p), close(e) { open = false; ports.delete(id); lastError = e ? { message: e } : undefined; run(gone.l, p); lastError = undefined; } });
  return p;
}
function open(m, ...a) {
  const id = cid + ':' + ++seq, info = a.find(x => x && typeof x === 'object') || {}, name = String(info.name || '');
  const p = makePort(id, name, undefined);
  tell(m, id, name, ...a.filter(x => typeof x === 'number'), info.frameId);
  return p;
}
// runtime.sendMessage(id?, message, options?)
function outgoing(a) {
  if (a.length > 1 && typeof a[0] === 'string' && (a.length > 2 || /^[a-p]{32}$/.test(a[0]))) {
    if (a[0] !== CFG.id) throw new Error('Could not establish connection. Receiving end does not exist.');
    return a[1];
  }
  return a[0];
}

const runtime = {
  id: CFG.id,
  get lastError() { return lastError; },
  getURL: url,
  getManifest: () => JSON.parse(CFG.manifest),
  sendMessage: api((...a) => call('runtime.send', text(outgoing(a))).then(value)),
  connect: (...a) => { if (typeof a[0] === 'string') { if (a[0] !== CFG.id) throw new Error('Could not establish connection. Receiving end does not exist.'); a.shift(); } return open('runtime.connect', ...a); },
  onMessage: onMessage.api, onConnect: onConnect.api,
  getPlatformInfo: nothing({ os: 'android', arch: 'arm64', nacl_arch: 'arm' }),
  PlatformOs: { MAC: 'mac', WIN: 'win', ANDROID: 'android', CROS: 'cros', LINUX: 'linux', OPENBSD: 'openbsd' },
  OnInstalledReason: { INSTALL: 'install', UPDATE: 'update', CHROME_UPDATE: 'chrome_update', SHARED_MODULE_UPDATE: 'shared_module_update' },
  ContextType: { TAB: 'TAB', POPUP: 'POPUP', BACKGROUND: 'BACKGROUND', OFFSCREEN_DOCUMENT: 'OFFSCREEN_DOCUMENT', SIDE_PANEL: 'SIDE_PANEL' },
};
if (!CONTENT) Object.assign(runtime, {
  onInstalled: on('runtime.onInstalled', true), onStartup: on('runtime.onStartup', true), onSuspend: on('runtime.onSuspend', true), onSuspendCanceled: on('runtime.onSuspendCanceled', true),
  onUpdateAvailable: on('runtime.onUpdateAvailable', true), onMessageExternal: on('runtime.onMessageExternal', true), onConnectExternal: on('runtime.onConnectExternal', true),
  openOptionsPage: api(() => call('runtime.options')), reload: () => tell('runtime.reload'),
  setUninstallURL: nothing(), requestUpdateCheck: nothing({ status: 'no_update' }), getContexts: nothing([]),
});

// ───────── i18n ─────────
let messages;
const i18n = {
  getMessage(name, subs) {
    name = String(name).toLowerCase();
    if (name === '@@extension_id') return CFG.id;
    if (name === '@@ui_locale') return CFG.lang.replace('-', '_');
    if (name === '@@bidi_dir') return 'ltr';
    if (name === '@@bidi_reversed_dir') return 'rtl';
    if (name === '@@bidi_start_edge') return 'left';
    if (name === '@@bidi_end_edge') return 'right';
    messages = messages || JSON.parse(CFG.messages);
    const m = Object.hasOwn(messages, name) ? messages[name] : null;
    if (!m) return '';
    const s = subs == null ? [] : Array.isArray(subs) ? subs : [subs];
    const put = t => t.replace(/\$(\$|[1-9])/g, (x, n) => n === '$' ? '$' : s[n - 1] == null ? '' : String(s[n - 1]));
    const holes = {};
    for (const k of Object.keys(m.placeholders || {})) holes[k.toLowerCase()] = put(String(m.placeholders[k].content || ''));
    return put(String(m.message).replace(/\$([\w@]+)\$/g, (x, n) => Object.hasOwn(holes, n.toLowerCase()) ? holes[n.toLowerCase()].replace(/\$/g, '$$$$') : x));
  },
  getUILanguage: () => CFG.lang,
  getAcceptLanguages: nothing([...new Set([CFG.lang, 'en'])]),
};

// ───────── storage ─────────
function area(name) {
  const read = keys => call('storage.get', name, keys).then(all => { const o = {}; for (const k of Object.keys(all)) o[k] = JSON.parse(all[k]); return o; });
  return {
    get: api(q => {
      if (q == null) return read(null);
      if (typeof q === 'string') return read([q]);
      if (Array.isArray(q)) return read(q.map(String));
      return read(Object.keys(q)).then(o => ({ ...q, ...o }));
    }),
    getKeys: api(() => call('storage.keys', name)),
    set: api(o => { const t = {}; for (const k of Object.keys(o || {})) { const v = text(o[k]); if (v != null) t[k] = v; } return call('storage.set', name, t).then(() => {}); }),
    remove: api(k => call('storage.remove', name, [].concat(k).map(String)).then(() => {})),
    clear: api(() => call('storage.clear', name).then(() => {})),
    getBytesInUse: api(k => call('storage.bytes', name, k == null ? null : [].concat(k).map(String))),
    setAccessLevel: api(o => call('storage.access', name, (o || {}).accessLevel || '').then(() => {})),
    onChanged: on('storage.' + name + '.onChanged'),
  };
}
const storage = {
  local: Object.assign(area('local'), { QUOTA_BYTES: 10485760 }),
  sync: Object.assign(area('sync'), { QUOTA_BYTES: 102400, QUOTA_BYTES_PER_ITEM: 8192, MAX_ITEMS: 512, MAX_WRITE_OPERATIONS_PER_HOUR: 1800, MAX_WRITE_OPERATIONS_PER_MINUTE: 120 }),
  session: Object.assign(area('session'), { QUOTA_BYTES: 10485760 }), managed: area('managed'),
  onChanged: on('storage.onChanged'),
  AccessLevel: { TRUSTED_CONTEXTS: 'TRUSTED_CONTEXTS', TRUSTED_AND_UNTRUSTED_CONTEXTS: 'TRUSTED_AND_UNTRUSTED_CONTEXTS' },
};

const chrome = { runtime, i18n, extension: { getURL: url, inIncognitoContext: !!CFG.incognito, isAllowedIncognitoAccess: api(() => call('incognito.allowed')), isAllowedFileSchemeAccess: nothing(false) } };
if (granted('storage')) chrome.storage = storage;

// ───────── only for the extension's own pages ─────────
if (!CONTENT) {
  const ask = (m, n) => api((...a) => call(m, ...a.slice(0, n)));
  // tabs.sendMessage(tab, message, options?)
  const tabs = {
    query: ask('tabs.query', 1), get: ask('tabs.get', 1), getCurrent: ask('tabs.getCurrent', 0),
    create: api(o => call('tabs.create', { ...o, page: PLACE })),
    update: api((...a) => { const o = typeof a[0] === 'number' ? a[1] : a[0]; return call('tabs.update', typeof a[0] === 'number' ? a[0] : null, o || {}); }),
    remove: api(t => call('tabs.remove', [].concat(t)).then(() => {})),
    reload: api((...a) => call('tabs.reload', typeof a[0] === 'number' ? a[0] : null).then(() => {})),
    sendMessage: api((tab, m, o) => call('tabs.send', tab, text(m), (o || {}).frameId).then(value)),
    connect: (tab, o) => open('tabs.connect', tab, o),
    onUpdated: on('tabs.onUpdated'), onActivated: on('tabs.onActivated'), onCreated: on('tabs.onCreated'), onRemoved: on('tabs.onRemoved'), onReplaced: on('tabs.onReplaced', true),
    onHighlighted: on('tabs.onHighlighted', true), onMoved: on('tabs.onMoved', true),
    TAB_ID_NONE: -1,
    TabStatus: { UNLOADED: 'unloaded', LOADING: 'loading', COMPLETE: 'complete' },
  };
  const theWindow = { id: 1, focused: true, type: 'normal', state: 'maximized', incognito: false, alwaysOnTop: false };
  // One window for all: it is of incognito while such a tab is shown. An extension that isn't allowed there never hears of it.
  const windowNow = () => call('incognito.shown').then(incognito => ({ ...theWindow, incognito }));
  const windowWith = o => windowNow().then(w => o && o.populate ? call('tabs.query', {}).then(t => ({ ...w, tabs: t })) : w);
  const theAction = {
    setBadgeText: api(o => call('action.set', 'badge', o.tabId, o.text == null ? '' : String(o.text)).then(() => {})),
    getBadgeText: api(o => call('action.get', 'badge', (o || {}).tabId)),
    setTitle: api(o => call('action.set', 'title', o.tabId, String(o.title)).then(() => {})),
    getTitle: api(o => call('action.get', 'title', (o || {}).tabId)),
    setPopup: api(o => call('action.set', 'popup', o.tabId, String(o.popup || '')).then(() => {})),
    getPopup: api(o => call('action.get', 'popup', (o || {}).tabId).then(p => p ? url(p) : '')),
    enable: api(t => call('action.set', 'enabled', t, 'true').then(() => {})), disable: api(t => call('action.set', 'enabled', t, 'false').then(() => {})),
    isEnabled: api(t => call('action.get', 'enabled', t).then(v => v !== 'false')),
    setBadgeBackgroundColor: nothing(), getBadgeBackgroundColor: nothing([0, 0, 0, 0]), setBadgeTextColor: nothing(), getBadgeTextColor: nothing([0, 0, 0, 0]), setIcon: nothing(),
    getUserSettings: nothing({ isOnToolbar: true }), openPopup: api(() => call('action.open').then(() => {})), onClicked: on('action.onClicked', true),
  };
  Object.assign(chrome, {
    tabs,
    windows: { getCurrent: api(o => windowWith(o)), getLastFocused: api(o => windowWith(o)), get: api((i, o) => windowWith(o)), getAll: api(o => Promise.resolve(windowWith(o)).then(w => [w])),
      create: api(o => call('tabs.create', { url: [].concat((o || {}).url || [])[0], incognito: (o || {}).incognito, page: PLACE }).then(t => windowNow().then(w => ({ ...w, tabs: [t] })))), update: api(windowNow), remove: nothing(),
      onFocusChanged: on('windows.onFocusChanged', true), onCreated: on('windows.onCreated', true), onRemoved: on('windows.onRemoved', true), WINDOW_ID_NONE: -1, WINDOW_ID_CURRENT: -2 },
    permissions: { contains: ask('permissions.contains', 1), getAll: api(() => ({ permissions: CFG.permissions, origins: CFG.hosts })), request: ask('permissions.contains', 1), remove: nothing(false),
      onAdded: on('permissions.onAdded', true), onRemoved: on('permissions.onRemoved', true) },
    commands: { getAll: nothing([]), onCommand: on('commands.onCommand', true) },
    management: { getSelf: api(() => ({ id: CFG.id, name: manifest.name, version: manifest.version, description: manifest.description || '', enabled: true, installType: 'normal', type: 'extension', mayDisable: true, permissions: CFG.permissions, hostPermissions: CFG.hosts })) },
  });
  chrome[manifest.manifest_version >= 3 ? 'action' : 'browserAction'] = theAction;
  chrome.extension.getViews = () => [self];
  chrome.extension.getBackgroundPage = () => CFG.kind === 'background' ? self : null;
  if (granted('alarms')) chrome.alarms = {
    create: api((...a) => { const o = a[a.length - 1] || {}; return call('alarms.create', typeof a[0] === 'string' ? a[0] : '', o.when, o.delayInMinutes, o.periodInMinutes).then(() => {}); }),
    get: api(n => call('alarms.get', n || '').then(v => v || undefined)), getAll: ask('alarms.all', 0), clear: api(n => call('alarms.clear', n || '')), clearAll: ask('alarms.clearAll', 0), onAlarm: on('alarms.onAlarm', true),
  };
  if (granted('scripting')) {
    const target = o => { const t = o.target || {}; return { tab: t.tabId, frames: t.frameIds || null, all: !!t.allFrames }; };
    chrome.scripting = {
      executeScript: api(o => call('scripting.run', target(o), o.world === 'MAIN', o.files || null, o.func || o.function ? '(' + String(o.func || o.function) + ')(' + (o.args || []).map(v => text(v) ?? 'null').join(',') + ')' : null)
        .then(l => l.map(r => ({ frameId: r.frameId, documentId: '', result: value(r.result) })))),
      insertCSS: api(o => call('scripting.css', target(o), true, o.files || null, o.css || null).then(() => {})),
      removeCSS: api(o => call('scripting.css', target(o), false, o.files || null, o.css || null).then(() => {})),
      registerContentScripts: api(l => call('scripting.register', l).then(() => {})), updateContentScripts: api(l => call('scripting.update', l).then(() => {})),
      getRegisteredContentScripts: api(f => call('scripting.registered', (f || {}).ids || null)), unregisterContentScripts: api(f => call('scripting.unregister', (f || {}).ids || null).then(() => {})),
      ExecutionWorld: { ISOLATED: 'ISOLATED', MAIN: 'MAIN' },
    };
  }
  // The rules themselves work in the app (docs/agents/EXTENSIONS.md).
  if (granted('declarativeNetRequest') || granted('declarativeNetRequestWithHostAccess')) {
    const own = session => api(f => call('dnr.own', session).then(l => (f || {}).ruleIds ? l.filter(r => f.ruleIds.includes(r.id)) : l));
    const change = session => api(o => call('dnr.change', session, (o || {}).removeRuleIds || [],
      // To send the page elsewhere is impossible, and uBlock Origin Lite has megabytes of such rules at every start.
      ((o || {}).addRules || []).filter(r => !session || !(((r.action || {}).redirect || {}).regexSubstitution))).then(() => {}));
    chrome.declarativeNetRequest = {
      getEnabledRulesets: api(() => call('dnr.lists')), updateEnabledRulesets: api(o => call('dnr.setLists', (o || {}).enableRulesetIds || [], (o || {}).disableRulesetIds || []).then(() => {})),
      getDisabledRuleIds: api(o => call('dnr.off', o.rulesetId)), updateStaticRules: api(o => call('dnr.setOff', o.rulesetId, o.disableRuleIds || [], o.enableRuleIds || []).then(() => {})),
      getDynamicRules: own(false), updateDynamicRules: change(false), getSessionRules: own(true), updateSessionRules: change(true),
      isRegexSupported: api(o => { try { new RegExp(o.regex); return { isSupported: true }; } catch (e) { return { isSupported: false, reason: 'syntaxError' }; } }),
      getAvailableStaticRuleCount: nothing(300000), getMatchedRules: nothing({ rulesMatchedInfo: [] }), setExtensionActionOptions: nothing(), testMatchOutcome: nothing({ matchedRules: [] }),
      MAX_NUMBER_OF_RULES: 30000, MAX_NUMBER_OF_DYNAMIC_RULES: 30000, MAX_NUMBER_OF_DYNAMIC_AND_SESSION_RULES: 30000, MAX_NUMBER_OF_SESSION_RULES: 5000, MAX_NUMBER_OF_UNSAFE_DYNAMIC_RULES: 5000,
      MAX_NUMBER_OF_UNSAFE_SESSION_RULES: 5000, MAX_NUMBER_OF_REGEX_RULES: 1000, MAX_NUMBER_OF_STATIC_RULESETS: 100, MAX_NUMBER_OF_ENABLED_STATIC_RULESETS: 50, GUARANTEED_MINIMUM_STATIC_RULES: 30000,
      GETMATCHEDRULES_QUOTA_INTERVAL: 10, MAX_GETMATCHEDRULES_CALLS_PER_INTERVAL: 20, DYNAMIC_RULESET_ID: '_dynamic', SESSION_RULESET_ID: '_session',
      RuleActionType: { BLOCK: 'block', REDIRECT: 'redirect', ALLOW: 'allow', UPGRADE_SCHEME: 'upgradeScheme', MODIFY_HEADERS: 'modifyHeaders', ALLOW_ALL_REQUESTS: 'allowAllRequests' },
      RuleConditionKeys: { TOP_DOMAINS: 'topDomains', EXCLUDED_TOP_DOMAINS: 'excludedTopDomains' },
      UnsupportedRegexReason: { SYNTAX_ERROR: 'syntaxError', MEMORY_LIMIT_EXCEEDED: 'memoryLimitExceeded' }, DomainType: { FIRST_PARTY: 'firstParty', THIRD_PARTY: 'thirdParty' },
    };
  }
  if (granted('webNavigation')) {
    const frames = t => call('webNavigation.frames', t);
    chrome.webNavigation = { getAllFrames: api(o => frames(o.tabId)), getFrame: api(o => frames(o.tabId).then(l => l.find(f => f.frameId === o.frameId) || null)) };
    for (const n of ['onCommitted', 'onHistoryStateUpdated', 'onCompleted']) chrome.webNavigation[n] = on('webNavigation.' + n);
    for (const n of ['onBeforeNavigate', 'onDOMContentLoaded', 'onErrorOccurred', 'onCreatedNavigationTarget', 'onReferenceFragmentUpdated', 'onTabReplaced']) chrome.webNavigation[n] = on('webNavigation.' + n, true);
  }
  // Asked for, but the phone has nothing of the kind: no request is ever told of.
  if (granted('webRequest')) {
    chrome.webRequest = { handlerBehaviorChanged: nothing(), ResourceType: Object.fromEntries(['main_frame', 'sub_frame', 'stylesheet', 'script', 'image', 'font', 'object', 'xmlhttprequest', 'ping', 'csp_report', 'media', 'websocket', 'webbundle', 'other'].map(t => [t.toUpperCase(), t])) };
    for (const n of ['onBeforeRequest', 'onBeforeSendHeaders', 'onSendHeaders', 'onHeadersReceived', 'onAuthRequired', 'onResponseStarted', 'onBeforeRedirect', 'onCompleted', 'onErrorOccurred']) chrome.webRequest[n] = on('webRequest.' + n, true);
  }
  if (granted('idle')) chrome.idle = { queryState: nothing('active'), setDetectionInterval() {}, getAutoLockDelay: nothing(0), onStateChanged: on('idle.onStateChanged', true), IdleState: { ACTIVE: 'active', IDLE: 'idle', LOCKED: 'locked' } };
  // Asked for, but the phone has nothing of the kind: the calls do nothing, so that the rest of the extension goes on.
  if (granted('contextMenus')) chrome.contextMenus = { create: (o, cb) => { if (cb) setTimeout(cb); return (o || {}).id || ++seq; }, update: nothing(), remove: nothing(), removeAll: nothing(), onClicked: on('contextMenus.onClicked', true), ContextType: {}, ItemType: {} };
  if (granted('notifications')) chrome.notifications = { create: api((...a) => typeof a[0] === 'string' ? a[0] : String(++seq)), update: nothing(false), clear: nothing(false), getAll: nothing({}), onClicked: on('notifications.onClicked', true), onButtonClicked: on('notifications.onButtonClicked', true), onClosed: on('notifications.onClosed', true) };

  // Sites of host_permissions answer an extension whatever their CORS says: such requests are made by the app.
  const mine = CFG.hostRules.map(r => new RegExp(r)), native = self.fetch.bind(self);
  const bytes = b => { let s = ''; for (let i = 0; i < b.length; i += 32768) s += String.fromCharCode(...b.subarray(i, i + 32768)); return btoa(s); };
  self.fetch = async function fetch(input, init) {
    const to = new URL(input instanceof Request ? input.url : String(input), location.href);
    if (to.origin === location.origin || !/^https?:$/.test(to.protocol) || !mine.some(r => r.test(to.href.split('#')[0]))) return native(input, init);
    const r = new Request(input, init);
    if (r.signal.aborted) throw r.signal.reason;
    const body = r.method === 'GET' || r.method === 'HEAD' ? null : bytes(new Uint8Array(await r.arrayBuffer()));
    const asked = call('fetch', { url: to.href, method: r.method, headers: [...r.headers], body, cookies: r.credentials === 'include', redirect: r.redirect }).catch(e => { throw new TypeError('Failed to fetch: ' + e.message); });
    const a = await Promise.race([asked, new Promise((_, no) => r.signal.addEventListener('abort', () => no(r.signal.reason), { once: true }))]);
    const data = Uint8Array.from(atob(a.body), c => c.charCodeAt(0));
    const res = new Response([204, 205, 304].includes(a.status) ? null : data, { status: a.status, statusText: a.text, headers: a.headers });
    Object.defineProperties(res, { url: { value: a.url }, redirected: { value: a.redirected } });
    return res;
  };
}

// ───────── a service worker's things, for the background page ─────────
if (CFG.kind === 'background') {
  self.importScripts = (...list) => {
    for (const u of list) {
      const x = new XMLHttpRequest();
      x.open('GET', new URL(u, CFG.worker || location.href), false);
      x.send();
      if (x.status !== 200 || new URL(x.responseURL).origin !== location.origin) throw new DOMException('Failed to import ' + u, 'NetworkError');
      const s = document.createElement('script');
      s.nonce = CFG.nonce;
      s.textContent = x.responseText + '\n//# sourceURL=' + u;
      let failed;
      const look = e => { failed = e; };
      addEventListener('error', look);
      document.documentElement.appendChild(s).remove();
      removeEventListener('error', look);
      if (failed) throw failed.error || new Error(failed.message);
    }
  };
  self.skipWaiting = async () => {};
  self.clients = { claim: async () => {}, matchAll: async () => [], get: async () => undefined, openWindow: async u => { await chrome.tabs.create({ url: String(u) }); return null; } };
  self.registration = { scope: CFG.base, active: null, update: async () => {}, unregister: async () => false, showNotification: async () => {} };
  addEventListener('load', () => setTimeout(() => tell('ready')));
}
if (CFG.kind === 'page') self.close = () => tell('close');

Object.defineProperty(self, 'chrome', { value: chrome, configurable: true, writable: true, enumerable: true });

// ───────── from the app ─────────
const styles = new Map();
function addStyle(css) {
  if (styles.has(css)) return;
  const s = document.createElement('style');
  s.textContent = css;
  styles.set(css, s);
  const put = () => {
    (document.head || document.documentElement).appendChild(s);
    if (s.sheet) return;
    // The page's CSP forbids inline styles; it says nothing of those made by a script.
    s.remove();
    const made = new CSSStyleSheet();
    made.replaceSync(css);
    document.adoptedStyleSheets = [...document.adoptedStyleSheets, made];
    styles.set(css, { remove() { document.adoptedStyleSheets = document.adoptedStyleSheets.filter(x => x !== made); } });
  };
  if (document.documentElement) put();
  else new MutationObserver((_, o) => { if (document.documentElement) { o.disconnect(); if (styles.has(css)) put(); } }).observe(document, { childList: true });
}
port.onmessage = e => {
  const m = JSON.parse(e.data);
  switch (m.t) {
    case 'result': { const w = waiting.get(m.i); waiting.delete(m.i); if (w) m.e == null ? w[0](m.r) : w[1](new Error(m.e)); break; }
    case 'message': received(m); break;
    case 'connect': {
      if (!onConnect.list.length) return tell('port.accept', m.p, false);
      tell('port.accept', m.p, true);
      onConnect.fire(makePort(m.p, m.n, m.s));
      break;
    }
    case 'post': { const p = ports.get(m.p); if (p) p.message(m.m); break; }
    case 'closed': { const p = ports.get(m.p); if (p) p.close(m.e); break; }
    case 'event': { const v = events.get(m.n); if (v) v.fire(...m.a); break; }
    case 'changed': { const c = JSON.parse(m.c), a = events.get('storage.' + m.a + '.onChanged'); events.get('storage.onChanged').fire(c, m.a); if (a) a.fire(c); break; }
    case 'css': addStyle(m.x); break;
    case 'uncss': { const s = styles.get(m.x); if (s) { s.remove(); styles.delete(m.x); } break; }
  }
};

// ───────── scripts of a page ─────────
let around = null;
try { if (parent !== self) around = parent.location.href; } catch (e) { /* another site */ }
const fits = r => {
  const main = self === top;
  if (!main && !r.all) return false;
  let u = location.href;
  if (/^(about|blob|data):/.test(u)) { if (!r.blank || !around) return false; u = around; }
  u = u.split('#')[0];
  const any = l => l.some(x => new RegExp(x).test(u));
  const parts = new URL(u).hostname.split('.'), host = l => l.length > 0 && parts.some((_, i) => l.includes(parts.slice(i).join('.')));
  return (any(r.m) || host(r.mh)) && !any(r.x) && !host(r.xh) && (!r.g.length || any(r.g)) && !any(r.y);
};
const run = async (id, fn) => {
  let r, x = null;
  try { r = await fn(); } catch (e) { x = String(e && e.message || e); }
  tell('ran', id, x == null ? text(r) : null, x);
};
hide('__mb', { fits: i => fits(CFG.rules[i]), run });
if (CONTENT) {
  for (const s of CFG.styles) if (fits(CFG.rules[s.rule])) addStyle(s.css);
  // Styles that the extension itself puts into the page: Chrome lets them through whatever the page's CSP says. These methods are replaced only in
  // the extension's own world, so the page's own forbidden styles stay forbidden.
  const forced = new Map();
  const force = n => {
    if (n instanceof HTMLStyleElement && n.isConnected && !n.sheet && !forced.has(n) && n.getRootNode() === document) {
      const made = new CSSStyleSheet(), fill = () => made.replaceSync(n.textContent), eye = new MutationObserver(fill);
      fill();
      eye.observe(n, { childList: true, characterData: true, subtree: true });
      document.adoptedStyleSheets = [...document.adoptedStyleSheets, made];
      forced.set(n, () => { eye.disconnect(); document.adoptedStyleSheets = document.adoptedStyleSheets.filter(x => x !== made); });
    } else if (n instanceof DocumentFragment || n instanceof Element && n.firstElementChild) n.querySelectorAll('style').forEach(force);
  };
  const free = n => { if (forced.has(n) && !n.isConnected) { forced.get(n)(); forced.delete(n); } };
  const wrap = (owner, name, after) => {
    const own = owner[name];
    owner[name] = function (...a) {
      const parts = a.flatMap(n => n instanceof DocumentFragment ? [...n.childNodes] : n);
      const r = own.apply(this, a);
      try { for (const n of [this, ...parts]) after(n); } catch (e) { /* the page goes on without it */ }
      return r;
    };
  };
  const added = n => { if (n !== document.documentElement && n !== document.head && n !== document.body && n !== document) { free(n); force(n); } };
  for (const m of ['appendChild', 'insertBefore', 'replaceChild']) wrap(Node.prototype, m, added);
  wrap(Node.prototype, 'removeChild', free);
  for (const o of [Element.prototype, Document.prototype, DocumentFragment.prototype]) for (const m of ['append', 'prepend']) wrap(o, m, added);
  for (const m of ['before', 'after', 'replaceWith']) wrap(Element.prototype, m, added);
  wrap(Element.prototype, 'remove', free);
  tell('hello', location.href, around);
  const phase = () => {
    let idle = false;
    const go = () => { if (!idle) { idle = true; tell('idle'); } };
    if (document.readyState === 'complete') go(); else { addEventListener('load', go, { once: true }); setTimeout(go, 200); }
  };
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', phase, { once: true }); else phase();
  // The extension puts its own file into the page as a script, and the page's CSP forbids it. Chrome lets extensions do it; here the app runs the file.
  if (self === top) addEventListener('error', e => {
    const s = e.target;
    if (!(s instanceof HTMLScriptElement) || !s.src.startsWith(CFG.base)) return;
    e.stopImmediatePropagation();
    call('inject', s.src.slice(CFG.base.length).split(/[?#]/)[0]).then(() => s.dispatchEvent(new Event('load')), () => {});
  }, true);
} else {
  tell('hello', location.href, null);
  if (CFG.popup) addEventListener('DOMContentLoaded', () => {
    const size = () => { const b = document.body, s = getComputedStyle(b); tell('size', Math.ceil((s.overflowY === 'hidden' ? b.offsetHeight : Math.max(b.scrollHeight, b.offsetHeight)) + parseFloat(s.marginTop) + parseFloat(s.marginBottom))); };
    new ResizeObserver(size).observe(document.body);
    size();
  });
}
addEventListener('pagehide', () => tell('bye'));
addEventListener('pageshow', e => { if (e.persisted) tell('hello', location.href, around); });
})
