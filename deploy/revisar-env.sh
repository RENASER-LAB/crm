#!/usr/bin/env bash
# Solo lectura: compara el .env de producción con sus respaldos. Muestra NOMBRES de variables, nunca valores.
#   bash deploy/revisar-env.sh
set -euo pipefail
PERFIL="${PERFIL:-prod}"; REGION="${REGION:-us-east-1}"; INSTANCIA="${INSTANCIA:-i-07b52f26e9f7fc4cb}"
REMOTO=$(cat <<'EOF'
#!/bin/bash
cd /home/ec2-user/renaser
nombres() { grep -oE '^[[:space:]]*(export[[:space:]]+)?[A-Za-z_][A-Za-z0-9_]*=' "$1" | sed -E 's/^[[:space:]]*(export[[:space:]]+)?//; s/=$//' | sort -u; }
echo "== archivos .env*"
ls -la --time-style=+%d/%m_%H:%M .env* 2>&1
for f in .env .env.respaldo-*; do
  [ -f "$f" ] || continue
  echo "== $f: $(wc -l <"$f") líneas, $(nombres "$f" | wc -l) variables, DOMINIO=$(grep -c '^DOMINIO=' "$f"), DB_USER=$(grep -c '^DB_USER=' "$f")"
done
echo "== líneas del .env que no son VAR=... (solo forma, sin valores)"
grep -nvE '^[A-Za-z_][A-Za-z0-9_]*=|^#|^$' .env | cut -c1-20 | sed -E 's/[A-Za-z0-9]/x/g' | head -10
echo "== variables en el respaldo más antiguo que faltan en el .env"
R=$(ls -1tr .env.respaldo-* 2>/dev/null | head -1)
[ -n "$R" ] && comm -23 <(nombres "$R") <(nombres .env)
echo "== respaldos del despliegue con .env"
ls -1dt respaldos-despliegue/*/ 2>/dev/null | head -5
echo "== contenedores"
docker compose ps --format '{{.Name}} {{.Status}}' 2>&1 | head -20
EOF
)
ID=$(aws ssm send-command --profile "$PERFIL" --region "$REGION" --instance-ids "$INSTANCIA" --document-name AWS-RunShellScript \
  --comment "revisar .env (solo nombres)" \
  --parameters "$(python3 -c 'import json,sys; print(json.dumps({"commands":[sys.stdin.read()]}))' <<<"$REMOTO")" \
  --query Command.CommandId --output text)
for _ in $(seq 1 30); do
  E=$(aws ssm get-command-invocation --profile "$PERFIL" --region "$REGION" --command-id "$ID" --instance-id "$INSTANCIA" \
      --query Status --output text 2>/dev/null || echo Pending)
  case "$E" in Success|Failed|Cancelled|TimedOut) break ;; esac; sleep 2
done
aws ssm get-command-invocation --profile "$PERFIL" --region "$REGION" --command-id "$ID" --instance-id "$INSTANCIA" \
  --query '[Status,StandardOutputContent,StandardErrorContent]' --output text
