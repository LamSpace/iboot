#!/usr/bin/env bash
set -euo pipefail
exec python3 "$(dirname "$0")/check_docs_i18n.py" "$@"
