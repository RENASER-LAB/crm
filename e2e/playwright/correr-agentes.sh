#!/usr/bin/env bash
# E2E de los reportes con IA (spec 028) de punta a punta: consola (Playwright) -> CRM (JAR, perfil dev) -> agent-service
# real por HTTP (POST /agent/analisis-proyecto) con el proveedor falso (AGENTES_AUTH=falso: determinista, sin red, no
# gasta la suscripción ni la clave). Reutiliza la pila de correr-grupos.sh y solo le suma el agent-service.
#
#   flock <candado-de-bases-y-puertos> e2e/playwright/correr-agentes.sh <carpeta-de-salida>
#
# Mismos requisitos que correr-grupos.sh, más `uv sync` en agent-service. Nunca usa 5433, 5434, 8080 ni 4200.
set -euo pipefail
RAIZ=$(cd "$(dirname "$0")/../.." && pwd)
SALIDA=$(mkdir -p "${1:?uso: $0 <carpeta-de-salida>}" && cd "$1" && pwd)
P_AGENTE="${P_AGENTE:-18230}"
mkdir -p "$SALIDA/registros"

(cd "$RAIZ/agent-service" && AGENTES_AUTH=falso exec uv run uvicorn app:app --host 127.0.0.1 --port "$P_AGENTE" \
  > "$SALIDA/registros/agente.log" 2>&1) &
AGENTE=$!
trap 'kill "$AGENTE" 2>/dev/null || true; wait "$AGENTE" 2>/dev/null || true' EXIT
for _ in $(seq 1 60); do
  curl -sf "http://127.0.0.1:$P_AGENTE/health" > /dev/null && break
  kill -0 "$AGENTE" 2>/dev/null || { echo "el agent-service no arrancó:"; tail -40 "$SALIDA/registros/agente.log"; exit 1; }
  sleep 1
done
curl -sf "http://127.0.0.1:$P_AGENTE/health" > /dev/null || { echo "el agent-service tardó demasiado"; exit 1; }

# El CRM habla con ese agent-service por HTTP y procesa las tareas de IA.
export E2E_AGENTE_MODO=http
export E2E_CRM_EXTRA="--renaser.agente.base-url=http://127.0.0.1:$P_AGENTE --renaser.agentes.habilitado=true --renaser.agentes.intervalo=2s ${E2E_CRM_EXTRA:-}"
E2E_SPECS="${E2E_SPECS:-tests/agentes-reportes.spec.ts}" "$RAIZ/e2e/playwright/correr-grupos.sh" "$SALIDA" "${@:2}"
