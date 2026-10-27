#!/usr/bin/env bash
# Libera disco en producción: borra las imágenes de Docker que NINGÚN contenedor usa (las de despliegues viejos;
# siguen en ECR si hiciera falta volver a una). No toca contenedores, volúmenes ni la base. 20 oct: disco al 100%
# (43 imágenes, 23 GB sin uso) y el bot no pudo bajar su imagen nueva.
#   bash deploy/liberar-disco.sh
set -euo pipefail
PERFIL="${PERFIL:-prod}"; REGION="${REGION:-us-east-1}"; INSTANCIA="${INSTANCIA:-i-07b52f26e9f7fc4cb}"
REMOTO=$(cat <<'EOF'
#!/bin/bash
set -uo pipefail
echo "antes: $(df -h / | awk 'NR==2{print $4" libres de "$2" ("$5")"}')"
docker image prune -af 2>&1 | tail -1
journalctl --vacuum-size=100M 2>&1 | tail -1
echo "después: $(df -h / | awk 'NR==2{print $4" libres de "$2" ("$5")"}')"
cd /home/ec2-user/renaser && sudo -u ec2-user docker compose ps --format '{{.Name}} {{.Status}}' 2>/dev/null
EOF
)
ID=$(aws ssm send-command --profile "$PERFIL" --region "$REGION" --instance-ids "$INSTANCIA" --document-name AWS-RunShellScript \
  --comment "liberar disco: imágenes sin uso" \
  --parameters "$(python3 -c 'import json,sys; print(json.dumps({"commands":[sys.stdin.read()],"executionTimeout":["900"]}))' <<<"$REMOTO")" \
  --query Command.CommandId --output text)
for _ in $(seq 1 120); do
  E=$(aws ssm get-command-invocation --profile "$PERFIL" --region "$REGION" --command-id "$ID" --instance-id "$INSTANCIA" \
      --query Status --output text 2>/dev/null || echo Pending)
  case "$E" in Success|Failed|Cancelled|TimedOut) break ;; esac; sleep 3
done
aws ssm get-command-invocation --profile "$PERFIL" --region "$REGION" --command-id "$ID" --instance-id "$INSTANCIA" \
  --query '[Status,StandardOutputContent,StandardErrorContent]' --output text
