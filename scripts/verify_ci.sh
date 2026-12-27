#!/usr/bin/env bash
set -euo pipefail

echo "[verify_ci] Running yomitsu-parsers CI checks..."
./gradlew --no-daemon --no-parallel --max-workers=1 \
  -Pkotlin.compiler.execution.strategy=in-process \
  -Dorg.gradle.jvmargs="-Xmx2560m -XX:MaxMetaspaceSize=768m" \
  checkParsersApi checkParsersBundle jar \
  test --tests "io.github.yomitsuapp.parsers.ParsersBundleTest" \
  --tests "io.github.yomitsuapp.parsers.YoMiTsuMediaDomainTest"
echo "[verify_ci] yomitsu-parsers checks PASSED."
