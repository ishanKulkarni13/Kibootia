#!/usr/bin/env bash
# Rehearses the reference deployment from nothing, on a machine that is thrown away afterwards (the CI runner): start it
# as documented, check what is reachable from outside and that development settings are refused, use it in a browser,
# back it up, remove its data, restore, and use it again.
#
#   deploy/rehearsal/run.sh --throwaway-machine
#
# It needs Docker, Node, curl, free ports 80, 443, 8025 and 8180, and the frontend's dependencies with Chromium.
# The names kibootia.test and auth.kibootia.test are pointed at this machine by the commands themselves.
#
# It REMOVES THE VOLUMES of the Compose project kibootia-prod. It refuses to start when any of them already exists.
set -euo pipefail

if [ "${1:-}" != "--throwaway-machine" ]; then
  echo "This removes the kibootia-prod volumes. Run it only where that is safe: run.sh --throwaway-machine" >&2
  exit 2
fi

cd "$(dirname "$0")/.."
if [ -n "$(docker volume ls -q --filter name=^kibootia-prod_)" ]; then
  echo "Volumes of kibootia-prod exist already. This may be a real installation; nothing was done." >&2
  exit 2
fi

work="$(mktemp -d)"
export SECRETS_DIR="$work/secrets"
export COMPOSE_FILE=compose.production.yaml:rehearsal/compose.rehearsal.yaml
export APP_DOMAIN=kibootia.test
export AUTH_DOMAIN=auth.kibootia.test
# Empty: the proxy uses its own self-signed certificate. No public authority can be asked about .test names.
export CERT_RESOLVER=
export SMTP_HOST=mailpit SMTP_PORT=1025 SMTP_FROM=no-reply@kibootia.test SMTP_STARTTLS=false
export KIBOOTIA_BOOTSTRAP_ADMIN_EMAIL=admin@kibootia.test

finish() {
  status=$?
  if [ "$status" -ne 0 ]; then
    docker compose ps --all || true
    docker compose logs --no-color --tail 150 || true
  fi
  docker compose down --volumes --remove-orphans || true
  rm -rf "$work"
  exit "$status"
}
trap finish EXIT

step() { printf '\n=== %s\n' "$*"; }
fail() { echo "FAILED: $*" >&2; exit 1; }

# curl against the proxy on this machine, under the public names, accepting its self-signed certificate.
via_proxy() {
  curl --silent --insecure --max-time 20 --path-as-is \
    --resolve "$APP_DOMAIN:80:127.0.0.1" --resolve "$APP_DOMAIN:443:127.0.0.1" \
    --resolve "$AUTH_DOMAIN:80:127.0.0.1" --resolve "$AUTH_DOMAIN:443:127.0.0.1" "$@"
}
status_of() { via_proxy --output /dev/null --write-out '%{http_code}' "$1"; }
expect_status() {
  local got
  got="$(status_of "$2")"
  [ "$got" = "$1" ] || fail "$2 answered $got, expected $1"
  echo "ok   $got $2"
}
# Not served: refused or unknown. A success or a redirect would mean the address got through.
expect_closed() {
  local got
  got="$(status_of "$1")"
  case "$got" in
    400 | 401 | 403 | 404) echo "ok   $got $1" ;;
    *) fail "$1 answered $got; it must not be reachable" ;;
  esac
}

step "Make the secrets and start, as documented"
node generate-secrets.mjs "$SECRETS_DIR"
docker compose up -d --build --wait --wait-timeout 900

step "What is reachable from outside"
expect_status 200 "https://$APP_DOMAIN/healthz"
location="$(via_proxy --output /dev/null --write-out '%{redirect_url}' "http://$APP_DOMAIN/healthz")"
[ "$location" = "https://$APP_DOMAIN/healthz" ] || fail "plain HTTP was not sent to HTTPS (got '$location')"
echo "ok   http is redirected to https"
discovery="$(via_proxy "https://$AUTH_DOMAIN/realms/kibootia/.well-known/openid-configuration")"
grep -qF "\"issuer\":\"https://$AUTH_DOMAIN/realms/kibootia\"" <<< "$discovery" || fail "the issuer is not the public address"
echo "ok   the issuer is the public https address"

for path in \
  /admin/ /admin/master/console/ /admin/realms /realms/master /realms/master/.well-known/openid-configuration \
  /realms/kibootiaX /health /health/ready /metrics / \
  /realms/kibootia/../master/.well-known/openid-configuration \
  /realms/kibootia/%2e%2e/master/.well-known/openid-configuration \
  /realms/kibootia/%2E%2E%2Fmaster/.well-known/openid-configuration \
  '/realms/kibootia/..;/master/.well-known/openid-configuration' \
  /resources/../admin/master/console/ /resources/%2e%2e/admin/master/console/ \
  /resources/%2e%2e/realms/master; do
  expect_closed "https://$AUTH_DOMAIN$path"
done
expect_closed "https://$APP_DOMAIN/actuator/health"
expect_closed "https://$APP_DOMAIN/v3/api-docs"

published="$(docker ps --filter label=com.docker.compose.project=kibootia-prod --format '{{.Ports}}' | tr ',' '\n' \
  | grep -- '->' | grep -v -E '^ *127\.0\.0\.1:' | grep -v -E '^ *(0\.0\.0\.0|\[::\]):(80|443)->' || true)"
[ -z "$published" ] || fail "ports other than 80 and 443 are open to the network: $published"
echo "ok   only 80 and 443 are open to the network"

step "Too many requests are refused by the proxy"
# xargs skips blank lines, so each request needs a line with something on it.
codes="$(seq 200 | xargs -P 20 -I{} \
  curl --silent --insecure --max-time 20 --resolve "$AUTH_DOMAIN:443:127.0.0.1" --output /dev/null \
  --write-out '%{http_code}\n' "https://$AUTH_DOMAIN/realms/kibootia/.well-known/openid-configuration" || true)"
[ "$(grep -c . <<< "$codes")" -eq 200 ] || fail "not all of the 200 requests were sent"
grep -q '^429$' <<< "$codes" || fail "200 requests at once were all accepted"
echo "ok   $(grep -c '^429$' <<< "$codes") of 200 were refused with 429"

step "Development settings are refused in production"
# $1 service, $2 a setting with a development value, $3 the name the service gives that setting in its refusal: the
# frontend names the environment variable, the backend its property.
expect_refusal() {
  local output status=0
  output="$(timeout 180 docker compose run --rm --no-deps -T -e "$2" "$1" 2>&1)" || status=$?
  [ "$status" -ne 0 ] || fail "$1 started with $2"
  [ "$status" -ne 124 ] || fail "$1 kept running with $2"
  grep -qF -- "$3" <<< "$output" || { echo "$output" | tail -n 40; fail "$1 stopped, but did not name $3"; }
  echo "ok   $1 refuses ${2}"
}
expect_refusal frontend PUBLIC_BASE_URL=http://localhost:3470 PUBLIC_BASE_URL
expect_refusal backend KIBOOTIA_SECURITY_ISSUER=http://localhost:8180/realms/kibootia kibootia.security.issuer

step "Create the first administrator's account"
export SMOKE_ADMIN_EMAIL="$KIBOOTIA_BOOTSTRAP_ADMIN_EMAIL"
SMOKE_ADMIN_PASSWORD="Aa1-$(node -e 'console.log(require("node:crypto").randomBytes(18).toString("base64url"))')"
export SMOKE_ADMIN_PASSWORD
# The $(cat ...) and $1, $2 are for the shell inside the container.
# shellcheck disable=SC2016
docker compose exec -T keycloak bash -c '
  set -e
  kcadm=/opt/keycloak/bin/kcadm.sh
  $kcadm config credentials --server http://localhost:8080 --realm master --user admin \
    --password "$(cat /run/secrets/KEYCLOAK_ADMIN_PASSWORD)"
  $kcadm create users -r kibootia -s "username=$1" -s "email=$1" -s emailVerified=true -s enabled=true \
    -s firstName=Rehearsal -s lastName=Administrator
  $kcadm set-password -r kibootia --username "$1" --new-password "$2"
' _ "$SMOKE_ADMIN_EMAIL" "$SMOKE_ADMIN_PASSWORD"

export SMOKE_STAMP="r$(date +%s)"
smoke() { (cd ../frontend && SMOKE_PHASE="$1" pnpm exec playwright test --config playwright.smoke.config.ts); }

step "Use it in a browser"
sleep 5 # the proxy's allowance, used up above, fills again
smoke first

step "No secret was written to the logs"
logs="$(docker compose logs --no-color 2>&1)"
for file in "$SECRETS_DIR"/*; do
  value="$(cat "$file")"
  [ -n "$value" ] || continue
  ! grep -qF -- "$value" <<< "$logs" || fail "the value of $(basename "$file") is in the logs"
done
echo "ok   none of the secret values appears"

step "Back up, remove the data, restore"
./backup.sh "$work/backup"
ls -l "$work/backup"
docker compose down --volumes
./restore.sh "$work/backup"

step "Use the restored installation"
smoke restored

step "The rehearsal passed"
