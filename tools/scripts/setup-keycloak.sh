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
  -d '{"realm":"fraud","enabled":true,"loginTheme":"fraud"}' || true
# Idempotent for pre-existing realms: ensure the Kandor theme is applied.
curl -s -o /dev/null -w "realm-theme:%{http_code}\n" -X PUT "$KC/admin/realms/fraud" \
  -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' \
  -d '{"loginTheme":"fraud"}' || true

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
# Public browser client for the operator UI (Authorization Code + PKCE, no secret in the browser).
curl -s -o /dev/null -w "ui-client:%{http_code}\n" -X POST "$KC/admin/realms/fraud/clients" \
  -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' \
  -d '{"clientId":"fraud-ui","protocol":"openid-connect","enabled":true,"publicClient":true,"standardFlowEnabled":true,"directAccessGrantsEnabled":false,"serviceAccountsEnabled":false,"redirectUris":["http://localhost:11080/*","http://127.0.0.1:11080/*","http://localhost:11082/*","http://127.0.0.1:11082/*"],"webOrigins":["http://localhost:11080","http://127.0.0.1:11080","http://localhost:11082","http://127.0.0.1:11082"],"attributes":{"pkce.code.challenge.method":"S256"}}' || true
# NOTE: 11082 = host-jar secure-profile instance (see docs/qa/PRODUCTION_LITE_REPORT.md);
# any other secure-instance origin must be registered here (redirectUris + webOrigins)
# or the browser PKCE token exchange fails CORS / redirect validation.
UI_CID=$(curl -s "$KC/admin/realms/fraud/clients?clientId=fraud-ui" -H "Authorization: Bearer $AT" | python3 -c "import json,sys; print(json.load(sys.stdin)[0]['id'])" 2>/dev/null || true)
if [ -n "${UI_CID:-}" ]; then
  for S in "fraud:read" "fraud:write" "fraud:admin"; do
    SID=$(curl -s "$KC/admin/realms/fraud/client-scopes" -H "Authorization: Bearer $AT" | python3 -c "
import json,sys
print([s['id'] for s in json.load(sys.stdin) if s['name']=='$S'][0])")
    curl -s -o /dev/null -w "ui-optional $S:%{http_code}\n" -X PUT \
      "$KC/admin/realms/fraud/clients/$UI_CID/optional-client-scopes/$SID" -H "Authorization: Bearer $AT" || true
  done
fi

# Realm roles carry the browser user's authority (mapped server-side to SCOPE_fraud:*).
# The browser client must NOT offer fraud:* as requestable scopes: a requesting user
# could otherwise self-grant them. (The confidential fraud-engine client keeps them
# as optional scopes for trusted password-grant service use.)
for R in "fraud:read" "fraud:write" "fraud:admin"; do
  curl -s -o /dev/null -w "role $R:%{http_code}\n" -X POST "$KC/admin/realms/fraud/roles" \
    -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' -d "{\"name\":\"$R\"}" || true
done

create_named_user() { # username firstName lastName password
  curl -s -o /dev/null -w "user $1:%{http_code}\n" -X POST "$KC/admin/realms/fraud/users" \
    -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' \
    -d "{\"username\":\"$1\",\"firstName\":\"$2\",\"lastName\":\"$3\",\"email\":\"$1@example.com\",\"emailVerified\":true,\"enabled\":true,\"credentials\":[{\"type\":\"password\",\"value\":\"$4\",\"temporary\":false}]}" || true
}

create_user reader "${READER_PASSWORD:-reader123}"
create_user writer "${WRITER_PASSWORD:-writer123}"
create_user adminuser "${ADMIN_PASSWORD_USER:-admin123}"
# Krypton cast (demo accounts; passwords via env, demo defaults only for local use):
#   dru-zod    General Dru-Zod  — House of Zod command: read+write+admin (password env-only, never committed)
#   lyta-zod   Lyta Zod         — Sagittari commander:  read+write+admin
#   seg-el     Seg-El           — resistance operative: read+write
#   nyssa-vex  Nyssa Vex        — council observer:     read only
#   adam-strange Adam Strange   — off-world ally:       read only
create_named_user lyta-zod Lyta Zod "${LYTA_ZOD_PASSWORD:-lyta12345}"
create_named_user seg-el Seg El "${SEG_EL_PASSWORD:-segel12345}"
create_named_user nyssa-vex Nyssa Vex "${NYSSA_VEX_PASSWORD:-nyssa12345}"
create_named_user adam-strange Adam Strange "${ADAM_STRANGE_PASSWORD:-adam12345}"
if [ -n "${DRU_ZOD_PASSWORD:-}" ]; then
  create_named_user dru-zod General "Dru Zod" "$DRU_ZOD_PASSWORD"
else
  echo "user dru-zod: skipped (set DRU_ZOD_PASSWORD to create the owner account)"
fi

assign_roles() { # username role...
  local user="$1"; shift
  local uid
  uid=$(curl -s "$KC/admin/realms/fraud/users?username=$user" -H "Authorization: Bearer $AT" | python3 -c "import json,sys; print(json.load(sys.stdin)[0]['id'])")
  local body="[]"
  for R in "$@"; do
    local role_json
    role_json=$(curl -s "$KC/admin/realms/fraud/roles/$R" -H "Authorization: Bearer $AT")
    body=$(python3 -c "import json,sys; b=json.loads(sys.argv[1]); r=json.loads(sys.argv[2]); b.append({'id': r['id'], 'name': r['name']}); print(json.dumps(b))" "$body" "$role_json")
  done
  curl -s -o /dev/null -w "roles $user:%{http_code}\n" -X POST "$KC/admin/realms/fraud/users/$uid/role-mappings/realm" \
    -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' -d "$body" || true
}
assign_roles reader "fraud:read"
assign_roles writer "fraud:read" "fraud:write"
assign_roles adminuser "fraud:read" "fraud:write" "fraud:admin"
assign_roles lyta-zod "fraud:read" "fraud:write" "fraud:admin"
assign_roles seg-el "fraud:read" "fraud:write"
assign_roles nyssa-vex "fraud:read"
assign_roles adam-strange "fraud:read"
[ -n "${DRU_ZOD_PASSWORD:-}" ] && assign_roles dru-zod "fraud:read" "fraud:write" "fraud:admin"
# Remove any fraud:* optional scopes previously granted to the browser client.
if [ -n "${UI_CID:-}" ]; then
  for S in "fraud:read" "fraud:write" "fraud:admin"; do
    SID=$(curl -s "$KC/admin/realms/fraud/client-scopes" -H "Authorization: Bearer $AT" | python3 -c "
import json,sys
print([s['id'] for s in json.load(sys.stdin) if s['name']=='$S'][0])" 2>/dev/null || true)
    [ -n "${SID:-}" ] && curl -s -o /dev/null -X DELETE "$KC/admin/realms/fraud/clients/$UI_CID/optional-client-scopes/$SID" -H "Authorization: Bearer $AT" || true
    [ -n "${SID:-}" ] && curl -s -o /dev/null -X DELETE "$KC/admin/realms/fraud/clients/$UI_CID/default-client-scopes/$SID" -H "Authorization: Bearer $AT" || true
  done
fi

echo "[keycloak] done. Token example:"
echo "  curl -X POST $KC/realms/fraud/protocol/openid-connect/token -d grant_type=password -d client_id=fraud-engine -d client_secret=<secret> -d username=reader -d password=<reader-pw> -d scope=fraud:read"
