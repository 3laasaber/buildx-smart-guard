#!/usr/bin/env bash
# One-shot firmware build for Linux using the arduino-cli bundled with Arduino IDE 2.x.
#   ./scripts/build-firmware.sh            # install core + libraries, generate root CA, compile
#   ./scripts/build-firmware.sh upload     # same, then flash the board (auto-detects /dev/ttyACM*)
# Everything is logged to build-firmware.log — send that file if something fails.
set -uo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
LOG="$ROOT/build-firmware.log"
exec > >(tee "$LOG") 2>&1

CLI="$(command -v arduino-cli || true)"
if [ -z "$CLI" ]; then
  CLI="$(find "$HOME" -maxdepth 10 -type f -name arduino-cli 2>/dev/null | head -1)"
fi
if [ -z "$CLI" ]; then echo "ERROR: arduino-cli not found (install Arduino IDE 2.x or arduino-cli)"; exit 1; fi
echo "== using $CLI ($("$CLI" version))"

URL="https://espressif.github.io/arduino-esp32/package_esp32_index.json"
"$CLI" config init >/dev/null 2>&1 || true   # keeps an existing config
"$CLI" config set network.connection_timeout 600s >/dev/null 2>&1 || true
"$CLI" config add board_manager.additional_urls "$URL" 2>/dev/null || "$CLI" config set board_manager.additional_urls "$URL"
echo "== updating index"; "$CLI" core update-index || exit 1
# Firmware targets Arduino-ESP32 core 3.x (core 4.x enables BLE5 extended advertising in NimBLE).
CORE_VER="$("$CLI" core search esp32:esp32 --all 2>/dev/null | grep -oE '\b3\.[0-9]+\.[0-9]+\b' | sort -V | tail -1)"
CORE="esp32:esp32${CORE_VER:+@$CORE_VER}"
echo "== installing $CORE"
if ! "$CLI" core install "$CORE"; then
  echo "== core download failed — fetching toolchains with resumable wget"
  bash "$ROOT/scripts/fetch-esp32-toolchain.sh" || exit 1
  "$CLI" core install "$CORE" || exit 1
fi
"$CLI" core list | grep esp32

echo "== installing libraries"
"$CLI" lib install "Adafruit GFX Library" "Adafruit ST7735 and ST7789 Library" "DHT sensor library for ESPx" || exit 1
"$CLI" lib install "NimBLE-Arduino@2.3.0" || "$CLI" lib install "NimBLE-Arduino" || exit 1
"$CLI" lib install "ArduinoJson@7.2.1" || "$CLI" lib install "ArduinoJson" || exit 1
"$CLI" lib list | grep -Ei "gfx|st7735|dht|nimble|arduinojson"

echo "== root CA"
if grep -q "SG_ROOT_CA_CONFIGURED 0" "$ROOT/firmware/BuildX_Smart_Guard/root_ca.h"; then
  bash "$ROOT/scripts/make-root-ca.sh" || echo "WARNING: root CA download failed — cloud will stay disabled, local features still work"
fi

FQBN="esp32:esp32:esp32c3:CDCOnBoot=cdc,PartitionScheme=huge_app"
echo "== compiling ($FQBN)"
"$CLI" compile --fqbn "$FQBN" --warnings default "$ROOT/firmware/BuildX_Smart_Guard"
RC=$?
if [ $RC -ne 0 ]; then echo; echo "== COMPILE FAILED (exit $RC). Send build-firmware.log"; exit $RC; fi
echo "== COMPILE OK"

if [ "${1:-}" = "upload" ]; then
  PORT="$(ls /dev/ttyACM* /dev/ttyUSB* 2>/dev/null | head -1)"
  if [ -z "$PORT" ]; then echo "ERROR: board not found on USB"; exit 1; fi
  echo "== uploading to $PORT"
  "$CLI" upload --fqbn "$FQBN" -p "$PORT" "$ROOT/firmware/BuildX_Smart_Guard" || { echo "UPLOAD FAILED (try: sudo usermod -aG dialout \$USER, then log out/in)"; exit 1; }
  echo "== UPLOAD OK — open Arduino IDE Serial Monitor at 115200"
fi
