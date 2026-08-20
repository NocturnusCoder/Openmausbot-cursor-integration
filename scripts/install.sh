#!/usr/bin/env bash
# Idempotent Cloud Agent install step: ensure a Python venv toolchain exists,
# create a virtualenv, and install dependencies.
set -euo pipefail

cd "$(dirname "$0")/.."

PYTHON="${PYTHON:-python3}"

# The default image ships python3 but not the venv/ensurepip module, so make
# sure it is present before creating the environment. This is a no-op once the
# package is installed (e.g. baked into an environment build snapshot).
if ! "$PYTHON" -c "import ensurepip" >/dev/null 2>&1; then
  echo "Installing python3-venv (ensurepip missing)..."
  sudo apt-get update -y
  sudo apt-get install -y --no-install-recommends python3-venv
fi

if [ ! -f ".venv/bin/activate" ]; then
  rm -rf .venv
  "$PYTHON" -m venv .venv
fi

# shellcheck disable=SC1091
source .venv/bin/activate

python -m pip install --upgrade pip
pip install -r requirements-dev.txt

echo "Install complete. Interpreter: $(python --version)"
