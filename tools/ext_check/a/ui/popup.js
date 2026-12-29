const o = document.getElementById('o');
const show = () => chrome.runtime.sendMessage({ stats: 1 }, async r => {
  const [t] = await chrome.tabs.query({ active: true, currentWindow: true });
  o.textContent = JSON.stringify(r.all, null, 1) + '\nalarms: ' + r.alarms.length + '\ntab: ' + (t ? t.url : 'none') + '\nscript in text: ' + (window.inline || 'not executed');
});
show(); chrome.storage.onChanged.addListener(show);
document.getElementById('b').onclick = () => chrome.runtime.openOptionsPage();
document.getElementById('q').onclick = () => { document.getElementById('q').textContent = 'Answer: ' + confirm('Is everything fine?'); };
const s = document.createElement('script'); s.textContent = 'window.inline="EXECUTED"'; document.body.append(s);
