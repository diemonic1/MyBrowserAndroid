"""Проверка файлов перевода (docs/LOCALIZATION.md). Источник — ru.json, остальные файлы сверяются с ним.

  python tools/locales.py              сводка по всем языкам
  python tools/locales.py en           всё, что не так в en.json
  python tools/locales.py en --missing непереведённые ключи с русским текстом, готовым JSON

Ничего не меняет. Код выхода 1 — файл перевода сломан или в нём есть ошибки; просто непереведённые ключи — не ошибка.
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
# Какие формы числа нужны языку (целые числа); остальным — one и other.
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
            raise ValueError(f"ключ повторяется: {key}")
        seen[key] = value
    return seen


def load(path):
    data = json.loads(path.read_text(encoding="utf-8-sig"), object_pairs_hook=unique)
    if not isinstance(data, dict):
        raise ValueError("в файле должен быть один объект { }")
    return data


def names(value):
    texts = value.values() if isinstance(value, dict) else [value]
    return {n for t in texts if isinstance(t, str) for n in re.findall(r"\{(\w+)\}", t)}


def check(code, source, data):
    """Список непереведённых ключей и список ошибок."""
    texts = {k: v for k, v in data.items() if not k.startswith("@")}
    missing = [k for k in source if not k.startswith("@") and k not in texts]
    errors = [] if isinstance(data.get("@language"), str) else ['нет "@language" — названия языка на нём самом']
    needed = PLURALS.get(re.split("[-_]", code)[0].lower(), {"one", "other"})
    for key, value in texts.items():
        if key not in source:
            errors.append(f"{key}: такого ключа больше нет в {SOURCE}.json — удалить")
            continue
        # Формы числа вместо строки можно завести в любом тексте с {count}, даже если русскому они не нужны.
        if isinstance(value, dict) and not isinstance(source[key], dict) and "count" not in names(source[key]):
            errors.append(f"{key}: нужна строка, а не {{ }}: в тексте нет {{count}}")
            continue
        if isinstance(source[key], dict) and not isinstance(value, dict) and needed != {"other"}:
            errors.append(f"{key}: нужны формы числа {{ }}")
            continue
        forms = value.values() if isinstance(value, dict) else [value]
        if any(not isinstance(t, str) or not t.strip() for t in forms):
            errors.append(f"{key}: пустой текст или не строка")
        if isinstance(value, dict):
            if needed - value.keys():
                errors.append(f"{key}: нет форм числа {', '.join(sorted(needed - value.keys()))}")
            if value.keys() - CATEGORIES:
                errors.append(f"{key}: неизвестные формы числа {', '.join(sorted(value.keys() - CATEGORIES))}")
        want, have = names(source[key]), names(value)
        if want != have:
            lost, odd = sorted(want - have), sorted(have - want)
            errors.append(f"{key}: подстановки" + (f", нет {lost}" if lost else "") + (f", лишние {odd}" if odd else ""))
    return missing, errors


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    folder = next((f for f in FOLDERS if f.is_dir()), None)
    if folder is None:
        sys.exit("Папка с переводами не найдена")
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
                print(f"{code}: файл не читается — {e}")
                failed = True
                continue
        missing, errors = check(code, source, data)
        if "--missing" in sys.argv:
            print(json.dumps({k: source[k] for k in missing}, ensure_ascii=False, indent=2))
            continue
        failed |= bool(errors)
        total = sum(not k.startswith("@") for k in source)
        print(f"{code}: переведено {total - len(missing)} из {total}, ошибок {len(errors)}")
        if args:
            for line in errors:
                print("  !", line)
            for key in missing:
                print("  -", key)
    sys.exit(failed)


if __name__ == "__main__":
    main()
