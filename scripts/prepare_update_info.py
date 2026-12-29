"""Checks update/info.json against the version being built and copies text and picture for the release."""
import json
import re
import shutil
import sys
from pathlib import Path

root = Path(__file__).resolve().parent.parent
target = Path(sys.argv[1])
version = re.search(r'versionName "([^"]+)"', (root / "app/build.gradle").read_text()).group(1)
info = json.loads((root / "update/info.json").read_text(encoding="utf-8"))
if info["version"] != version:
    sys.exit(f"update/info.json is for {info['version']}, but {version} is being built")
for key in ("title", "text"):
    missing = [code for code in ("de", "en", "ru", "tr") if not info[key].get(code, "").strip()]
    if missing:
        sys.exit(f"update/info.json: {key} is missing for {missing}")
target.mkdir(parents=True, exist_ok=True)
(target / "update-info.json").write_text(json.dumps(info, ensure_ascii=False), encoding="utf-8")
name = info.get("bild", "")
if name:
    picture = root / "update" / Path(name).name
    if picture.suffix.lower() not in (".jpg", ".jpeg", ".png"):
        sys.exit("update/info.json: bild must be a JPG or PNG")
    if picture.stat().st_size > 4 * 1024 * 1024:
        sys.exit("update/info.json: bild is larger than 4 MB")
    # The name is fixed; Android recognises the format by its content.
    shutil.copyfile(picture, target / "update-bild.jpg")
print("update text for", version, "picture:", name or "none")
