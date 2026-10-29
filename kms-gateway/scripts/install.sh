#!/usr/bin/env bash
# Install kms-gateway (idempotent: will NOT overwrite existing config/secrets).
# Works for both:
#   release:  .../kms-gateway/install.sh + jar/config/service next to it
#   source:   .../kms-gateway/scripts/install.sh + ../config, ../target
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
APP_DIR=/opt/kms-gw

# find a file near script / release root / source tree
find_file() {
  local name="$1"
  for c in \
    "$SCRIPT_DIR/$name" \
    "$SCRIPT_DIR/config/$name" \
    "$SCRIPT_DIR/../$name" \
    "$SCRIPT_DIR/../config/$name" \
    "$SCRIPT_DIR/../scripts/$name"
  do
    if [[ -f "$c" ]]; then
      echo "$c"
      return 0
    fi
  done
  return 1
}

JAR="$(find_file kms-gateway-1.0.0.jar || true)"
if [[ -z "${JAR}" ]]; then
  # source tree
  if [[ -f "$SCRIPT_DIR/../target/kms-gateway-1.0.0.jar" ]]; then
    JAR="$SCRIPT_DIR/../target/kms-gateway-1.0.0.jar"
  fi
fi
if [[ -z "${JAR}" ]]; then
  echo "ERROR: kms-gateway-1.0.0.jar not found near $SCRIPT_DIR" >&2
  exit 1
fi

GW_PROPS="$(find_file gw.properties || true)"
ENCV_PROPS="$(find_file encv-mapping.properties || true)"
SERVICE="$(find_file kms-gw.service || true)"

if [[ -z "$GW_PROPS" || -z "$ENCV_PROPS" || -z "$SERVICE" ]]; then
  echo "ERROR: missing gw.properties / encv-mapping.properties / kms-gw.service near $SCRIPT_DIR" >&2
  echo "  gw.properties=$GW_PROPS" >&2
  echo "  encv=$ENCV_PROPS" >&2
  echo "  service=$SERVICE" >&2
  exit 1
fi

echo "Using jar:     $JAR"
echo "Using gw:      $GW_PROPS"
echo "Using encv:    $ENCV_PROPS"
echo "Using service: $SERVICE"

id kms-gw >/dev/null 2>&1 || useradd -r -s /sbin/nologin kms-gw
mkdir -p "$APP_DIR"/{config,secrets,logs}
chown kms-gw:kms-gw "$APP_DIR/logs" 2>/dev/null || true
chmod 750 "$APP_DIR/logs"

cp -f "$JAR" "$APP_DIR/"

# config: only copy if missing (keep operator edits)
[[ -f "$APP_DIR/config/gw.properties" ]] \
  || cp -f "$GW_PROPS" "$APP_DIR/config/"
[[ -f "$APP_DIR/config/encv-mapping.properties" ]] \
  || cp -f "$ENCV_PROPS" "$APP_DIR/config/"

cp -f "$SERVICE" /etc/systemd/system/kms-gw.service

if [[ ! -f "$APP_DIR/secrets/hw-credentials.env" ]]; then
  cat > "$APP_DIR/secrets/hw-credentials.env" <<'EOF'
# systemd EnvironmentFile: KEY=value, NO "export"
HW_ACCESS_KEY=REPLACE_ME
HW_SECRET_KEY=REPLACE_ME
EOF
  echo "NOTE: edit $APP_DIR/secrets/hw-credentials.env (no export keyword)"
fi

chown -R root:kms-gw "$APP_DIR"
chmod 750 "$APP_DIR/secrets"
chmod 640 "$APP_DIR/secrets/hw-credentials.env"
chmod 640 "$APP_DIR/config"/*.properties 2>/dev/null || true
chown root:kms-gw "$APP_DIR/secrets/hw-credentials.env"

systemctl daemon-reload
systemctl enable kms-gw
systemctl restart kms-gw
systemctl --no-pager status kms-gw || true

echo "check: curl -s http://127.0.0.1:8080/healthz"
echo "reload: systemctl reload kms-gw   (or curl -X POST http://127.0.0.1:8080/v1/reload)"
