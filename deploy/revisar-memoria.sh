#!/usr/bin/env bash
# Solo lectura, desde tu máquina: ¿cuánta memoria, CPU y disco usa hoy la instancia y cada contenedor?
# Sirve para medir ANTES de poner topes de memoria (mem_limit) en el compose. No cambia nada ni muestra variables del .env.
# Usa el perfil de AWS «prod».
#   bash deploy/revisar-memoria.sh
#   SOLO_ARMAR=1 bash deploy/revisar-memoria.sh   # solo muestra lo que correría en la instancia, sin AWS
set -euo pipefail
PERFIL="${PERFIL:-prod}"; REGION="${REGION:-us-east-1}"; INSTANCIA="${INSTANCIA:-i-07b52f26e9f7fc4cb}"
REMOTO=$(cat <<'EOF'
#!/bin/bash
echo "== uptime"; uptime
echo "== memoria del servidor (free -m)"; free -m
echo "== contenedores: nombre | memoria usada / límite | % memoria | CPU"
docker stats --no-stream --format '{{.Name}} | {{.MemUsage}} | {{.MemPerc}} | cpu {{.CPUPerc}}' 2>&1 | sort
echo "== disco (df -h /)"; df -h /
echo "== últimos cortes por falta de memoria (OOM) en el kernel"
(dmesg -T 2>/dev/null | grep -iE 'out of memory|oom-kill|killed process' | tail -10) || true
(journalctl -k --no-pager 2>/dev/null | grep -iE 'out of memory|oom-kill|killed process' | tail -10) || true
echo "(fin; si no salió ninguna línea de OOM arriba, no hubo)"
EOF
)
[ -z "${SOLO_ARMAR:-}" ] || { printf '%s\n' "$REMOTO"; exit 0; }   # solo muestra lo que correría en la instancia
ID=$(aws ssm send-command --profile "$PERFIL" --region "$REGION" --instance-ids "$INSTANCIA" --document-name AWS-RunShellScript \
  --comment "revisar memoria (solo lectura)" \
  --parameters "$(python3 -c 'import json,sys; print(json.dumps({"commands":[sys.stdin.read()]}))' <<<"$REMOTO")" \
  --query Command.CommandId --output text)
for _ in $(seq 1 30); do
  E=$(aws ssm get-command-invocation --profile "$PERFIL" --region "$REGION" --command-id "$ID" --instance-id "$INSTANCIA" \
      --query Status --output text 2>/dev/null || echo Pending)
  case "$E" in Success|Failed|Cancelled|TimedOut) break ;; esac; sleep 2
done
aws ssm get-command-invocation --profile "$PERFIL" --region "$REGION" --command-id "$ID" --instance-id "$INSTANCIA" \
  --query '[Status,StandardOutputContent,StandardErrorContent]' --output text
