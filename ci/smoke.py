"""Drives the app on an emulator with seven test photos and saves screenshots."""
import math, os, re, subprocess, sys, time
from PIL import Image, ImageDraw

PKG = "com.nikhil.tiltwall"
os.makedirs("shots", exist_ok=True)

def adb(*args, check=True):
    return subprocess.run(["adb", *args], check=check, capture_output=True, text=True).stdout

def shot(name, wait=3):
    time.sleep(wait)
    with open(f"shots/{name}.png", "wb") as f:
        subprocess.run(["adb", "exec-out", "screencap", "-p"], check=True, stdout=f)

def nodes():
    adb("shell", "rm", "-f", "/sdcard/ui.xml", check=False)
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml", check=False)
    return re.findall(r"<node [^>]*>", adb("shell", "cat", "/sdcard/ui.xml", check=False))

def tap(*labels, required=True):
    for _ in range(5):
        found = nodes()
        for label in labels:
            for node in found:
                if f'text="{label}"'.lower() in node.lower() or f'content-desc="{label}"'.lower() in node.lower():
                    x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups())
                    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
                    time.sleep(2)
                    return True
        # The emulator's launcher sometimes hangs on a slow machine; its dialog covers the app.
        if any("isn't responding" in n for n in found):
            tap("Wait", required=False)
        time.sleep(2)
    if required:
        shot("failed")
        sys.exit(f"button not found: {labels}")
    return False

def push(local, name):
    adb("push", local, f"/data/local/tmp/{name}")
    adb("shell", "run-as", PKG, "cp", f"/data/local/tmp/{name}", f"files/{name}")

angle = 0.0

def tilt(degrees, name=None, wait=3):
    """Turns the upright phone about its long axis: gravity does not change, only the gyroscope sees it."""
    global angle
    adb("emu", "sensor", "set", "acceleration", "0:9.81:0")
    if degrees != angle:
        seconds = 0.8
        adb("emu", "sensor", "set", "gyroscope", f"0:{-math.radians(degrees - angle) / seconds:.3f}:0")
        time.sleep(seconds)
        adb("emu", "sensor", "set", "gyroscope", "0:0:0")
        angle = degrees
    if name: shot(name, wait)
    else: time.sleep(2.5)  # the emulator delivers sensor changes unevenly

def current():
    m = re.search(r'name="current" value="(\d+)"', adb("shell", "run-as", PKG, "cat", "shared_prefs/tiltwall.xml"))
    return int(m.group(1)) if m else 0

def sleep_wake():
    adb("shell", "input", "keyevent", "KEYCODE_SLEEP")
    time.sleep(4)
    adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
    time.sleep(2)

def type_pin():
    adb("shell", "input", "text", "1234")
    adb("shell", "input", "keyevent", "KEYCODE_ENTER")
    time.sleep(2)

adb("install", "-r", "TiltWall.apk")
adb("logcat", "-c")
adb("shell", "settings", "put", "secure", "immersive_mode_confirmations", "confirmed")
# A slow CI machine can make the launcher hang; its dialog would cover the app.
adb("shell", "settings", "put", "global", "hide_error_dialogs", "1")
adb("shell", "run-as", PKG, "mkdir", "-p", "files", "shared_prefs")
colours = [(130,170,120), (200,150,120), (80,110,180), (170,90,150), (190,180,70), (60,150,160), (180,80,70)]
ids = [f"p{i}" for i in range(7)]
for i, (name, sky) in enumerate(zip(ids, colours)):
    photo = Image.new("RGB", (1080, 2280), sky)
    cut = Image.new("RGBA", (1080, 2280), (0, 0, 0, 0))
    for image in (photo, cut):
        d = ImageDraw.Draw(image)
        d.ellipse((420, 560, 660, 820), fill=(30 + i * 25, 30, 40))
        d.rounded_rectangle((360, 800, 720, 2100), 120, fill=(30 + i * 25, 30, 40))
    photo.save(f"photo_{name}.jpg")
    cut.save(f"cut_{name}.png")
    push(f"photo_{name}.jpg", f"photo_{name}.jpg")
    push(f"cut_{name}.png", f"cut_{name}.png")
with open("prefs.xml", "w") as f:
    f.write(f'<?xml version="1.0" encoding="utf-8"?><map><string name="ids">{",".join(ids)}</string></map>')
adb("push", "prefs.xml", "/data/local/tmp/prefs.xml")
adb("shell", "run-as", PKG, "cp", "/data/local/tmp/prefs.xml", "shared_prefs/tiltwall.xml")

adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity")
tilt(0)
shot("1_photos")

# All seven come up by rocking the phone.
seen = [current()]
for i in range(7):
    tilt(30 if i % 2 == 0 else -30)
    seen.append(current())
    tilt(0)
print("rocking visited:", seen)
if len(set(seen)) != 7:
    sys.exit("not every photo came up")

tap("Tilt")
shot("2_tilt_tab")
for n, style in enumerate(["Fade", "Zoom", "Slide", "Parallax", "Wipe", "Circle", "Flip", "Blinds"]):
    tap(style)
    tilt(0)
    tilt(8, f"3{n}_{style}_part", 1)
    tilt(0)

# The accessibility lock screen must cover the phone's own clock.
tap("Clock")
for n, style in enumerate(["Ring", "Orb", "Bar", "Pulse", "Bolt"]):
    tap(f"⚡ {style}")
    adb("shell", "input", "tap", "540", "500")  # hides the panel so the preview shows in full
    shot(f"7{n}_charge_{style}", 1)
    adb("shell", "input", "tap", "540", "500")
    time.sleep(1)
tap("Mana clock matrame (phone clock hide)")
component = f"{PKG}/{PKG}.LockOverlayService"
adb("shell", "settings", "put", "secure", "enabled_accessibility_services", component)
adb("shell", "settings", "put", "secure", "accessibility_enabled", "1")
time.sleep(3)
adb("shell", "input", "keyevent", "KEYCODE_HOME")
adb("shell", "locksettings", "set-pin", "1234")

def overlay_up():
    """True when the lock overlay is visible: it stays attached, at alpha 0, the rest of the time."""
    blocks = re.split(r"(?=Window #\d+ )", adb("shell", "dumpsys", "window", "windows"))
    for block in blocks:
        if re.match(r"Window #\d+ Window\{\S+ u0 com\.nikhil\.tiltwall\}", block):
            hidden = "NOT_TOUCHABLE" in block
            print([l.strip()[:200] for l in block.splitlines() if "fl=" in l or "alpha=" in l or "mAttrs" in l])
            print("overlay window:", "hidden" if hidden else "VISIBLE")
            return not hidden
    print("overlay window: none")
    return False

tilt(0)
adb("shell", "input", "keyevent", "KEYCODE_SLEEP")
time.sleep(4)
adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
shot("40_first_frame", 0)
shot("4_own_lock")
if not overlay_up():
    sys.exit("own lock screen did not appear")
size = re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1]
frames = [b for b in re.split(r"(?=Window #\d+ )", adb("shell", "dumpsys", "window", "windows"))
          if re.match(r"Window #\d+ Window\{\S+ u0 com\.nikhil\.tiltwall\}", b)]
frame = re.search(r"mFrame=(\[\d+,\d+\]\[\d+,\d+\])", frames[0]).group(1)
print("screen", size, "overlay frame", frame)
if frame != f"[0,0][{size[0]},{size[1]}]":
    sys.exit("own lock screen does not cover the whole display")
before = current()
tilt(30)
tilt(0, "5_own_lock_tilted")
print("tilt on own lock:", before, "->", current())
if current() == before:
    sys.exit("tilt did nothing on the lock screen")
def swipe_cover():
    adb("shell", "input", "swipe", "540", "1900", "540", "300", "250")

# Open the PIN pad, then swipe down/back to the lock surface.
swipe_cover()
shot("55_pin_pad", 2)
if overlay_up():
    sys.exit("own lock screen stayed after swipe")
adb("shell", "input", "swipe", "540", "420", "540", "1900", "300")
time.sleep(3)
shot("56_back_from_pin", 0)
if not overlay_up():
    adb("logcat", "-d")
    with open("shots/logcat.txt", "w") as f:
        f.write(adb("logcat", "-d"))
    sys.exit("own lock screen did not return after swiping back from PIN pad")
# Swipe up again and type the PIN straight away.
swipe_cover()
shot("6_after_swipe")
if overlay_up():
    sys.exit("own lock screen stayed after swipe")
type_pin()
shot("7_unlocked", 1)
if overlay_up():
    sys.exit("own lock screen still visible after unlock")
def cpu_ticks():
    pid = adb("shell", "pidof", PKG).strip()
    fields = adb("shell", "cat", f"/proc/{pid}/stat").rsplit(")", 1)[1].split()
    return int(fields[11]) + int(fields[12])

def awake():
    return "mWakefulness=Awake" in adb("shell", "dumpsys", "power")

def cpu_at(degrees):
    sleep_wake()
    tilt(degrees)
    start, began = cpu_ticks(), time.time()
    time.sleep(5)
    print(f"cpu on lock screen held at {degrees} degrees: {(cpu_ticks() - start) / (time.time() - began):.1f}% of one core")

def rest_test():
    cpu_at(0)
    cpu_at(3)
    cpu_at(8)
    began = time.time() - 5
    while awake() and time.time() - began < 60:
        time.sleep(1)
    print(f"lock screen stayed lit about {time.time() - began:.0f}s more; still awake: {awake()}")
    tilt(0)
    adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
    time.sleep(2)
    adb("shell", "input", "keyevent", "KEYCODE_MENU")
    time.sleep(1)
    type_pin()

print("screen timeout setting:", adb("shell", "settings", "get", "system", "screen_off_timeout").strip())
adb("shell", "settings", "put", "system", "screen_off_timeout", "120000")
adb("shell", "svc", "power", "stayon", "false")
adb("shell", "dumpsys", "battery", "unplug")
rest_test()
adb("shell", "dumpsys", "battery", "reset")

# Charging ring and a notification icon on the cover (screenshots to look at).
adb("shell", "cmd", "notification", "allow_listener", f"{PKG}/{PKG}.NotificationIcons", check=False)
adb("shell", "cmd", "notification", "post", "-t", "Hello", "tag1", "text", check=False)
adb("shell", "dumpsys", "battery", "set", "ac", "1")
adb("shell", "dumpsys", "battery", "set", "level", "57")
sleep_wake()
shot("60_charging", 1)
shot("61_charging_still", 6)
adb("shell", "dumpsys", "battery", "reset")

# A call must never be covered, and the cover must come back once it is over.
sleep_wake()
if overlay_up():
    ring = adb("emu", "gsm", "call", "5551234", check=False)
    if "OK" in ring:
        time.sleep(5)
        shot("62_incoming_call", 0)
        print("cover while a call rings:", "visible" if overlay_up() else "hidden")
        if overlay_up():
            sys.exit("cover is over an incoming call")
        adb("emu", "gsm", "cancel", "5551234", check=False)
        for _ in range(45):
            time.sleep(1)
            if overlay_up():
                break
        print("cover after the call:", "visible" if overlay_up() else "hidden")
        if not overlay_up():
            sys.exit("cover did not come back after the call")
    else:
        print("emulator has no phone, call check skipped")

# Second time round, to be sure it comes back.
sleep_wake()
shot("8_own_lock_again")
if not overlay_up():
    sys.exit("own lock screen did not come back")

# Keys go to the phone's keyguard underneath, so this unlocks without touching the cover.
adb("shell", "input", "keyevent", "KEYCODE_MENU")
time.sleep(1)
type_pin()
shot("9_unlocked_behind", 0)
if overlay_up():
    sys.exit("own lock screen did not notice the unlock")

# A video shared to the app: imported as pictures, then played with the subject in front of the clock.
os.makedirs("vframes", exist_ok=True)
for k in range(36):
    x = 40 + k * 6
    frame = Image.new("RGB", (360, 640), (40 + k * 3, 90, 150))
    cutout = Image.new("RGBA", (360, 640), (0, 0, 0, 0))
    for image in (frame, cutout):
        d = ImageDraw.Draw(image)
        d.ellipse((x, 180, x + 90, 270), fill=(200, 60, 60))
        d.rounded_rectangle((x - 20, 260, x + 110, 600), 40, fill=(200, 60, 60))
    frame.save(f"vframes/f{k:04d}.png")
    cutout.save(f"vframes/c{k:04d}.png")
subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-framerate", "12", "-i", "vframes/f%04d.png",
                "-c:v", "libx264", "-pix_fmt", "yuv420p", "-g", "12", "clip.mp4"], check=True)
push("clip.mp4", "clip.mp4")
adb("shell", "am", "start", "-W", "-a", "android.intent.action.SEND", "-t", "video/mp4", "--eu",
    "android.intent.extra.STREAM", f"file:///data/user/0/{PKG}/files/clip.mp4", "-n", f"{PKG}/.MainActivity")
meta = ""
for _ in range(60):
    meta = adb("shell", "run-as", PKG, "sh", "-c", "'cat files/vid_*/meta'", check=False).strip()
    if re.fullmatch(r"\d+ 12", meta):
        break
    time.sleep(2)
print("video import meta:", meta)
if not re.fullmatch(r"\d+ 12", meta) or int(meta.split()[0]) < 30:
    sys.exit("video was not imported")
adb("shell", "am", "force-stop", PKG)
folder = adb("shell", "run-as", PKG, "sh", "-c", "'ls -d files/vid_*'").strip().split()[0]
for k in range(36):
    adb("push", f"vframes/c{k:04d}.png", f"/data/local/tmp/c{k:04d}.png")
    adb("shell", "run-as", PKG, "cp", f"/data/local/tmp/c{k:04d}.png", f"{folder}/c{k:04d}.png")
# A fresh task: the Settings page opened earlier still sits in the app's old one.
adb("shell", "am", "start", "-W", "-f", "0x10008000", "-n", f"{PKG}/.MainActivity")
time.sleep(3)
tap("Photos")  # proves it is the app on screen
adb("shell", "input", "tap", "540", "500")  # hide the panel
shot("80_video_a", 1)
shot("81_video_b", 1)
a, b = Image.open("shots/80_video_a.png").convert("RGB"), Image.open("shots/81_video_b.png").convert("RGB")
from PIL import ImageChops
area = (0, 300, a.width, 1500)  # below the status bar, above the clock-less bottom
if ImageChops.difference(a.crop(area), b.crop(area)).getbbox() is None:
    sys.exit("video did not move")
print("video plays: pictures differ between two moments")

log = adb("logcat", "-d")
with open("shots/logcat.txt", "w") as f:
    f.write(log)
if "FATAL EXCEPTION" in log:
    print(log[log.index("FATAL EXCEPTION"):][:4000])
    sys.exit("app crashed")
