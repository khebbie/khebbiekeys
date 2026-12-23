#!/usr/bin/env bash
# Downloads the KhebbieKeys sentence-corrector model if it is not present.
#
#   tools/khebbiekeys-tests/get_model.sh            # /tmp/khebbie_llm.gguf
#   KHEBBIE_LLM_MODEL=/path/model.gguf tools/khebbiekeys-tests/get_model.sh
#   tools/khebbiekeys-tests/get_model.sh --push     # also push to the connected phone
set -euo pipefail

URL="https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF/resolve/main/Qwen3.5-0.8B-Q4_K_M.gguf"
SIZE=532517120
SHA256="bd258782e35f7f458f8aced1adc053e6e92e89bc735ba3be89d38a06121dc517"
TARGET="${KHEBBIE_LLM_MODEL:-/tmp/khebbie_llm.gguf}"
PUSH=0
[ "${1:-}" = "--push" ] && PUSH=1

check() {
  [ -f "$TARGET" ] && [ "$(stat -c%s "$TARGET")" = "$SIZE" ] &&
    [ "$(sha256sum "$TARGET" | cut -d' ' -f1)" = "$SHA256" ]
}

if check; then
  echo "model present and valid: $TARGET"
else
  echo "downloading Qwen3.5-0.8B-Q4_K_M.gguf ($((SIZE / 1000000)) MB) to $TARGET"
  mkdir -p "$(dirname "$TARGET")"
  curl -fL --retry 3 --max-time 1800 -o "$TARGET.part" "$URL"
  mv "$TARGET.part" "$TARGET"
  if ! check; then
    echo "ERROR: download failed verification (size or sha256)" >&2
    exit 1
  fi
  echo "model downloaded and verified: $TARGET"
fi

if [ "$PUSH" = 1 ]; then
  PKG=dk.khebbie.khebbiekeys.unstable
  DEV=$(adb devices | awk '/\tdevice$/{print $1}' | grep -v emulator | head -1)
  if [ -z "$DEV" ]; then
    echo "ERROR: no phone connected via adb" >&2
    exit 1
  fi
  DEST="/sdcard/Android/data/$PKG/files/${KHEBBIE_MODEL_NAME:-khebbie_llm.gguf}"
  adb -s "$DEV" shell mkdir -p "$(dirname "$DEST")"
  adb -s "$DEV" push "$TARGET" "$DEST"
  echo "pushed model to $DEV:$DEST"
fi
