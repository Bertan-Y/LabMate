#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DESKTOP_DIR="$(cd "$SCRIPT_DIR/../.." && pwd)"

cd "$DESKTOP_DIR"

PYTHON_BIN="${PYTHON_BIN:-python3}"
if [ -x "$DESKTOP_DIR/venv/bin/python" ]; then
    PYTHON_BIN="$DESKTOP_DIR/venv/bin/python"
fi

echo "==> Building LabMate.app for macOS using $PYTHON_BIN"
"$PYTHON_BIN" -m PyInstaller --clean --noconfirm "$SCRIPT_DIR/LabMate_macOS.spec"

echo "==> Build complete: $DESKTOP_DIR/dist/LabMate.app"
