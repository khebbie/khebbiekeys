#!/usr/bin/env bash
# Runs the JVM unit tests. Logic tests always run; the sentence tests that load
# the small model run when the model file exists (default /tmp/khebbie_llm.gguf).
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
RUNNER="$("$HERE/build_host_runner.sh")"
MODEL="${KHEBBIE_LLM_MODEL:-/tmp/khebbie_llm.gguf}"
cd "$REPO"
KHEBBIE_LLM_MODEL="$MODEL" KHEBBIE_LLM_RUNNER="$RUNNER" \
  ./gradlew testUnstableDebugUnitTest "$@"
