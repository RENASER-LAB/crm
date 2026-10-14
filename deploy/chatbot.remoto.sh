#!/usr/bin/env bash
# El bot nuevo (specs/002) en la instancia del CRM. Corre EN LA INSTANCIA como ec2-user; lo lanza
# deploy/encender-chatbot.sh por SSM, que antepone ACCION, IMAGEN_REMOTA y REGION.
#
#   sombra   imagen + archivos + rol y esquema en la base + credenciales; el bot decide y NO envía.
#            Idempotente: repetirlo actualiza la imagen y la lista de eventos de la credencial.
#   nuevo    el bot nuevo contesta: el webhook de Meta pasa al bot (misma URL, lo cambia Caddy).
#   retorno  el webhook vuelve al CRM y el bot nuevo queda en SOMBRA. El CRM ya no tiene bot propio
#            (docs/limpieza-bot-antiguo.md): guarda los mensajes y una persona contesta desde la
#            consola; siguen CONFIRMO/NO_PODRE, los Flows, la baja y la agenda.
#   actualizar  solo la imagen del bot y la bandeja (el CRM no se reinicia).
#   liberar  LIBERAR=<últimos dígitos>: devuelve al bot las conversaciones de ese número que
#            quedaron «pendientes de una persona» (lo mismo que «Devolver» en la bandeja).
#   grupo    GRUPO=https://chat.whatsapp.com/…: el enlace al que invita la captación del bot.
#   estado   fases, salud, últimos envíos y mensajes, y avisos de los logs.
#
# Respaldos con sello de hora antes de tocar nada (compose.yaml, Caddyfile, .env). Detalle y vuelta
# atrás a mano: deploy/chatbot-una-base.md.
set -euo pipefail
: "${ACCION:?ACCION=sombra|nuevo|retorno|estado}"
DIR="${DIR:-/home/ec2-user/renaser}"
cd "$DIR"
SELLO=$(date +%Y%m%d-%H%M%S)

env_get() { grep -E "^$1=" .env | tail -1 | cut -d= -f2- | sed -E "s/^'(.*)'$/\1/; s/^\"(.*)\"$/\1/" || true; }
env_set() {
  # Reemplaza o agrega KEY='valor' sin tocar las demás líneas (comillas simples: compose no interpola).
  local clave=$1 valor=$2
  case "$valor" in *"'"*) echo "valor con comilla simple para $clave: no se escribe" >&2; exit 1 ;; esac
  { grep -vE "^$clave=" .env || true; printf "%s='%s'\n" "$clave" "$valor"; } > .env.nuevo
  chmod 600 .env.nuevo && mv .env.nuevo .env
}
env_falta() { [ -z "$(env_get "$1")" ]; }
DB_USER=$(env_get DB_USER)
DOMINIO=$(env_get DOMINIO)
sql() { docker compose exec -T db psql -X -q -U "$DB_USER" -d renaser -Atc "$1"; }
esperar_sano() {
  local servicio=$1
  for _ in $(seq 1 60); do
    [ "$(docker compose ps --format '{{.Health}}' "$servicio" 2>/dev/null)" = healthy ] && return 0
    sleep 5
  done
  echo "!! $servicio no quedó sano en 5 minutos"; docker compose logs --tail 40 "$servicio"; return 1
}
salud() {
  # Puertos del Caddy en esta máquina (443/8443; otros solo en la prueba local).
  local h=${PUERTO_HTTPS:-443} b=${PUERTO_BANDEJA:-8443} c=${CURL_CA:+--cacert $CURL_CA}
  echo "-- salud (por el Caddy de esta máquina)"
  printf '  CRM  /api/eventos   → %s\n' "$(curl -s $c -o /dev/null -w '%{http_code}' --resolve "$DOMINIO:$h:127.0.0.1" "https://$DOMINIO:$h/api/eventos")"
  printf '  bot  /health/ready  → %s\n' "$(curl -s $c -o /dev/null -w '%{http_code}' --resolve "$DOMINIO:$h:127.0.0.1" "https://$DOMINIO:$h/health/ready")"
  printf '  bandeja :8443       → %s\n' "$(curl -s $c -o /dev/null -w '%{http_code}' --resolve "$DOMINIO:$b:127.0.0.1" "https://$DOMINIO:$b/")"
  printf '  webhook de Meta     → %s\n' "$( [ -n "$(env_get WEBHOOK_AL_BOT)" ] && echo 'bot NUEVO' || echo 'CRM (sin respuesta automática)')"
  echo "-- fases"
  echo "  CRM: $(docker compose logs app 2>/dev/null | grep -oE 'conversacion.envios fase=[A-Z]+' | tail -1)"
  echo "  bot: $(sql "select string_agg(cuenta_externa || '=' || fase, ' ') from conversacion.cuenta_canal" 2>/dev/null)"
}
version_crm() { sql "select coalesce(max(version::int),0) from crm.flyway_schema_history where success"; }

copiar_bandeja() {
  # Dentro de la MISMA carpeta: Caddy la monta, y una carpeta reemplazada (rm + cp) le deja la
  # vieja, ya borrada, y la bandeja da 404 hasta reiniciarlo.
  mkdir -p bandeja && find bandeja -mindepth 1 -delete && cp -r "$1/." bandeja/
  if docker compose ps --status running --services 2>/dev/null | grep -qx caddy \
     && ! docker compose exec -T caddy test -f /srv/bandeja/index.html; then
    echo "   Caddy veía la carpeta anterior de la bandeja: se reinicia (unos segundos)"
    docker compose restart caddy >/dev/null
  fi
}

respaldar() {
  for f in compose.yaml Caddyfile .env; do [ -f "$f" ] && cp -p "$f" "$f.antes-chatbot-$SELLO"; done
  echo "-- respaldos: compose.yaml/Caddyfile/.env.antes-chatbot-$SELLO"
}

sombra() {
  local v; v=$(version_crm)
  if [ "$v" -lt 32 ]; then
    echo "!! La base del CRM está en V$v: el CRM desplegado aún no trae la integración con el bot."
    echo "   Fusiona el PR del chatbot a main, espera a que el despliegue termine y repite."
    exit 1
  fi
  respaldar

  if [ -n "${IMAGEN_REMOTA:-}" ]; then
    echo "-- imagen $IMAGEN_REMOTA"
    aws ecr get-login-password --region "${REGION:-us-east-1}" | docker login --username AWS --password-stdin "${IMAGEN_REMOTA%%/*}" >/dev/null
    docker pull -q "$IMAGEN_REMOTA"
    docker tag "$IMAGEN_REMOTA" renaser-conversation:local
  fi
  echo "-- archivos (compose.yaml, Caddyfile, crm.caddy, Caddyfile.chatbot, conversation-db-init.sql, bandeja)"
  local id; id=$(docker create renaser-conversation:local)
  rm -rf "paquete-$SELLO"; docker cp "$id:/paquete" "paquete-$SELLO" >/dev/null; docker rm -f "$id" >/dev/null
  diff -u compose.yaml "paquete-$SELLO/compose.yaml" > "compose.yaml.diff-$SELLO" || true
  echo "   compose.yaml: $(grep -cE '^[-+][^-+]' "compose.yaml.diff-$SELLO" || true) líneas cambian (detalle en compose.yaml.diff-$SELLO)"
  cp "paquete-$SELLO"/{compose.yaml,Caddyfile,crm.caddy,Caddyfile.chatbot,conversation-db-init.sql} .
  copiar_bandeja "paquete-$SELLO/bandeja" && rm -rf "paquete-$SELLO"

  echo "-- .env"
  local perfiles; perfiles=$(env_get COMPOSE_PROFILES)
  case ",$perfiles," in *,chatbot,*) ;; *) env_set COMPOSE_PROFILES "${perfiles:+$perfiles,}chatbot" ;; esac
  env_set CADDYFILE Caddyfile.chatbot
  env_set BANDEJA_DIST ./bandeja
  env_set IMAGEN_CONVERSACION renaser-conversation:local
  env_falta CONVERSATION_DB_PASSWORD && env_set CONVERSATION_DB_PASSWORD "$(openssl rand -hex 24)"
  if env_falta CONVERSATION_MODEL_API_KEY; then
    local clave; clave=$(env_get DEEPSEEK_API_KEY)
    # Trampa conocida: una clave pegada desde un chat puede llegar con «•»; así no sirve.
    if [ -n "$clave" ] && ! printf '%s' "$clave" | LC_ALL=C grep -q '[^ -~]'; then
      env_set CONVERSATION_MODEL_API_KEY "$clave"; env_set CONVERSATION_MODEL_MODE real
    else
      echo "   sin DEEPSEEK_API_KEY válida: el bot queda sin IA (todo texto libre pasa a una persona)"
      env_set CONVERSATION_MODEL_MODE disabled
    fi
  fi
  env_falta WEBHOOK_AL_BOT && env_set WEBHOOK_AL_BOT ""
  if env_falta CONVERSATION_CRM_TOKEN; then
    env_set CONVERSATION_CRM_TOKEN "$(openssl rand -hex 32)"
  fi
  local cuenta; cuenta=$(env_get CONVERSATION_CRM_CUENTAS | grep -oE '[0-9a-f-]{36}' | head -1 || true)
  if [ -z "$cuenta" ]; then
    cuenta=$(docker run --rm --entrypoint /app/.venv/bin/python renaser-conversation:local \
      -c 'from renaser_conversacion.dominio.modelos import nuevo_id; print(nuevo_id())')
    env_set CONVERSATION_CRM_CUENTAS "[\"$cuenta\"]"
  fi
  env_set CONVERSATION_CRM_BASE_URL "https://$DOMINIO"
  credencial_crm "$cuenta"

  echo "-- base: rol y esquema del bot, migraciones, API y worker"
  docker compose up -d conversation-api conversation-worker
  esperar_sano conversation-api

  echo "-- cuenta del número y credencial del CRM hacia el bot"
  local pnid; pnid=$(env_get WHATSAPP_PHONE_NUMBER_ID)
  [ -n "$pnid" ] || { echo "!! falta WHATSAPP_PHONE_NUMBER_ID en el .env"; exit 1; }
  if [ -z "$(sql "select 1 from conversacion.cuenta_canal where id='$cuenta'")" ]; then
    sql "insert into conversacion.cuenta_canal(id,ambito,cuenta_externa,fase) values('$cuenta','renaser','$pnid','SOMBRA')"
  fi
  if env_falta RENASER_CONVERSACION_ENVIOS_TOKEN; then
    local token
    token=$(docker compose exec -T -e CUENTA="$cuenta" conversation-api /app/.venv/bin/python - <<'PY'
import os
from uuid import UUID
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.settings import Settings
store = Almacen(Settings()); store.abrir()
print(Autenticacion(store).alta_servicio("renaser", ["channel:send"], [UUID(os.environ["CUENTA"])]))
PY
)
    env_set RENASER_CONVERSACION_ENVIOS_TOKEN "$token"
  fi
  # La credencial de servicio nace con 30 días; la del CRM hacia el bot se usa a diario.
  sql "update conversacion.credencial_servicio set expires_at = now() + interval '365 days', revision = revision + 1
       where 'channel:send' = any(scopes) and not revocada and expires_at < now() + interval '300 days'"
  env_set RENASER_CONVERSACION_ENVIOS_HABILITADO true
  local fase; fase=$(sql "select fase from conversacion.cuenta_canal where id='$cuenta'")
  [ "$fase" = NUEVO ] || fase=SOMBRA
  env_set RENASER_CONVERSACION_ENVIOS_NUMEROS "[{\"phone_number_id\":\"$pnid\",\"account_id\":\"$cuenta\",\"fase\":\"$fase\"}]"

  echo "-- Caddy: validar antes de reiniciar"
  if ! docker compose run --rm --no-deps -T --entrypoint caddy caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile >/dev/null 2>&1; then
    echo "!! Caddyfile.chatbot no valida: vuelvo a los respaldos"; deshacer; exit 1
  fi
  echo "-- CRM y Caddy con la configuración nueva (el CRM reinicia: ~1 minuto)"
  docker compose up -d app caddy
  esperar_sano app
  salud
}

credencial_crm() {
  # Lo que el bot puede pedirle al CRM. `eventos` es explícito: se recalcula en cada `sombra`.
  local cuenta=$1 token hash eventos
  token=$(env_get CONVERSATION_CRM_TOKEN)
  hash=$(printf '%s' "$token" | sha256sum | cut -d' ' -f1)
  eventos=$(sql "select coalesce(string_agg('\"' || id || '\"', ','), '\"$cuenta\"') from crm.evento")
  env_set RENASER_CONVERSACION_INTEGRACION_HABILITADA true
  env_set RENASER_CONVERSACION_INTEGRACION_CREDENCIALES "[{\"token_sha256\":\"$hash\",\"ambito\":\"renaser\",\"cuentas\":[\"$cuenta\"],\"eventos\":[$eventos],\"scopes\":[\"crm:knowledge:read\",\"crm:capture\",\"crm:capture:read\",\"crm:identity\",\"crm:operations\",\"crm:operations:read\",\"crm:records:read\",\"crm:attendance:read\",\"crm:tickets:read\",\"crm:projection\"]}]"
}

deshacer() {
  for f in compose.yaml Caddyfile .env; do [ -f "$f.antes-chatbot-$SELLO" ] && cp -p "$f.antes-chatbot-$SELLO" "$f"; done
}

fase() {
  local nueva=$1 webhook=$2 cuenta pnid
  cuenta=$(env_get CONVERSATION_CRM_CUENTAS | grep -oE '[0-9a-f-]{36}' | head -1)
  pnid=$(env_get WHATSAPP_PHONE_NUMBER_ID)
  [ -n "$cuenta" ] || { echo "!! primero: sombra"; exit 1; }
  respaldar
  if [ "$nueva" = NUEVO ]; then
    # Orden del corte: el bot listo para emitir → el webhook al bot → el CRM deja de emitir.
    sql "update conversacion.cuenta_canal set fase='NUEVO', revision=revision+1 where id='$cuenta'"
    env_set WEBHOOK_AL_BOT "$webhook"; docker compose up -d caddy
  else
    # Retorno: el webhook vuelve al CRM primero (guarda y no contesta solo); el bot deja de emitir.
    env_set WEBHOOK_AL_BOT "$webhook"; docker compose up -d caddy
    sql "update conversacion.cuenta_canal set fase='SOMBRA', revision=revision+1 where id='$cuenta'"
  fi
  env_set RENASER_CONVERSACION_ENVIOS_NUMEROS "[{\"phone_number_id\":\"$pnid\",\"account_id\":\"$cuenta\",\"fase\":\"$nueva\"}]"
  echo "-- CRM con fase $nueva (reinicia: ~1 minuto)"
  docker compose up -d app
  esperar_sano app
  salud
}

actualizar() {
  [ -n "${IMAGEN_REMOTA:-}" ] || { echo "!! falta IMAGEN_REMOTA"; exit 1; }
  echo "-- imagen $IMAGEN_REMOTA"
  aws ecr get-login-password --region "${REGION:-us-east-1}" | docker login --username AWS --password-stdin "${IMAGEN_REMOTA%%/*}" >/dev/null
  docker pull -q "$IMAGEN_REMOTA"
  docker tag "$IMAGEN_REMOTA" renaser-conversation:local
  local id; id=$(docker create renaser-conversation:local)
  rm -rf "paquete-$SELLO"; docker cp "$id:/paquete" "paquete-$SELLO" >/dev/null; docker rm -f "$id" >/dev/null
  copiar_bandeja "paquete-$SELLO/bandeja" && rm -rf "paquete-$SELLO"
  echo "-- bot con la imagen nueva (migraciones del bot si las hay; el CRM sigue igual)"
  docker compose up -d conversation-api conversation-worker
  esperar_sano conversation-api
  salud
}

liberar() {
  local fin=${LIBERAR:-}
  [[ "$fin" =~ ^[0-9]{4,15}$ ]] || { echo "!! LIBERAR=<últimos 4+ dígitos del número>"; exit 1; }
  echo "-- devueltas al bot:"
  sql "with c as (
         select c.id from conversacion.conversacion c join conversacion.identidad_canal i on i.id=c.identidad_id
         where c.atencion='PENDIENTE_HUMANO' and i.interlocutor like '%$fin'),
       e as (update conversacion.envio set estado='RECHAZADO', motivo='atencion_humana', revision=revision+1
             where conversacion_id in (select id from c) and estado='PENDIENTE')
       update conversacion.conversacion set atencion='AUTOMATICA', operador_id=null, revision=revision+1,
              worker_token=null, lease_until=null
       where id in (select id from c) returning id" | sed 's/^/   /'
  echo "   (el bot contesta lo que la persona escribió mientras esperaba)"
}

grupo() {
  local enlace=${GRUPO:-}
  # El bot no arranca con un enlace mal formado: se valida antes de escribirlo.
  [[ "$enlace" =~ ^https://chat\.whatsapp\.com/[A-Za-z0-9]{10,40}$ ]] \
    || { echo "!! GRUPO=https://chat.whatsapp.com/<código> (el enlace de invitación del grupo)"; exit 1; }
  respaldar
  env_set RENASER_BOT_GRUPO_WHATSAPP "$enlace"
  docker compose up -d conversation-api conversation-worker
  esperar_sano conversation-api
  echo "-- grupo de WhatsApp configurado; la captación ya manda el enlace"
}

case "$ACCION" in
  sombra) sombra ;;
  actualizar) actualizar ;;
  liberar) liberar ;;
  grupo) grupo ;;
  nuevo) fase NUEVO '/webhooks/whatsapp*' ;;
  retorno) fase SOMBRA '' ;;
  estado)
    salud
    docker compose ps --format '{{.Service}} {{.Status}}'
    # Solo lectura: lo justo para saber si un mensaje entró, qué decidió el bot y si salió a Meta.
    echo "-- conocimiento: $(sql "select count(*) from conversacion.publicacion where not retirada") publicaciones del CRM"
    echo "-- últimos envíos del bot (origen | estado | motivo | proveedor | hace)"
    sql "select origen, estado, coalesce(motivo,'-'), coalesce(left(provider_id,14),'-'),
         date_trunc('second', now()-created_at) from conversacion.envio order by created_at desc limit 8" | sed 's/^/   /'
    echo "-- últimos mensajes (número | dirección | texto)"
    sql "select '…' || right(i.interlocutor,4), m.direccion,
         left(replace(coalesce(m.texto, m.contenido->>'body', m.tipo),E'\n',' '),90)
         from conversacion.mensaje m join conversacion.conversacion c on c.id=m.conversacion_id
         join conversacion.identidad_canal i on i.id=c.identidad_id order by m.created_at desc limit 10" | sed 's/^/   /'
    echo "-- conversaciones por atención: $(sql "select string_agg(atencion || '=' || n, ' ') from (select atencion, count(*) n from conversacion.conversacion group by 1) t")"
    echo "-- grupo de WhatsApp: $( [ -n "$(env_get RENASER_BOT_GRUPO_WHATSAPP)" ] && echo configurado || echo 'VACÍO (el bot dice que el equipo pasa el enlace y deriva)')"
    echo "-- datos que el bot mandó al CRM (campo | estado | hace)"
    sql "select payload->>'campo', estado, date_trunc('second', now()-created_at) from conversacion.trabajo_integracion
         where tipo='observacion.captada' order by created_at desc limit 6" | sed 's/^/   /'
    echo "-- en el CRM, lo último que llegó del bot (número | campo | valor | ¿es asistente?)"
    sql "select '…' || right(d.telefono_normalizado,4), d.campo, left(d.valor,30),
         case when exists (select 1 from crm.asistente a where a.telefono_normalizado=d.telefono_normalizado)
              then 'sí (no se crea interesado)' else 'no' end
         from crm.conversacion_dato_contacto d order by d.vigente_desde desc limit 4" | sed 's/^/   /'
    echo "-- interesados recientes en el CRM (número | nombre | origen)"
    sql "select '…' || right(telefono_normalizado,4), coalesce(nombre,'-'), origen from crm.interesado
         order by ultimo_contacto desc nulls last limit 4" | sed 's/^/   /'
    echo "-- turnos de IA (modelo | motivo)"
    sql "select modelo, left(coalesce(motivo,'-'),90) from conversacion.ejecucion_ia order by created_at desc limit 5" | sed 's/^/   /'
    echo "-- log del worker: Meta, DeepSeek y avisos (última hora)"
    docker compose logs --since 60m conversation-worker 2>/dev/null \
      | grep -E 'graph\.facebook|deepseek|WARNING|ERROR|Traceback|Error' | tail -20 | cut -c1-220
    echo "-- log del CRM: avisos (última hora)"
    docker compose logs --since 60m app 2>/dev/null | grep -E ' WARN | ERROR ' | tail -10 | cut -c1-220
    ;;
  *) echo "ACCION desconocida: $ACCION"; exit 2 ;;
esac
