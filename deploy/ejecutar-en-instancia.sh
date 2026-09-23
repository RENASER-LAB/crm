#!/usr/bin/env bash
# Ejecuta un script de deploy/ EN LA INSTANCIA, por SSM, como ec2-user, y ensena su salida.
# Corre en TU maquina, con tu perfil de AWS.
#
#   INSTANCIA=i-xxxxxxxx ./deploy/ejecutar-en-instancia.sh deploy/algo.remoto.sh
set -euo pipefail
PERFIL="${PERFIL:-prod}"
REGION="${REGION:-us-east-1}"
INSTANCIA="${INSTANCIA:?pon el id de la instancia: INSTANCIA=i-... $0 script}"
SCRIPT="${1:?que script remoto? ej. deploy/activar-gestion-eventos.remoto.sh}"
NOMBRE=$(basename "$SCRIPT")

B64=$(base64 -w0 "$SCRIPT")
PARAMS=$(mktemp)
python3 - "$B64" "$NOMBRE" > "$PARAMS" <<'PY'
import json, sys
b64, nombre = sys.argv[1], sys.argv[2]
cmd = (f"echo {b64} | base64 -d > /tmp/{nombre}"
       f" && chmod 755 /tmp/{nombre}"
       f" && sudo -u ec2-user bash /tmp/{nombre}")
print(json.dumps({"commands": [cmd]}))
PY

ID=$(aws ssm send-command --profile "$PERFIL" --region "$REGION" --instance-ids "$INSTANCIA" \
  --document-name AWS-RunShellScript --comment "$NOMBRE" \
  --parameters "file://$PARAMS" --query 'Command.CommandId' --output text)
echo "comando SSM: $ID ($NOMBRE, tarda 1-2 minutos)"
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
