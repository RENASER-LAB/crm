#!/usr/bin/env bash
# Se ejecuta EN LA INSTANCIA (lo manda deploy/activar-gestion-eventos.sh por SSM).
#
# Activa /eventos y /api/admin/eventos en este orden, que es lo que importa:
#   1. primero Caddy las pone detras de la clave del panel;
#   2. solo despues se enciende RENASER_GESTION_EVENTOS en la app;
#   3. se comprueba desde fuera que sin clave responde 401. Si respondiera 200 (abierta a
#      Internet), se apaga otra vez y termina con error.
# Idempotente: repetirlo no duplica nada.
set -euo pipefail
cd /home/ec2-user/renaser
DOMINIO="${DOMINIO_PUBLICO:-https://crm.23-21-173-90.sslip.io}"
# Sin `ls`: con set -e y pipefail, un nombre que no existe corta el script (ls sale con 2).
COMPOSE=""
for nombre in compose.yaml docker-compose.yml docker-compose.yaml; do
  if [ -f "$nombre" ]; then COMPOSE="$nombre"; break; fi
done
[ -n "$COMPOSE" ] || { echo "No encuentro el compose en $(pwd)"; exit 1; }

sello=$(date +%Y%m%d-%H%M%S)
cp Caddyfile "Caddyfile.antes-gestion-$sello"
cp "$COMPOSE" "$COMPOSE.antes-gestion-$sello"

# 1. Caddy -------------------------------------------------------------------------------
if ! grep -q '/api/admin\*' Caddyfile; then
  sed -i -E 's#^([[:space:]]*@interno path .*)$#\1 /eventos* /api/admin*#' Caddyfile
fi
grep -q '/api/admin\*' Caddyfile || { echo "No encontre la linea '@interno path' en el Caddyfile"; exit 1; }
# --force-recreate y no restart: el Caddyfile va montado como archivo, y sed -i lo reemplaza
# por uno nuevo; un restart seguiria viendo el viejo.
docker compose up -d --force-recreate caddy
echo "1/3 Caddy protege /eventos* y /api/admin*"

# 2. Interruptor en la app ----------------------------------------------------------------
if ! grep -q 'RENASER_GESTION_EVENTOS' "$COMPOSE"; then
  python3 - "$COMPOSE" <<'PY'
import sys
ruta = sys.argv[1]
lineas = open(ruta).read().split("\n")
for i, linea in enumerate(lineas):
    if "RENASER_AGENTE_MODO:" in linea:
        sangria = linea[: len(linea) - len(linea.lstrip())]
        lineas.insert(i + 1, sangria + 'RENASER_GESTION_EVENTOS: "true"')
        break
else:
    sys.exit("No encontre RENASER_AGENTE_MODO en el compose: agrega la linea a mano en el servicio app")
open(ruta, "w").write("\n".join(lineas))
PY
fi
docker compose up -d app
echo "2/3 RENASER_GESTION_EVENTOS encendido; esperando a la app..."

# 3. Verificacion desde fuera -------------------------------------------------------------
for _ in $(seq 1 40); do
  curl -fsS -o /dev/null --max-time 5 "$DOMINIO/actuator/health/liveness" && break
  sleep 5
done
codigo=$(curl -s -o /dev/null -w '%{http_code}' --max-time 10 "$DOMINIO/api/admin/eventos")
echo "3/3 sin clave, /api/admin/eventos -> $codigo"
case "$codigo" in
  401)
    echo "GESTION DE EVENTOS ACTIVA Y PROTEGIDA · entra a $DOMINIO/eventos con la clave del panel"
    ;;
  200)
    echo "ABIERTA SIN CLAVE: se vuelve a apagar"
    cp "$COMPOSE.antes-gestion-$sello" "$COMPOSE"
    docker compose up -d app
    exit 1
    ;;
  *)
    echo "Respuesta inesperada ($codigo). Revisa: docker compose logs --tail 50 app caddy"
    exit 1
    ;;
esac
