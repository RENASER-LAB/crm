#!/usr/bin/env bash
# Devuelve el .env de producción a ec2-user y levanta Caddy con el dominio. Hace falta si un script por SSM
# (que corre como root) reescribió el .env: queda de root con 600, el despliegue (ec2-user) no lo puede leer,
# DOMINIO sale vacío y Caddy arranca sin sitio (20 oct). No cambia el contenido del .env.
#   bash deploy/arreglar-dueno-env.sh
set -euo pipefail
PERFIL="${PERFIL:-prod}"; REGION="${REGION:-us-east-1}"; INSTANCIA="${INSTANCIA:-i-07b52f26e9f7fc4cb}"
REMOTO=$(cat <<'EOF'
#!/bin/bash
set -euo pipefail
cd /home/ec2-user/renaser
echo "antes: $(stat -c '%U:%G %a' .env)"
chown ec2-user:ec2-user .env .env.respaldo-* 2>/dev/null || chown ec2-user:ec2-user .env
chmod 600 .env
echo "ahora: $(stat -c '%U:%G %a' .env)"
sudo -u ec2-user bash -c '
  set -e
  D=$(grep -E "^DOMINIO=" .env | tail -1 | cut -d= -f2- | tr -d "\"\047")
  [ -n "$D" ] || { echo "!! DOMINIO sigue vacío"; exit 1; }
  docker compose up -d --force-recreate --no-deps caddy >/dev/null 2>&1
  sleep 5
  for r in /api/bandeja/estado /api/admin/eventos /api/asistentes /interno/v1/envios; do
    c=000
    for _ in $(seq 1 15); do
      c=$(curl -s -o /dev/null -w "%{http_code}" --max-time 10 --resolve "$D:443:127.0.0.1" "https://$D$r" || true)
      [ "$c" != 000 ] && break; sleep 2
    done
    echo "   $r → $c"
  done'
EOF
)
ID=$(aws ssm send-command --profile "$PERFIL" --region "$REGION" --instance-ids "$INSTANCIA" --document-name AWS-RunShellScript \
  --comment "devolver .env a ec2-user y recrear Caddy" \
  --parameters "$(python3 -c 'import json,sys; print(json.dumps({"commands":[sys.stdin.read()]}))' <<<"$REMOTO")" \
  --query Command.CommandId --output text)
for _ in $(seq 1 60); do
  E=$(aws ssm get-command-invocation --profile "$PERFIL" --region "$REGION" --command-id "$ID" --instance-id "$INSTANCIA" \
      --query Status --output text 2>/dev/null || echo Pending)
  case "$E" in Success|Failed|Cancelled|TimedOut) break ;; esac; sleep 3
done
aws ssm get-command-invocation --profile "$PERFIL" --region "$REGION" --command-id "$ID" --instance-id "$INSTANCIA" \
  --query '[Status,StandardOutputContent,StandardErrorContent]' --output text
