#!/usr/bin/env bash
set -euo pipefail
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DESKTOP_DIR="$(cd "$SCRIPT_DIR/../.." && pwd)"
cd "$DESKTOP_DIR"

if [ -x "$DESKTOP_DIR/venv/bin/python" ]; then
    exec "$DESKTOP_DIR/venv/bin/python" "$DESKTOP_DIR/app0.9.py" "$@"
else
    exec python3 "$DESKTOP_DIR/app0.9.py" "$@"
fi
