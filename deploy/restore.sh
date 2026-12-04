#!/usr/bin/env bash
# Restores a backup of backup.sh into a deployment whose volumes are empty (a new server), using the same secret files
# and settings as the one it was taken from.
#
#   deploy/restore.sh <backup directory>
#
# It refuses to write over stored files, realm state or a database that already has Kibootia's tables: removing existing
# data is never done here. After a restore that failed half way, the volumes have to be removed by hand first.
set -euo pipefail

cd "$(dirname "$0")"
in="$(cd "${1:?Usage: restore.sh <backup directory>}" && pwd)"
for file in mysql.sql keycloak.sql rustfs_data.tar.gz tofu_state.tar.gz; do
  test -s "$in/$file" || { echo "Missing $in/$file" >&2; exit 1; }
done

export COMPOSE_FILE="${COMPOSE_FILE:-compose.production.yaml}"
compose() { docker compose "$@"; }

# Checked before anything is created: Docker fills a new volume with whatever the image ships at that path, so a volume
# that is not empty afterwards says nothing about whether it holds an installation's data.
for volume in rustfs_data tofu_state; do
  if docker volume inspect "kibootia-prod_${volume}" > /dev/null 2>&1; then
    docker run --rm -v "kibootia-prod_${volume}:/data:ro" alpine:3.22 sh -c 'test -z "$(ls -A /data)"' ||
      { echo "Volume ${volume} is not empty. Restore only into an empty installation." >&2; exit 1; }
  fi
done

compose up -d --wait mysql keycloak-db
tables="$(compose exec -T mysql sh -c \
  'exec mysql -uroot -p"$(cat /run/secrets/MYSQL_ROOT_PASSWORD)" -N -e "select count(*) from information_schema.tables where table_schema = '"'"'kibootia'"'"'"')"
if [ "$(echo "$tables" | tr -d '[:space:]')" != "0" ]; then
  echo "The database already has tables. Restore only into an empty installation." >&2
  exit 1
fi

# Creates the containers, and with them the empty volumes, without starting anything.
compose create rustfs keycloak-config
for volume in rustfs_data tofu_state; do
  docker run --rm -v "kibootia-prod_${volume}:/data" -v "$in:/backup:ro" alpine:3.22 \
    tar -C /data -xzf "/backup/${volume}.tar.gz"
done

compose exec -T mysql sh -c 'exec mysql -uroot -p"$(cat /run/secrets/MYSQL_ROOT_PASSWORD)"' < "$in/mysql.sql"
compose exec -T keycloak-db psql -q -v ON_ERROR_STOP=1 -U keycloak -d keycloak < "$in/keycloak.sql" > /dev/null

compose up -d --wait
echo "Restored from $in"
