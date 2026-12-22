#!/usr/bin/env python3
"""Start the minified release APK on an emulator, freshly installed and as an update.

The other Android gates run the debug build. Only this one notices when R8 strips something
the app needs, when the release build crashes at launch, or when an update loses workouts.

What it does, always through the real UI because a release build is not debuggable:

  fresh   install, onboarding, home screen, force-stop, second start, import a backup
          through the system file picker, export it again, compare both files
  update  install the old APK, import the backup, export it, install the new APK over it,
          start, force-stop, second start, home screen, history, export, compare with the
          export of the old version

Any crash or ANR of the app in the log fails the run. Texts come from the string resources of
the source tree the APK was built from, so a reworded button does not break this script.

Both APKs are signed with a throwaway key that is created for the run and deleted afterwards.
The app is uninstalled several times. Therefore the script only talks to emulators and stops
when the app is already installed there.

Usage:
  release-start-test.py --apk NEW.apk --old-apk OLD.apk --old-source DIR [--report-dir DIR]
  release-start-test.py --apk NEW.apk --fresh-only
  release-start-test.py --selftest

Needs ANDROID_HOME (platform-tools, build-tools), a JDK and a booted emulator
(ANDROID_SERIAL or --serial when more than one is connected).
"""

import argparse
import hashlib
import json
import os
import pathlib
import re
import secrets
import shutil
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET

PACKAGE = "com.thrym.app"
ACTIVITY = f"{PACKAGE}/.MainActivity"
ROOT = pathlib.Path(__file__).resolve().parents[2]
TEST_BACKUP = pathlib.Path(__file__).with_name("release-start-backup.json")
DOWNLOADS = "/sdcard/Download"
IMPORT_NAME = "release-start-backup.json"

# Lists that only the user can change. Neither the import nor an update may drop, change or
# add anything here. The exercise catalog may grow with a new version, and personal records
# are derived from the sets, so for those only losses and changes count.
MAY_GROW = {"exercises", "personalRecords"}
# How a record is recognised in its list.
RECORD_KEYS = ("id", "setId", "localDate")


class Failed(Exception):
    """A check of this gate did not hold."""


# --- Backup comparison -------------------------------------------------------------------


def _record_lists(payload):
    lists = {name: value for name, value in payload.items() if isinstance(value, list)}
    readiness = payload.get("readinessData") or {}
    for name, value in readiness.items():
        if isinstance(value, list):
            lists[f"readinessData.{name}"] = value
    return lists


def _by_key(records):
    return {
        next(record[key] for key in RECORD_KEYS if key in record): record
        for record in records
    }


def _changed(before, after):
    """Whether after lacks something of before. Fields that only after has are fine."""
    if isinstance(before, dict) and isinstance(after, dict):
        return any(
            key not in after or _changed(value, after[key])
            for key, value in before.items()
        )
    return before != after


def data_problems(before, after):
    """Everything in the backup before that is missing, changed or duplicated in after."""
    problems = []
    before_lists, after_lists = _record_lists(before), _record_lists(after)
    for name in sorted(set(before_lists) | set(after_lists)):
        old = _by_key(before_lists.get(name, []))
        records = after_lists.get(name, [])
        new = _by_key(records)
        if len(new) != len(records):
            problems.append(f"{name}: duplicate records")
        for key, record in old.items():
            if key not in new:
                problems.append(f"{name} {key}: missing")
            elif _changed(record, new[key]):
                problems.append(f"{name} {key}: changed from {record} to {new[key]}")
        extra = sorted(str(key) for key in set(new) - set(old))
        if extra and name not in MAY_GROW:
            problems.append(f"{name}: unexpected records {', '.join(extra)}")
    return problems


def check_same_data(before, after, what):
    for name in ("workoutSessions", "workoutSets", "trainingPlans", "planExercises"):
        if not before.get(name):
            raise Failed(f"{what}: nothing to compare, {name} was already empty")
    problems = data_problems(before, after)
    if problems:
        raise Failed(f"{what}: " + "; ".join(problems))
    counts = ", ".join(f"{len(after[name])} {name}" for name in (
        "workoutSessions", "workoutSets", "trainingPlans", "planExercises"))
    log(f"{what}: identical ({counts})")


# --- Log -----------------------------------------------------------------------------------


def find_crashes(logcat, package=PACKAGE):
    """Lines of a logcat dump that report a crash or an ANR of the package."""
    name = re.escape(package) + r"(?![\w.])"
    own_crash = re.compile(
        rf"Process: {name}, PID|>>> {name} <<<|ANR in {name}"
        rf"|am_crash.*[\[,]{name},|am_anr.*[\[,]{name},"
    )
    return [line.strip() for line in logcat.splitlines() if own_crash.search(line)]


# --- Texts of the app ----------------------------------------------------------------------


class Texts:
    """English texts of a source tree by resource name."""

    def __init__(self, source):
        self.source = pathlib.Path(source)
        self.values = {}
        # app/ and core/designsystem/, but no other checkout further down in the tree.
        for module in ("*", "*/*"):
            for path in sorted(self.source.glob(f"{module}/src/main/res/values/*.xml")):
                for element in ET.parse(path).getroot().iter("string"):
                    text = re.sub(r"\\(['\"@?])", r"\1", "".join(element.itertext()))
                    self.values.setdefault(element.get("name"), set()).add(text)

    def __getitem__(self, name):
        found = self.values.get(name, set())
        if len(found) != 1:
            raise Failed(f"string {name} is not defined exactly once in {self.source}")
        return next(iter(found))


# --- Screen --------------------------------------------------------------------------------


class Node:
    def __init__(self, element, enabled):
        self.text = element.get("text", "")
        self.description = element.get("content-desc", "")
        self.resource_id = element.get("resource-id", "")
        self.package = element.get("package", "")
        self.selected = element.get("selected") == "true"
        self.enabled = enabled
        bounds = [int(n) for n in re.findall(r"-?\d+", element.get("bounds", ""))]
        self.bounds = bounds if len(bounds) == 4 else [0, 0, 0, 0]

    @property
    def center(self):
        left, top, right, bottom = self.bounds
        return (left + right) // 2, (top + bottom) // 2

    @property
    def visible(self):
        left, top, right, bottom = self.bounds
        return right > left and bottom > top


def parse_screen(xml):
    """All visible nodes of a uiautomator dump.

    A Compose button is a node without text around the text, so a node counts as enabled only
    if everything around it is enabled, too.
    """
    nodes = []

    def walk(element, enabled):
        if element.tag == "node":
            enabled = enabled and element.get("enabled") != "false"
            node = Node(element, enabled)
            if node.visible:
                nodes.append(node)
        for child in element:
            walk(child, enabled)

    walk(ET.fromstring(xml), True)
    return nodes


def find(nodes, label=None, resource_id=None, package=None):
    """First node with exactly this text or content description, or this resource id."""
    for node in nodes:
        if package is not None and not node.package.endswith(package):
            continue
        if label is not None and label not in (node.text, node.description):
            continue
        if resource_id is not None and not node.resource_id.endswith(resource_id):
            continue
        return node
    return None


def selected_label(nodes, label, package=PACKAGE):
    """Whether a tab with this label is selected, whichever of its nodes carries the state."""
    labelled = [n for n in nodes if n.package == package and label in (n.text, n.description)]
    selected = [n for n in nodes if n.package == package and n.selected]
    return any(
        s.bounds[0] <= n.center[0] <= s.bounds[2] and s.bounds[1] <= n.center[1] <= s.bounds[3]
        for n in labelled for s in selected
    )


# --- Device --------------------------------------------------------------------------------


def log(message):
    print(f"release-start: {message}", flush=True)


def run(command, check=True, timeout=180):
    result = subprocess.run(
        command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=timeout
    )
    output = result.stdout.decode("utf-8", errors="replace")
    if check and result.returncode != 0:
        raise Failed(f"{pathlib.Path(command[0]).name} failed ({result.returncode}): {output.strip()}")
    return output


def android_home():
    home = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not home:
        raise Failed("ANDROID_HOME is not set")
    return pathlib.Path(home)


def build_tool(name):
    def version(path):
        return [int(n) for n in re.findall(r"\d+", path.parent.name)]

    tools = sorted((android_home() / "build-tools").glob(f"*/{name}"), key=version)
    if not tools:
        raise Failed(f"{name} not found in the build-tools of ANDROID_HOME")
    return str(tools[-1])


class Device:
    def __init__(self, serial):
        self.adb = str(android_home() / "platform-tools/adb")
        if not serial:
            lines = run([self.adb, "devices"]).splitlines()[1:]
            serials = [line.split()[0] for line in lines if line.strip().endswith("device")]
            if len(serials) != 1:
                raise Failed(f"expected one device, found {serials}; use --serial")
            serial = serials[0]
        self.serial = serial
        # The app is uninstalled during the run. Never do that to a real phone.
        qemu = self.shell("getprop ro.kernel.qemu; getprop ro.boot.qemu").split()
        if not serial.startswith("emulator-") or "1" not in qemu:
            raise Failed(f"{serial} is not an emulator; this script deletes the app's data")
        if self.installed():
            raise Failed(f"{PACKAGE} is already installed on {serial}; its data would be deleted")

    def command(self, *arguments, **options):
        return run([self.adb, "-s", self.serial, *arguments], **options)

    def shell(self, command, **options):
        return self.command("shell", command, **options)

    def push_when_ready(self, file, path):
        """Copy a file to the shared storage, which is mounted some time after the boot."""
        deadline = time.monotonic() + 90
        while True:
            try:
                self.command("push", str(file), path)
                return
            except Failed:
                if time.monotonic() > deadline:
                    raise
                time.sleep(2)

    def installed(self):
        return f"package:{PACKAGE}" in self.shell(f"pm list packages {PACKAGE}").split()

    def crashes(self):
        """The crash reports, with the stack trace around them."""
        # Crashes are in the crash buffer, ANRs in the events buffer. Both are small enough to
        # be read again and again while waiting.
        found = find_crashes(self.command("logcat", "-d", "-b", "crash,events"))
        if not found:
            return None
        crash_buffer = self.command("logcat", "-d", "-b", "crash", "-v", "brief", check=False)
        return "\n".join(found + crash_buffer.splitlines()[:60])

    def check_no_crash(self):
        found = self.crashes()
        if found:
            raise Failed(f"the app crashed or stopped responding:\n{found}")

    def screen(self):
        deadline = time.monotonic() + 90
        while time.monotonic() < deadline:
            output = self.command("exec-out", "uiautomator", "dump", "/dev/tty", check=False, timeout=60)
            end = output.find("</hierarchy>")
            start = output.find("<?xml")
            if start >= 0 and end >= 0:
                nodes = parse_screen(output[start:end + len("</hierarchy>")])
                wait = find(nodes, resource_id="android:id/aerr_wait")
                if wait is None:
                    return nodes
                # "... isn't responding": an ANR of the app itself fails here, one of the
                # system on a slow runner is waited out.
                self.check_no_crash()
                log("closing the 'not responding' dialog of another app")
                self.tap(wait)
            # An app that hangs or has died leaves nothing to read.
            self.check_no_crash()
            time.sleep(1)
        raise Failed("the screen stays unreadable, the app does not respond")

    def tap(self, node):
        x, y = node.center
        self.shell(f"input tap {x} {y}")

    def wait(self, what, condition, timeout=60):
        """Wait until condition(nodes) is true and return its value."""
        deadline = time.monotonic() + timeout
        while True:
            value = condition(self.screen())
            if value:
                return value
            self.check_no_crash()
            if time.monotonic() > deadline:
                raise Failed(f"not visible after {timeout} s: {what}")
            time.sleep(0.5)

    def wait_enabled(self, label, package=PACKAGE, timeout=60):
        def enabled(nodes):
            node = find(nodes, label=label, package=package)
            return node if node and node.enabled else None

        return self.wait(f"“{label}”", enabled, timeout)

    def scroll_to(self, label):
        """Scroll down until the enabled control with this label is on the screen."""
        for _ in range(25):
            node = find(self.screen(), label=label, package=PACKAGE)
            if node:
                return self.wait_enabled(label)
            self.check_no_crash()
            self.swipe_up()
        raise Failed(f"“{label}” not found by scrolling")

    def swipe_up(self):
        width, height = [int(n) for n in re.findall(r"(\d+)x(\d+)", self.shell("wm size"))[-1]]
        x = width // 2
        # Slow, so that the list stops where the finger does.
        self.shell(f"input swipe {x} {height * 7 // 10} {x} {height * 4 // 10} 600")

    def save_evidence(self, directory):
        directory = pathlib.Path(directory)
        directory.mkdir(parents=True, exist_ok=True)
        with (directory / "screen.png").open("wb") as handle:
            subprocess.run(
                [self.adb, "-s", self.serial, "exec-out", "screencap", "-p"],
                stdout=handle, timeout=60, check=False,
            )
        for name, arguments in {
            "screen.xml": ("exec-out", "uiautomator", "dump", "/dev/tty"),
            "logcat.txt": ("logcat", "-d", "-b", "main,system,crash,events"),
        }.items():
            (directory / name).write_text(
                self.command(*arguments, check=False), encoding="utf-8"
            )


# --- App -----------------------------------------------------------------------------------


class App:
    """The app on the device, with the texts of the version that is installed."""

    def __init__(self, device, apk, texts):
        self.device = device
        self.apk = apk
        self.texts = texts

    def install(self, update=False):
        """Install the APK and make sure that exactly this file is on the device."""
        self.device.command("install", *(["-r"] if update else []), str(self.apk), timeout=300)
        path = self.device.shell(f"pm path {PACKAGE}").strip().removeprefix("package:")
        installed = self.device.shell(f"sha256sum '{path}'").split()[0]
        if installed != hashlib.sha256(self.apk.read_bytes()).hexdigest():
            raise Failed("the installed APK is not the one under test")
        self.device.shell(f"cmd locale set-app-locales {PACKAGE} --locales en-US")

    def start(self, onboarding=False):
        """Start the app and wait for the home screen; only a new app may show the onboarding."""
        texts = self.texts
        output = self.device.shell(f"am start -W -n {ACTIVITY}")
        if "Error" in output:
            raise Failed(f"cannot start the app: {output.strip()}")
        skip = texts["onboarding_skip"]
        first = self.device.wait(
            "onboarding or home screen",
            lambda nodes: find(nodes, label=skip, package=PACKAGE) or self.is_home(nodes),
            timeout=90,
        )
        if (first is not True) != onboarding:
            raise Failed("the onboarding " + ("is missing" if onboarding else "is shown again"))
        if onboarding:
            self.device.tap(first)  # skips to the last step
            self.device.tap(self.device.wait_enabled(texts["onboarding_start_button"]))
            self.device.wait("home screen after the onboarding", self.is_home)
        self.device.check_no_crash()

    def restart(self):
        """Second start after the process was killed."""
        self.device.shell(f"am force-stop {PACKAGE}")
        if self.device.shell(f"pidof {PACKAGE}", check=False).strip():
            raise Failed("the app survived force-stop")
        self.start()

    def is_home(self, nodes):
        """The home tab is selected, all tabs are there and the home content is drawn."""
        texts = self.texts
        tabs = [texts[name] for name in ("nav_home", "nav_plans", "nav_history", "nav_exercises")]
        return (
            all(find(nodes, label=tab, package=PACKAGE) for tab in tabs)
            and selected_label(nodes, texts["nav_home"])
            and find(nodes, label=texts["settings_title"], package=PACKAGE) is not None
        )

    def check_history(self, names):
        """The workouts are really shown, not only stored."""
        self.device.tap(self.device.wait_enabled(self.texts["nav_history"]))

        def shown(nodes):
            texts = [n.text + n.description for n in nodes if n.package == PACKAGE]
            return {name for name in names if any(name in text for text in texts)}

        missing = set(names) - self.device.wait("a workout in the history", shown)
        for _ in range(15):
            if not missing:
                break
            self.device.swipe_up()
            missing -= shown(self.device.screen())
        if missing:
            raise Failed(f"not in the history: {', '.join(sorted(missing))}")
        self.device.tap(self.device.wait_enabled(self.texts["nav_home"]))
        self.device.wait("home screen", self.is_home)

    def open_settings(self):
        self.device.tap(self.device.wait_enabled(self.texts["settings_title"]))
        self.device.wait(
            "settings", lambda nodes: find(nodes, label=self.texts["nav_back"], package=PACKAGE)
        )

    def close_settings(self):
        # Import and export leave the list scrolled down, but the bar with the button stays.
        self.device.tap(self.device.wait_enabled(self.texts["nav_back"]))
        self.device.wait("home screen", self.is_home)

    def import_backup(self, name):
        texts = self.texts
        self.open_settings()
        self.device.tap(self.device.scroll_to(texts["settings_backup_import"]))
        self.pick(name)
        self.device.wait(
            "import confirmation",
            lambda nodes: find(nodes, label=texts["settings_import_dialog_title"]),
        )
        self.device.tap(self.device.wait_enabled(texts["settings_import_dialog_confirm"]))
        self.device.wait(
            "end of the import",
            lambda nodes: not find(nodes, label=texts["settings_import_dialog_title"])
            and self.enabled(find(nodes, label=texts["settings_backup_export"])),
        )
        self.close_settings()

    def export_backup(self, target):
        """Export through the file picker and return the parsed file."""
        texts = self.texts
        before = self.downloads()
        self.open_settings()
        self.device.tap(self.device.scroll_to(texts["settings_backup_export"]))
        self.device.tap(self.device.wait(
            "save button of the file picker",
            lambda nodes: self.enabled(find(nodes, resource_id="android:id/button1", package="documentsui")),
        ))
        self.device.wait_enabled(texts["settings_backup_export"])
        deadline = time.monotonic() + 60
        while True:
            created = self.downloads() - before
            if created:
                path = f"{DOWNLOADS}/{sorted(created)[0]}"
                self.device.command("pull", path, str(target))
                try:
                    payload = json.loads(target.read_text(encoding="utf-8"))
                    self.device.shell(f"rm '{path}'")
                    break
                except ValueError:
                    pass  # still being written
            if time.monotonic() > deadline:
                raise Failed("the export did not create a readable backup file")
            time.sleep(1)
        self.close_settings()
        return payload

    @staticmethod
    def enabled(node):
        return node if node and node.enabled else None

    def downloads(self):
        return set(self.device.shell(f"ls {DOWNLOADS}").split("\n")) - {""}

    def pick(self, name):
        """Open the file in the system file picker, from the Downloads root if needed."""
        deadline = time.monotonic() + 90
        opened = False
        while time.monotonic() < deadline:
            # The picker loads in steps and may swallow a tap, so look again after each one.
            nodes = self.device.screen()
            opened = opened or find(nodes, package="documentsui") is not None
            menu = find(nodes, resource_id="id/drawer_roots", package="documentsui")
            node = (
                find(nodes, label=name, package="documentsui")
                or (menu and find(nodes, label="Downloads", package="documentsui"))
                or find(nodes, label="Show roots", package="documentsui")
            )
            if node:
                self.device.tap(node)
                time.sleep(1)
            elif opened and find(nodes, package=PACKAGE):
                return  # only then the file is chosen; before, the picker is still starting
            self.device.check_no_crash()
        raise Failed(f"cannot open {name} in the file picker")


# --- Run -----------------------------------------------------------------------------------


def sign(apks, directory):
    """Sign copies of the APKs with a new key that only exists in directory."""
    key, password = directory / "throwaway.jks", directory / "password"
    password.write_text(secrets.token_hex(16), encoding="utf-8")
    java_home = os.environ.get("JAVA_HOME")
    keytool = str(pathlib.Path(java_home) / "bin/keytool") if java_home else "keytool"
    run([
        keytool, "-genkeypair", "-keystore", str(key), "-storepass:file", str(password),
        "-alias", "ci", "-keyalg", "RSA", "-keysize", "2048", "-validity", "2",
        "-dname", "CN=Thrym CI throwaway",
    ])
    signed = []
    for index, apk in enumerate(apks):
        output = directory / f"{index}-{apk.name}"
        run([
            build_tool("apksigner"), "sign", "--ks", str(key), "--ks-pass", f"file:{password}",
            "--out", str(output), str(apk),
        ])
        signed.append(output)
    return signed


def describe(apk):
    """Version of the APK; a debuggable one is not what users get."""
    badging = run([build_tool("aapt2"), "dump", "badging", str(apk)])
    if "application-debuggable" in badging:
        raise Failed(f"{apk} is a debug build")
    package = re.search(r"name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging)
    if not package or package[1] != PACKAGE:
        raise Failed(f"{apk} is not {PACKAGE}")
    return f"{package[3]} ({package[2]})"


def run_fresh(device, app, backup, work):
    log("fresh: install and first start")
    app.install()
    app.start(onboarding=True)
    log("fresh: second start after force-stop")
    app.restart()
    log("fresh: import and export")
    app.import_backup(IMPORT_NAME)
    check_same_data(backup, app.export_backup(work / "fresh-export.json"), "fresh: import and export")
    device.check_no_crash()


def run_update(device, old, new, backup, work):
    log("update: old version with workouts")
    old.install()
    old.start(onboarding=True)
    old.import_backup(IMPORT_NAME)
    before = old.export_backup(work / "old-export.json")
    check_same_data(backup, before, "update: old version")
    device.shell(f"am force-stop {PACKAGE}")
    log("update: new version over it")
    new.install(update=True)
    new.start()
    log("update: second start after force-stop")
    new.restart()
    new.check_history([session["name"] for session in backup["workoutSessions"]])
    check_same_data(before, new.export_backup(work / "new-export.json"), "update: after the update")
    device.check_no_crash()


def run_all(args):
    apks = [args.apk] + ([] if args.fresh_only else [args.old_apk])
    for apk in apks:
        log(f"{apk.name}: version {describe(apk)}")
    texts = Texts(ROOT)
    old_texts = None if args.fresh_only else Texts(args.old_source)
    backup = json.loads(TEST_BACKUP.read_text(encoding="utf-8"))
    device = Device(args.serial)
    started = time.monotonic()
    with tempfile.TemporaryDirectory() as tmp:
        work = pathlib.Path(tmp)
        signed = sign(apks, work)
        new = App(device, signed[0], texts)
        device.command("logcat", "-G", "8M", check=False)
        device.command("logcat", "-b", "all", "-c", check=False)
        try:
            device.push_when_ready(TEST_BACKUP, f"{DOWNLOADS}/{IMPORT_NAME}")
            run_fresh(device, new, backup, work)
            if not args.fresh_only:
                device.command("uninstall", PACKAGE)
                run_update(device, App(device, signed[1], old_texts), new, backup, work)
        except Exception:
            if args.report_dir:
                device.save_evidence(args.report_dir)
                for export in work.glob("*-export.json"):
                    shutil.copy(export, args.report_dir)
            raise
        finally:
            device.command("uninstall", PACKAGE, check=False)
            device.shell(f"rm {DOWNLOADS}/{IMPORT_NAME}", check=False)
    log(f"OK after {time.monotonic() - started:.0f} s")


# --- Selftest ------------------------------------------------------------------------------


def _selftest():
    backup = json.loads(TEST_BACKUP.read_text(encoding="utf-8"))

    def variant(change):
        copy = json.loads(json.dumps(backup))
        change(copy)
        return data_problems(backup, copy)

    assert variant(lambda b: None) == []
    # New fields and new catalog exercises of a later version are fine.
    assert variant(lambda b: b["workoutSets"][0].update(newField=1)) == []
    assert variant(lambda b: b["exercises"].append({"id": 5000})) == []
    # Every loss, change and duplicate is reported, also in nested fields.
    assert variant(lambda b: b["workoutSessions"].pop()) == ["workoutSessions 13: missing"]
    assert variant(lambda b: b.pop("trainingPlans"))[0] == "trainingPlans 21: missing"
    assert len(variant(lambda b: b["workoutSets"][1].update(weightKg=80.0))) == 1
    assert len(variant(lambda b: b["workoutSets"][5]["cardio"].pop("distanceMeters"))) == 1
    assert len(variant(lambda b: b["readinessData"]["checkIns"].clear())) == 1
    assert variant(lambda b: b["workoutSets"].append({"id": 999})) == [
        "workoutSets: unexpected records 999"
    ]
    assert "workoutSets: duplicate records" in variant(
        lambda b: b["workoutSets"].append(b["workoutSets"][0])
    )
    check_same_data(backup, backup, "selftest")
    try:
        check_same_data({}, {}, "selftest")
        raise AssertionError("two empty backups must not pass")
    except Failed:
        pass

    crash = "E AndroidRuntime: FATAL EXCEPTION: main\nE AndroidRuntime: Process: {}, PID: 42\n"
    assert len(find_crashes(crash.format(PACKAGE))) == 1
    assert find_crashes(crash.format("com.android.systemui")) == []
    assert find_crashes(crash.format(PACKAGE + ".debug")) == []
    assert len(find_crashes(f"E ActivityManager: ANR in {PACKAGE} ({ACTIVITY})")) == 1
    assert len(find_crashes(f"F DEBUG: pid: 1, name: x  >>> {PACKAGE} <<<")) == 1
    assert len(find_crashes(f"I am_crash: [42,0,{PACKAGE},1,java.lang.Error]")) == 1
    assert find_crashes(f"I am_proc_start: [0,42,10190,{PACKAGE},next-top-activity]") == []

    def tab(label, selected, left):
        return (
            f'<node package="{PACKAGE}" selected="{selected}" enabled="true" '
            f'bounds="[{left},900][{left + 100},1000]">'
            f'<node package="{PACKAGE}" text="{label}" selected="false" enabled="true" '
            f'bounds="[{left + 10},950][{left + 90},990]"/></node>'
        )

    def home(selected="Home", content='content-desc="Settings"'):
        tabs = "".join(
            tab(label, str(label == selected).lower(), index * 100)
            for index, label in enumerate(("Home", "Plans", "History", "Exercises"))
        )
        return parse_screen(
            f'<hierarchy>{tabs}<node package="{PACKAGE}" {content} enabled="false" '
            f'bounds="[0,0][50,50]"><node text="Export" package="{PACKAGE}" enabled="true" '
            f'bounds="[0,0][50,50]"/></node></hierarchy>'
        )

    app = App(None, None, {
        "nav_home": "Home", "nav_plans": "Plans", "nav_history": "History",
        "nav_exercises": "Exercises", "settings_title": "Settings",
    })
    assert app.is_home(home())
    assert not app.is_home(home(selected="History"))
    assert not app.is_home(home(content=""))
    assert not app.is_home([])
    # A text inside a disabled button is not tappable.
    assert find(home(), label="Export").enabled is False
    assert find(home(), label="Export", package="documentsui") is None

    texts = Texts(ROOT)
    for name in (
        "nav_home", "nav_plans", "nav_history", "nav_exercises", "nav_back", "onboarding_skip",
        "onboarding_start_button", "settings_title", "settings_backup_export", "settings_backup_import",
        "settings_import_dialog_title", "settings_import_dialog_confirm",
    ):
        assert texts[name] and "\\" not in texts[name], name
    try:
        texts["no_such_string"]
        raise AssertionError("an unknown string must fail")
    except Failed:
        pass

    # A slow picker leaves the app on the screen for a while. The file must still be chosen.
    def window(package, text):
        return parse_screen(
            f'<hierarchy><node package="{package}" text="{text}" bounds="[0,0][50,50]"/></hierarchy>'
        )

    class SlowPicker:
        def __init__(self):
            self.screens = [
                window(PACKAGE, "Import backup"),
                window("com.android.documentsui", IMPORT_NAME),
                window(PACKAGE, "Import backup?"),
            ]
            self.tapped = []

        def screen(self):
            return self.screens.pop(0)

        def tap(self, node):
            self.tapped.append(node.text)

        def check_no_crash(self):
            pass

    slow = SlowPicker()
    App(slow, None, {}).pick(IMPORT_NAME)
    assert slow.tapped == [IMPORT_NAME], "gave up before the file picker was there"
    print("release-start: selftest OK")


def main():
    parser = argparse.ArgumentParser(
        description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter
    )
    parser.add_argument("--apk", type=pathlib.Path, help="release APK of this source tree")
    parser.add_argument("--old-apk", type=pathlib.Path, help="release APK of an older commit")
    parser.add_argument("--old-source", type=pathlib.Path, help="source tree of the old APK")
    parser.add_argument("--fresh-only", action="store_true", help="skip the update")
    parser.add_argument("--serial", default=os.environ.get("ANDROID_SERIAL"))
    parser.add_argument("--report-dir", type=pathlib.Path, help="screenshot and log of a failure")
    parser.add_argument("--selftest", action="store_true")
    args = parser.parse_args()

    if args.selftest:
        _selftest()
        return 0
    if not args.apk or not (args.fresh_only or (args.old_apk and args.old_source)):
        parser.error("--apk and either --old-apk with --old-source or --fresh-only are required")
    try:
        run_all(args)
    except Failed as failure:
        print(f"release-start: FAILED: {failure}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
