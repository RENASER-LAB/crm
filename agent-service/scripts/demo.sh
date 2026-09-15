#!/usr/bin/env bash
# Los tres mensajes de la demo (docs/12 §9) contra el servicio en marcha.
#   ./scripts/demo.sh            → localhost:8000
#   ./scripts/demo.sh http://host:puerto
set -euo pipefail
BASE="${1:-http://localhost:8000}"
CTX='{"asistente":{"id":"A1","nombre":"María"},"evento":{"id":"E1","slug":"demo","nombre":"Evento Demo","sede":"Sala de reuniones"},"dias":[{"id":"D1","fecha":"2026-09-16","inicio":"10:00","fin":"12:00"}],"inscripcion":{"estado":"CONFIRMADO","dias":["D1"]}}'

echo "== health =="; curl -s "$BASE/health"; echo; echo
for msg in "¿dónde es?" "¿y a qué hora?" "ya no voy a poder ir" "¿me recomiendas un restaurante por la zona?"; do
  printf '>> %s\n' "$msg"
  inicio=$(date +%s%N)
  curl -s "$BASE/agent/invoke" -H 'content-type: application/json' \
    -d "{\"thread_id\":\"evento-E1-asistente-A1\",\"mensaje\":\"$msg\",\"contexto\":$CTX}"
  echo "   ($(( ($(date +%s%N) - inicio) / 1000000 )) ms)"; echo
done
