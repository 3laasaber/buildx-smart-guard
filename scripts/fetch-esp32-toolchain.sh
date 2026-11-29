#!/usr/bin/env bash
# Resumable download of the ESP32 toolchains that arduino-cli fails to fetch on slow/unstable links.
# Puts the archives in arduino-cli's staging folder so `arduino-cli core install esp32:esp32` reuses them.
#   ./scripts/fetch-esp32-toolchain.sh        # then re-run ./scripts/build-firmware.sh
set -euo pipefail
IDX="$HOME/.arduino15/package_esp32_index.json"
STAGE="$HOME/.arduino15/staging/packages"
[ -f "$IDX" ] || { echo "ERROR: $IDX not found — run: arduino-cli core update-index"; exit 1; }
mkdir -p "$STAGE"

python3 - "$IDX" > /tmp/sg-toolchains.txt <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
pkg = next(p for p in d["packages"] if p["name"] == "esp32")
def ver(v):
    out = []
    for part in v.replace("-", ".").split("."):
        out.append(int(part) if part.isdigit() else -1)
    return out
plat = max((p for p in pkg["platforms"] if p["architecture"] == "esp32" and p["version"].startswith("3.")), key=lambda p: ver(p["version"]))
need = {(t["name"], t["version"]) for t in plat["toolsDependencies"]}
for t in pkg["tools"]:
    if (t["name"], t["version"]) in need and t["name"] in ("esp-rv32", "esp-x32", "riscv32-esp-elf-gdb"):
        for s in t["systems"]:
            if s["host"] in ("x86_64-pc-linux-gnu", "x86_64-linux-gnu"):
                print(s["url"], s["archiveFileName"], s["size"], t["name"], t["version"])
print("# platform", plat["version"], file=sys.stderr)
PY

while read -r URL NAME SIZE TOOL VER; do
  [ -z "${URL:-}" ] && continue
  DEST="$STAGE/$NAME"
  if [ -f "$DEST" ] && [ "$(stat -c %s "$DEST")" = "$SIZE" ]; then echo "== $TOOL@$VER already complete"; continue; fi
  echo "== downloading $TOOL@$VER ($((SIZE/1048576)) MB) — resumable, safe to re-run if it stops"
  until wget -c --tries=0 --retry-connrefused --waitretry=5 --read-timeout=30 -O "$DEST" "$URL"; do
    echo "   interrupted, resuming in 5 s…"; sleep 5
  done
done < /tmp/sg-toolchains.txt
echo "== toolchains staged in $STAGE. Now run: ./scripts/build-firmware.sh"
