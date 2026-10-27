#!/usr/bin/env bash
# Restaura el .env de producción desde un respaldo (20 oct: el despliegue no pudo leer el .env, que había quedado de
# root, y lo reescribió solo con los secretos de redes). Guarda el actual como .env.roto-<fecha>, deja el .env de
# ec2-user, recrea Caddy y comprueba. No muestra valores.
#   bash deploy/restaurar-env.sh [respaldo]   (por defecto .env.respaldo-20261020-142655)
set -euo pipefail
R="${1:-.env.respaldo-20261020-142655}"
[[ "$R" =~ ^\.env\.[A-Za-z0-9._-]+$ ]] || { echo "nombre de respaldo no válido"; exit 1; }
PERFIL="${PERFIL:-prod}"; REGION="${REGION:-us-east-1}"; INSTANCIA="${INSTANCIA:-i-07b52f26e9f7fc4cb}"
REMOTO=$(cat <<EOF
#!/bin/bash
set -euo pipefail
cd /home/ec2-user/renaser
R="$R"
EOF
)
REMOTO+=$(cat <<'EOF'

nombres() { grep -oE '^[A-Za-z_][A-Za-z0-9_]*=' "$1" | sed 's/=$//' | sort -u; }
[ -f "$R" ] || { echo "!! no existe $R"; exit 1; }
grep -q '^DOMINIO=' "$R" && grep -q '^DB_USER=' "$R" || { echo "!! $R no trae DOMINIO/DB_USER"; exit 1; }
echo "== variables del .env actual que el respaldo no tiene (se pierden):"
comm -13 <(nombres "$R") <(nombres .env)
cp -p .env ".env.roto-$(date +%Y%m%d-%H%M%S)"
cp "$R" .env.nuevo && chown ec2-user:ec2-user .env.nuevo && chmod 600 .env.nuevo && mv .env.nuevo .env
echo "== .env: $(stat -c '%U:%G %a' .env), $(nombres .env | wc -l) variables"
sudo -u ec2-user bash -c '
  set -e
  D=$(grep -E "^DOMINIO=" .env | tail -1 | cut -d= -f2- | tr -d "\"\047")
  docker compose up -d --force-recreate --no-deps caddy >/dev/null 2>&1
  sleep 5
  for r in /api/bandeja/estado /api/admin/eventos /api/asistentes /interno/v1/envios; do
    c=000
    for _ in $(seq 1 15); do
      c=$(curl -s -o /dev/null -w "%{http_code}" --max-time 10 --resolve "$D:443:127.0.0.1" "https://$D$r" || true)
      [ "$c" != 000 ] && break; sleep 2
    done
    echo "   $r → $c"
  done
  echo "== contenedores"; docker compose ps --format "{{.Name}} {{.Status}}"'
EOF
)
ID=$(aws ssm send-command --profile "$PERFIL" --region "$REGION" --instance-ids "$INSTANCIA" --document-name AWS-RunShellScript \
  --comment "restaurar .env desde respaldo y recrear Caddy" \
  --parameters "$(python3 -c 'import json,sys; print(json.dumps({"commands":[sys.stdin.read()]}))' <<<"$REMOTO")" \
  --query Command.CommandId --output text)
for _ in $(seq 1 60); do
  E=$(aws ssm get-command-invocation --profile "$PERFIL" --region "$REGION" --command-id "$ID" --instance-id "$INSTANCIA" \
      --query Status --output text 2>/dev/null || echo Pending)
  case "$E" in Success|Failed|Cancelled|TimedOut) break ;; esac; sleep 3
done
aws ssm get-command-invocation --profile "$PERFIL" --region "$REGION" --command-id "$ID" --instance-id "$INSTANCIA" \
  --query '[Status,StandardOutputContent,StandardErrorContent]' --output text
