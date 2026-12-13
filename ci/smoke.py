"""Seeds two test photos with cut-outs, drives the app on an emulator and saves screenshots."""
import math, os, re, subprocess, sys, time
from PIL import Image, ImageDraw

PKG = "com.nikhil.tiltwall"
os.makedirs("shots", exist_ok=True)

def adb(*args, check=True):
    return subprocess.run(["adb", *args], check=check, capture_output=True, text=True).stdout

def shot(name):
    time.sleep(3)
    with open(f"shots/{name}.png", "wb") as f:
        subprocess.run(["adb", "exec-out", "screencap", "-p"], check=True, stdout=f)

def tap(label):
    for _ in range(6):
        adb("shell", "uiautomator", "dump", "/sdcard/ui.xml", check=False)
        xml = adb("shell", "cat", "/sdcard/ui.xml", check=False)
        for node in re.findall(r"<node [^>]*>", xml):
            if f'text="{label}' in node:
                x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups())
                adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
                time.sleep(2)
                return
        time.sleep(2)
    shot("failed")
    sys.exit(f"button not found: {label}")

def push(local, name):
    adb("push", local, f"/data/local/tmp/{name}")
    adb("shell", "run-as", PKG, "cp", f"/data/local/tmp/{name}", f"files/{name}")

adb("install", "-r", "TiltWall.apk")
adb("logcat", "-c")
adb("shell", "appops", "set", PKG, "SYSTEM_ALERT_WINDOW", "allow")
adb("shell", "settings", "put", "secure", "immersive_mode_confirmations", "confirmed")
adb("shell", "run-as", PKG, "mkdir", "-p", "files", "shared_prefs")
for name, sky, body in [("a", (130, 170, 120), (30, 30, 40)), ("b", (200, 150, 120), (150, 30, 60))]:
    photo = Image.new("RGB", (1080, 2280), sky)
    cut = Image.new("RGBA", (1080, 2280), (0, 0, 0, 0))
    for image in (photo, cut):
        d = ImageDraw.Draw(image)
        d.ellipse((420, 560, 660, 820), fill=body)
        d.rounded_rectangle((360, 800, 720, 2100), 120, fill=body)
    photo.save(f"photo_{name}.jpg")
    cut.save(f"cut_{name}.png")
    push(f"photo_{name}.jpg", f"photo_{name}.jpg")
    push(f"cut_{name}.png", f"cut_{name}.png")
with open("prefs.xml", "w") as f:
    f.write('<?xml version="1.0" encoding="utf-8"?><map><string name="ids">a,b</string></map>')
adb("push", "prefs.xml", "/data/local/tmp/prefs.xml")
adb("shell", "run-as", PKG, "cp", "/data/local/tmp/prefs.xml", "shared_prefs/tiltwall.xml")

adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity")
shot("1_main")
tap("Edit &amp; Apply")
shot("2_edit_photo")
tap("Clock")
shot("3_edit_clock")
tap("Style")
tap("Outline")
shot("4_outline")
tap("Fill")
tap("✓ Apply")
adb("shell", "input", "keyevent", "KEYCODE_HOME")
adb("shell", "locksettings", "set-pin", "1234")
adb("shell", "input", "keyevent", "KEYCODE_SLEEP")
time.sleep(4)
adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
shot("5_lock")
def tilt(degrees, name):
    x, y = 9.81 * math.sin(math.radians(degrees)), 9.81 * math.cos(math.radians(degrees))
    adb("emu", "sensor", "set", "acceleration", f"{x:.2f}:{y:.2f}:0")
    shot(name)

tilt(0, "5a_level")
tilt(14, "5b_half_tilt")
tilt(35, "5c_left_tilt_next")
tilt(0, "5d_level_stays")
tilt(-35, "5e_right_tilt_back")
tilt(0, "5f_level")
top = adb("shell", "dumpsys", "activity", "activities")
for line in top.splitlines():
    if "ResumedActivity" in line: print(line)
for line in adb("logcat", "-d").splitlines():
    if re.search(r"LockActivity|LockService|USER_PRESENT", line): print(line[:300])
lock_shown = bool(re.search(r"ResumedActivity.*LockActivity", top))
adb("shell", "input", "swipe", "540", "1900", "540", "300", "200")
shot("6_after_swipe")
adb("shell", "input", "text", "1234")
adb("shell", "input", "keyevent", "KEYCODE_ENTER")
shot("7_unlocked")

log = adb("logcat", "-d")
with open("shots/logcat.txt", "w") as f:
    f.write(log)
if "FATAL EXCEPTION" in log:
    print(log[log.index("FATAL EXCEPTION"):][:4000])
    sys.exit("app crashed")
print("lock screen shown:", lock_shown)
if not lock_shown:
    sys.exit("lock screen did not appear")
