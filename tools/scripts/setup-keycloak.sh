#!/usr/bin/env bash
# Provision the fraud realm in local Keycloak (compose profile "secure"):
# realm "fraud", confidential client "fraud-engine" (direct grants), client scopes
# fraud:read/write/admin as OPTIONAL scopes (so tokens only carry what is requested),
# and demo users reader/writer/adminuser. Idempotent-ish: 409s are tolerated.
#
# Usage:
#   docker compose --profile secure up -d keycloak
#   ./tools/scripts/setup-keycloak.sh
# Env: KC_BASE_URL (default http://localhost:18180), KC_ADMIN_USER/PASSWORD (admin/admin),
#      CLIENT_SECRET (default fraud-secret-dev — override for anything beyond local dev)
# Demo passwords are set via READER_PASSWORD/WRITER_PASSWORD/ADMIN_PASSWORD env or defaults below.
set -euo pipefail

KC="${KC_BASE_URL:-http://localhost:18180}"
ADMIN_USER="${KC_ADMIN_USER:-admin}"
ADMIN_PASSWORD="${KC_ADMIN_PASSWORD:-admin}"
CLIENT_SECRET="${CLIENT_SECRET:-fraud-secret-dev}"

jqget() { python3 -c "import json,sys; d=json.load(sys.stdin); print($1)"; }

echo "[keycloak] waiting for $KC ..."
for _ in $(seq 1 40); do curl -sf "$KC/realms/master" >/dev/null 2>&1 && break; sleep 3; done
curl -sf "$KC/realms/master" >/dev/null || { echo "Keycloak not reachable at $KC" >&2; exit 1; }

AT=$(curl -s -X POST "$KC/realms/master/protocol/openid-connect/token" \
  -d grant_type=password -d client_id=admin-cli -d username="$ADMIN_USER" -d password="$ADMIN_PASSWORD" | jqget "d['access_token']")
echo "[keycloak] admin token acquired"

curl -s -o /dev/null -w "realm:%{http_code}\n" -X POST "$KC/admin/realms" \
  -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' \
  -d '{"realm":"fraud","enabled":true}' || true

for S in "fraud:read" "fraud:write" "fraud:admin"; do
  curl -s -o /dev/null -w "scope $S:%{http_code}\n" -X POST "$KC/admin/realms/fraud/client-scopes" \
    -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' \
    -d "{\"name\":\"$S\",\"protocol\":\"openid-connect\",\"attributes\":{\"include.in.token.scope\":\"true\",\"display.on.consent.screen\":\"false\"}}" || true
done

curl -s -o /dev/null -w "client:%{http_code}\n" -X POST "$KC/admin/realms/fraud/clients" \
  -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' \
  -d "{\"clientId\":\"fraud-engine\",\"protocol\":\"openid-connect\",\"enabled\":true,\"publicClient\":false,\"standardFlowEnabled\":false,\"directAccessGrantsEnabled\":true,\"serviceAccountsEnabled\":false,\"secret\":\"$CLIENT_SECRET\"}" || true

CID=$(curl -s "$KC/admin/realms/fraud/clients?clientId=fraud-engine" -H "Authorization: Bearer $AT" | jqget "d[0]['id']")
for S in "fraud:read" "fraud:write" "fraud:admin"; do
  SID=$(curl -s "$KC/admin/realms/fraud/client-scopes" -H "Authorization: Bearer $AT" | python3 -c "
import json,sys
print([s['id'] for s in json.load(sys.stdin) if s['name']=='$S'][0])")
  # OPTIONAL scopes: tokens only carry scopes actually requested — default scopes
  # would grant every scope to every user (verified live; do not regress this).
  curl -s -o /dev/null -w "optional $S:%{http_code}\n" -X PUT \
    "$KC/admin/realms/fraud/clients/$CID/optional-client-scopes/$SID" -H "Authorization: Bearer $AT" || true
done

create_user() { # username password
  # firstName/lastName/emailVerified are REQUIRED in practice: without them Keycloak 26
  # password grants fail with "Account is not fully set up" (resolve_required_actions).
  curl -s -o /dev/null -w "user $1:%{http_code}\n" -X POST "$KC/admin/realms/fraud/users" \
    -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' \
    -d "{\"username\":\"$1\",\"firstName\":\"$1\",\"lastName\":\"User\",\"email\":\"$1@example.com\",\"emailVerified\":true,\"enabled\":true,\"credentials\":[{\"type\":\"password\",\"value\":\"$2\",\"temporary\":false}]}" || true
}
create_user reader "${READER_PASSWORD:-reader123}"
create_user writer "${WRITER_PASSWORD:-writer123}"
create_user adminuser "${ADMIN_PASSWORD_USER:-admin123}"

echo "[keycloak] done. Token example:"
echo "  curl -X POST $KC/realms/fraud/protocol/openid-connect/token -d grant_type=password -d client_id=fraud-engine -d client_secret=<secret> -d username=reader -d password=<reader-pw> -d scope=fraud:read"
