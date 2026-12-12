#!/usr/bin/env bash
# run-e2e.sh — run the fraud engine end to end with a smoke test.
#
# What it does (details in README.md, "End-to-end run script"):
#   1. Checks prerequisites (docker, compose, curl, python3, JDK 25).
#   2. Starts Postgres + Kafka via Docker Compose if not already running.
#   3. Builds the jar if missing (or with --build), then starts the app unless
#      one is already healthy on BASE_URL.
#   4. Waits (bounded) for /actuator/health, then runs smoke checks:
#      health, benign + flagged REST evaluations, flag-by-id, flags search,
#      rules list, a real Kafka event (produced twice — idempotency), the
#      operator UI page, and Prometheus fraud meters.
#   5. Cleans up: stops the app it started unless --keep-running; infra stays
#      up unless --down. Exit code is non-zero if any smoke check fails.
#
# Usage: tools/scripts/run-e2e.sh [--build] [--skip-kafka] [--keep-running] [--down] [--help]
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/../.." && pwd)"
cd "$ROOT_DIR"

BASE_URL="${BASE_URL:-http://localhost:11080}"
POSTGRES_PORT="${POSTGRES_PORT:-15432}"
APP_PROFILE="${APP_PROFILE:-local}"
APP_WAIT_SECONDS="${APP_WAIT_SECONDS:-120}"
KAFKA_WAIT_SECONDS="${KAFKA_WAIT_SECONDS:-45}"
APP_LOG="${APP_LOG:-${TMPDIR:-/tmp}/fraud-engine-app.log}"
JAR="target/fraud-engine-1.0.0-SNAPSHOT.jar"
TMP="$(mktemp -d)"

FORCE_BUILD=0
SKIP_KAFKA=0
KEEP_RUNNING=0
DOWN_AFTER=0

usage() {
  cat <<EOF
Usage: tools/scripts/run-e2e.sh [options]

Starts infrastructure (Docker Compose Postgres/Kafka) if needed, builds and
starts the fraud engine if not already running, then smoke-tests it end to end
(REST evaluations, flags APIs, rules, a Kafka-produced event with duplicate
delivery, UI page, Prometheus meters).

Options:
  --build          Force a Maven package build even if the jar exists
  --skip-kafka     Skip the Kafka produce/consume smoke check
  --keep-running   Leave the app running after the smoke test (default: stop it)
  --down           Also 'docker compose down -v' at the end
  --help           Show this help

Environment:
  BASE_URL            App base URL        (default http://localhost:11080)
  POSTGRES_PORT       Host Postgres port  (default 15432; set another e.g. 15433 if taken)
  APP_PROFILE         Spring profile      (default local)
  APP_WAIT_SECONDS    Health-wait budget  (default 120)
  KAFKA_WAIT_SECONDS  Kafka flag-wait     (default 45)
  APP_LOG             App log file        (default \$TMPDIR/fraud-engine-app.log)
  DB_URL              Full JDBC URL       (default jdbc:postgresql://localhost:\$POSTGRES_PORT/fraud)
EOF
}

for arg in "$@"; do
  case "$arg" in
    --build) FORCE_BUILD=1 ;;
    --skip-kafka) SKIP_KAFKA=1 ;;
    --keep-running) KEEP_RUNNING=1 ;;
    --down) DOWN_AFTER=1 ;;
    --help|-h) usage; exit 0 ;;
    *) echo "unknown option: $arg (try --help)" >&2; exit 2 ;;
  esac
done

STARTED_APP_PID=""
log()  { printf '[run-e2e] %s\n' "$*"; }
warn() { printf '[run-e2e] WARN: %s\n' "$*" >&2; }
die()  { warn "$*"; exit 1; }

cleanup() {
  local rc=$?
  [ -n "$TMP" ] && rm -rf "$TMP"
  if [ -n "$STARTED_APP_PID" ] && [ "$KEEP_RUNNING" -eq 0 ]; then
    log "stopping app started by this script (pid $STARTED_APP_PID)"
    kill "$STARTED_APP_PID" 2>/dev/null || true
    for _ in 1 2 3 4 5; do
      kill -0 "$STARTED_APP_PID" 2>/dev/null || break
      sleep 1
    done
    kill -9 "$STARTED_APP_PID" 2>/dev/null || true
  elif [ -n "$STARTED_APP_PID" ]; then
    log "leaving app running (--keep-running), pid $STARTED_APP_PID, log: $APP_LOG"
  fi
  if [ "$DOWN_AFTER" -eq 1 ]; then
    log "tearing down infrastructure (docker compose down -v)"
    docker compose down -v >/dev/null 2>&1 || true
  fi
  exit "$rc"
}
trap cleanup EXIT

# ---------- 1. prerequisites ----------
command -v docker >/dev/null 2>&1 || die "docker not found on PATH"
docker compose version >/dev/null 2>&1 || die "docker compose not available"
command -v curl >/dev/null 2>&1 || die "curl not found on PATH"
command -v python3 >/dev/null 2>&1 || die "python3 not found on PATH (used for JSON assertions)"

# Prefer JDK 25: if the default java is older but Homebrew's openjdk@25 exists, use it.
java_major() { java -version 2>&1 | sed -n 's/.*version "\([0-9]*\).*/\1/p' | head -1; }
if command -v java >/dev/null 2>&1; then
  if [ "$(java_major)" != "25" ] && [ -x "/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home/bin/java" ]; then
    export JAVA_HOME="/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home"
    export PATH="$JAVA_HOME/bin:$PATH"
    log "using Homebrew JDK 25 at $JAVA_HOME"
  fi
fi
command -v java >/dev/null 2>&1 || die "java not found on PATH (need JDK 25; set JAVA_HOME)"
[ "$(java_major)" = "25" ] || die "need Java 25, found major version '$(java_major)' — set JAVA_HOME to a JDK 25 install"
log "prerequisites OK (java $(java -version 2>&1 | head -1))"

# ---------- 2. infrastructure ----------
log "ensuring Postgres (host port $POSTGRES_PORT) + Kafka are up (compose.yaml)..."
if ! POSTGRES_PORT="$POSTGRES_PORT" docker compose up -d --wait postgres kafka kafka-init >"$TMP/compose.log" 2>&1; then
  cat "$TMP/compose.log" >&2 || true
  die "docker compose failed to start postgres/kafka (check ports $POSTGRES_PORT/19092 are free, or set POSTGRES_PORT)"
fi
log "infrastructure healthy"

# ---------- 3. build ----------
if [ "$FORCE_BUILD" -eq 1 ] || [ ! -f "$JAR" ]; then
  log "building jar with Maven (this can take a minute)..."
  if [ -x ./mvnw ]; then MVN=./mvnw; else MVN=mvn; fi
  "$MVN" -q -B --no-transfer-progress -DskipTests package || die "Maven package failed"
  log "build OK: $JAR"
else
  log "using existing jar $JAR (pass --build to rebuild)"
fi

# ---------- 4. start app (unless one is already healthy) ----------
DB_URL="${DB_URL:-jdbc:postgresql://localhost:${POSTGRES_PORT}/fraud}"
if curl -sf "$BASE_URL/actuator/health" >/dev/null 2>&1; then
  log "app already healthy at $BASE_URL — reusing it (script will not stop it)"
else
  log "starting app (profile=$APP_PROFILE, DB=$DB_URL) -> $APP_LOG"
  DB_URL="$DB_URL" java -jar "$JAR" --spring.profiles.active="$APP_PROFILE" >"$APP_LOG" 2>&1 &
  STARTED_APP_PID=$!
  log "waiting up to ${APP_WAIT_SECONDS}s for $BASE_URL/actuator/health ..."
  waited=0
  until curl -sf "$BASE_URL/actuator/health" >/dev/null 2>&1; do
    if ! kill -0 "$STARTED_APP_PID" 2>/dev/null; then
      warn "app process exited early; last log lines:"
      tail -50 "$APP_LOG" >&2 || true
      die "app failed to start"
    fi
    waited=$((waited + 2))
    if [ "$waited" -ge "$APP_WAIT_SECONDS" ]; then
      warn "timed out waiting for health; last log lines:"
      tail -50 "$APP_LOG" >&2 || true
      die "app did not become healthy within ${APP_WAIT_SECONDS}s"
    fi
    sleep 2
  done
  log "app healthy after ~${waited}s"
fi

# ---------- 5. smoke checks ----------
PASS=0
assert() { # assert <name> <command...> — command's exit status decides pass/fail
  local name="$1"; shift
  if "$@" >/dev/null 2>&1; then
    PASS=$((PASS + 1)); log "  ok: $name"
  else
    die "smoke check FAILED: $name"
  fi
}

json_get() { # json_get <file> <python-expr-over-d>
  python3 -c "
import json,sys
d=json.load(open(sys.argv[1]))
print($2)
" "$1"
}

RUN_ID="$(date +%Y%m%d%H%M%S)-$$"

post_eval() { # post_eval <customer> <amount> <country> <outfile>
  curl -sf -X POST "$BASE_URL/api/v1/evaluations" -H 'Content-Type: application/json' -d "{
    \"externalId\": \"SMOKE-${RUN_ID}-$(date +%s%N 2>/dev/null || date +%s)-$RANDOM-$RANDOM\",
    \"customerId\": \"$1\", \"amount\": \"$2\", \"currency\": \"ZAR\",
    \"merchantId\": \"MER-SMOKE\", \"merchantCategoryCode\": \"5812\",
    \"country\": \"$3\", \"channel\": \"CARD_NOT_PRESENT\",
    \"category\": \"ENTERTAINMENT\", \"occurredAt\": \"$(date -u +%Y-%m-%dT%H:%M:%SZ)\"
  }" -o "$4"
}

log "smoke: GET /actuator/health"
curl -sf "$BASE_URL/actuator/health" -o "$TMP/health.json"
assert "health is UP" test "$(json_get "$TMP/health.json" "'UP' if d.get('status')=='UP' else 'DOWN'")" = "UP"

log "smoke: benign REST evaluation is ALLOWed"
post_eval "SMOKE-CLEAN-$RUN_ID" "100.0000" "ZA" "$TMP/allow.json"
assert "benign evaluation decision == ALLOW" test "$(json_get "$TMP/allow.json" "d.get('decision')")" = "ALLOW"

log "smoke: flagged REST evaluation is BLOCKed with evidence; flag-by-id works"
post_eval "SMOKE-FLAG-$RUN_ID" "30000.0000" "KP" "$TMP/block.json"
assert "flagged evaluation decision == BLOCK" test "$(json_get "$TMP/block.json" "d.get('decision')")" = "BLOCK"
assert "blocklist flag present" test "$(json_get "$TMP/block.json" "'yes' if any(f['ruleId']=='blocklist' for f in d.get('flags',[])) else 'no'")" = "yes"
curl -sf "$BASE_URL/api/v1/flags?customerId=SMOKE-FLAG-$RUN_ID&ruleId=blocklist&limit=1" -o "$TMP/flags.json"
FLAG_ID="$(json_get "$TMP/flags.json" "d['items'][0]['flagId'] if d.get('items') else ''")"
assert "flags search finds the blocklist flag" test -n "$FLAG_ID"
curl -sf "$BASE_URL/api/v1/flags/$FLAG_ID" -o "$TMP/flag.json"
assert "GET /flags/{id} returns the flag" test "$(json_get "$TMP/flag.json" "d.get('ruleId')")" = "blocklist"

log "smoke: outcome capture records a disposition for the flagged evaluation (Stage 1)"
EVAL_ID="$(json_get "$TMP/block.json" "d.get('evaluationId')")"
curl -sf -X POST "$BASE_URL/api/v1/fraud/evaluations/$EVAL_ID/outcome" \
  -H 'Content-Type: application/json' \
  -d '{"outcome":"CONFIRMED_FRAUD","reason":"smoke test disposition","source":"SMOKE"}' -o "$TMP/outcome.json"
assert "POST outcome recorded" test "$(json_get "$TMP/outcome.json" "d.get('status')")" = "RECORDED"
curl -sf "$BASE_URL/api/v1/fraud/evaluations/$EVAL_ID/outcome" -o "$TMP/outcome-latest.json"
assert "GET latest outcome is CONFIRMED_FRAUD" test "$(json_get "$TMP/outcome-latest.json" "d.get('outcome')")" = "CONFIRMED_FRAUD"

log "smoke: rules admin lists the 8 seeded rules"
curl -sf "$BASE_URL/api/v1/rules" -o "$TMP/rules.json"
RULE_COUNT="$(json_get "$TMP/rules.json" "len(d)")"
assert "GET /rules returns >= 8 rules (found $RULE_COUNT)" test "$RULE_COUNT" -ge 8

if [ "$SKIP_KAFKA" -eq 0 ]; then
  log "smoke: Kafka event (sent twice — idempotency) produces exactly one evaluation"
  KAFKA_CUSTOMER="SMOKE-KAFKA-$RUN_ID"
  EVENT_ID="$(uuidgen | tr '[:upper:]' '[:lower:]')"
  TX_ID="$(uuidgen | tr '[:upper:]' '[:lower:]')"
  EVENT_JSON="{\"eventId\":\"$EVENT_ID\",\"schemaVersion\":1,\"transactionId\":\"$TX_ID\",\"externalId\":\"SMOKE-KAFKA-${RUN_ID}\",\"customerId\":\"$KAFKA_CUSTOMER\",\"amount\":\"99999\",\"currency\":\"ZAR\",\"merchantId\":\"MER-SMOKE\",\"merchantCategoryCode\":\"7995\",\"country\":\"ZA\",\"channel\":\"CARD_NOT_PRESENT\",\"category\":\"GAMBLING\",\"occurredAt\":\"$(date -u +%Y-%m-%dT%H:%M:%SZ)\"}"
  for _ in 1 2; do
    printf '%s:%s\n' "$KAFKA_CUSTOMER" "$EVENT_JSON" | \
      POSTGRES_PORT="$POSTGRES_PORT" docker compose exec -T kafka \
        /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server localhost:19092 \
        --topic fraud.transactions.categorized.v1 \
        --property parse.key=true --property key.separator=: >/dev/null 2>&1 \
      || die "failed to produce test event to Kafka (is the kafka container running?)"
  done
  waited=0
  KAFKA_FLAGS="0"
  while [ "$waited" -le "$KAFKA_WAIT_SECONDS" ]; do
    if curl -sf "$BASE_URL/api/v1/flags?customerId=$KAFKA_CUSTOMER&includeShadow=true&limit=50" -o "$TMP/kafka-flags.json" 2>/dev/null; then
      KAFKA_FLAGS="$(json_get "$TMP/kafka-flags.json" "len([f for f in d.get('items',[]) if f['transactionId']=='$TX_ID'])" 2>/dev/null || echo 0)"
      [ "$KAFKA_FLAGS" != "0" ] && break
    fi
    sleep 2; waited=$((waited + 2))
  done
  assert "kafka event evaluated (found after ${waited}s)" test "$KAFKA_FLAGS" != "0"
  FIRST_COUNT="$KAFKA_FLAGS"
  sleep 3
  curl -sf "$BASE_URL/api/v1/flags?customerId=$KAFKA_CUSTOMER&includeShadow=true&limit=50" -o "$TMP/kafka-flags2.json"
  SECOND_COUNT="$(json_get "$TMP/kafka-flags2.json" "len([f for f in d.get('items',[]) if f['transactionId']=='$TX_ID'])")"
  assert "duplicate eventId did not re-evaluate (flags stable at $SECOND_COUNT)" test "$SECOND_COUNT" = "$FIRST_COUNT"
else
  log "smoke: Kafka check skipped (--skip-kafka)"
fi

log "smoke: operator UI is served"
curl -sf "$BASE_URL/" -o "$TMP/ui.html"
assert "UI home page contains title + panels" grep -q "Fraud Engine" "$TMP/ui.html"
assert "UI home page contains Live flags panel" grep -q "Live flags" "$TMP/ui.html"

log "smoke: Prometheus exposes fraud meters"
curl -sf "$BASE_URL/actuator/prometheus" -o "$TMP/prom.txt"
assert "fraud_rule_evaluations meter present" grep -q "^fraud_rule_evaluations_total" "$TMP/prom.txt"
assert "fraud_evaluation_duration meter present" grep -q "^fraud_evaluation_duration" "$TMP/prom.txt"

log "SMOKE TEST PASSED ($PASS checks)"
