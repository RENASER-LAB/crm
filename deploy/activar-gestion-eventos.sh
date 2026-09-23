#!/usr/bin/env bash
# Se ejecuta en TU MAQUINA, con tu perfil de AWS. Manda activar-gestion-eventos.remoto.sh a la
# instancia por SSM y ensena lo que respondio. Una sola vez; repetirlo no rompe nada.
#
#   INSTANCIA=i-xxxxxxxx ./deploy/activar-gestion-eventos.sh
set -euo pipefail
PERFIL="${PERFIL:-prod}"
REGION="${REGION:-us-east-1}"
INSTANCIA="${INSTANCIA:?pon el id de la instancia: INSTANCIA=i-... $0}"
AQUI="$(cd "$(dirname "$0")" && pwd)"

B64=$(base64 -w0 "$AQUI/activar-gestion-eventos.remoto.sh")
PARAMS=$(mktemp)
python3 - "$B64" > "$PARAMS" <<'PY'
import json, sys
cmd = ("echo " + sys.argv[1] + " | base64 -d > /tmp/activar-gestion-eventos.sh"
       " && chmod 755 /tmp/activar-gestion-eventos.sh"
       " && sudo -u ec2-user bash /tmp/activar-gestion-eventos.sh")
print(json.dumps({"commands": [cmd]}))
PY

ID=$(aws ssm send-command --profile "$PERFIL" --region "$REGION" --instance-ids "$INSTANCIA" \
  --document-name AWS-RunShellScript --comment "activar gestion de eventos" \
  --parameters "file://$PARAMS" --query 'Command.CommandId' --output text)
echo "comando SSM: $ID (tarda 1-2 minutos)"
aws ssm wait command-executed --profile "$PERFIL" --region "$REGION" --command-id "$ID" --instance-id "$INSTANCIA" || true
aws ssm get-command-invocation --profile "$PERFIL" --region "$REGION" --command-id "$ID" --instance-id "$INSTANCIA" \
  --query 'StandardOutputContent' --output text
ESTADO=$(aws ssm get-command-invocation --profile "$PERFIL" --region "$REGION" --command-id "$ID" \
  --instance-id "$INSTANCIA" --query 'Status' --output text)
if [ "$ESTADO" != "Success" ]; then
  aws ssm get-command-invocation --profile "$PERFIL" --region "$REGION" --command-id "$ID" \
    --instance-id "$INSTANCIA" --query 'StandardErrorContent' --output text
  exit 1
fi
