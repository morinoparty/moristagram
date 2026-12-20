#!/usr/bin/env bash
# バイト数を、必ず小数 2 桁の MiB で出力する (例: 880804 -> 0.84 MiB)
set -euo pipefail
LC_ALL=C awk -v b="$1" 'BEGIN { printf "%.2f MiB\n", b / 1048576 }'
