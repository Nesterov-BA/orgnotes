"""T-055: check the release manifest and compare packaged assets to the Vite build."""

import os
from pathlib import Path
import subprocess
import sys
from zipfile import ZipFile


apk = Path(sys.argv[1])
aapt = Path(os.environ["ANDROID_HOME"]) / "build-tools" / os.environ["BUILD_TOOLS"] / "aapt2"
badging = subprocess.check_output([aapt, "dump", "badging", apk], text=True)
if "application-debuggable" in badging or "android.permission.INTERNET" in badging:
    sys.exit("Unexpected debugging or network access in the release APK")

dist = Path("web/dist")
expected = {f"assets/web/{p.relative_to(dist)}": p for p in dist.rglob("*") if p.is_file()}
if "assets/web/index.html" not in expected or not any(name.endswith(".woff2") for name in expected):
    sys.exit("Incomplete Vite build")

with ZipFile(apk) as archive:
    packaged = {name for name in archive.namelist() if name.startswith("assets/web/")}
    if packaged != expected.keys():
        sys.exit(f"Unexpected or missing web assets: {sorted(packaged ^ expected.keys())}")
    for name, path in expected.items():
        if archive.read(name) != path.read_bytes():
            sys.exit(f"Packaged asset differs from the Vite build: {name}")
print(f"Verified {len(expected)} packaged web assets")
