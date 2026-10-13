#!/bin/sh
# Copia de la base del servicio de conversaciones a S3. Cron cada 15 min (RPO 15 min, SC-007):
#   */15 * * * * /home/ec2-user/renaser/respaldo-conversacion.sh >> /var/log/respaldo-conversacion.log 2>&1
# Restauración y su ensayo: deploy/chatbot-operacion.md.
set -eu
CUBO="${CUBO_RESPALDO:?define CUBO_RESPALDO=s3://tu-cubo/renaser-conversacion}"
ARCHIVO="conversacion-$(date -u +%Y%m%dT%H%M%SZ).dump"

cd "$(dirname "$0")"
docker compose -f conversation-prod.compose.yaml --env-file .env.conversacion exec -T conversation-db \
  pg_dump -Fc -U "${CONVERSATION_DB_USER:-conversation}" renaser_conversation > "/tmp/$ARCHIVO"
aws s3 cp "/tmp/$ARCHIVO" "$CUBO/$ARCHIVO"
rm -f "/tmp/$ARCHIVO"
echo "$(date -u +%FT%TZ) copia subida: $ARCHIVO"
