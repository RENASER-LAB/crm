#!/usr/bin/env bash
# Despliegue del bot, el portero y los archivos de Caddy/compose desde el flujo de GitHub (specs/014, fase 0).
# Corre EN LA INSTANCIA como ec2-user. El flujo (.github/workflows/desplegar.yml) lo manda por SSM con las variables
# de abajo antepuestas; nadie lo copia ni lo ejecuta a mano. Es idempotente: repetirlo no rompe nada.
#
#   ACCION=archivos   copia a la instancia los archivos de `main` (compose, Caddy, scripts de operación), valida,
#                     RECREA Caddy y comprueba que la consola y la gestión de eventos sigan pidiendo clave.
#                     Si algo falla, devuelve los archivos anteriores, recrea Caddy otra vez y sale con error.
#   ACCION=revertir   vuelve a los archivos del último respaldo (lo pide el flujo si desde fuera la clave no está).
#   ACCION=bot        imagen nueva del bot (API y worker; migra el esquema). Si no queda sano, vuelve a la anterior.
#   ACCION=portero    arranca/actualiza el portero. Si no queda sano lo avisa y lo deja parado; no toca a WhatsApp.
#   ACCION=limpiar    borra las imágenes de Docker sin uso de más de un día (siguen en ECR).
#
# Variables: ACCION, REGION, IMAGEN_REMOTA (bot y portero), ARCHIVOS_B64 (tar.gz en base64, solo `archivos`).
#
# Por qué se RECREA Caddy: crm.caddy va montado como archivo. `sed -i` cambia el inodo, el contenedor sigue viendo
# el archivo viejo y `caddy reload` no lo lee (incidente del 15/10: producción sin /api/bandeja protegida).
set -euo pipefail
: "${ACCION:?ACCION=archivos|bot|portero}"
DIR="${DIR:-/home/ec2-user/renaser}"
cd "$DIR"
# Sin poder leer el .env, env_get da vacío y env_set lo reescribiría solo con lo nuevo (20 oct: quedó de root y el
# despliegue lo dejó en 7 variables, sin DOMINIO; Caddy sin sitio). Mejor parar.
[ -r .env ] && [ -w .env ] && grep -q '^DOMINIO=' .env || { echo "!! .env ilegible o sin DOMINIO ($(stat -c '%U %a' .env 2>&1)): no se toca nada"; exit 1; }
SELLO=$(date +%Y%m%d-%H%M%S)
RESPALDO="respaldos-despliegue/$SELLO"

env_get() { grep -E "^$1=" .env | tail -1 | cut -d= -f2- | sed -E "s/^'(.*)'$/\1/; s/^\"(.*)\"$/\1/" || true; }
env_set() {
  local clave=$1 valor=$2
  case "$valor" in *"'"*) echo "valor con comilla simple para $clave: no se escribe" >&2; exit 1 ;; esac
  { grep -vE "^$clave=" .env || true; printf "%s='%s'\n" "$clave" "$valor"; } > .env.nuevo
  chmod 600 .env.nuevo && mv .env.nuevo .env
}
env_falta() { [ -z "$(env_get "$1")" ]; }
DOMINIO=$(env_get DOMINIO)
H=${PUERTO_HTTPS:-443}
CA=${CURL_CA:+--cacert $CURL_CA}

# Archivos que traen los despliegues. Si alguno falta en el paquete se avisa y no se toca el resto.
ARCHIVOS=(compose.yaml Caddyfile crm.caddy Caddyfile.chatbot conversation-db-init.sql
          respaldo-bot.sh alertas.sh instalar-tareas.sh)

codigo() {  # codigo <ruta> → código HTTP por el Caddy de ESTA máquina
  # shellcheck disable=SC2086
  curl -s $CA -o /dev/null -w '%{http_code}' --max-time 10 --resolve "$DOMINIO:$H:127.0.0.1" "https://$DOMINIO:$H$1" || true
}

esperar_sano() {
  local servicio=$1 intentos=${2:-60}
  for _ in $(seq 1 "$intentos"); do
    [ "$(docker compose ps --format '{{.Health}}' "$servicio" 2>/dev/null)" = healthy ] && return 0
    sleep 5
  done
  return 1
}

caddy_protegido() {
  # 401 = Caddy pide la clave ANTES de llegar al CRM. Con el CRM caído seguiría siendo 401, que es lo que se mide.
  local ruta c ok=1
  for ruta in /api/bandeja/estado /api/admin/eventos /api/asistentes; do
    c=000
    for _ in $(seq 1 15); do c=$(codigo "$ruta"); [ "$c" != 000 ] && break; sleep 2; done
    if [ "$c" = 401 ]; then echo "   $ruta sin clave → 401 (protegida)"; else echo "!! $ruta sin clave → $c (se esperaba 401)"; ok=0; fi
  done
  # /interno/* del portero no existe desde fuera.
  c=$(codigo /interno/v1/envios); [ "$c" = 404 ] && echo "   /interno/v1/envios → 404 (cerrada)" || { echo "!! /interno/v1/envios → $c (se esperaba 404)"; ok=0; }
  [ "$ok" = 1 ]
}

recrear_caddy() { docker compose up -d --force-recreate --no-deps caddy >/dev/null; }

# Secretos internos de las automatizaciones de redes: se generan una sola vez, aquí, y nunca viajan por el repo ni el
# flujo. La clave de tránsito y la de cifrado son 32 bytes en base64 (el CRM y el portero las leen así; hex no sirve).
base64_de_32() { [ "$(printf %s "$1" | base64 -d 2>/dev/null | wc -c)" = 32 ]; }
# Firma de los enlaces con que Meta descarga los archivos de la bienvenida (spec 019). Si ya existe NO se toca: los
# envíos pendientes llevan enlaces firmados con ella; cambiarla los deja en 404 y choca con la idempotencia del bot.
# Con `set -e`, una función cuya última orden es `env_falta X && …` devuelve 1 cuando X ya existe y corta el
# despliegue sin decir nada (27 oct: «Aplicar compose y Caddy» falló en silencio desde el segundo despliegue).
secretos_crm() {
  env_falta RENASER_ARCHIVOS_SECRETO && env_set RENASER_ARCHIVOS_SECRETO "$(openssl rand -hex 32)"
  # Cifra el código de aprobación de Yape mientras espera su turno (specs/022-023). El bot en producción no arranca
  # sin ella. Si ya existe NO se toca: un código en espera cifrado con la anterior no se podría leer.
  env_falta CONVERSATION_PAGOS_YAPE_CLAVE && env_set CONVERSATION_PAGOS_YAPE_CLAVE "$(openssl rand -base64 32)"
  # Cifra el token de Meta de cada número conectado con el registro integrado (spec 025). Si ya existe NO se toca:
  # con otra clave los tokens guardados no se pueden leer y hay que volver a conectar cada número.
  env_falta CONVERSATION_CLAVE_TOKENS && env_set CONVERSATION_CLAVE_TOKENS "$(openssl rand -base64 32)"
  return 0
}

# El CRM habla con el generador de landings («Preparar con IA») solo donde el generador corre: con `landings` en
# COMPOSE_PROFILES y sin RENASER_LANDINGS_MODO puesto. Un valor ya puesto (p. ej. `apagado`) no se pisa. Sin el
# perfil no se escribe nada: el CRM queda apagado y el borrador lo dice en llano (6 nov: modo=apagado url=null con
# el generador sano, porque el compose no le pasaba ninguna RENASER_LANDINGS_*).
generador_landings() {
  case ",$(env_get COMPOSE_PROFILES)," in
    *,landings,*) env_falta RENASER_LANDINGS_MODO && env_set RENASER_LANDINGS_MODO http ;;
  esac
  return 0
}

secretos_redes() {
  env_falta PORTERO_SERVICIO_TOKEN && env_set PORTERO_SERVICIO_TOKEN "$(openssl rand -hex 32)"
  env_falta PORTERO_BOT_TOKEN && env_set PORTERO_BOT_TOKEN "$(openssl rand -hex 32)"
  env_falta META_WEBHOOK_VERIFY_TOKEN && env_set META_WEBHOOK_VERIFY_TOKEN "$(openssl rand -hex 16)"
  if env_falta REDES_CLAVE_TRANSITO || ! base64_de_32 "$(env_get REDES_CLAVE_TRANSITO)"; then
    env_set REDES_CLAVE_TRANSITO "$(openssl rand -base64 32)"
  fi
  # Esta guarda las credenciales en reposo: si ya existe NO se toca (cambiarla obliga a reconectar las cuentas).
  env_falta RENASER_REDES_AUTOMATIZACION_CLAVE_CIFRADO && env_set RENASER_REDES_AUTOMATIZACION_CLAVE_CIFRADO "$(openssl rand -base64 32)"
  # Producción habla con Meta de verdad; el dueño solo agrega RENASER_REDES_META_TOKEN y la clave de la app (META_APP_SECRET_IG/FB).
  env_falta RENASER_REDES_AUTOMATIZACION_MODO && env_set RENASER_REDES_AUTOMATIZACION_MODO meta
  # Cubo de respaldos (no es un secreto): solo si no hay uno puesto; nunca se pisa un valor existente.
  env_falta CUBO_RESPALDO && env_set CUBO_RESPALDO "s3://s3-crm-renaser/respaldos"
  # Las landings de las campañas van a S3 (el rol de la instancia ya puede en campanas/*). Sin esto quedaba
  # `disco` y el contenedor (usuario sin permiso en /app) no podía guardarlas: «El almacén de archivos no respondió».
  env_falta RENASER_CAMPANAS_ALMACEN && env_set RENASER_CAMPANAS_ALMACEN s3
  env_falta RENASER_CAMPANAS_S3_BUCKET && env_set RENASER_CAMPANAS_S3_BUCKET s3-crm-renaser
  # El número de WhatsApp no se genera: lo pone el dueño o sale del de las campañas.
  if env_falta CONVERSATION_WHATSAPP_NUMERO && ! env_falta RENASER_CAMPANAS_WHATSAPP_NUMERO; then
    env_set CONVERSATION_WHATSAPP_NUMERO "$(env_get RENASER_CAMPANAS_WHATSAPP_NUMERO)"
  fi
  return 0
}

# La credencial con la que el bot lee el catálogo del CRM ve TODOS los eventos ("eventos":"*", specs/011):
# así un evento recién publicado le llega solo, sin ningún comando. Una instancia encendida con un CRM anterior
# a V37 quedó con una lista fija de los eventos de ese día, y los nuevos nunca llegaban al bot (20 oct: «no
# tenemos inscripción abierta» con dos eventos publicados). Solo cambia el campo «eventos»; lo demás queda igual.
credencial_bot_todos_los_eventos() {
  env_falta RENASER_CONVERSACION_INTEGRACION_CREDENCIALES && return 0
  local nuevo
  nuevo=$(env_get RENASER_CONVERSACION_INTEGRACION_CREDENCIALES | python3 -c '
import json, sys
creds = json.load(sys.stdin)
if all(c.get("eventos") == "*" for c in creds):
    sys.exit(0)
for c in creds:
    c["eventos"] = "*"
print(json.dumps(creds, separators=(",", ":")))') || { echo "!! la credencial del bot no es JSON válido: no se toca"; return 0; }
  [ -z "$nuevo" ] && return 0
  echo "-- credencial del bot: de una lista fija de eventos a todos (\"*\")"
  env_set RENASER_CONVERSACION_INTEGRACION_CREDENCIALES "$nuevo"
}

restaurar_archivos() {
  echo "-- devolviendo los archivos anteriores ($RESPALDO)"
  for f in "${ARCHIVOS[@]}"; do [ -f "$RESPALDO/$f" ] && cp -p "$RESPALDO/$f" "$f" || true; done
  recrear_caddy || true
}

archivos() {
  : "${ARCHIVOS_B64:?falta ARCHIVOS_B64}"
  # Antes de actualizar el CRM: necesita la clave de cifrado de las redes en el .env.
  secretos_redes
  secretos_crm
  generador_landings
  credencial_bot_todos_los_eventos
  local tmp; tmp=$(mktemp -d); trap 'rm -rf "$tmp"' RETURN
  printf '%s' "$ARCHIVOS_B64" | base64 -d | tar -xz -C "$tmp"
  for f in compose.yaml Caddyfile crm.caddy Caddyfile.chatbot; do
    [ -s "$tmp/$f" ] || { echo "!! el paquete no trae $f: no se toca nada"; exit 1; }
  done

  mkdir -p "$RESPALDO"
  for f in "${ARCHIVOS[@]}"; do [ -f "$f" ] && cp -p "$f" "$RESPALDO/$f" || true; done
  # No se acumulan respaldos para siempre: quedan los 10 últimos.
  ls -1dt respaldos-despliegue/*/ 2>/dev/null | tail -n +11 | xargs -r rm -rf

  if cmp -s "$tmp/crm.caddy" crm.caddy && cmp -s "$tmp/Caddyfile.chatbot" Caddyfile.chatbot \
     && cmp -s "$tmp/Caddyfile" Caddyfile && cmp -s "$tmp/compose.yaml" compose.yaml; then
    echo "-- compose y Caddy ya son los de main"
    # Aun así se comprueba: si la instancia lleva un Caddy con el archivo viejo montado, aquí se ve.
    caddy_protegido || { recrear_caddy; sleep 3; caddy_protegido; }
    return 0
  fi

  echo "-- copiando archivos de main"
  for f in "${ARCHIVOS[@]}"; do
    [ -s "$tmp/$f" ] || continue
    cp "$tmp/$f" "$f.nuevo" && mv "$f.nuevo" "$f"
  done
  chmod 755 respaldo-bot.sh alertas.sh instalar-tareas.sh 2>/dev/null || true

  echo "-- validando compose y Caddy antes de tocar nada en marcha"
  if ! docker compose config -q 2>/dev/null; then
    echo "!! docker compose config falla con los archivos nuevos"; restaurar_archivos; exit 1
  fi
  if ! docker compose run --rm --no-deps -T --entrypoint caddy caddy validate \
        --config /etc/caddy/Caddyfile --adapter caddyfile >/dev/null 2>&1; then
    echo "!! Caddy no valida con los archivos nuevos"; restaurar_archivos; exit 1
  fi

  echo "-- recreando Caddy (el archivo va montado: recargar no basta; ~5 s sin atender)"
  recrear_caddy
  sleep 3
  echo "-- comprobando que la clave sigue puesta"
  if ! caddy_protegido; then
    restaurar_archivos
    sleep 3
    echo "-- tras la vuelta atrás:"; caddy_protegido || echo "!! LA VERSIÓN ANTERIOR TAMPOCO LA PROTEGE: intervención manual"
    exit 1
  fi
  echo "ARCHIVOS OK · $(date -u +%FT%TZ)"
  # Tareas programadas (alertas y respaldo a S3): idempotente.
  [ -x instalar-tareas.sh ] && ./instalar-tareas.sh || true
}

# Cada despliegue baja imágenes nuevas (landings pesa 2,7 GB) y las viejas se quedaban: el 20 oct el disco llegó al
# 100 % y el bot no pudo bajar la suya. Se borran las que ningún contenedor usa y tienen más de un día (siguen en ECR).
limpiar() {
  local antes; antes=$(df -h / | awk 'NR==2{print $4}')
  docker image prune -af --filter until=24h >/dev/null 2>&1 || true
  echo "-- disco: $antes libres antes, $(df -h / | awk 'NR==2{print $4" libres ("$5")"}') ahora"
}

# Antes de bajar una imagen: con menos de 4 GB libres se limpia primero.
hacer_sitio() {
  [ "$(df -Pk / | awk 'NR==2{print $4}')" -ge $((4 * 1024 * 1024)) ] && return 0
  limpiar
}

imagen() {
  [ -n "${IMAGEN_REMOTA:-}" ] || { echo "!! falta IMAGEN_REMOTA"; exit 1; }
  case ",$(env_get COMPOSE_PROFILES)," in
    *,chatbot,*) ;;
    *) echo "AVISO: el perfil chatbot no está en el .env de la instancia; el bot no se instaló aquí. No se hace nada."; exit 0 ;;
  esac
  ANTERIOR_ID=$(docker image inspect --format '{{.Id}}' renaser-conversation:local 2>/dev/null || true)
  hacer_sitio
  echo "-- imagen $IMAGEN_REMOTA"
  aws ecr get-login-password --region "${REGION:-us-east-1}" | docker login --username AWS --password-stdin "${IMAGEN_REMOTA%%/*}" >/dev/null
  docker pull -q "$IMAGEN_REMOTA" >/dev/null
  docker tag "$IMAGEN_REMOTA" renaser-conversation:local
}

bot() {
  imagen
  # Secretos internos nuevos (portero ↔ bot ↔ CRM): se generan aquí, nunca viajan por el repo ni por el flujo.
  secretos_redes
  echo "-- bot con la imagen nueva (migra el esquema del bot si hace falta; el CRM no se reinicia)"
  # El trabajador del agente con IA usa la misma imagen: si el compose lo tiene, se actualiza junto con el bot
  # (antes quedaba con la imagen vieja y los números con agente no recibían los arreglos; 30 dic 2026).
  local servicios="conversation-api conversation-worker"
  if docker compose config --services 2>/dev/null | grep -qx conversation-agente; then
    servicios="$servicios conversation-agente"
  fi
  docker compose up -d $servicios
  if ! esperar_sano conversation-api; then
    echo "!! conversation-api no quedó sana en 5 minutos"; docker compose logs --tail 40 conversation-api
    if [ -n "${ANTERIOR_ID:-}" ]; then
      echo "-- volviendo a la imagen anterior del bot"
      docker tag "$ANTERIOR_ID" renaser-conversation:local
      docker compose up -d $servicios
    fi
    exit 1
  fi
  echo "BOT OK · $IMAGEN_REMOTA"
}

portero() {
  imagen
  if ! docker compose config --services | grep -qx portero; then
    echo "AVISO: el compose de la instancia aún no tiene el servicio portero; corre primero la acción archivos"; exit 1
  fi
  echo "-- portero (misma imagen, otro proceso; WhatsApp no se toca)"
  docker compose up -d portero
  if ! esperar_sano portero 36; then
    echo "!! el portero no quedó sano en 3 minutos; se deja parado (WhatsApp sigue)"
    docker compose logs --tail 40 portero || true
    docker compose stop portero >/dev/null || true
    exit 1
  fi
  echo "PORTERO OK · $IMAGEN_REMOTA"
}

revertir() {
  # Último respaldo de archivos hecho por `archivos` (lo pide el flujo si, mirando desde fuera, la clave no está).
  RESPALDO=$(ls -1dt respaldos-despliegue/*/ 2>/dev/null | head -1 | sed 's|/$||')
  [ -n "$RESPALDO" ] || { echo "!! no hay respaldo de archivos al que volver"; exit 1; }
  restaurar_archivos
  sleep 3
  caddy_protegido && echo "REVERTIDO a $RESPALDO" || { echo "!! tras revertir tampoco se protege: intervención manual"; exit 1; }
}

case "$ACCION" in
  revertir) revertir ;;
  archivos) archivos ;;
  bot) bot ;;
  portero) portero ;;
  limpiar) limpiar ;;
  *) echo "ACCION desconocida: $ACCION"; exit 1 ;;
esac
