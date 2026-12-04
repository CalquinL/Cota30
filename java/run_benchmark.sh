#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
./build.sh
java -cp out tsunami.Benchmark "${1:-../data}" "${2:-60000}" "${3:-5000}"
