#!/usr/bin/env bash
# Reconstruye la imagen, la lleva a la instancia y comprueba que lo desplegado
# es de verdad lo nuevo.
#
# Se hace en un comando a propósito: la secuencia a mano tiene cuatro pasos y el
# fallo silencioso —olvidar reconstruir y creer que redesplegaste— ya ocurrió una
# vez, con las landings mandando a un evento que no existía.
#
#   ./deploy/redesplegar.sh
#   HOST=1.2.3.4 CLAVE=~/.ssh/otra.pem ./deploy/redesplegar.sh
set -euo pipefail

HOST="${HOST:-23.21.173.90}"
CLAVE="${CLAVE:-$HOME/.ssh/renaser-crm.pem}"
DOMINIO="${DOMINIO:-https://crm.23-21-173-90.sslip.io}"
RAIZ="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$RAIZ"

paso() { printf '\n\033[1m── %s\033[0m\n' "$1"; }
bien() { printf '  ✓ %s\n' "$1"; }
mal()  { printf '  ✗ %s\n' "$1"; FALLOS=$((FALLOS+1)); }
FALLOS=0

paso "1/5  Pruebas antes de construir"
npm --prefix crm-ui test --silent >/dev/null 2>&1 && bien "crm-ui" || { mal "crm-ui falla: no se despliega"; exit 1; }

paso "2/5  Construir la imagen"
# Las landings se regeneran dentro del Dockerfile, así que el HTML que acabe
# servido sale de "Landing page/" y de su config, no de lo que haya en publicar/.
docker build -t renaser-crm:local . >/dev/null
ARQ=$(docker image inspect renaser-crm:local --format '{{.Architecture}}')
[ "$ARQ" = "amd64" ] && bien "imagen amd64" || { mal "imagen $ARQ: la instancia es x86, no arrancaría"; exit 1; }

paso "3/5  Llevarla a la instancia"
docker save renaser-crm:local | gzip | ssh -i "$CLAVE" "ec2-user@$HOST" 'gunzip | docker load' >/dev/null
bien "imagen cargada"

paso "4/5  Reiniciar la aplicación"
ssh -i "$CLAVE" "ec2-user@$HOST" 'cd ~/renaser && docker compose up -d app' >/dev/null 2>&1
printf '  esperando a que responda'
for _ in $(seq 1 30); do
  if curl -fsS --max-time 5 "$DOMINIO/actuator/health/liveness" >/dev/null 2>&1; then printf '\n'; bien "aplicación arriba"; break; fi
  printf '.'; sleep 5
done

paso "5/5  Comprobar que lo servido es lo nuevo"
HTML=$(curl -fsS --max-time 30 "$DOMINIO/inscribirse/renaser-week-verde-incongruencia-v2.html")

# El fallo que ya ocurrió: la imagen vieja mandaba a un evento inexistente.
printf '%s' "$HTML" | grep -q '"eventoSlug":"renaser-week"' \
  && mal 'la landing sigue mandando a "renaser-week": NO se redesplegó' \
  || bien 'sin referencias a "renaser-week"'

SLUGS=$(printf '%s' "$HTML" | grep -o '"eventoSlug":"[^"]*"' | sort -u | wc -l)
[ "$SLUGS" -eq 4 ] && bien "$SLUGS eventos por día en la landing" || mal "$SLUGS slugs, se esperaban 4"

# Cada slug de la landing tiene que existir en la base, o el registro da 404.
EVENTOS=$(curl -fsS --max-time 15 "$DOMINIO/api/eventos")
for s in $(printf '%s' "$HTML" | grep -o '"eventoSlug":"[^"]*"' | cut -d'"' -f4 | sort -u); do
  printf '%s' "$EVENTOS" | grep -q "\"$s\"" && bien "evento $s existe" || mal "evento $s NO existe: el registro daría 404"
done

for r in /escaner /entrada /api/eventos; do
  C=$(curl -s -o /dev/null -w '%{http_code}' --max-time 15 "$DOMINIO$r")
  [ "$C" = "200" ] && bien "$r responde 200" || mal "$r responde $C"
done

printf '\n'
[ "$FALLOS" -eq 0 ] && { printf '  Redespliegue correcto.\n\n'; exit 0; } \
                    || { printf '  %s problema(s). Revisa antes de dar por bueno.\n\n' "$FALLOS"; exit 1; }
