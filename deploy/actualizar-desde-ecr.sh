#!/usr/bin/env bash
# Se ejecuta EN LA INSTANCIA, lanzado por SSM desde el flujo de GitHub.
#
# Baja la imagen nueva de ECR, reinicia, comprueba que lo servido funciona y,
# si no, VUELVE A LA ANTERIOR. Sin esa vuelta atrás, un despliegue automático
# con cuatro personas empujando a main es una forma eficiente de tumbar la
# puerta en mitad de un evento.
#
#   ./actualizar-desde-ecr.sh <uri-de-la-imagen>
set -euo pipefail

NUEVA="${1:?falta la URI de la imagen}"
DOMINIO="${DOMINIO_PUBLICO:-https://crm.23-21-173-90.sslip.io}"
cd "$(dirname "$0")"

# La que está corriendo ahora mismo: es a donde se vuelve si algo falla.
ANTERIOR=$(docker compose ps -q app 2>/dev/null \
  | xargs -r docker inspect --format '{{.Config.Image}}' 2>/dev/null || true)
echo "actual:  ${ANTERIOR:-(ninguna)}"
echo "nueva:   $NUEVA"

REGION="${AWS_REGION:-us-east-1}"
REGISTRO="${NUEVA%%/*}"
aws ecr get-login-password --region "$REGION" | docker login --username AWS --password-stdin "$REGISTRO"
docker pull "$NUEVA"

arrancar() {
  IMAGEN="$1" docker compose up -d app
}

verificar() {
  for _ in $(seq 1 30); do
    curl -fsS --max-time 5 "$DOMINIO/actuator/health/liveness" >/dev/null 2>&1 && break
    sleep 5
  done
  curl -fsS --max-time 10 "$DOMINIO/actuator/health/liveness" >/dev/null || return 1

  # Las dos que de verdad rompen la campaña y no se ven desde fuera.
  local html
  html=$(curl -fsS --max-time 30 "$DOMINIO/inscribirse/renaser-week-verde-incongruencia-v2.html") || return 1
  printf '%s' "$html" | grep -q '"eventoSlug":"renaser-week"' && {
    echo "la landing manda a un evento inexistente"; return 1; }

  # /api/eventos solo lista los PUBLICADOS: cuando una semana termina y se despublica (RENASER
  # WEEK, 30/09), su landing deja de encontrarlos y esto tumbaba todo despliegue, incluida la
  # vuelta a la imagen anterior. Un evento que ya no se ofrece es un aviso, no una avería.
  local eventos; eventos=$(curl -fsS --max-time 15 "$DOMINIO/api/eventos") || return 1
  local slug
  for slug in $(printf '%s' "$html" | grep -o '"eventoSlug":"[^"]*"' | cut -d'"' -f4 | sort -u); do
    printf '%s' "$eventos" | grep -q "\"$slug\"" || echo "aviso: el evento $slug no está publicado"
  done

  # La puerta. Si esto cae, da igual todo lo demás.
  curl -fsS -o /dev/null --max-time 10 "$DOMINIO/escaner" || return 1
  curl -fsS -o /dev/null --max-time 10 "$DOMINIO/api/checkin/clave-publica" || return 1
}

arrancar "$NUEVA"
if verificar; then
  echo "DESPLIEGUE OK · $NUEVA"
  sed -i "s|^IMAGEN=.*|IMAGEN=$NUEVA|" .env 2>/dev/null || echo "IMAGEN=$NUEVA" >> .env
  exit 0
fi

echo "VERIFICACIÓN FALLIDA — volviendo a la anterior"
if [ -n "$ANTERIOR" ] && [ "$ANTERIOR" != "$NUEVA" ]; then
  arrancar "$ANTERIOR"
  verificar && echo "vuelta atrás correcta: $ANTERIOR" || echo "LA ANTERIOR TAMPOCO PASA — intervención manual"
else
  echo "no hay imagen anterior a la que volver"
fi
exit 1
