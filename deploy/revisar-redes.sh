#!/usr/bin/env bash
# Solo lectura, desde tu máquina: ¿llegaron avisos de Meta a la instancia y qué hizo el portero?
# No muestra tokens ni textos completos. Usa el perfil de AWS «prod».
#   bash deploy/revisar-redes.sh [minutos]   (por defecto, los últimos 60)
set -euo pipefail
MIN="${1:-60}"; [[ "$MIN" =~ ^[0-9]+$ ]] || MIN=60
PERFIL="${PERFIL:-prod}"; REGION="${REGION:-us-east-1}"; INSTANCIA="${INSTANCIA:-i-07b52f26e9f7fc4cb}"
REMOTO=$(cat <<EOF
#!/bin/bash
cd /home/ec2-user/renaser
U=\$(grep '^DB_USER=' .env | tail -1 | cut -d= -f2-)
q() { docker compose exec -T db psql -U "\$U" -d renaser -At -F ' | ' -c "SET search_path=conversacion; \$1" 2>&1 | grep -v '^SET$' | head -40; }
echo "== cuentas: estado, webhook suscrito, último aviso"
q "SELECT red, usuario, estado, webhook_suscrito, to_char(ultimo_evento_en AT TIME ZONE 'America/Lima','DD/MM HH24:MI'),
          left(coalesce(ultimo_error,''),80) FROM portero_cuenta ORDER BY red, usuario;"
echo "== avisos de Meta guardados (últimos $MIN min)"
q "SELECT to_char(e.recibido_en AT TIME ZONE 'America/Lima','HH24:MI:SS'), c.red, c.usuario, e.tipo, e.estado, left(coalesce(e.error,''),120)
   FROM portero_evento e LEFT JOIN portero_cuenta c ON c.id=e.cuenta_id
   WHERE e.recibido_en > now() - interval '$MIN minutes' ORDER BY e.recibido_en DESC LIMIT 30;"
echo "== decisiones (Registro)"
q "SELECT to_char(i.creado_en AT TIME ZONE 'America/Lima','HH24:MI:SS'), c.usuario, i.tipo, coalesce(i.usuario,''), i.resultado,
          left(coalesce(i.motivo,''),90), i.pierna_publica, i.pierna_privada
   FROM portero_interaccion i JOIN portero_cuenta c ON c.id=i.cuenta_id
   WHERE i.creado_en > now() - interval '$MIN minutes' ORDER BY i.creado_en DESC LIMIT 30;"
echo "== portero: avisos que llegaron (POST /webhooks) y su respuesta"
docker compose logs --since ${MIN}m portero 2>&1 | grep -E 'POST /webhooks' | tail -15 | cut -c1-160
echo "== portero: errores"
docker compose logs --since ${MIN}m portero 2>&1 | grep -iE 'firma|error|rechaz|traceback|" [45][0-9][0-9] ' | grep -v '/salud' | tail -15 | cut -c1-220
EOF
)
ID=$(aws ssm send-command --profile "$PERFIL" --region "$REGION" --instance-ids "$INSTANCIA" --document-name AWS-RunShellScript \
  --comment "revisar redes (solo lectura)" \
  --parameters "$(python3 -c 'import json,sys; print(json.dumps({"commands":[sys.stdin.read()]}))' <<<"$REMOTO")" \
  --query Command.CommandId --output text)
for _ in $(seq 1 20); do
  E=$(aws ssm get-command-invocation --profile "$PERFIL" --region "$REGION" --command-id "$ID" --instance-id "$INSTANCIA" \
      --query Status --output text 2>/dev/null || echo Pending)
  case "$E" in Success|Failed|Cancelled|TimedOut) break ;; esac; sleep 2
done
aws ssm get-command-invocation --profile "$PERFIL" --region "$REGION" --command-id "$ID" --instance-id "$INSTANCIA" \
  --query '[Status,StandardOutputContent,StandardErrorContent]' --output text
