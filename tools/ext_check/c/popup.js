chrome.tabs.query({ active: true, currentWindow: true }).then(t => { o.textContent = JSON.stringify(t.map(x => [x.id, x.incognito, x.url]), null, 1); });
