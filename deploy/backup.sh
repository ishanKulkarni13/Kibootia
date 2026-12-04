#!/usr/bin/env bash
# A consistent backup of the reference deployment: Kibootia's database, Keycloak's database, the stored files and the
# realm configuration's state. The applications and Keycloak are stopped while it is taken, so that accounts, profiles
# and files agree with each other after a restore.
#
#   deploy/backup.sh <directory to write into>
#
# The secret files are not part of it: keep them separately, or the backup alone would hold everything.
set -euo pipefail

cd "$(dirname "$0")"
out="${1:?Usage: backup.sh <directory>}"
# Everything written here holds secrets or personal data: readable by whoever runs this, and nobody else.
umask 077
mkdir -p "$out"
out="$(cd "$out" && pwd)"

# COMPOSE_FILE may name override files of your own, as for any `docker compose` command.
export COMPOSE_FILE="${COMPOSE_FILE:-compose.production.yaml}"
compose() { docker compose "$@"; }

writers=(proxy frontend backend keycloak rustfs)
trap 'compose start "${writers[@]}"' EXIT
compose stop "${writers[@]}"

compose exec -T mysql sh -c \
  'exec mysqldump -uroot -p"$(cat /run/secrets/MYSQL_ROOT_PASSWORD)" --single-transaction --routines --triggers --events --databases kibootia' \
  > "$out/mysql.sql"
compose exec -T keycloak-db pg_dump -U keycloak -d keycloak --clean --if-exists > "$out/keycloak.sql"

# The volumes of the stopped file store and of the realm state, copied as they are.
for volume in rustfs_data tofu_state; do
  # Through a pipe, so that the archive belongs to you and gets the permissions above.
  docker run --rm -v "kibootia-prod_${volume}:/data:ro" alpine:3.22 tar -C /data -czf - . > "$out/${volume}.tar.gz"
done

echo "Backup written to $out"
