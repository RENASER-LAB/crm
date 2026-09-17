#!/usr/bin/env bash
# Crea la plantilla entrada_evento, que es la unica con cabecera de imagen.
#
# Meta exige una imagen de MUESTRA subida antes de crear la plantilla, y la
# referencia por un identificador opaco ("handle"). Son tres pasos encadenados:
# abrir sesion de subida, mandar los bytes, y crear la plantilla con ese handle.
#
# La imagen es solo para que el revisor de Meta vea el formato. En produccion,
# cada mensaje lleva el QR real de esa persona, que sube
# CloudApiWhatsAppGateway.sendTemplateConImagen() en cada envio.
#
#   Uso:  bash meta/plantillas/crear-entrada-evento.sh [ruta-del-png]
#   Por defecto: muestra-qr.png en la raiz del repositorio.

set -euo pipefail

IMAGEN="${1:-muestra-qr.png}"
PLANTILLA="meta/plantillas/entrada_evento.json"
API="https://graph.facebook.com/v23.0"

[ -f "$IMAGEN" ]    || { echo "No encuentro la imagen: $IMAGEN"; exit 1; }
[ -f "$PLANTILLA" ] || { echo "No encuentro $PLANTILLA (¿estás en la raíz del repo?)"; exit 1; }

set -a; . ./.env; set +a

for v in META_APP_ID WHATSAPP_TOKEN WHATSAPP_BUSINESS_ACCOUNT_ID; do
  [ -n "${!v:-}" ] || { echo "Falta $v en el .env"; exit 1; }
done

# El campo que interesa se saca con python y no con sed: si la respuesta es un
# error en vez de lo esperado, se ve entera en pantalla en lugar de continuar
# con una cadena vacia.
campo() {
  python -c "
import sys, json
clave = sys.argv[1]
crudo = sys.stdin.read()
try:
    datos = json.loads(crudo)
except Exception:
    sys.exit('Respuesta que no es JSON:\n' + crudo)
if clave not in datos:
    sys.exit('Meta no devolvio \"%s\". Respuesta completa:\n%s' % (clave, crudo))
print(datos[clave])
" "$1"
}

TAM=$(stat -c%s "$IMAGEN")
echo "Imagen: $IMAGEN ($TAM bytes)"

echo "1/3 · abriendo sesión de subida…"
SESION=$(curl -s -X POST "$API/$META_APP_ID/uploads?file_length=$TAM&file_type=image/png" \
  -H "Authorization: Bearer $WHATSAPP_TOKEN" | campo id)
echo "     $SESION"

# Ojo: aqui la cabecera es "OAuth" y no "Bearer". Es de las pocas llamadas de
# Graph que lo pide asi, y con Bearer responde 401 sin explicar por que.
echo "2/3 · subiendo los bytes…"
HANDLE=$(curl -s -X POST "$API/$SESION" \
  -H "Authorization: OAuth $WHATSAPP_TOKEN" \
  -H "file_offset: 0" \
  --data-binary "@$IMAGEN" | campo h)
echo "     handle obtenido"

echo "3/3 · creando la plantilla…"
CUERPO=$(python -c "
import json, sys
d = json.load(open(sys.argv[1], encoding='utf-8'))
for c in d['components']:
    if c.get('type') == 'HEADER':
        c['example']['header_handle'] = [sys.argv[2]]
print(json.dumps(d, ensure_ascii=False))
" "$PLANTILLA" "$HANDLE")

curl -s -X POST "$API/$WHATSAPP_BUSINESS_ACCOUNT_ID/message_templates" \
  -H "Authorization: Bearer $WHATSAPP_TOKEN" \
  -H "Content-Type: application/json" \
  -d "$CUERPO"
echo
