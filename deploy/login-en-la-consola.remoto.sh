#!/usr/bin/env bash
# Se ejecuta EN LA INSTANCIA (deploy/login-en-la-consola.sh). Una sola vez.
#
# Saca las PANTALLAS del basic_auth de Caddy y deja solo /api: la clave ya la pide la
# pantalla /login de la consola. Comprueba desde fuera que los DATOS siguen pidiendo clave;
# si alguno respondiera 200 sin clave, restaura el Caddyfile y termina con error.
# Idempotente.
set -euo pipefail
cd /home/ec2-user/renaser
DOMINIO="${DOMINIO_PUBLICO:-https://crm.23-21-173-90.sslip.io}"

respaldo="Caddyfile.antes-login-$(date +%Y%m%d-%H%M%S)"
cp Caddyfile "$respaldo"
# Solo las pantallas: ' /asistentes*' con espacio delante no toca '/api/asistentes*'.
sed -i -E '/@interno path/{s# /asistentes\*##; s# /metricas\*##; s# /conversaciones\*##; s# /eventos\*##}' Caddyfile
grep -n "@interno path" Caddyfile
docker compose up -d --force-recreate caddy
sleep 5

fallo=0
for ruta in /api/admin/eventos "/api/asistentes?size=1" /api/conversaciones; do
  codigo=$(curl -s -o /dev/null -w '%{http_code}' --max-time 10 "$DOMINIO$ruta")
  echo "sin clave $ruta -> $codigo"
  [ "$codigo" = "401" ] || fallo=1
done
pantalla=$(curl -s -o /dev/null -w '%{http_code}' --max-time 10 "$DOMINIO/eventos")
echo "pantalla /eventos -> $pantalla (sin ventana de clave del navegador)"

if [ "$fallo" = "1" ]; then
  echo "ALGUN DATO QUEDO SIN CLAVE: se restaura el Caddyfile anterior"
  cp "$respaldo" Caddyfile
  docker compose up -d --force-recreate caddy
  exit 1
fi
echo "LOGIN ACTIVO · los datos siguen protegidos; entra en $DOMINIO/login"
