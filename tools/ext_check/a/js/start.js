// Results are attributes of the page: its own script sends them to the server.
var put = (k, v) => document.documentElement.setAttribute('data-a-' + k, typeof v === 'string' ? v : JSON.stringify(v));
var secretOfA = 'in the world of A';
put('start', document.readyState + ',page=' + typeof pageVar + ',port=' + typeof mybrowserExt);
chrome.storage.local.get({ hide: true }, v => {
  if (!v.hide) return;
  const s = document.createElement('style'); s.textContent = '.ad{display:none!important}';
  document.documentElement.append(s); put('hide', 'yes');
});
chrome.storage.onChanged.addListener((c, area) => put('changed', { area, c }));
chrome.runtime.onMessage.addListener((m, s, answer) => { if (m.ping) { answer({ pong: m.ping, from: s.id === chrome.runtime.id, tab: !!s.tab }); } });
