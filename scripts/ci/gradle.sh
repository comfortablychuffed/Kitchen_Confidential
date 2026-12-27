#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
#
# Runs Gradle in CI. Compiler errors are also written as annotations, so they show on the run's
# page without opening the log. When Maven Central or Google's Maven turns the runner away
# ("429 Too Many Requests", it happens), it waits and tries again, up to 3 times.
#   bash scripts/ci/gradle.sh :app:assembleRelease
set +e
LOG="${RUNNER_TEMP:-/tmp}/gradle.log"
for attempt in 1 2 3; do
  ./gradlew --console=plain "$@" 2>&1 | tee "$LOG"
  status=${PIPESTATUS[0]}
  if [ "$status" -eq 0 ] || [ "$attempt" -eq 3 ] || ! grep -qE "status code 429|Could not resolve|Could not GET|Read timed out|Connection reset" "$LOG"; then
    break
  fi
  echo "::warning::Downloading the build's parts failed (attempt $attempt); trying again in $((attempt * 60)) s"
  sleep $((attempt * 60))
done
if [ "$status" -ne 0 ]; then
  grep -E "^e: |error:|What went wrong|> .*(failed|Failed|FAILED|error)|Exception|expected" "$LOG" | grep -v "^\s*at " | head -40 | while IFS= read -r line; do echo "::error::$line"; done
fi
exit "$status"
