#!/bin/bash
# Runs inside one part of the environment and checks that its programs start. Usage: smoke.sh PART
set -euo pipefail

GIGAAM_URL=https://huggingface.co/csukuangfj/sherpa-onnx-nemo-transducer-punct-giga-am-v4-ru-en-2026-11-28/resolve/main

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
    # The server may answer a moment before it prints its address.
    for _ in $(seq 1 30); do
      grep -q 'dsh web:' /tmp/server.log && break
      sleep 1
    done
    grep -m1 'dsh web:' /tmp/server.log | sed 's/token=[^&]*/token=…/' || { cat /tmp/server.log; exit 1; }
    ;;
  whisper)
    whisper-cli --help >/dev/null
    curl -fsSL --retry 5 -o /tmp/tiny.bin \
      https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny.bin
    whisper-cli -m /tmp/tiny.bin -f /opt/whisper/share/jfk.wav -nt -np | tee /tmp/text
    grep -qi 'country' /tmp/text
    # The app's microphone keeps the model loaded in a server.
    whisper-server -m /tmp/tiny.bin --host 127.0.0.1 --port 8178 >/tmp/whisper-server.log 2>&1 &
    await_server http://127.0.0.1:8178/ /tmp/whisper-server.log
    curl -fsS -F file=@/opt/whisper/share/jfk.wav -F response_format=json http://127.0.0.1:8178/inference \
      | tee /tmp/whisper.json
    grep -qi 'country' /tmp/whisper.json
    # GigaAM, Russian and English with punctuation, through sherpa-onnx.
    gigaam --help >/dev/null
    mkdir -p /tmp/gigaam
    for file in encoder.int8.onnx decoder.onnx joiner.onnx tokens.txt; do
      curl -fsSL --retry 5 -o "/tmp/gigaam/$file" "$GIGAAM_URL/$file"
    done
    gigaam --model /tmp/gigaam /opt/whisper/share/jfk.wav | tee /tmp/gigaam.txt
    grep -qi 'country' /tmp/gigaam.txt
    gigaam --model /tmp/gigaam --srt --segment 5 /opt/whisper/share/jfk.wav | tee /tmp/gigaam.srt
    grep -q -- '-->' /tmp/gigaam.srt
    /opt/speech/bin/gigaam-server --model /tmp/gigaam --port 8179 >/tmp/gigaam-server.log 2>&1 &
    await_server http://127.0.0.1:8179/health /tmp/gigaam-server.log
    curl -fsS --data-binary @/opt/whisper/share/jfk.wav http://127.0.0.1:8179/inference | tee /tmp/gigaam.json
    grep -qi 'country' /tmp/gigaam.json
    ;;
  *)
    echo "Unknown part $1"
    exit 1
    ;;
esac
