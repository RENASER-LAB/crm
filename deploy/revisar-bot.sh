#!/usr/bin/env bash
# Solo lectura, desde tu máquina: ¿qué le escribió la gente al bot de WhatsApp y qué respondió?
# No muestra tokens. Usa el perfil de AWS «prod».
#   bash deploy/revisar-bot.sh [horas]   (por defecto, las últimas 6)
set -euo pipefail
H="${1:-6}"; [[ "$H" =~ ^[0-9]+$ ]] || H=6
PERFIL="${PERFIL:-prod}"; REGION="${REGION:-us-east-1}"; INSTANCIA="${INSTANCIA:-i-07b52f26e9f7fc4cb}"
REMOTO=$(cat <<EOF
#!/bin/bash
cd /home/ec2-user/renaser
U=\$(grep '^DB_USER=' .env | tail -1 | cut -d= -f2-)
q() { docker compose exec -T db psql -U "\$U" -d renaser -At -F ' | ' -c "SET search_path=conversacion; \$1" 2>&1 | grep -v '^SET$' | head -\${2:-60}; }
qc() { docker compose exec -T db psql -U "\$U" -d renaser -At -F ' | ' -c "SET search_path=crm; \$1" 2>&1 | grep -v '^SET$' | head -40; }
echo "== CRM: eventos (al bot solo pasan los publicado=t con algún día que aún no termina)"
qc "SELECT left(e.id::text,8), left(e.nombre,45), 'publicado=' || e.publicado, 'whatsapp=' || e.inscripcion_whatsapp,
          'dias=' || coalesce(string_agg(to_char(d.fecha,'DD/MM') || ' ' || to_char(d.inicio,'HH24:MI') || '-' || to_char(d.fin,'HH24:MI'), ', ' ORDER BY d.fecha),'(ninguno)'),
          'futuros=' || count(d.*) FILTER (WHERE (d.fecha + d.fin) AT TIME ZONE e.zona_horaria > now())
   FROM evento e LEFT JOIN dia_evento d ON d.evento_id=e.id
   GROUP BY e.id ORDER BY e.creado_en DESC LIMIT 15;"
echo "== CRM: eventos que alcanza la credencial del bot (solo el campo «eventos», sin token)"
docker compose exec -T app printenv RENASER_CONVERSACION_INTEGRACION_HABILITADA 2>&1 | sed 's/^/habilitada=/'
docker compose exec -T app printenv RENASER_CONVERSACION_INTEGRACION_CREDENCIALES 2>/dev/null \
  | python3 -c 'import json,sys
for n in json.load(sys.stdin): e=n.get("eventos"); print("ambito=",n.get("ambito"),"eventos=",e if e=="*" else [str(x)[:8] for x in e])' 2>&1 | head -5
echo "== CRM: lo que publicó para el bot (última revisión de cada entidad)"
qc "SELECT * FROM (SELECT DISTINCT ON(entidad_externa) left(entidad_externa,50), 'rev=' || revision, 'retirada=' || retirada,
          to_char(published_at AT TIME ZONE 'America/Lima','DD/MM HH24:MI') FROM conversacion_publicacion
   ORDER BY entidad_externa, revision DESC) x LIMIT 30;"
echo "== eventos publicados al bot (última revisión de cada uno; el bot solo inscribe si vigente=t, consentimiento=t, whatsapp<>false y hay días abiertos)"
q "SELECT p.contenido->>'type', left(coalesce(p.contenido->'facts'->>'nombre', p.contenido->>'respuesta',''),50),
          'vigente=' || (NOT p.retirada AND p.published_at<=now() AND (p.valid_until IS NULL OR p.valid_until>now())),
          'whatsapp=' || coalesce(p.contenido->'facts'->>'inscripcion_whatsapp','(vacío)'),
          'consentimiento=' || (coalesce(p.contenido->'facts'->'consentimiento'->>'texto','')<>'' AND coalesce(p.contenido->'facts'->'consentimiento'->>'version','')<>''),
          'evento_id=' || coalesce(left(p.contenido->'facts'->>'evento_id',8),'(vacío)'),
          'cierre_min=' || coalesce(p.contenido->'facts'->>'cierre_registro_min','0'),
          'dias=' || coalesce((SELECT string_agg(coalesce(d->>'fecha','?') || '@' || coalesce(d->>'inicio_utc','?'), ', ')
                              FROM jsonb_array_elements(CASE jsonb_typeof(p.contenido->'facts'->'dias') WHEN 'array' THEN p.contenido->'facts'->'dias' ELSE '[]' END) d),'(ninguno)'),
          'valido_hasta=' || coalesce(to_char(p.valid_until AT TIME ZONE 'America/Lima','DD/MM HH24:MI'),'-'),
          'publicado=' || to_char(p.published_at AT TIME ZONE 'America/Lima','DD/MM HH24:MI')
   FROM (SELECT DISTINCT ON(fuente,entidad_externa) * FROM publicacion ORDER BY fuente,entidad_externa,revision DESC) p
   WHERE p.published_at > now() - interval '60 days' OR NOT p.retirada
   ORDER BY p.published_at DESC LIMIT 20;"
echo "== grupos de WhatsApp que conoce el bot (catálogo del CRM)"
q "SELECT g->>'nombre', 'ciudades=' || coalesce((SELECT string_agg(x,',') FROM jsonb_array_elements_text(g->'ciudades') x),'(ninguna)'),
          'fuera_peru=' || coalesce(g->>'fuera_del_peru','?'), 'enlace=' || left(coalesce(g->>'enlace',''),40), 'id=' || left(g->>'id',8)
   FROM (SELECT DISTINCT ON(fuente,entidad_externa) * FROM publicacion ORDER BY fuente,entidad_externa,revision DESC) p,
        jsonb_array_elements(p.contenido->'facts'->'grupos') g
   WHERE p.contenido->>'type'='GRUPOS' AND NOT p.retirada;"
echo "== grupo asignado a cada campaña vigente"
q "SELECT left(p.contenido->'facts'->>'nombre',40), 'evento=' || left(p.contenido->'facts'->>'evento_id',8),
          'grupo=' || coalesce(left(p.contenido->'facts'->>'grupo_whatsapp_id',8),'(ninguno)'), 'origen=' || coalesce(p.contenido->'facts'->>'grupo_origen','-'),
          'codigo=' || coalesce(p.contenido->'facts'->>'codigo','-'), 'ruta_activa=' || coalesce(p.contenido->'facts'->>'ruta_activa','-')
   FROM (SELECT DISTINCT ON(fuente,entidad_externa) * FROM publicacion ORDER BY fuente,entidad_externa,revision DESC) p
   WHERE p.contenido->>'type'='CAMPANA' AND NOT p.retirada AND (p.valid_until IS NULL OR p.valid_until > now());"
echo "== enlaces de grupo enviados (últimas $H h)"
q "SELECT to_char(created_at AT TIME ZONE 'America/Lima','DD/MM HH24:MI'), left(conversacion_id::text,8), motivo, left(grupo_ref,8), left(enlace,40)
   FROM grupo_whatsapp_envio WHERE created_at > now() - interval '$H hours' ORDER BY created_at DESC LIMIT 20;"
echo "== conversaciones con actividad (últimas $H h)"
q "SELECT left(c.id::text,8), c.atencion, c.postulante, count(m.*), to_char(max(m.occurred_at) AT TIME ZONE 'America/Lima','DD/MM HH24:MI')
   FROM conversacion c JOIN mensaje m ON m.conversacion_id=c.id
   WHERE m.occurred_at > now() - interval '$H hours' GROUP BY c.id ORDER BY max(m.occurred_at) DESC LIMIT 15;"
echo "== mensajes (últimas $H h, más recientes al final)"
q "SELECT * FROM (SELECT to_char(m.occurred_at AT TIME ZONE 'America/Lima','DD/MM HH24:MI:SS') t, left(m.conversacion_id::text,8),
          CASE m.direccion WHEN 'ENTRANTE' THEN '>> PERSONA' ELSE '<< BOT' END, m.tipo,
          replace(left(m.texto,300),E'\n',' / ')
   FROM mensaje m WHERE m.occurred_at > now() - interval '$H hours' ORDER BY m.occurred_at DESC LIMIT 80) x ORDER BY t;" 90
echo "== IA: motivos (últimas $H h)"
q "SELECT to_char(created_at AT TIME ZONE 'America/Lima','HH24:MI:SS'), left(conversacion_id::text,8), modelo, left(coalesce(motivo,''),120)
   FROM ejecucion_ia WHERE created_at > now() - interval '$H hours' ORDER BY created_at DESC LIMIT 25;"
echo "== bot: errores y avisos"
docker compose logs --since ${H}h conversation-worker conversation-api 2>&1 | grep -iE 'error|traceback|exception|warn|rechaz|fall' | grep -v '/salud' | tail -40 | cut -c1-260
EOF
)
ID=$(aws ssm send-command --profile "$PERFIL" --region "$REGION" --instance-ids "$INSTANCIA" --document-name AWS-RunShellScript \
  --comment "revisar bot (solo lectura)" \
  --parameters "$(python3 -c 'import json,sys; print(json.dumps({"commands":[sys.stdin.read()]}))' <<<"$REMOTO")" \
  --query Command.CommandId --output text)
for _ in $(seq 1 30); do
  E=$(aws ssm get-command-invocation --profile "$PERFIL" --region "$REGION" --command-id "$ID" --instance-id "$INSTANCIA" \
      --query Status --output text 2>/dev/null || echo Pending)
  case "$E" in Success|Failed|Cancelled|TimedOut) break ;; esac; sleep 2
done
aws ssm get-command-invocation --profile "$PERFIL" --region "$REGION" --command-id "$ID" --instance-id "$INSTANCIA" \
  --query '[Status,StandardOutputContent,StandardErrorContent]' --output text
