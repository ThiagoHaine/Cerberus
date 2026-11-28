"""Fail if the app source gains a store key or a telemetry endpoint."""
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[1] / "app" / "src" / "main"
PATTERNS = [
    re.compile(r"sentry\.io", re.I),
    re.compile(r"firebaseio\.com", re.I),
    re.compile(r"googletagmanager", re.I),
    re.compile(r"AIza[0-9A-Za-z_\-]{20,}"),
    re.compile(r"STEAM_API_KEY\s*=\s*[\"'][^\"']+[\"']"),
    re.compile(r"api_key\s*=\s*[\"'][A-Za-z0-9]{12,}[\"']", re.I),
]
SKIP = {".so", ".png", ".jpg", ".webp", ".ttf", ".otf"}
hits = []
for path in ROOT.rglob("*"):
    if not path.is_file() or path.suffix.lower() in SKIP:
        continue
    try:
        text = path.read_text(encoding="utf-8", errors="ignore")
    except OSError:
        continue
    for pattern in PATTERNS:
        if pattern.search(text):
            hits.append(f"{path}: {pattern.pattern}")
if hits:
    print("\n".join(hits))
    sys.exit(1)
print("secret scan: no store key or telemetry endpoint in app/src/main")
