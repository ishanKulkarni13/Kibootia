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
mkdir -p "$out"
out="$(cd "$out" && pwd)"
umask 077

compose() { docker compose -f compose.production.yaml "$@"; }

writers=(proxy frontend backend keycloak rustfs)
trap 'compose start "${writers[@]}"' EXIT
compose stop "${writers[@]}"

compose exec -T mysql sh -c \
  'exec mysqldump -uroot -p"$(cat /run/secrets/MYSQL_ROOT_PASSWORD)" --single-transaction --routines --triggers --events --databases kibootia' \
  > "$out/mysql.sql"
compose exec -T keycloak-db pg_dump -U keycloak -d keycloak --clean --if-exists > "$out/keycloak.sql"

# The volumes of the stopped file store and of the realm state, copied as they are.
for volume in rustfs_data tofu_state; do
  docker run --rm -v "kibootia-prod_${volume}:/data:ro" -v "$out:/backup" alpine:3.22 \
    tar -C /data -czf "/backup/${volume}.tar.gz" .
done

echo "Backup written to $out"
