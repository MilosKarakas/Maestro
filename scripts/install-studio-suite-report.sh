#!/bin/bash
# Install the suite HTML report hook into Maestro Studio.
# When a suite run finishes, Studio writes the HTML report and opens it in a new browser window.
set -euo pipefail

STUDIO_APP="/Applications/Maestro Studio.app"
ASAR="$STUDIO_APP/Contents/Resources/app.asar"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
HOOK="$ROOT/maestro-cli/src/main/resources/suite-report/studio-suite-report.js"
MARKER="__maestroSuiteReportInstalled"
HOOK_NAME="studio-suite-report.js"
OLD_HOOK_NAME="studio-suite-report-overlay.js"

if [[ ! -f "$HOOK" ]]; then
  echo "Report hook not found: $HOOK" >&2
  exit 1
fi

if [[ ! -f "$ASAR" ]]; then
  echo "Maestro Studio asar not found: $ASAR" >&2
  exit 1
fi

workdir=$(mktemp -d)
trap 'rm -rf "$workdir"' EXIT

npx --yes @electron/asar extract "$ASAR" "$workdir/asar"

already_applied=0
if grep -q "$MARKER" "$workdir/asar/dist/assets/$HOOK_NAME" 2>/dev/null \
  && grep -q "$HOOK_NAME" "$workdir/asar/dist/index.html" \
  && ! grep -q "$OLD_HOOK_NAME" "$workdir/asar/dist/index.html" \
  && cmp -s "$HOOK" "$workdir/asar/dist/assets/$HOOK_NAME"; then
  echo "Already applied. Studio will open the suite HTML report in a new browser window when a suite run finishes."
  exit 0
fi
if grep -q "$MARKER" "$workdir/asar/dist/assets/$HOOK_NAME" 2>/dev/null \
  || grep -q "$MARKER" "$workdir/asar/dist/assets/$OLD_HOOK_NAME" 2>/dev/null; then
  already_applied=1
fi

studio_running() {
  pgrep -f "/Applications/Maestro Studio.app/Contents/MacOS/Maestro Studio" >/dev/null 2>&1
}

was_running=0
if studio_running; then
  was_running=1
  echo "Quitting Maestro Studio so the report hook can be installed."
  osascript -e 'tell application "Maestro Studio" to quit' || true
  for _ in 1 2 3 4 5 6 7 8 9 10; do
    if ! studio_running; then
      break
    fi
    sleep 1
  done
fi

if [[ "$already_applied" -eq 0 ]]; then
  cp "$ASAR" "$ASAR.bak-suite-report"
fi
cp "$HOOK" "$workdir/asar/dist/assets/$HOOK_NAME"
rm -f "$workdir/asar/dist/assets/$OLD_HOOK_NAME"

python3 - <<PY
from pathlib import Path
index = Path("$workdir/asar/dist/index.html")
html = index.read_text()
html = html.replace('    <script src="./assets/studio-suite-report-overlay.js"></script>\n', '')
html = html.replace('<script src="./assets/studio-suite-report-overlay.js"></script>', '')
needle = '<script type="module" crossorigin src="./assets/index-LNz27siU.js"></script>'
inject = needle + '\n    <script src="./assets/studio-suite-report.js"></script>'
if "studio-suite-report.js" not in html:
    if needle not in html:
        raise SystemExit("Could not find Studio index.html script tag to patch")
    html = html.replace(needle, inject, 1)
index.write_text(html)
PY

npx --yes @electron/asar pack "$workdir/asar" "$ASAR"
echo "Installed suite HTML report hook into Maestro Studio."

if [[ "$was_running" -eq 1 ]]; then
  open -a "Maestro Studio"
fi
