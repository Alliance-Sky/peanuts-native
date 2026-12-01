#!/bin/sh
set -eu
DIR=$(cd "$(dirname "$0")" && pwd)
exec "$DIR/../../scripts/bananative.command" python "$DIR/peanuts_gui.py" "$@"
