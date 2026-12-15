#!/bin/bash
# Runs inside one part of the environment and checks that its programs start. Usage: smoke.sh PART
set -euo pipefail

# Waits until a local web server answers, printing what it logged if it does not.
await_server() {
  local url=$1 log=$2
  for _ in $(seq 1 120); do
    if code=$(curl -s -o /dev/null -w '%{http_code}' "$url") && [ "$code" != 000 ]; then
      echo "$url answered $code"
      return 0
    fi
    sleep 1
  done
  cat "$log"
  echo "$url did not answer"
  return 1
}

case "$1" in
  base)
    node --version
    npm --version
    bun --version
    bun -e 'console.log("bun runs")'
    pnpm --version
    test "$pnpm_config_package_import_method" = copy
    python3 --version
    git --version
    ffmpeg -hide_banner -version | head -n 1
    convert -version | head -n 1
    test "$PIP_BREAK_SYSTEM_PACKAGES" = 1
    ;;
  opencode)
    opencode --version
    mkdir -p /tmp/work && cd /tmp/work
    OPENCODE_PASSWORD=smoke opencode serve --hostname 127.0.0.1 --port 4096 >/tmp/server.log 2>&1 &
    await_server http://127.0.0.1:4096/ /tmp/server.log
    test "$(curl -s -o /dev/null -w '%{http_code}' -u opencode:smoke http://127.0.0.1:4096/)" = 200
    ;;
  deepseek)
    dsh --version
    mkdir -p /tmp/work && cd /tmp/work
    dsh --profile web --no-open --port 3080 >/tmp/server.log 2>&1 &
    await_server http://127.0.0.1:3080/ /tmp/server.log
    grep -m1 'dsh web:' /tmp/server.log | sed 's/token=[^&]*/token=…/'
    ;;
  whisper)
    whisper-cli --help >/dev/null
    curl -fsSL --retry 5 -o /tmp/tiny.bin \
      https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny.bin
    whisper-cli -m /tmp/tiny.bin -f /opt/whisper/share/jfk.wav -nt -np | tee /tmp/text
    grep -qi 'country' /tmp/text
    ;;
  *)
    echo "Unknown part $1"
    exit 1
    ;;
esac
