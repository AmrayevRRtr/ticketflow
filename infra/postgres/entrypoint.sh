#!/bin/sh
set -eu

# The application roles have their own passwords. The bootstrap role is never
# used by a service and does not share those credentials.
bootstrap_bytes="$(od -An -N32 -tx1 /dev/urandom)"
POSTGRES_PASSWORD="$(printf '%s' "$bootstrap_bytes" | tr -d '[:space:]')"
export POSTGRES_PASSWORD

exec docker-entrypoint.sh postgres "$@"
