#!/usr/bin/env bash
# Cambia en producción la credencial del bot hacia el CRM para que vea TODOS los eventos ("eventos":"*"),
# en vez de la lista fija que quedó del primer `sombra`. Desde ahí, cada evento que publiques en el CRM le
# llega solo al bot. No toca el token, las cuentas ni los permisos. Respalda el .env y reinicia solo el CRM (~1 min).
#   bash deploy/eventos-bot-todos.sh
set -euo pipefail
PERFIL="${PERFIL:-prod}"; REGION="${REGION:-us-east-1}"; INSTANCIA="${INSTANCIA:-i-07b52f26e9f7fc4cb}"
REMOTO=$(cat <<'EOF'
#!/bin/bash
set -euo pipefail
cd /home/ec2-user/renaser
CLAVE=RENASER_CONVERSACION_INTEGRACION_CREDENCIALES
cp -p .env ".env.respaldo-$(date +%Y%m%d-%H%M%S)"
python3 - "$CLAVE" <<'PY'
import json, os, sys
clave = sys.argv[1]
lineas = open(".env").read().splitlines()
idx = max(i for i, l in enumerate(lineas) if l.startswith(clave + "="))
valor = lineas[idx].split("=", 1)[1]
if len(valor) >= 2 and valor[0] == valor[-1] and valor[0] in "'\"":
    valor = valor[1:-1]
creds = json.loads(valor)
antes = [c.get("eventos") for c in creds]
for c in creds:
    c["eventos"] = "*"
nuevo = json.dumps(creds, separators=(",", ":"))
if "'" in nuevo:
    sys.exit("valor con comilla simple: no se escribe")
lineas[idx] = f"{clave}='{nuevo}'"
open(".env.nuevo", "w").write("\n".join(lineas) + "\n")
os.chmod(".env.nuevo", 0o600)
# Por SSM esto corre como root: el .env tiene que seguir siendo de ec2-user o el despliegue no lo lee.
st = os.stat(".env")
os.chown(".env.nuevo", st.st_uid, st.st_gid)
os.replace(".env.nuevo", ".env")
print("eventos antes:", ["*" if a == "*" else f"{len(a)} fijos" for a in antes], "-> ahora: *")
PY
echo "-- reinicio el CRM"
docker compose up -d app
for _ in $(seq 1 60); do
  [ "$(docker compose ps --format '{{.Health}}' app 2>/dev/null)" = healthy ] && break; sleep 5
done
echo "CRM: $(docker compose ps --format '{{.Health}}' app)"
docker compose exec -T app printenv "$CLAVE" | python3 -c 'import json,sys; print("credencial ve:", [c["eventos"] for c in json.load(sys.stdin)])'
EOF
)
ID=$(aws ssm send-command --profile "$PERFIL" --region "$REGION" --instance-ids "$INSTANCIA" --document-name AWS-RunShellScript \
  --comment "credencial del bot: todos los eventos" \
  --parameters "$(python3 -c 'import json,sys; print(json.dumps({"commands":[sys.stdin.read()],"executionTimeout":["600"]}))' <<<"$REMOTO")" \
  --query Command.CommandId --output text)
for _ in $(seq 1 150); do
  E=$(aws ssm get-command-invocation --profile "$PERFIL" --region "$REGION" --command-id "$ID" --instance-id "$INSTANCIA" \
      --query Status --output text 2>/dev/null || echo Pending)
  case "$E" in Success|Failed|Cancelled|TimedOut) break ;; esac; sleep 3
done
aws ssm get-command-invocation --profile "$PERFIL" --region "$REGION" --command-id "$ID" --instance-id "$INSTANCIA" \
  --query '[Status,StandardOutputContent,StandardErrorContent]' --output text
