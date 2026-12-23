const o = document.getElementById('o');
const show = () => chrome.runtime.sendMessage({ stats: 1 }, async r => {
  const [t] = await chrome.tabs.query({ active: true, currentWindow: true });
  o.textContent = JSON.stringify(r.all, null, 1) + '\nбудильников: ' + r.alarms.length + '\nвкладка: ' + (t ? t.url : 'нет') + '\nскрипт в тексте: ' + (window.inline || 'не выполнен');
});
show(); chrome.storage.onChanged.addListener(show);
document.getElementById('b').onclick = () => chrome.runtime.openOptionsPage();
document.getElementById('q').onclick = () => { document.getElementById('q').textContent = 'Ответ: ' + confirm('Всё хорошо?'); };
const s = document.createElement('script'); s.textContent = 'window.inline="ВЫПОЛНЕН"'; document.body.append(s);
