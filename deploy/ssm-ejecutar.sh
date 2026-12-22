#!/usr/bin/env bash
# Lo usa el flujo de GitHub (.github/workflows/desplegar.yml) EN EL RUNNER: arma el comando de SSM con
# deploy/desplegar.remoto.sh y los archivos de Caddy/compose de este commit, lo manda a la instancia, espera y
# devuelve su salida. Sale con error si la instancia termina con error. No corre en la instancia.
#
#   INSTANCIA=i-… REGION=us-east-1 [IMAGEN_REMOTA=…] deploy/ssm-ejecutar.sh archivos|bot|portero|limpiar|revertir
#   SOLO_ARMAR=1 deploy/ssm-ejecutar.sh archivos     # solo arma el comando y mide su tamaño (prueba local, sin AWS)
set -euo pipefail
ACCION="${1:?uso: $0 archivos|bot|portero|limpiar|revertir}"
RAIZ="$(cd "$(dirname "$0")/.." && pwd)"
REGION="${REGION:-us-east-1}"
LIMITE=90000   # SSM acepta unos 97 KB por comando

ARCHIVOS_B64=""
if [ "$ACCION" = archivos ]; then
  ARCHIVOS_B64=$(tar -czf - -C "$RAIZ/deploy" compose.yaml Caddyfile crm.caddy Caddyfile.chatbot \
    conversation-db-init.sql respaldo-bot.sh alertas.sh instalar-tareas.sh | base64 -w0)
fi
REMOTO=$( { printf 'ACCION=%q\nREGION=%q\nIMAGEN_REMOTA=%q\nARCHIVOS_B64=%q\n' \
              "$ACCION" "$REGION" "${IMAGEN_REMOTA:-}" "$ARCHIVOS_B64"
            cat "$RAIZ/deploy/arrancar-bot.sh" "$RAIZ/deploy/desplegar.remoto.sh"; } | gzip -9 | base64 -w0)
CMD="echo $REMOTO | base64 -d | gunzip > /tmp/desplegar.remoto.sh && chmod 755 /tmp/desplegar.remoto.sh && sudo -u ec2-user bash /tmp/desplegar.remoto.sh"
echo "comando SSM de la acción $ACCION: ${#CMD} caracteres (límite $LIMITE)"
[ "${#CMD}" -lt "$LIMITE" ] || { echo "!! el comando no cabe en SSM: hay que pasar los archivos por la imagen"; exit 1; }
[ -z "${SOLO_ARMAR:-}" ] || exit 0

INSTANCIA="${INSTANCIA:?falta INSTANCIA}"
PARAMS=$(mktemp); trap 'rm -f "$PARAMS"' EXIT
jq -n --arg c "$CMD" '{commands: [$c], executionTimeout: ["1800"]}' > "$PARAMS"
ID=$(aws ssm send-command --instance-ids "$INSTANCIA" --document-name AWS-RunShellScript \
  --comment "$ACCION ${GITHUB_SHA:0:12}" --parameters "file://$PARAMS" \
  --query 'Command.CommandId' --output text)
echo "comando SSM: $ID"
# `aws ssm wait` se rinde a los ~100 s y el bot puede tardar más (migraciones, salud): se espera a mano.
ESTADO=Pending
for _ in $(seq 1 360); do
  ESTADO=$(aws ssm get-command-invocation --command-id "$ID" --instance-id "$INSTANCIA" \
    --query 'Status' --output text 2>/dev/null || echo Pending)
  case "$ESTADO" in Pending|InProgress|Delayed) sleep 5 ;; *) break ;; esac
done
aws ssm get-command-invocation --command-id "$ID" --instance-id "$INSTANCIA" \
  --query 'StandardOutputContent' --output text
echo "estado $ACCION: $ESTADO"
if [ "$ESTADO" != Success ]; then
  aws ssm get-command-invocation --command-id "$ID" --instance-id "$INSTANCIA" \
    --query 'StandardErrorContent' --output text | tail -20
  exit 1
fi
