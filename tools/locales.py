"""Checks the translation files (docs/LOCALIZATION.md). The source is ru.json, the other files are compared with it.

  python tools/locales.py              summary for all languages
  python tools/locales.py en           everything that is wrong in en.json
  python tools/locales.py en --missing untranslated keys with the Russian text, as ready JSON

Changes nothing. Exit code 1: a translation file is broken or has errors; merely untranslated keys are not an error.
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
FOLDERS = [ROOT / "Locales", ROOT / "app/src/main/assets/locales"]
SOURCE = "ru"
NOT_LANGUAGES = {"notes"}
CATEGORIES = {"zero", "one", "two", "few", "many", "other"}
# Which number forms a language needs (for integers); the others need one and other.
PLURALS = {
    **dict.fromkeys(["ru", "uk", "be", "pl"], {"one", "few", "many", "other"}),
    **dict.fromkeys(["cs", "sk", "ro", "sr", "hr", "bs", "lt"], {"one", "few", "other"}),
    "lv": {"zero", "one", "other"},
    "sl": {"one", "two", "few", "other"},
    "he": {"one", "two", "other"},
    "ar": {"zero", "one", "two", "few", "many", "other"},
    **dict.fromkeys(["ja", "zh", "ko", "vi", "th", "id", "ms"], {"other"}),
}


def unique(pairs):
    seen = {}
    for key, value in pairs:
        if key in seen:
            raise ValueError(f"duplicate key: {key}")
        seen[key] = value
    return seen


def load(path):
    data = json.loads(path.read_text(encoding="utf-8-sig"), object_pairs_hook=unique)
    if not isinstance(data, dict):
        raise ValueError("the file must hold a single object { }")
    return data


def names(value):
    texts = value.values() if isinstance(value, dict) else [value]
    return {n for t in texts if isinstance(t, str) for n in re.findall(r"\{(\w+)\}", t)}


def check(code, source, data):
    """The list of untranslated keys and the list of errors."""
    texts = {k: v for k, v in data.items() if not k.startswith("@")}
    missing = [k for k in source if not k.startswith("@") and k not in texts]
    errors = [] if isinstance(data.get("@language"), str) else ['no "@language" (the name of the language in itself)']
    needed = PLURALS.get(re.split("[-_]", code)[0].lower(), {"one", "other"})
    for key, value in texts.items():
        if key not in source:
            errors.append(f"{key}: this key is no longer in {SOURCE}.json, delete it")
            continue
        # Number forms instead of a string may be given in any text with {count}, even if Russian does not need them.
        if isinstance(value, dict) and not isinstance(source[key], dict) and "count" not in names(source[key]):
            errors.append(f"{key}: a string is needed, not {{ }}: the text has no {{count}}")
            continue
        if isinstance(source[key], dict) and not isinstance(value, dict) and needed != {"other"}:
            errors.append(f"{key}: number forms {{ }} are needed")
            continue
        forms = value.values() if isinstance(value, dict) else [value]
        if any(not isinstance(t, str) or not t.strip() for t in forms):
            errors.append(f"{key}: empty text or not a string")
        if isinstance(value, dict):
            if needed - value.keys():
                errors.append(f"{key}: missing number forms {', '.join(sorted(needed - value.keys()))}")
            if value.keys() - CATEGORIES:
                errors.append(f"{key}: unknown number forms {', '.join(sorted(value.keys() - CATEGORIES))}")
        want, have = names(source[key]), names(value)
        if want != have:
            lost, odd = sorted(want - have), sorted(have - want)
            errors.append(f"{key}: substitutions" + (f", missing {lost}" if lost else "") + (f", extra {odd}" if odd else ""))
    return missing, errors


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    folder = next((f for f in FOLDERS if f.is_dir()), None)
    if folder is None:
        sys.exit("The translations folder was not found")
    source = load(folder / f"{SOURCE}.json")
    codes = args or sorted(p.stem for p in folder.glob("*.json") if p.stem not in NOT_LANGUAGES)
    failed = False
    for code in codes:
        path = folder / f"{code}.json"
        if not path.exists():
            data = {}
        else:
            try:
                data = load(path)
            except ValueError as e:
                print(f"{code}: the file cannot be read: {e}")
                failed = True
                continue
        missing, errors = check(code, source, data)
        if "--missing" in sys.argv:
            print(json.dumps({k: source[k] for k in missing}, ensure_ascii=False, indent=2))
            continue
        failed |= bool(errors)
        total = sum(not k.startswith("@") for k in source)
        print(f"{code}: translated {total - len(missing)} of {total}, errors: {len(errors)}")
        if args:
            for line in errors:
                print("  !", line)
            for key in missing:
                print("  -", key)
    sys.exit(failed)


if __name__ == "__main__":
    main()
