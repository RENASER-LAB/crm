#!/usr/bin/env bash
# Alertas mínimas de la instancia (specs/014, fase 0). Cron cada 5 min (lo programa instalar-tareas.sh).
# Solo LEE: no reinicia nada ni cambia estados. Avisa de:
#   - servicio caído o no sano (CRM, base, Caddy, bot, worker, agente de IA, portero)
#   - cola del portero creciendo (por cuenta) o envíos atascados; eventos recibidos sin procesar
#   - cuenta de red sin token válido (REQUIERE_RECONEXION) o con el token por vencer
#   - el respaldo del bot lleva demasiado sin subirse; disco casi lleno
#
# Cómo avisa (todo opcional, en el .env de la instancia; siempre queda en .estado/alertas.log):
#   ALERTAS_SNS_TOPIC=arn:aws:sns:…   → aws sns publish (el dueño suscribe su correo una vez)
#   ALERTAS_WEBHOOK_URL=https://…     → POST JSON {"text": "..."} (Slack, Discord, etc.)
# Una alerta no se repite hasta pasadas ALERTAS_REPETIR_H horas (6); al volver a la normalidad avisa «recuperado».
#
# Ajustes: COLA_MAX (200 pendientes por cuenta), TOKEN_DIAS_AVISO (3), RESPALDO_MAX_H (3), DISCO_MAX_PCT (85).
set -uo pipefail
cd "$(dirname "$0")"
mkdir -p .estado/alertas
env_get() { grep -E "^$1=" .env 2>/dev/null | tail -1 | cut -d= -f2- | sed -E "s/^'(.*)'$/\1/; s/^\"(.*)\"$/\1/" || true; }
cfg() { local v; v=$(env_get "$1"); echo "${v:-$2}"; }
DB_USER=$(env_get DB_USER)
DOMINIO=$(env_get DOMINIO)
COLA_MAX=$(cfg COLA_MAX 200); TOKEN_DIAS_AVISO=$(cfg TOKEN_DIAS_AVISO 3)
RESPALDO_MAX_H=$(cfg RESPALDO_MAX_H 3); DISCO_MAX_PCT=$(cfg DISCO_MAX_PCT 85)
REPETIR_S=$(( $(cfg ALERTAS_REPETIR_H 6) * 3600 ))
SNS=$(env_get ALERTAS_SNS_TOPIC); WEBHOOK=$(env_get ALERTAS_WEBHOOK_URL)
AHORA=$(date +%s)
sql() { docker compose exec -T db psql -X -q -U "$DB_USER" -d renaser -Atc "$1" 2>/dev/null; }

enviar() {
  local texto="[RENASER ${DOMINIO:-instancia}] $1"
  echo "$(date -u +%FT%TZ) $texto"
  [ -n "$SNS" ] && aws sns publish --topic-arn "$SNS" --subject "RENASER: alerta" --message "$texto" >/dev/null 2>&1
  [ -n "$WEBHOOK" ] && curl -fsS --max-time 10 -H 'Content-Type: application/json' \
    -d "$(printf '{"text":"%s"}' "${texto//\"/\'}")" "$WEBHOOK" >/dev/null 2>&1
  return 0
}

# alerta <clave> <mensaje>  → avisa la primera vez y cada REPETIR_S mientras siga mala.
alerta() {
  local f=".estado/alertas/$1" ultimo=0
  [ -f "$f" ] && ultimo=$(cat "$f")
  if [ $((AHORA - ultimo)) -ge "$REPETIR_S" ]; then enviar "$2"; echo "$AHORA" > "$f"; fi
  MALAS+=("$1")
}

MALAS=()

# ---- 1. servicios (los del perfil encendido; el portero solo si el compose ya lo define)
esperados="app db caddy"
perfiles=$(env_get COMPOSE_PROFILES)
case ",$perfiles," in *,chatbot,*) esperados="$esperados conversation-api conversation-worker"
  [ "$(cfg CONVERSATION_AGENTE_MODO apagado)" = apagado ] || esperados="$esperados conversation-agente"
  docker compose config --services 2>/dev/null | grep -qx portero && esperados="$esperados portero" ;; esac
estado=$(docker compose ps -a --format '{{.Service}} {{.State}} {{.Health}}' 2>/dev/null)
for s in $esperados; do
  linea=$(printf '%s\n' "$estado" | awk -v s="$s" '$1==s {print; exit}')
  if [ -z "$linea" ]; then alerta "servicio-$s" "el servicio $s no existe o no corre (docker compose ps no lo lista)"
  elif ! printf '%s' "$linea" | grep -q ' running'; then alerta "servicio-$s" "el servicio $s está caído: $linea"
  elif printf '%s' "$linea" | grep -q 'unhealthy'; then alerta "servicio-$s" "el servicio $s no está sano (unhealthy): sin latido del health"
  fi
done

# ---- 2. portero: cola, atascos, eventos sin procesar (si ya existe el esquema 021; si no, se salta)
if [ -n "$(sql "select to_regclass('conversacion.portero_envio')")" ]; then
  while IFS='|' read -r cuenta pendientes; do
    [ -z "$cuenta" ] && continue
    hist=".estado/cola-$cuenta"; touch "$hist"
    echo "$pendientes" >> "$hist"; tail -n 3 "$hist" > "$hist.t" && mv "$hist.t" "$hist"
    crece=0
    if [ "$(wc -l < "$hist")" -ge 3 ] && [ "$pendientes" -gt 50 ]; then
      mapfile -t h < "$hist"
      [ "${h[0]}" -lt "${h[1]}" ] && [ "${h[1]}" -lt "${h[2]}" ] && crece=1
    fi
    if [ "$pendientes" -gt "$COLA_MAX" ]; then
      alerta "cola-$cuenta" "la cola de la cuenta $cuenta tiene $pendientes envíos pendientes (tope de aviso $COLA_MAX)"
    elif [ "$crece" = 1 ]; then
      alerta "cola-$cuenta" "la cola de la cuenta $cuenta crece sin parar: ${h[0]} → ${h[1]} → ${h[2]}"
    fi
  done < <(sql "select cuenta_id, count(*) from conversacion.portero_envio where estado='PENDIENTE' and no_antes_de <= now() group by 1")

  atascados=$(sql "select count(*) from conversacion.portero_envio where estado='DESPACHANDO' and lease_until < now() - interval '10 minutes'")
  [ "${atascados:-0}" -gt 0 ] && alerta "envios-atascados" "hay $atascados envíos del portero «despachando» con la concesión vencida hace más de 10 min (¿worker parado?)"
  sinprocesar=$(sql "select count(*) from conversacion.portero_evento where estado='PENDIENTE' and recibido_en < now() - interval '10 minutes'")
  [ "${sinprocesar:-0}" -gt 0 ] && alerta "eventos-sin-procesar" "hay $sinprocesar eventos de redes recibidos hace más de 10 min sin procesar"

  # ---- 3. cuentas sin token
  while IFS='|' read -r usuario red estadoc dias; do
    [ -z "$usuario" ] && continue
    if [ "$estadoc" = REQUIERE_RECONEXION ]; then
      alerta "token-$red-$usuario" "la cuenta $red @$usuario REQUIERE RECONEXIÓN: no contesta hasta reconectarla desde la consola (Redes ▸ Automatizaciones ▸ Cuentas)"
    else
      alerta "token-$red-$usuario" "el token de $red @$usuario vence en $dias días y no se ha renovado solo"
    fi
  done < <(sql "select coalesce(usuario,id_externo), red, estado, coalesce(extract(day from vence_en - now())::int, 0)
                from conversacion.portero_cuenta
                where estado='REQUIERE_RECONEXION' or (vence_en is not null and vence_en < now() + interval '$TOKEN_DIAS_AVISO days' and estado <> 'PAUSADA')")
fi

# ---- 4. respaldo del bot
if [ -f .estado/respaldo-bot.ok ]; then
  edad_h=$(( (AHORA - $(cat .estado/respaldo-bot.ok)) / 3600 ))
  [ "$edad_h" -ge "$RESPALDO_MAX_H" ] && alerta "respaldo-bot" "el último respaldo del bot a S3 fue hace $edad_h h (esperado cada hora)"
elif [ -n "$(env_get CUBO_RESPALDO)" ]; then
  :  # hay cubo y aún no corrió el primer respaldo (cada hora): sin alerta todavía
else
  alerta "respaldo-sin-cubo" "no hay CUBO_RESPALDO en el .env: el bot y las cuentas de redes NO tienen respaldo a S3"
fi

# ---- 5. disco
uso=$(df --output=pcent / | tail -1 | tr -dc 0-9)
[ "${uso:-0}" -ge "$DISCO_MAX_PCT" ] && alerta "disco" "el disco de la instancia está al $uso %"

# ---- recuperadas: lo que tenía alerta y ya no la tiene
for f in .estado/alertas/*; do
  [ -e "$f" ] || continue
  clave=$(basename "$f")
  if ! printf '%s\n' "${MALAS[@]:-}" | grep -qx "$clave"; then enviar "recuperado: $clave"; rm -f "$f"; fi
done
exit 0
