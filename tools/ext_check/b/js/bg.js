chrome.runtime.onMessage.addListener((m, s, answer) => { (async () => {
  await chrome.storage.local.set({ ofB: 1 });
  const get = u => fetch(u).then(async x => x.status + ' ' + (await x.text()).slice(0, 20), () => 'refused');
  return { secret: await get('https://A_ID.mb-ext.invalid/secret.txt'), local: await get('http://localhost:8770/hello'), tabs: typeof (chrome.alarms),
    all: Object.keys(await chrome.storage.local.get(null)) };
})().then(answer, e => answer(String(e))); return true; });
