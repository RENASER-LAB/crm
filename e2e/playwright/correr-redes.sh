#!/usr/bin/env bash
# Corre el recorrido local COMPLETO de redes (spec 014): CRM + bot + portero + consola, todo en local, Meta falso.
#
#   flock <candado-de-bases-y-puertos> e2e/playwright/correr-redes.sh <carpeta-de-salida>
#
# Necesita el JAR del CRM (./mvnw -DskipTests package), las llaves de desarrollo (.keys/dev-ed25519.json), las
# bases de ensayo 15434 y 15435 encendidas y `npm ci` en crm-ui y en e2e/playwright. Nunca usa 5433, 5434, 8080
# ni 4200. Deja capturas, registros de cada proceso e informe en la carpeta de salida.
set -euo pipefail
RAIZ=$(cd "$(dirname "$0")/../.." && pwd)
SALIDA=$(mkdir -p "${1:?uso: $0 <carpeta-de-salida>}" && cd "$1" && pwd)
JAR="${JAR:-$RAIZ/target/renaser-crm-0.0.1-SNAPSHOT.jar}"
LLAVES="${LLAVES:-$RAIZ/.keys/dev-ed25519.json}"
mkdir -p "$SALIDA/capturas" "$SALIDA/registros"
rm -f "$SALIDA/pila.env"

"$RAIZ/conversation-service/.venv/bin/python" "$RAIZ/e2e/playwright/pila-redes.py" \
  --jar "$JAR" --llaves "$LLAVES" --salida "$SALIDA/pila.env" --registros "$SALIDA/registros" \
  > "$SALIDA/registros/pila.log" 2>&1 &
PILA=$!
trap 'kill "$PILA" 2>/dev/null || true; wait "$PILA" 2>/dev/null || true' EXIT

for _ in $(seq 1 600); do
  [ -f "$SALIDA/pila.env" ] && break
  kill -0 "$PILA" 2>/dev/null || { echo "la pila no arrancó:"; tail -40 "$SALIDA/registros/pila.log"; exit 1; }
  sleep 1
done
[ -f "$SALIDA/pila.env" ] || { echo "la pila tardó demasiado"; exit 1; }

set -a
. "$SALIDA/pila.env"
set +a
cd "$RAIZ/e2e/playwright"
E2E_CAPTURAS="$SALIDA/capturas" E2E_NAVEGADOR="${E2E_NAVEGADOR:-}" npx playwright test ${E2E_SPECS:-tests/redes-recorrido-local.spec.ts} "${@:2}"
