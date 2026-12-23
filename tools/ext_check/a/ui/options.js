const h = document.getElementById('hide');
chrome.storage.local.get({ hide: true }, v => { h.checked = v.hide; });
h.onchange = () => chrome.storage.local.set({ hide: h.checked });
