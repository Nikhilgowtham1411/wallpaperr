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
    f.write('<?xml version="1.0" encoding="utf-8"?><map><string name="ids">a,b,a2,b2,a3,b3</string><int name="slide" value="0" /><boolean name="wake" value="false" /></map>')
for copy, source in [("a2","a"),("b2","b"),("a3","a"),("b3","b")]:
    push(f"photo_{source}.jpg", f"photo_{copy}.jpg")
    push(f"cut_{source}.png", f"cut_{copy}.png")
adb("push", "prefs.xml", "/data/local/tmp/prefs.xml")
adb("shell", "run-as", PKG, "cp", "/data/local/tmp/prefs.xml", "shared_prefs/tiltwall.xml")

Image.new("RGB", (1080, 2280), (40, 60, 160)).save("home.jpg")
push("home.jpg", "home.jpg")

def tap_any(*labels):
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml", check=False)
    xml = adb("shell", "cat", "/sdcard/ui.xml", check=False).lower()
    for label in labels:
        for node in re.findall(r"<node [^>]*>", xml):
            if f'text="{label}"' in node or f'content-desc="{label}"' in node:
                x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups())
                adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
                time.sleep(3)
                return True
    return False

def tilt(degrees, name):
    x, y = 9.81 * math.sin(math.radians(degrees)), 9.81 * math.cos(math.radians(degrees))
    adb("emu", "sensor", "set", "acceleration", f"{x:.2f}:{y:.2f}:0")
    shot(name)

adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity")
shot("1_photos")
tap("Clock")
shot("2_clock")
tap("Style")
shot("3_style")
tap("Change")
shot("4_change_tab")
tap("Home")
shot("4b_home_tab")
tap("Set wallpaper")
shot("5_system_preview")
if not tap_any("set wallpaper"):
    sys.exit("no system Set wallpaper button")
shot("6_chooser")
tap_any("home screen and lock screen", "home and lock screen", "home and lock screens")
adb("shell", "input", "keyevent", "KEYCODE_HOME")
shot("7_home")
adb("shell", "locksettings", "set-pin", "1234")
adb("shell", "input", "keyevent", "KEYCODE_SLEEP")
time.sleep(4)
adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
tilt(0, "8_lock")
tilt(30, "9_lock_left_tilt")
tilt(0, "10_lock_level")
tilt(-30, "11_lock_right_tilt")
tilt(0, "12_lock_level")
adb("shell", "wm", "dismiss-keyguard")
time.sleep(1)
adb("shell", "input", "text", "1234")
adb("shell", "input", "keyevent", "KEYCODE_ENTER")
shot("13_unlocked_home")

def unlock():
    adb("shell", "wm", "dismiss-keyguard")
    time.sleep(1)
    adb("shell", "input", "text", "1234")
    adb("shell", "input", "keyevent", "KEYCODE_ENTER")
    time.sleep(2)

def sleep_wake():
    adb("shell", "input", "keyevent", "KEYCODE_SLEEP")
    time.sleep(4)
    adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
    time.sleep(1)

def resumed():
    return "\n".join(l for l in adb("shell", "dumpsys", "activity", "activities").splitlines() if "ResumedActivity" in l)

def current():
    xml = adb("shell", "run-as", PKG, "cat", "shared_prefs/tiltwall.xml")
    m = re.search(r'name="current" value="(\d+)"', xml)
    return int(m.group(1)) if m else 0

# Slideshow on the locked wallpaper.
adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity")
tap("Change")
tap("3 sec")
adb("shell", "input", "keyevent", "KEYCODE_HOME")
sleep_wake()
before = current(); time.sleep(8); after = current()
print("slideshow moved:", before, "->", after)
if before == after:
    sys.exit("slideshow did not move on the lock screen")
unlock()

# Only-app-clock mode covers the system clock.
adb("shell", "appops", "set", PKG, "SYSTEM_ALERT_WINDOW", "allow")
adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity")
tap("Clock")
tap("Mana clock matrame")
shot("14_only_clock_on")
adb("shell", "input", "keyevent", "KEYCODE_HOME")
sleep_wake()
shot("15_only_clock_lock")
shown = "LockActivity" in resumed()
print("own clock lock screen shown:", shown)
adb("shell", "input", "swipe", "540", "1900", "540", "300", "200")
time.sleep(2)
adb("shell", "input", "text", "1234")
adb("shell", "input", "keyevent", "KEYCODE_ENTER")
shot("16_only_clock_unlocked")
left_over = "LockActivity" in resumed()

info = adb("shell", "dumpsys", "wallpaper")
log = adb("logcat", "-d")
with open("shots/logcat.txt", "w") as f:
    f.write(log)
if "FATAL EXCEPTION" in log:
    print(log[log.index("FATAL EXCEPTION"):][:4000])
    sys.exit("app crashed")
if "TiltWallpaperService" not in info:
    sys.exit("live wallpaper not set")
if not shown or left_over:
    sys.exit(f"own clock screen: shown={shown} left over after unlock={left_over}")
