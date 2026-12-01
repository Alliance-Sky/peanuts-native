#!/bin/sh
set -eu
DIR=$(cd "$(dirname "$0")" && pwd)
PY="${PEANUTS_PYTHON:-$(command -v python3.14 || command -v python3 || true)}"
[ -n "$PY" ] || { printf '%s\n' "[RED] python3.14 or python3 not found on PATH (set PEANUTS_PYTHON)" >&2; exit 1; }
exec "$PY" "$DIR/peanuts_gui.py" "$@"
