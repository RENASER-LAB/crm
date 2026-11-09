#!/usr/bin/env bash
# Solo lectura, desde tu máquina: ¿los respaldos corren y llegan al cubo de S3?
# Muestra las tareas programadas de respaldo, si existen los guiones, el final de sus registros y el último objeto
# del cubo. Solo lee CUBO_RESPALDO del .env de la instancia (ninguna otra variable) y no cambia nada. Perfil «prod».
#   bash deploy/revisar-respaldos.sh
#   SOLO_ARMAR=1 bash deploy/revisar-respaldos.sh   # solo muestra lo que correría en la instancia, sin AWS
set -euo pipefail
PERFIL="${PERFIL:-prod}"; REGION="${REGION:-us-east-1}"; INSTANCIA="${INSTANCIA:-i-07b52f26e9f7fc4cb}"
REMOTO=$(cat <<'EOF'
#!/bin/bash
cd /home/ec2-user/renaser
echo "== tareas programadas de respaldo (crontab de ec2-user)"
(crontab -l -u ec2-user 2>&1 | grep -i respaldo) || echo "(ninguna)"
echo "== tareas programadas de respaldo (crontab de root)"
(crontab -l -u root 2>&1 | grep -i respaldo) || echo "(ninguna)"
echo "== guiones en la instancia"
for f in respaldo.sh respaldo-conversacion.sh respaldo-bot.sh; do
  if [ -f "$f" ]; then ls -l "$f"; else echo "falta $f"; fi
done
echo "== final de los registros (/var/log/respaldo*.log y .estado/respaldo*.log)"
for f in /var/log/respaldo*.log .estado/respaldo*.log; do
  [ -f "$f" ] || { echo "(no hay $f)"; continue; }
  echo "-- $f"; tail -n 8 "$f"
done
echo "== último objeto en el cubo de respaldo"
CUBO=$(grep '^CUBO_RESPALDO=' .env 2>/dev/null | tail -1 | cut -d= -f2- | tr -d "\"'")
if [ -z "$CUBO" ]; then
  echo "!! CUBO_RESPALDO no está en el .env"
else
  echo "cubo: $CUBO"
  aws s3 ls "s3://${CUBO#s3://}" --recursive 2>&1 | sort | tail -n 3
fi
EOF
)
[ -z "${SOLO_ARMAR:-}" ] || { printf '%s\n' "$REMOTO"; exit 0; }   # solo muestra lo que correría en la instancia
ID=$(aws ssm send-command --profile "$PERFIL" --region "$REGION" --instance-ids "$INSTANCIA" --document-name AWS-RunShellScript \
  --comment "revisar respaldos (solo lectura)" \
  --parameters "$(python3 -c 'import json,sys; print(json.dumps({"commands":[sys.stdin.read()]}))' <<<"$REMOTO")" \
  --query Command.CommandId --output text)
for _ in $(seq 1 30); do
  E=$(aws ssm get-command-invocation --profile "$PERFIL" --region "$REGION" --command-id "$ID" --instance-id "$INSTANCIA" \
      --query Status --output text 2>/dev/null || echo Pending)
  case "$E" in Success|Failed|Cancelled|TimedOut) break ;; esac; sleep 2
done
aws ssm get-command-invocation --profile "$PERFIL" --region "$REGION" --command-id "$ID" --instance-id "$INSTANCIA" \
  --query '[Status,StandardOutputContent,StandardErrorContent]' --output text
