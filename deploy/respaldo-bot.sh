#!/usr/bin/env bash
# Respaldo a S3 del esquema `conversacion` (bot + portero: tablas `portero_*` incluidas) de la base de la instancia.
# Lo programa deploy/instalar-tareas.sh (cron cada hora, lo instala el despliegue automático).
#
#   CUBO_RESPALDO=s3://cubo/renaser  → se guarda en  $CUBO_RESPALDO/bot/conversacion-AAAAMMDDTHHMMSSZ.dump
#   RETENCION_DIAS (30 por defecto)  → lo más viejo se borra al terminar. Conviene además una regla de ciclo de
#                                      vida en el cubo (docs/redes-automatizaciones.md §Respaldos).
#
# El CRM (esquema `crm`) lo respalda deploy/respaldo.sh; esto cubre lo que ese no distingue: el bot y las cuentas
# de redes. Restauración y su ensayo: docs/redes-automatizaciones.md §«Restaurar un respaldo».
set -euo pipefail
cd "$(dirname "$0")"
env_get() { grep -E "^$1=" .env | tail -1 | cut -d= -f2- | sed -E "s/^'(.*)'$/\1/; s/^\"(.*)\"$/\1/" || true; }
CUBO="${CUBO_RESPALDO:-$(env_get CUBO_RESPALDO)}"
[ -n "$CUBO" ] || { echo "$(date -u +%FT%TZ) SIN respaldo: falta CUBO_RESPALDO=s3://… en el .env" >&2; exit 2; }
DB_USER="${DB_USER:-$(env_get DB_USER)}"
RETENCION_DIAS="${RETENCION_DIAS:-$(env_get RETENCION_DIAS)}"; RETENCION_DIAS="${RETENCION_DIAS:-30}"
ARCHIVO="conversacion-$(date -u +%Y%m%dT%H%M%SZ).dump"
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT

docker compose exec -T db pg_dump -Fc -n conversacion -U "$DB_USER" renaser > "$TMP/$ARCHIVO"
# Un respaldo que no se puede leer no es un respaldo: se comprueba antes de subirlo.
docker compose exec -T db pg_restore -l < "$TMP/$ARCHIVO" > "$TMP/indice.txt"
[ -s "$TMP/indice.txt" ] || { echo "$(date -u +%FT%TZ) el volcado salió vacío" >&2; exit 1; }
TABLAS=$(grep -c ' TABLE ' "$TMP/indice.txt" || true)
aws s3 cp --only-show-errors "$TMP/$ARCHIVO" "$CUBO/bot/$ARCHIVO"
echo "$(date -u +%FT%TZ) copia subida: $ARCHIVO ($(stat -c %s "$TMP/$ARCHIVO") bytes, $TABLAS tablas)"
mkdir -p .estado && date +%s > .estado/respaldo-bot.ok

# Retención: el nombre lleva la fecha en UTC, así que comparar texto basta.
CORTE="conversacion-$(date -u -d "-$RETENCION_DIAS days" +%Y%m%dT%H%M%SZ).dump"
aws s3 ls "$CUBO/bot/" | awk '{print $4}' | grep '^conversacion-.*\.dump$' | while read -r nombre; do
  if [[ "$nombre" < "$CORTE" ]]; then aws s3 rm --only-show-errors "$CUBO/bot/$nombre" && echo "borrada por retención: $nombre"; fi
done
