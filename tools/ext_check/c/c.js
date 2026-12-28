// Tells the background where it is, in every way it can.
document.documentElement.setAttribute('data-c', String(chrome.extension.inIncognitoContext));
chrome.extension.isAllowedIncognitoAccess().then(v => document.documentElement.setAttribute('data-c-allowed', String(v)));
chrome.runtime.sendMessage({ at: location.href }, r => document.documentElement.setAttribute('data-c-answer', JSON.stringify(r || chrome.runtime.lastError)));
const line = chrome.runtime.connect({ name: 'at ' + location.href });
line.onDisconnect.addListener(() => document.documentElement.setAttribute('data-c-line', 'closed'));
chrome.runtime.onMessage.addListener((m, s, answer) => answer('here'));
