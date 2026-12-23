#!/usr/bin/env python3
"""Take the raw Android store screenshots in all languages, in one run.

usage: capture.py [--lang en,de,...] [--shots 1,2,3,4,5] [--serial emulator-5554]

Installs the debug build on a booted emulator (Android 15, 1080 x 2400, 420 dpi), imports the invented
data of demo-backup.py through the app and writes raw/android/<lang>/1.png to 5.png. The clock of
the emulator is set to a fixed day, 9:41, and the system language changes with the app, because
the lock screen shows both. The app is removed again at the end.

Needs ANDROID_HOME (platform-tools, build-tools, one platform), a JDK 17 and
app/build/outputs/apk/debug/app-debug.apk (./gradlew :app:assembleDebug). docs/store/README.md
(German) says what each motif shows.
"""
import argparse
import datetime as dt
import importlib.util
import os
import pathlib
import re
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET
import zoneinfo

HERE = pathlib.Path(__file__).resolve().parent
REPO = HERE.parents[2]
APK = REPO / "app/build/outputs/apk/debug/app-debug.apk"
RAW = HERE.parent / "raw/android"
LOCALE_DEX = "/data/local/tmp/thrym-system-locale.dex"
NOW = dt.datetime(2026, 12, 12, 9, 41)
TIMEZONE = "Europe/Berlin"

# Language of the raw images: locale of the phone, resource folder of the app.
LANGUAGES = {
    "en": ("en-US", "values"),
    "de": ("de-DE", "values-de"),
    "fr": ("fr-FR", "values-fr"),
    "es": ("es-ES", "values-es"),
    "pt": ("pt-BR", "values-pt"),
    "ru": ("ru-RU", "values-ru"),
    "zh": ("zh-Hans-CN", "values-b+zh+Hans"),
    "ja": ("ja-JP", "values-ja"),
}

# The folded notification on the lock screen has one line. Where it is too long, take smaller type.
LOCK_SCREEN_TYPE = {"de": 0.8, "es": 0.8, "fr": 0.9}

# The start test of the release build already knows how to drive the app through its real UI.
_spec = importlib.util.spec_from_file_location("release_start_test", REPO / ".github/scripts/release-start-test.py")
ui = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(ui)
PACKAGE = ui.PACKAGE


class Texts:
    """Texts of the app in one language by resource name."""

    def __init__(self, folder):
        self.values, self.plurals = {}, {}
        for module in ("*", "*/*"):
            for path in sorted(REPO.glob(f"{module}/src/main/res/{folder}/*.xml")):
                root = ET.parse(path).getroot()
                for element in root.iter("string"):
                    self.values[element.get("name")] = self.plain(element)
                for element in root.iter("plurals"):
                    self.plurals[element.get("name")] = [self.plain(item) for item in element]

    @staticmethod
    def plain(element):
        text = "".join(element.itertext()).replace("\\n", "\n")
        return re.sub(r"\\(['\"@?])", r"\1", text)

    def pattern(self, name, number):
        """All plural forms of a text whose first placeholder is this number, the others anything."""
        def expression(text):
            parts = re.split(r"%(\d)\$[ds]", text)
            for index in range(1, len(parts), 2):
                parts[index] = str(number) if parts[index] == "1" else ".+"
            return "".join(part if index % 2 else re.escape(part) for index, part in enumerate(parts))

        return re.compile("|".join(expression(text) for text in self.plurals[name]))

    def __getitem__(self, name):
        return self.values[name]


def log(message):
    print(f"store-screenshots: {message}", flush=True)


class Phone(ui.Device):
    def prepare(self, work):
        """Demo status bar, dark system, helper for the system language."""
        java = pathlib.Path(os.environ["JAVA_HOME"]) / "bin/javac" if os.environ.get("JAVA_HOME") else "javac"
        platform = sorted((ui.android_home() / "platforms").glob("android-*/android.jar"))[-1]
        ui.run([str(java), "-source", "11", "-target", "11", "-nowarn", "-cp", str(platform),
                "-d", str(work), str(HERE / "SystemLocale.java")])
        ui.run([ui.build_tool("d8"), "--min-api", "26", "--output", str(work), str(work / "SystemLocale.class")])
        self.command("push", str(work / "classes.dex"), LOCALE_DEX)
        self.shell("settings put global auto_time 0; settings put global sysui_demo_allowed 1")
        self.shell(f"cmd alarm set-timezone {TIMEZONE}")
        self.shell("cmd uimode night yes; svc power stayon false")
        self.shell("settings put system screen_off_timeout 600000; locksettings set-disabled false")
        self.shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
        self.demo_bar()  # the first one after a boot shows the Wi-Fi symbol twice, the next ones do not

    def set_clock(self, moment):
        self.shell(f"cmd alarm set-time {int(moment.replace(tzinfo=zoneinfo.ZoneInfo(TIMEZONE)).timestamp() * 1000)}")

    def set_language(self, tag):
        self.shell(f"CLASSPATH={LOCALE_DEX} app_process / SystemLocale {tag}")
        deadline = time.monotonic() + 30
        while self.shell("getprop persist.sys.locale").strip() != tag:
            if time.monotonic() > deadline:
                raise ui.Failed(f"the system language did not change to {tag}")
            time.sleep(0.5)
        # Without airplane mode the lock screen shows the name of a real mobile network. It takes
        # over a new language only when the mode changes.
        self.shell("cmd connectivity airplane-mode disable")
        time.sleep(3)
        self.shell("cmd connectivity airplane-mode enable")
        time.sleep(3)

    def swipe_up(self):
        """Almost a whole screen, because the settings are long; slow, so that it is no tap."""
        self.shell("input swipe 540 1900 540 600 500")

    def drag(self, distance):
        """Move the list by about this many pixels, down for positive ones."""
        distance += 21 if distance > 0 else -21  # the list only starts to move after 8 dp
        start = 1300 - distance // 2
        self.shell(f"input swipe 540 {start} 540 {start + distance} 1000")

    def demo_bar(self):
        """A tidy status bar. Needed again whenever the system draws its bar anew."""
        demo = "am broadcast -a com.android.systemui.demo -e command"
        self.shell(f"{demo} exit")
        time.sleep(1)
        for command in (
            "enter",
            f"clock -e hhmm {NOW:%H%M}",
            "battery -e level 100 -e plugged false",
            "network -e wifi show -e level 4 -e fully true",
            "network -e mobile hide",
            "network -e airplane hide",
            "notifications -e visible false",
        ):
            self.shell(f"{demo} {command}")

    def screenshot(self, path):
        time.sleep(2)
        path.parent.mkdir(parents=True, exist_ok=True)
        with path.open("wb") as handle:
            subprocess.run([self.adb, "-s", self.serial, "exec-out", "screencap", "-p"],
                           stdin=subprocess.DEVNULL, stdout=handle, timeout=60, check=True)
        log(f"{path.parent.name}/{path.name}")

    def visible(self, label):
        return ui.find(self.screen(), label=label, package=PACKAGE)


class Capture:
    def __init__(self, phone, lang, work):
        self.phone, self.lang, self.work = phone, lang, work
        self.locale, folder = LANGUAGES[lang]
        self.texts = Texts(folder)
        self.app = ui.App(phone, APK, self.texts)

    def shot(self, number):
        self.phone.screenshot(RAW / self.lang / f"{number}.png")

    def load(self, state):
        """Replace the data of the app by a state of the demo backup and show the home screen."""
        file = self.work / f"thrym-{state}.json"
        ui.run([sys.executable, str(HERE / "demo-backup.py"), "--lang", self.lang, "--state", state,
                "--now", NOW.isoformat(), "--timezone", TIMEZONE, str(file)])
        self.phone.push_when_ready(file, f"{ui.DOWNLOADS}/{file.name}")
        self.phone.set_clock(NOW)
        self.phone.shell(f"am force-stop {PACKAGE}")
        self.app.start()
        self.app.import_backup(file.name)

    def prefer(self):
        """The two settings that differ from the defaults: no RPE entry, rest counts down."""
        self.app.open_settings()
        self.phone.tap(self.phone.scroll_to(self.texts["settings_intensity_off"]))
        title = self.phone.scroll_to(self.texts["settings_auto_rest_timer_title"])
        self.phone.shell(f"input tap 950 {title.center[1]}")
        self.phone.scroll_to(self.texts["settings_rest_time_title"])
        self.app.close_settings()

    def dismiss_hint(self):
        """The question for a backup folder comes once, after some finished workouts."""
        hint = self.phone.visible(self.texts["folder_backup_hint_dismiss"])
        if hint:
            self.phone.tap(hint)
            self.phone.wait("home without the backup hint",
                            lambda nodes: not ui.find(nodes, label=self.texts["folder_backup_hint_dismiss"]))

    def workout(self, shots):
        """Motif 5, then 1: log the third set, lock the phone; skip the rest."""
        phone, texts = self.phone, self.texts
        self.load("running")
        phone.tap(phone.wait_enabled(texts["dashboard_hero_continue"]))
        phone.wait("running workout", lambda nodes: ui.find(nodes, label=texts["workout_finish_action"], package=PACKAGE))
        phone.swipe_up()
        button = self.log_button(3)
        phone.set_clock(NOW - dt.timedelta(seconds=30))
        phone.tap(button)
        # The rest covers the whole screen and moves all the time, so that reading it takes long.
        deadline = time.monotonic() + 30
        while not self.resting():
            if time.monotonic() > deadline:
                raise ui.Failed("the rest timer is not in the notifications")
            time.sleep(0.5)
        if 5 in shots:
            self.lock_screen()
        phone.tap(phone.wait_enabled(texts["workout_glass_pause_skip"]))
        phone.wait("workout without rest",
                   lambda nodes: ui.find(nodes, label=texts["workout_finish_action"], package=PACKAGE))
        if 1 in shots:
            # The logged sets above, the button just above the edge of the framed image.
            for _ in range(5):
                distance = 1880 - self.log_button(4).center[1]
                if abs(distance) < 15:
                    break
                phone.drag(distance)
            phone.set_clock(NOW + dt.timedelta(seconds=10))
            self.shot(1)

    def log_button(self, number):
        log_set = self.texts.pattern("workout_log_set_button", number)
        return self.phone.wait(f"button to log set {number}", lambda nodes: next(
            (node for node in nodes if node.enabled and log_set.fullmatch(node.text)), None))

    def notifications(self):
        """Keys of all notifications: user|package|id|tag|uid."""
        return re.findall(r"^\s+NotificationRecord\(.* key=(\S+): ", self.phone.shell("dumpsys notification --noredact"), re.M)

    def resting(self):
        return any(key.split("|")[1:3] == [PACKAGE, "2001"] for key in self.notifications())

    def lock_screen(self):
        """Motif 5: only the rest is on the lock screen. Android 15 keeps it folded there; opening it
        leads to the notification shade, which does not look like a lock screen any more."""
        phone = self.phone
        for key in self.notifications():
            if f"|{PACKAGE}|" not in key:
                phone.shell(f"cmd notification snooze --for 3600000 '{key}'")
        # The clock of the lock screen lags one language behind (9:41 or 09:41). It reads its format
        # anew when the 12/24 hour setting changes; without a value the language decides again.
        phone.shell("settings put system time_12_24 12")
        time.sleep(2)
        phone.shell("settings delete system time_12_24")
        phone.shell(f"settings put system font_scale {LOCK_SCREEN_TYPE.get(self.lang, 1.0)}")
        time.sleep(2)
        phone.demo_bar()
        phone.shell("input keyevent KEYCODE_SLEEP")
        time.sleep(2)
        phone.set_clock(NOW + dt.timedelta(seconds=5))
        phone.shell("input keyevent KEYCODE_WAKEUP")
        self.shot(5)
        phone.shell("wm dismiss-keyguard; settings put system font_scale 1.0")
        time.sleep(2)
        phone.demo_bar()

    def home(self):
        """Motif 2."""
        self.load("ready")
        self.dismiss_hint()
        self.shot(2)

    def coach(self, shots):
        """Motifs 3 and 4."""
        phone, texts = self.phone, self.texts
        self.load("coach")
        self.dismiss_hint()
        if 3 in shots:
            phone.tap(phone.wait_enabled(texts["dashboard_progression_review"]))
            phone.wait("suggestions", lambda nodes: not self.app.is_home(nodes))
            self.shot(3)
            phone.shell("input keyevent KEYCODE_BACK")
            phone.wait("home screen", self.app.is_home)
        if 4 in shots:
            phone.tap(phone.wait_enabled(texts["nav_exercises"]))
            squat = texts["exercise_builtin_squat_barbell"]
            if phone.scroll_to(squat).center[1] > 1800:  # behind the navigation bar
                phone.drag(-600)
            phone.tap(phone.wait_enabled(squat))
            phone.wait("statistics", lambda nodes: ui.find(nodes, label=texts["nav_back"], package=PACKAGE))
            self.shot(4)

    def run(self, shots):
        self.phone.set_language(self.locale)
        self.phone.demo_bar()
        if {1, 5} & shots:
            self.workout(shots)
        if 2 in shots:
            self.home()
        if {3, 4} & shots:
            self.coach(shots)
        self.phone.check_no_crash()


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--lang", default=",".join(LANGUAGES), help="comma separated, default: all")
    parser.add_argument("--shots", default="1,2,3,4,5", help="comma separated, default: all")
    parser.add_argument("--serial", default=os.environ.get("ANDROID_SERIAL"))
    args = parser.parse_args()
    languages, shots = args.lang.split(","), {int(number) for number in args.shots.split(",")}
    phone = Phone(args.serial)
    try:
        with tempfile.TemporaryDirectory() as tmp:
            work = pathlib.Path(tmp)
            phone.prepare(work)
            phone.set_language(LANGUAGES["en"][0])
            first = Capture(phone, "en", work)
            phone.set_clock(NOW)
            phone.command("install", str(APK), timeout=300)
            phone.shell(f"pm grant {PACKAGE} android.permission.POST_NOTIFICATIONS")
            first.app.start(onboarding=True)
            first.prefer()
            # Once in English, where the script knows the file picker and the hint fits on the screen.
            first.load("ready")
            first.dismiss_hint()
            for lang in languages:
                Capture(phone, lang, work).run(shots)
    except Exception:
        phone.save_evidence(pathlib.Path(tempfile.gettempdir()) / "thrym-store-screenshots")
        raise
    finally:
        phone.command("uninstall", PACKAGE, check=False)
        phone.shell(f"rm -f {ui.DOWNLOADS}/thrym-*.json {LOCALE_DEX}", check=False)


if __name__ == "__main__":
    sys.exit(main())
