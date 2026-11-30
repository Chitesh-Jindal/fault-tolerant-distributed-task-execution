#!/usr/bin/env bash
set -euo pipefail

BASE_URL="http://localhost:8080"
WORK_DIR="$(mktemp -d)"
TASK_ID=""
PAUSED_CONTAINER=""
STARTED_AT=0

cleanup() {
  if [[ -n "$PAUSED_CONTAINER" ]]; then
    docker unpause "$PAUSED_CONTAINER" >/dev/null 2>&1 || true
  fi
  rm -rf "$WORK_DIR"
}
trap cleanup EXIT

echo "Generating a short valid MP4 test input..."
ffmpeg -hide_banner -loglevel error -f lavfi \
  -i "testsrc=size=1920x1080:rate=30" -t 60 \
  -pix_fmt yuv420p -c:v libx264 -preset ultrafast \
  "$WORK_DIR/input.mp4"

echo "Submitting task..."
SUBMISSION="$(curl --fail --silent --show-error \
  -F "file=@$WORK_DIR/input.mp4" "$BASE_URL/api/tasks")"
TASK_ID="$(printf '%s' "$SUBMISSION" | jq -r '.taskId')"
if [[ -z "$TASK_ID" || "$TASK_ID" == "null" ]]; then
  echo "Task submission did not return a task ID."
  exit 1
fi
echo "Submitted task: $TASK_ID"

echo "Waiting for one worker to claim the task..."
for attempt in $(seq 1 300); do
  for container_id in $(docker compose ps -q worker); do
    if docker logs "$container_id" 2>&1 | grep -q "Claimed task: $TASK_ID"; then
      PAUSED_CONTAINER="$container_id"
      break 2
    fi
  done
  sleep 0.1
done
if [[ -z "$PAUSED_CONTAINER" ]]; then
  docker compose logs worker
  echo "No worker claimed the submitted task."
  exit 1
fi

CURRENT_STATUS="$(curl --fail --silent --show-error "$BASE_URL/api/tasks/$TASK_ID" | jq -r '.status')"
if [[ "$CURRENT_STATUS" != "RUNNING" ]]; then
  echo "Worker completed the task before failure injection could pause it (status=$CURRENT_STATUS)."
  exit 1
fi

echo "Pausing the worker that owns the task to simulate abrupt worker failure..."
docker pause "$PAUSED_CONTAINER" >/dev/null
STARTED_AT="$(date +%s)"

echo "Waiting for heartbeat timeout, recovery, and replacement-worker completion..."
COMPLETED=0
for attempt in $(seq 1 100); do
  STATUS="$(curl --fail --silent --show-error "$BASE_URL/api/tasks/$TASK_ID" | jq -r '.status')"
  if [[ "$STATUS" == "COMPLETED" ]]; then
    COMPLETED=1
    break
  fi
  if [[ "$STATUS" == "FAILED" ]]; then
    echo "Task reached FAILED instead of recovering."
    exit 1
  fi
  sleep 2
done
if [[ "$COMPLETED" != "1" ]]; then
  docker compose logs
  echo "Task did not complete after worker failure."
  exit 1
fi

COMPLETED_AT="$(date +%s)"
RECOVERY_SECONDS="$((COMPLETED_AT - STARTED_AT))"
echo "Replacement worker completed task after ${RECOVERY_SECONDS}s."

echo "Resuming the original worker to check stale-worker protection..."
docker unpause "$PAUSED_CONTAINER" >/dev/null
PAUSED_CONTAINER=""

sleep 3
OUTPUT="$WORK_DIR/result.mp4"
curl --fail --silent --show-error "$BASE_URL/api/tasks/$TASK_ID/result" -o "$OUTPUT"
ffprobe -v error -select_streams v:0 -show_entries stream=codec_name \
  -of default=noprint_wrappers=1 "$OUTPUT" >/dev/null
if [[ ! -s "$OUTPUT" ]]; then
  echo "Final output is missing or empty."
  exit 1
fi

ATTEMPTS="$(docker compose exec -T db psql -U "${DB_USER:-postgres}" -d distributed_tasks -Atc \
  "SELECT attempt_count FROM task WHERE task_id = '$TASK_ID'")"
FINAL_STATUS="$(docker compose exec -T db psql -U "${DB_USER:-postgres}" -d distributed_tasks -Atc \
  "SELECT status FROM task WHERE task_id = '$TASK_ID'")"
if [[ "$FINAL_STATUS" != "COMPLETED" || "$ATTEMPTS" -lt 2 ]]; then
  echo "Unexpected final database state: status=$FINAL_STATUS attempts=$ATTEMPTS"
  exit 1
fi

echo "FAULT-INJECTION RESULT"
echo "task_id=$TASK_ID"
echo "final_status=$FINAL_STATUS"
echo "attempt_count=$ATTEMPTS"
echo "recovery_seconds=$RECOVERY_SECONDS"
echo "output_bytes=$(wc -c < "$OUTPUT" | tr -d ' ')"
echo "output_video_valid=true"
echo "worker_failure_recovery=PASS"
