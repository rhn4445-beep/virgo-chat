import os
import stat
import urllib.request

BASE = "https://github.com/rhn4445-beep/virgo-chat/raw/main"
FILES = ["gateway-linux", "index.html", "manifest.json", "sw.js", "icon.png"]

os.makedirs("uploads", exist_ok=True)

for name in FILES:
    url = f"{BASE}/{name}"
    print(f"Downloading {url}...")
    urllib.request.urlretrieve(url, name)

os.chmod("gateway-linux", os.stat("gateway-linux").st_mode | stat.S_IEXEC | stat.S_IXGRP | stat.S_IXOTH)
os.environ["PORT"] = os.environ.get("PORT", "7860")

print(f"Starting gateway-linux on port {os.environ['PORT']}...")
os.execv("./gateway-linux", ["./gateway-linux"])
