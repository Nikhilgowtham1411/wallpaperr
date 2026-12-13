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
    f.write('<?xml version="1.0" encoding="utf-8"?><map><string name="ids">a,b</string></map>')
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
tap("Home")
shot("4_home_tab")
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
info = adb("shell", "dumpsys", "wallpaper")
log = adb("logcat", "-d")
with open("shots/logcat.txt", "w") as f:
    f.write(log)
if "FATAL EXCEPTION" in log:
    print(log[log.index("FATAL EXCEPTION"):][:4000])
    sys.exit("app crashed")
active = "TiltWallpaperService" in info
print("live wallpaper active:", active)
if not active:
    sys.exit("live wallpaper not set")
