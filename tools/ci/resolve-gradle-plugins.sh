#!/usr/bin/env bash
# Resolves Gradle plugins and the build's configuration before the real build, retrying with a
# fresh lookup when a repository download fails. CI runners sometimes get "plugin was not found"
# for an artifact that exists (a dropped or throttled download); without this, one bad download
# fails the whole run. Changes nothing in the build output.
set -euo pipefail
cd "$(dirname "$0")/../.."
attempts=5
for attempt in $(seq 1 "$attempts"); do
  extra=()
  [ "$attempt" -gt 1 ] && extra=(--refresh-dependencies)
  if ./gradlew --no-daemon --quiet ${extra[@]+"${extra[@]}"} help >/dev/null; then exit 0; fi
  if [ "$attempt" -eq "$attempts" ]; then
    echo "error: could not resolve Gradle plugins after $attempts attempts; network detail:" >&2
    ./gradlew --no-daemon --info --stacktrace --refresh-dependencies help 2>&1 \
      | grep -iE "caused by|could not (get|head|resolve)|status code|received|resource missing|unknown ?host|timed out|connect|ssl|proxy|verification" | head -40 >&2 || true
    exit 1
  fi
  # Download failures outlasted the old 20 s + 40 s waits twice in December 2026 (cause not visible in the log), so wait longer: 30, 60, 120, 180 s.
  wait_s=$(( attempt == 1 ? 30 : attempt == 2 ? 60 : attempt == 3 ? 120 : 180 ))
  echo "Gradle plugin resolution failed (attempt $attempt of $attempts); retrying in ${wait_s}s" >&2
  sleep "$wait_s"
done
