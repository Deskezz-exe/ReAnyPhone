#!/bin/bash
# Builds every part of the Linux environment, tests it and packs it into dist/, with environment.json
# describing all parts. Needs Docker and pigz on an arm64 machine.
set -euo pipefail
cd "$(dirname "$0")"
set -a
. ./versions.env
set +a

repository=${GITHUB_REPOSITORY:-Deskezz-exe/ReAnyPhone}
rm -rf dist

declare -A ONLY=(
  [base]=""
  [opencode]="opt/opencode usr/local/bin/opencode"
  [deepseek]="opt/deepseek usr/local/bin/dsh"
  [whisper]="opt/whisper opt/speech usr/local/bin/whisper-cli usr/local/bin/whisper-server usr/local/bin/gigaam"
)

for part in base opencode deepseek whisper; do
  tag="reanyphone-$part:$ENVIRONMENT_VERSION"
  docker build --platform linux/arm64 --target "$part" --tag "$tag" \
    --build-arg DEBIAN_IMAGE --build-arg NODE_VERSION --build-arg NODE_SHA256 \
    --build-arg BUN_VERSION --build-arg BUN_SHA256 --build-arg PNPM_VERSION \
    --build-arg OPENCODE_VERSION --build-arg DSH_VERSION --build-arg WHISPER_VERSION \
    --build-arg SHERPA_ONNX_VERSION .
  docker run --rm -v "$PWD/smoke.sh:/smoke.sh:ro" "$tag" bash /smoke.sh "$part"

  only=()
  for path in ${ONLY[$part]}; do only+=(--only "$path"); done
  container=$(docker create "$tag")
  docker export "$container" | python3 pack.py --name "$part" --version "$ENVIRONMENT_VERSION" --output dist "${only[@]}"
  docker rm "$container" >/dev/null
done

debian=$(docker run --rm "reanyphone-base:$ENVIRONMENT_VERSION" cat /etc/debian_version)
python3 - "$ENVIRONMENT_VERSION" "https://github.com/$repository/releases/download/env-v$ENVIRONMENT_VERSION" "$debian" <<'PYTHON'
import json, os, sys
from pathlib import Path

version, url_base, debian = sys.argv[1:]
dist = Path("dist")
parts = {}
for name in ("base", "opencode", "deepseek", "whisper"):
    part = json.loads((dist / f"{name}.json").read_text())
    (dist / f"{name}.json").unlink()
    part["url"] = f"{url_base}/{part.pop('file')}"
    parts[name] = part
manifest = {
    "version": int(version),
    "parts": parts,
    "components": {
        "debian": debian,
        "node": os.environ["NODE_VERSION"],
        "bun": os.environ["BUN_VERSION"],
        "pnpm": os.environ["PNPM_VERSION"],
        "opencode": os.environ["OPENCODE_VERSION"],
        "dsh": os.environ["DSH_VERSION"],
        "whisper.cpp": os.environ["WHISPER_VERSION"],
        "sherpa-onnx": os.environ["SHERPA_ONNX_VERSION"],
    },
}
text = json.dumps(manifest, indent=2) + "\n"
(dist / "environment.json").write_text(text)
print(text)
PYTHON
