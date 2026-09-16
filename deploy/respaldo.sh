#!/bin/sh
# Copia de la base a S3. En la instancia, como tarea de cron cada hora:
#   0 * * * * /home/ec2-user/renaser/respaldo.sh >> /var/log/respaldo.log 2>&1
#
# Postgres corre en la propia instancia, así que aquí NO hay copias automáticas
# como las de RDS. Sin esto, perder la instancia es perder la lista de
# inscritos. La puerta seguiría funcionando —el escáner valida sin red y encola—
# pero no sabrías a quién esperabas.
set -eu
CUBO="${CUBO_RESPALDO:?define CUBO_RESPALDO=s3://tu-cubo/renaser}"
ARCHIVO="renaser-$(date -u +%Y%m%dT%H%M%SZ).sql.gz"

cd "$(dirname "$0")"
docker compose exec -T db pg_dump -U "${DB_USER:-renaser}" renaser | gzip > "/tmp/$ARCHIVO"
aws s3 cp "/tmp/$ARCHIVO" "$CUBO/$ARCHIVO"
rm -f "/tmp/$ARCHIVO"
echo "$(date -u +%FT%TZ) copia subida: $ARCHIVO"
