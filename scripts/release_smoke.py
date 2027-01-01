"""Drive the R8-optimized release sources on a disposable Android 16 emulator."""
import hashlib
from pathlib import Path
import re
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGE = "salah.timetable.com.smoketest"
MAIN = PACKAGE + "/io.github.anaschillin.salah.ui.MainActivity"
SAMPLE = Path("samples/synthetic-text-table-2026.pdf")
ANNUAL = Path("samples/synthetic-mosque-b-2027.pdf")
SHOTS = Path("app/build/smoke")


def adb(*args):
    return subprocess.check_output(["adb", "-e", *args], timeout=30)


def shell(*args):
    return adb("shell", *args).decode().strip()


def screenshot(name):
    (SHOTS / (name + ".png")).write_bytes(adb("exec-out", "screencap", "-p"))


def screen():
    for _ in range(4):
        result = shell("uiautomator", "dump", "/sdcard/release-screen.xml")
        if "dumped" in result:
            return list(ET.fromstring(adb("exec-out", "cat", "/sdcard/release-screen.xml")).iter("node"))
        time.sleep(1)
    raise AssertionError("Could not capture emulator accessibility hierarchy")


def find(nodes, value, contains=False):
    for node in nodes:
        labels = (node.get("text", ""), node.get("content-desc", ""))
        if value in labels or (contains and any(value in label for label in labels)):
            return node
    return None


def wait_for(value, *, contains=False, scroll=False):
    for _ in range(10):
        nodes = screen()
        hit = find(nodes, value, contains)
        if hit is not None:
            return hit
        if scroll:
            shell("input", "swipe", "525", "1650", "525", "825", "750")
        else:
            time.sleep(0.5)
    raise AssertionError(f"Missing {value} in {[n.get('text', '')[:70] for n in nodes if n.get('text')]}")


def tap(node):
    left, top, right, bottom = map(int, re.findall(r"-?\d+", node.get("bounds")))
    assert left < right and top < bottom
    shell("input", "tap", str((left + right) // 2), str((top + bottom) // 2))


def select_pdf(filename):
    time.sleep(1)
    picker = screen()
    if find(picker, filename) is None:
        drawer = find(picker, "Show roots")
        if drawer is None:
            drawer = find(picker, "Open navigation drawer")
        if drawer is not None and find(picker, "Downloads") is None:
            tap(drawer)
        if find(screen(), filename) is None:
            tap(wait_for("Downloads"))
    tap(wait_for(filename))


def verify_masjids(filename, masjid, annual=False):
    """Exercise both overlapping dates and a different annual layout on the tablet."""
    tap(wait_for("Open settings"))
    tap(wait_for("Manage masjids", scroll=True))
    tap(wait_for("Add masjid"))
    select_pdf(filename)
    wait_for("Recognised layout", contains=True)
    if annual:
        wait_for("mosque_b_annual_v1", contains=True)
        wait_for("2027-01-01 – 2027-12-31", contains=True)
        wait_for("28 March 2027 · Dhuhr Jamaat left blank", contains=True)
        screenshot("08-annual-review")
    name = next(n for n in screen() if n.get("class") == "android.widget.EditText")
    tap(name)
    time.sleep(0.5)
    shell("input", "text", masjid)
    wait_for(masjid)
    if "mInputShown=true" in shell("dumpsys", "input_method"):
        shell("input", "keyevent", "KEYCODE_BACK")
    tap(wait_for("Approve and add masjid", scroll=True))
    wait_for("Primary · In use")
    wait_for(masjid, scroll=True)
    screenshot("09-annual-added" if annual else "07-masjids")
    tap(wait_for("Use this masjid · " + masjid, scroll=True))
    switch = "Change masjid, " + masjid
    wait_for(switch, contains=True)
    shell("am", "force-stop", PACKAGE)
    shell("am", "start", "-W", "-n", MAIN)
    wait_for(switch, contains=True)
    if annual:
        tap(wait_for("Timetable"))
        wait_for("365 imported dates", contains=True)
        screenshot("10-annual-reopened")
        shell("input", "keyevent", "KEYCODE_BACK")
    tap(wait_for(switch, contains=True))
    wait_for("Secondary · In use")
    tap(wait_for("Return to primary", contains=True))
    wait_for("Change masjid, My Mosque", contains=True)
    tap(wait_for("Timetable"))
    wait_for("14 imported dates", contains=True)
    if annual:
        print("PASS: Annual PDF review warning, 365 dates after restart and all 14 primary dates retained")
    else:
        print("PASS: Separate overlapping masjid, switch, restart, return to primary and retained dates")


def run():
    assert shell("getprop", "ro.kernel.qemu") == "1"
    assert shell("getprop", "ro.build.version.sdk") == "36"
    shell("input", "keyevent", "KEYCODE_WAKEUP")
    shell("wm", "dismiss-keyguard")
    shell("settings", "put", "system", "screen_off_timeout", "600000")
    shell("wm", "size", "1080x2340")
    shell("wm", "density", "440")
    # A cold boot can leave the launcher dialog over the first activity even
    # after sys.boot_completed. Never dismiss a dialog for the app under test.
    home = screen()
    if find(home, "Pixel Launcher isn't responding") is not None:
        print("Waiting for Pixel Launcher to finish first boot")
        tap(wait_for("Wait"))
    filename = "SalahTest.pdf"
    path = "/sdcard/Download/" + filename
    adb("push", str(SAMPLE), path)
    shell("am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE", "-d", "file://" + path)
    shell("am", "start", "-W", "-n", MAIN)
    tap(wait_for("Choose PDF"))
    select_pdf(filename)
    wait_for("Review before approving")
    wait_for("2026-11-08 – 2026-11-21", contains=True)
    screenshot("01-pdf-review")
    tap(wait_for("Approve and save locally", scroll=True))
    wait_for("Timetable")
    shell("am", "force-stop", PACKAGE)
    shell("am", "start", "-W", "-n", MAIN)
    tap(wait_for("Timetable"))
    wait_for("14 imported dates", contains=True)
    screenshot("02-phone")
    tap(wait_for("Month"))
    wait_for("14 published dates · 16 missing", contains=True)
    tap(wait_for("Fasting"))
    wait_for("Suhoor", contains=True)
    # Bring the first published Sunday into view after the uncovered first week.
    shell("input", "swipe", "525", "1670", "525", "1020", "750")
    wait_for("Sunday, 8 November 2026", contains=True)
    screenshot("06-month-fasting")
    tap(wait_for("Ramadan"))
    wait_for("No approved dates in a calculated Ramadan", contains=True)
    tap(wait_for("Days"))
    wait_for("Jump to month")
    tap(wait_for("Open settings"))
    fingerprint = hashlib.sha256(SAMPLE.read_bytes()).hexdigest()
    wait_for(fingerprint, contains=True, scroll=True)
    screenshot("03-approved")
    wait_for("Installed version", contains=True, scroll=True)
    assert find(screen(), "App updates") is None
    shell("input", "keyevent", "KEYCODE_BACK")
    wait_for("14 imported dates", contains=True)
    shell("wm", "size", "1600x2400")
    shell("wm", "density", "280")
    wait_for("14 imported dates", contains=True)
    screenshot("04-tablet")
    shell("input", "keyevent", "KEYCODE_BACK")
    wait_for("Yesterday")
    screenshot("05-today")
    print("PASS: Android 16 optimized import, 14 dates, saved PDF fingerprint, restart, Back and resize")
    print("PASS: Monthly fasting table, 16 uncovered dates, unavailable Ramadan and return to Days")
    verify_masjids(filename, "Travel")
    # Reuse the same picker entry so the test also rules out a stale cached PDF.
    adb("push", str(ANNUAL), path)
    shell("am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE", "-d", "file://" + path)
    verify_masjids(filename, "Annual", annual=True)


if __name__ == "__main__":
    SHOTS.mkdir(parents=True, exist_ok=True)
    try:
        run()
    except Exception:
        screenshot("failure")
        raise
