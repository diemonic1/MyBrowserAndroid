"""Takes screenshots of the app with invented data. NEEDS A PHONE connected over adb (USB or Wi-Fi).

    python shoot.py [--serial <device>] [--out <folder for the pictures>]

Builds the demo version (app/src/demo, package com.diemonic.myBrowser.demo) and installs it beside the real MyBrowser: another package, data of
its own, no permissions, no internet, no icon in the launcher, the English interface. It goes through the screens itself and saves pictures of its own
window in its own folder; the script takes them and removes the demo version with its data, even if something went wrong or it was interrupted.
The installed MyBrowser, its data, the files and the settings of the phone are not touched.
"""
import argparse
import os
import re
import shutil
import subprocess
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PACKAGE = "com.diemonic.myBrowser.demo"  # the only package the script installs and removes
SHOTS = ["SK1", "SK2", "SK3", "SK4"]
PNG = b"\x89PNG\r\n\x1a\n"


def find_adb():
    sdks = [os.environ.get("ANDROID_HOME"), os.environ.get("ANDROID_SDK_ROOT")]
    properties = ROOT / "local.properties"
    if properties.exists():
        found = re.search(r"^sdk\.dir=(.+)$", properties.read_text(encoding="utf-8"), re.M)
        if found:
            sdks.insert(0, re.sub(r"\\(.)", r"\1", found[1].strip()))
    for sdk in filter(None, sdks):
        for name in ("adb.exe", "adb"):
            if (Path(sdk) / "platform-tools" / name).exists():
                return str(Path(sdk) / "platform-tools" / name)
    return shutil.which("adb") or sys.exit("adb not found: install the Android SDK platform-tools")


def pick_device(adb, serial):
    lines = subprocess.run([adb, "devices"], capture_output=True, text=True, check=True).stdout.splitlines()[1:]
    devices = [line.split("\t") for line in lines if "\t" in line]
    ready = [name for name, state in devices if state == "device"]
    if serial:
        return serial if serial in ready else sys.exit(f"{serial} is not connected over adb")
    if not ready:
        waiting = ", ".join(f"{name} ({state})" for name, state in devices)
        sys.exit('A phone connected over adb is required. Turn on USB or wireless debugging and check "adb devices".'
                 + (f" Not ready: {waiting}" if waiting else ""))
    # One phone may be seen twice, by USB and by Wi-Fi. USB drops off, so Wi-Fi first (its name has a colon).
    phones = {}
    for name in sorted(ready, key=lambda n: ":" not in n):
        own = subprocess.run([adb, "-s", name, "shell", "getprop", "ro.serialno"], capture_output=True, text=True, timeout=20).stdout.strip()
        phones.setdefault(own or name, name)
    if len(phones) > 1:
        sys.exit(f"Several phones are connected, pick one with --serial: {', '.join(phones.values())}")
    return next(iter(phones.values()))


def build():
    gradlew = ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")
    print("Building the demo version...", flush=True)
    subprocess.run([str(gradlew), "-q", "assembleDemo"], cwd=ROOT, check=True)
    return max((ROOT / "app/build/outputs/apk/demo").glob("*.apk"), key=lambda f: f.stat().st_mtime)


def main():
    a = argparse.ArgumentParser()
    a.add_argument("--serial")
    a.add_argument("--out", type=Path, default=ROOT / "screenshots")
    a = a.parse_args()
    adb = find_adb()
    base = [adb, "-s", pick_device(adb, a.serial)]

    def run(*args, check=True):
        r = subprocess.run([*base, *args], capture_output=True, timeout=180)
        if check and r.returncode:
            raise RuntimeError(f"adb {' '.join(args)}: {(r.stderr or r.stdout).decode(errors='replace').strip()}")
        return r.stdout

    def own_file(name):
        return run("exec-out", "run-as", PACKAGE, "cat", f"files/shots/{name}", check=False)

    apk = build()
    print("Taking the screenshots on the phone...", flush=True)
    images = {}
    try:
        # --user 0: only the main user of the phone, not the work profile or the secure folder.
        run("install", "-r", "-t", "--user", "0", str(apk))
        run("shell", "am", "start", "--user", "0", "-n", f"{PACKAGE}/com.lokal.browser.demo.DemoActivity")
        stop = time.time() + 60
        while True:
            names = run("exec-out", "run-as", PACKAGE, "ls", "files/shots", check=False).decode(errors="replace").split()
            if "done" in names:
                break
            if "error" in names:
                raise RuntimeError(own_file("error").decode(errors="replace"))
            if not run("shell", "pidof", PACKAGE, check=False).strip():
                # It may have finished between the two questions.
                if b"done" in run("exec-out", "run-as", PACKAGE, "ls", "files/shots", check=False).split():
                    break
                crash = run("logcat", "-b", "crash", "-d", "-t", "60", check=False).decode(errors="replace")
                raise RuntimeError("the demo version has crashed\n" + "\n".join(line for line in crash.splitlines() if "AndroidRuntime" in line))
            if time.time() > stop:
                raise RuntimeError("the demo version did not finish in a minute; is the phone's screen on?")
            time.sleep(.5)
        for name in SHOTS:
            images[name] = own_file(f"{name}.png")
            if not images[name].startswith(PNG):
                raise RuntimeError(f"{name}.png was not received")
    finally:
        run("uninstall", PACKAGE, check=False)
        left = run("shell", "pm", "list", "packages", "--user", "0", PACKAGE, check=False).decode(errors="replace")
        if f"package:{PACKAGE}" in left.split():
            print(f"WARNING: the demo version is still on the phone, remove it: adb uninstall {PACKAGE}", file=sys.stderr)

    # The old pictures are replaced only when all the new ones are here.
    a.out.mkdir(parents=True, exist_ok=True)
    for name, data in images.items():
        (a.out / f"{name}.png").write_bytes(data)
    print(f"Saved {len(images)} screenshots to {a.out}. The demo version is removed from the phone.")


if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, subprocess.SubprocessError) as e:
        sys.exit(str(e))
