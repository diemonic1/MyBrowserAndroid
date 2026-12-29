# Stage 12 — ad blocking: what to check by hand

Build 1.0.65 is already on the phone, it has no extensions. Menu → "Extensions" → "+" → paste the link → "Install" → enable → reload the page.
Enable **one** of the two: together they do the same thing twice.

- uBlock Origin Lite: `https://chromewebstore.google.com/detail/ddkjiahejlhfcafbddmgiahcphecmpfh`
- AdBlock: `https://chromewebstore.google.com/detail/gighmmpiobklfepjocnamgkkbiglidom` — downloads 83 MB, it took the agent about a minute. After enabling it opens the `getadblock.com` page by itself, as on the PC.

The agent checked gazeta.ru, lenta.ru, sport-express.ru and w3schools.com with each extension: only the first screen of the main page (for w3schools, of an HTML lesson), the ads were gone.

## 1. Your own sites — the main thing
Open 5–10 sites where ads bother you most, preferably both articles and video.
1. The ads are gone, there are no large gaps in their place.
2. The site is not broken: menu, search, pictures, video, comments, sign-in, cart.
3. The site is broken → disable the extension and reload. It helped — write down the address for the agent.

## 2. Not checked by the agent
| Do | Expected |
|---|---|
| YouTube: 3–4 videos | a video plays. Whether the ads disappear is unknown, the agent did not open YouTube |
| Ads Block together with uBlock Origin Lite | sites open |
| A site that asks to turn off the blocker | as on the PC with the same extension |
| uBlock Origin Lite: window → slider to "no filtering" → reload | the ads on this site are back, not on others |
| uBlock Origin Lite: window → "Remove an element" | the element is gone |
| AdBlock: window → "Pause on this site" | the ads on it are back |
| AdBlock: settings → another list | it turns on. Lists of other languages have no effect, see below |
| Close the browser, open a day later | ads are removed at once |
| A password-protected profile | the extension enables, settings are in place after closing |
| A page the extension forbids entirely | "Page blocked" with the extension name |

## 3. Known, not a bug
- The counter in the AdBlock window is always 0.
- AdBlock by default lets through "non-intrusive ads" — that is its "Acceptable Ads" setting.
- From the AdBlock package the lists in Russian, English, the phone's language and the common ones are kept. The others are visible in the settings but block nothing.
