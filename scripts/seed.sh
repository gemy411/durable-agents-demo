#!/usr/bin/env bash
#
# Seed events into the durable Postgres (running via docker compose).
#
# Usage:
#   ./scripts/seed.sh one  [WORKFLOW_ID] [MESSAGE]
#       Insert one UserInput event for WORKFLOW_ID, auto-incrementing seq.
#       Defaults: WORKFLOW_ID=wf-<timestamp>-<rand> (unique per run),
#                 MESSAGE="hello world".
#
#   ./scripts/seed.sh bulk [COUNT] [PREFIX] [MESSAGE]
#       Insert COUNT UserInput events, each with a unique fresh workflow id
#       of the form <PREFIX>-<n>-<rand>, seq=1.
#       Defaults: COUNT=1000, PREFIX=seed-<timestamp>-<rand> (unique per run),
#                 MESSAGE=hello.
#
# Examples:
#   ./scripts/seed.sh one wf-demo "hello there"
#   ./scripts/seed.sh bulk 1000 seed "hello"
#
# Env overrides:
#   COMPOSE  (default: "docker compose")
#   SERVICE  (default: postgres)
#   DB_USER  (default: durable)
#   DB_NAME  (default: durable)

set -euo pipefail

COMPOSE=${COMPOSE:-docker compose}
SERVICE=${SERVICE:-postgres}
DB_USER=${DB_USER:-durable}
DB_NAME=${DB_NAME:-durable}

run_psql() {
  $COMPOSE exec -T "$SERVICE" psql -U "$DB_USER" -d "$DB_NAME" -v ON_ERROR_STOP=1 "$@"
}

usage() {
  cat <<EOF
Usage:
  $0 one  [WORKFLOW_ID] [MESSAGE]
  $0 bulk [COUNT] [PREFIX] [MESSAGE]

Examples:
  $0 one wf-demo "hello there"
  $0 bulk 1000 seed "hello"
EOF
  exit 1
}

cmd=${1:-}
shift || true

case "$cmd" in
  one)
    workflow_id=${1:-wf-$(date +%s)-$(LC_ALL=C tr -dc 'a-z0-9' </dev/urandom | head -c 6)}
    message=${2:-hello world}
    run_psql -v workflow_id="$workflow_id" -v message="$message" <<'SQL'
INSERT INTO events (workflow_id, seq, holder_id, payload)
SELECT :'workflow_id',
       COALESCE((SELECT MAX(seq) FROM events WHERE workflow_id = :'workflow_id'), 0) + 1,
       'seed',
       jsonb_build_object('type', 'UserInput', 'input', :'message');
SQL
    ;;
  bulk)
    count=${1:-1000}
    prefix=${2:-seed-$(date +%s)-$(LC_ALL=C tr -dc 'a-z0-9' </dev/urandom | head -c 6)}
    message=${3:-hello}
    run_psql -v count="$count" -v prefix="$prefix" -v message="$message" <<'SQL'
INSERT INTO events (workflow_id, seq, holder_id, payload)
SELECT :'prefix' || '-' || gs::text || '-' || substr(md5(random()::text), 1, 8),
       1,
       'seed',
       jsonb_build_object('type', 'UserInput', 'input', :'message' || ' #' || gs)
FROM generate_series(1, :'count'::int) AS gs;
SQL
    ;;
  *)
    usage
    ;;
esac
