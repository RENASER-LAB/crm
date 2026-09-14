#!/usr/bin/env bash
# demo-minutos — CP3. El ciclo completo en menos de diez minutos.
#
#   registro -> confirmacion -> recordatorios -> ubicacion -> QR -> encuesta
#
# Los offsets NO estan aqui: salen de vault/eventos/demo.md, igual que en produccion. Lo unico
# que fabrica el harness es un evento cuyo inicio esta a pocos minutos.
#
# Requiere la aplicacion levantada con el perfil `demo`:
#   ./mvnw spring-boot:run -Dspring-boot.run.profiles=demo
set -euo pipefail

BASE="${BASE:-http://localhost:8080}"
NOMBRE="${NOMBRE:-María}"
TELEFONO="${TELEFONO:-+51987654321}"
MINUTOS="${MINUTOS:-6}"
DURACION="${DURACION:-2}"

command -v jq >/dev/null 2>&1 || { echo "Falta jq. Instalalo o lee el JSON a mano."; exit 1; }

echo "== 1. Registro (equivale al POST /api/intake de P2)"
RESPUESTA=$(curl -sS -X POST "$BASE/dev/demo/registro" \
  -H 'Content-Type: application/json' \
  -d "{\"nombre\":\"$NOMBRE\",\"telefono\":\"$TELEFONO\",\"minutosHastaInicio\":$MINUTOS,\"duracionMin\":$DURACION}")

ASISTENTE=$(echo "$RESPUESTA" | jq -r .asistenteId)
echo "   asistenteId = $ASISTENTE"
echo "   -> en el log debe aparecer [FAKE WA] con confirmacion_registro"

echo
echo "== 2. Confirmacion (lo que hara P2 al recibir AsistenteConfirmo)"
curl -sS -X POST "$BASE/dev/demo/$ASISTENTE/confirmar" -o /dev/null -w '   HTTP %{http_code}\n'
echo "   -> programa recordatorios, ubicacion, QR y encuesta con los offsets del vault"

echo
echo "== 3. Agenda de esa persona"
curl -sS "$BASE/dev/demo/$ASISTENTE/agenda" | jq -r \
  '.[] | "   \(.plantilla)\toffset=\(.offsetMin)\tsendAt=\(.sendAt)\testado=\(.estado)\(if .tarde then "\tTARDE" else "" end)"'

cat <<FIN

== Ahora mira el log de la aplicacion.
   El worker despierta cada 3 s en el perfil demo y va sacando cada envio segun vence:

     [FAKE WA] -> +51******321 | confirmacion_registro | [...]
     [FAKE WA] -> +51******321 | recordatorio_evento   | [...]
     [FAKE WA] -> +51******321 | ubicacion_evento      | [...]
     [FAKE WA] -> +51******321 | qr_acceso             | [...]
     [FAKE WA] -> +51******321 | encuesta_post_evento  | [...]

== Para probar la cancelacion (el "No podre"):
   curl -X POST "$BASE/dev/demo/$ASISTENTE/estado/CANCELADO"
   curl -sS "$BASE/dev/demo/$ASISTENTE/agenda" | jq
   -> los PENDIENTE pasan a CANCELADO; lo ya enviado no se toca.

== Para ver el estado de la agenda en cualquier momento:
   curl -sS "$BASE/dev/demo/$ASISTENTE/agenda" | jq
FIN
