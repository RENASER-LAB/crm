#!/usr/bin/env bash
# Enciende el bot nuevo (specs/002) en la instancia del CRM. Corre en TU máquina, con tu perfil de AWS.
#
#   PERFIL=prod INSTANCIA=i-... ./deploy/encender-chatbot.sh sombra    # imagen + archivos + SOMBRA (no envía)
#   PERFIL=prod INSTANCIA=i-... ./deploy/encender-chatbot.sh nuevo     # el bot nuevo contesta a todos
#   PERFIL=prod INSTANCIA=i-... ./deploy/encender-chatbot.sh retorno   # webhook al CRM: guarda y NO contesta solo
#   PERFIL=prod INSTANCIA=i-... ./deploy/encender-chatbot.sh actualizar     # solo la imagen del bot
#   PERFIL=prod INSTANCIA=i-... LIBERAR=4458 ./deploy/encender-chatbot.sh liberar  # devolver chats al bot
#   PERFIL=prod INSTANCIA=i-... GRUPO=https://chat.whatsapp.com/… ./deploy/encender-chatbot.sh grupo
#   PERFIL=prod INSTANCIA=i-... ./deploy/encender-chatbot.sh consola   # la consola del CRM atiende al bot (011)
#   PERFIL=prod INSTANCIA=i-... ./deploy/encender-chatbot.sh estado
#
# `sombra` construye la imagen del bot con la bandeja y los archivos de deploy dentro (/paquete), la
# sube a ECR (repositorio renaser-conversation, se crea si falta) y la instancia la baja por SSM: no
# hace falta S3 ni copiar archivos a mano. Requisito: el CRM desplegado ya trae la integración (V32).
set -euo pipefail
ACCION="${1:?uso: $0 sombra|nuevo|retorno|actualizar|liberar|grupo|consola|estado}"
PERFIL="${PERFIL:-prod}"
REGION="${REGION:-us-east-1}"
INSTANCIA="${INSTANCIA:?pon la instancia: INSTANCIA=i-... (aws ec2 describe-instances --profile $PERFIL)}"
RAIZ=$(git rev-parse --show-toplevel)
AWS=(aws --profile "$PERFIL" --region "$REGION")
IMAGEN_REMOTA=""

if [ "$ACCION" = sombra ] || [ "$ACCION" = actualizar ]; then
  CUENTA_AWS=$("${AWS[@]}" sts get-caller-identity --query Account --output text)
  REGISTRO="$CUENTA_AWS.dkr.ecr.$REGION.amazonaws.com"
  REPO=renaser-conversation
  TAG=$(git -C "$RAIZ" rev-parse --short=12 HEAD)
  "${AWS[@]}" ecr describe-repositories --repository-names "$REPO" >/dev/null 2>&1 \
    || "${AWS[@]}" ecr create-repository --repository-name "$REPO" >/dev/null
  "${AWS[@]}" ecr get-login-password | docker login --username AWS --password-stdin "$REGISTRO" >/dev/null

  echo "== bandeja (conversation-ui)"
  (cd "$RAIZ/conversation-ui" && npm ci --no-audit --no-fund --loglevel=error && npx ng build >/dev/null)
  echo "== imagen del bot"
  docker build --platform linux/amd64 -q -t "$REPO:base-$TAG" "$RAIZ/conversation-service" >/dev/null
  CTX=$(mktemp -d)
  trap 'rm -rf "$CTX"' EXIT
  mkdir -p "$CTX/paquete/bandeja"
  cp -r "$RAIZ/conversation-ui/dist/conversation-ui/browser/." "$CTX/paquete/bandeja/"
  cp "$RAIZ"/deploy/{compose.yaml,Caddyfile,crm.caddy,Caddyfile.chatbot,conversation-db-init.sql} "$CTX/paquete/"
  printf 'ARG BASE\nFROM ${BASE}\nCOPY paquete /paquete\n' > "$CTX/Dockerfile"
  IMAGEN_REMOTA="$REGISTRO/$REPO:$TAG"
  docker build --platform linux/amd64 -q --build-arg BASE="$REPO:base-$TAG" -t "$IMAGEN_REMOTA" "$CTX" >/dev/null
  echo "== subiendo $IMAGEN_REMOTA"
  docker push -q "$IMAGEN_REMOTA" >/dev/null
fi

# El script remoto con la acción delante. Va comprimido y en base64 dentro del comando de SSM.
REMOTO=$( { printf 'ACCION=%q\nIMAGEN_REMOTA=%q\nREGION=%q\nLIBERAR=%q\nGRUPO=%q\n' "$ACCION" "$IMAGEN_REMOTA" "$REGION" "${LIBERAR:-}" "${GRUPO:-}"
            cat "$RAIZ/deploy/chatbot.remoto.sh"; } | gzip -9 | base64 -w0)
PARAMS=$(mktemp)
python3 - "$REMOTO" > "$PARAMS" <<'PY'
import json, sys
cmd = (f"echo {sys.argv[1]} | base64 -d | gunzip > /tmp/chatbot.remoto.sh && chmod 755 /tmp/chatbot.remoto.sh"
       " && sudo -u ec2-user bash /tmp/chatbot.remoto.sh")
print(json.dumps({"commands": [cmd], "executionTimeout": ["1800"]}))
PY
ID=$("${AWS[@]}" ssm send-command --instance-ids "$INSTANCIA" --document-name AWS-RunShellScript \
  --comment "chatbot $ACCION" --parameters "file://$PARAMS" --query Command.CommandId --output text)
rm -f "$PARAMS"
echo "== en la instancia (SSM $ID); puede tardar unos minutos"
while :; do
  ESTADO=$("${AWS[@]}" ssm get-command-invocation --command-id "$ID" --instance-id "$INSTANCIA" \
    --query Status --output text 2>/dev/null || echo Pending)
  case "$ESTADO" in Pending|InProgress|Delayed) sleep 10 ;; *) break ;; esac
done
"${AWS[@]}" ssm get-command-invocation --command-id "$ID" --instance-id "$INSTANCIA" \
  --query StandardOutputContent --output text
"${AWS[@]}" ssm get-command-invocation --command-id "$ID" --instance-id "$INSTANCIA" \
  --query StandardErrorContent --output text | grep -v '^$' | tail -20 >&2 || true
echo "== $ESTADO"
[ "$ESTADO" = Success ]
