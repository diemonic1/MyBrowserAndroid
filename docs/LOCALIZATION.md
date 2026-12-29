# Texts and languages

The program texts are in `app/src/main/assets/locales/<code>.json` (BCP 47: `ru`, `en`, `pt-BR`, `zh-Hans`). One file — one language: the program
finds everything in the folder by itself. `ru.json` is the source, always complete. The code is `l10n/`: `L` (text lookup, language choice), `LanguageMatch`, `Plurals`.

A text is looked up so: the chosen language → `en` → `ru` → the key itself. The language comes from the settings ("Settings" → "Language"), which also has "System default" —
the first of the phone's languages that has a file; if none has one — `en`, and without that — `ru`. The choice is stored only on this phone.

## Who changes the program
- No visible text in the code: `L.t("tabs.closed_count", "count" to n)`. Screen reader labels, notifications and errors too.
- **New text** — the key in its own section of **every** language file, translated at once. Check with `python tools/locales.py`: every language is complete, no errors.
- **The meaning or placeholders changed** — a new key in every language, delete the old one everywhere.
- **Fixed wording or a typo** — the key stays.
- A key is `section.name`, in English, about the role and not the words. Identical Russian texts with different roles (a button and a heading) — different keys.
- A sentence is whole in one key, with placeholders `{name}`; do not glue it from translated pieces.
- A number with a noun — the forms `{ "one": …, "few": …, "many": …, "other": … }` and `"count" to n`.
- A key in the code is a string literal. Built on the fly only for a small set, with a comment `// l10n-keys: section.*` next to it.
- Call `L.t` where the text is shown; do not keep it in a `val` of an object, enum or file: the language changes on the fly. In `remember` add the key `L.language`.
- Dates — `L.date("dates.…")`, time — `L.time` (12 or 24 hours as on the phone, Russian always 24), fractional numbers — `L.number`. English numeric dates follow the order of the phone's region (`DatePatterns`). Compare and store the code, not the shown text.
- A test that needs Russian texts: `@get:Rule val russian = Russian()`.
- What is not clear outside the program (role of a word, length limit) — a note in English in `docs/locales-notes.json`.

`SourceTextsTest` watches this: every key from the code is in `ru.json`, there are no extra ones, no Russian in the code, comments and names (exceptions with reasons are in it).
Other languages are checked by `python tools/locales.py`.

## For translators
- Create `app/src/main/assets/locales/<code>.json`. Do not change `ru.json`, code or lists. UTF-8 without BOM, indent of 2 spaces, one line per key,
  key order as in `ru.json`.
- `@language` is the language's name in itself, it is shown in the settings.
- `{name}` is a placeholder: do not translate the name, its place in the sentence is free. `\n` is a line break.
- Notes on keys — `docs/locales-notes.json`. The values of `dates.*` except `today` and `yesterday` are date patterns (`d MMMM, EEEE`): change order and punctuation, keep the letters.
- Number forms are the ones the language has (`other` is always needed):

| Languages | Forms |
|---|---|
| Russian, Ukrainian, Belarusian, Polish | `one few many other` |
| Serbian, Croatian, Bosnian, Czech, Slovak, Lithuanian, Romanian | `one few other` |
| Slovenian | `one two few other` |
| Latvian | `zero one other` |
| Arabic | `zero one two few many other` |
| Hebrew | `one two other` |
| Japanese, Chinese, Korean, Vietnamese, Thai, Indonesian, Malay | `other` |
| the rest | `one other` (in French and Portuguese `one` covers zero too) |

- The flag for the settings — `app/src/main/assets/locales/flags/<code>.png`, 64×64, from `https://flagsapi.com/<COUNTRY>/flat/64.png` (`TR` → `tr.png`); it is inside the app, not downloaded. No file — the sign of translation is shown.
- Better not add an untranslated key: the program will take the English or Russian text.
- Check: `python tools/locales.py` — what is missing, what is extra, where placeholders and forms do not match.
