#!/usr/bin/env bash
# Solo lectura, desde tu máquina: ¿qué números de WhatsApp alcanza el token del bot (WHATSAPP_TOKEN) en Meta?
# Sirve para saber si un número nuevo (por ejemplo, el de Kelin Merma) ya se puede conectar al mismo bot, o qué falta
# (que su dueño comparta la cuenta de WhatsApp con Renaser, el acceso avanzado de la app, suscribir la app). No muestra
# el token ni cambia nada en Meta ni en la instancia. Usa el perfil de AWS «prod».
#   bash deploy/revisar-numeros-meta.sh [número que buscas, por defecto 969485100]
#   SOLO_ARMAR=1 bash deploy/revisar-numeros-meta.sh   # solo muestra lo que correría en la instancia, sin AWS
set -euo pipefail
BUSCA="${1:-969485100}"; [[ "$BUSCA" =~ ^[0-9]{6,15}$ ]] || { echo "uso: $0 [solo dígitos]"; exit 1; }
PERFIL="${PERFIL:-prod}"; REGION="${REGION:-us-east-1}"; INSTANCIA="${INSTANCIA:-i-07b52f26e9f7fc4cb}"
REMOTO=$(cat <<EOF
#!/bin/bash
cd /home/ec2-user/renaser
leer() { grep "^\$1=" .env | tail -1 | cut -d= -f2-; }
echo "== cuentas de WhatsApp que el bot ya atiende (phone_number_id registrados)"
U=\$(leer DB_USER)
docker compose exec -T db psql -U "\$U" -d renaser -At -F ' | ' -c \
  "SELECT cuenta_externa, ambito, fase, 'pausado=' || bot_pausado FROM conversacion.cuenta_canal WHERE proveedor='whatsapp' ORDER BY created_at;" 2>&1 | head -10
echo "== configurado en el .env: número=\$(leer WHATSAPP_PHONE_NUMBER_ID) cuenta_whatsapp=\$(leer WHATSAPP_BUSINESS_ACCOUNT_ID) app=\$(leer META_APP_ID)"
TOKEN="\$(leer WHATSAPP_TOKEN)" WABA="\$(leer WHATSAPP_BUSINESS_ACCOUNT_ID)" BUSCA="$BUSCA" python3 - <<'PY'
import json, os, urllib.error, urllib.parse, urllib.request
TOKEN, BUSCA, V = os.environ["TOKEN"], os.environ["BUSCA"], "v23.0"
def graph(ruta, **params):
    url = f"https://graph.facebook.com/{V}/{ruta}"
    if params:
        url += "?" + urllib.parse.urlencode(params)
    pedido = urllib.request.Request(url, headers={"Authorization": f"Bearer {TOKEN}"})
    try:
        with urllib.request.urlopen(pedido, timeout=20) as r:
            return json.load(r)
    except urllib.error.HTTPError as e:
        try:
            err = json.load(e).get("error", {})
        except Exception:
            err = {}
        return {"_error": f"HTTP {e.code} código={err.get('code')} {err.get('message', '')[:160]}"}
if not TOKEN:
    raise SystemExit("!! falta WHATSAPP_TOKEN en el .env")
r = graph("debug_token", input_token=TOKEN)
if "_error" in r:
    print(f"!! no se pudo revisar el token: {r['_error']}")
d = r.get("data", {})
print(f"== token: tipo={d.get('type')} válido={d.get('is_valid')} app={d.get('app_id')} vence={d.get('expires_at') or 'nunca'}")
cuentas = set()
for g in d.get("granular_scopes", []):
    ids = g.get("target_ids") or []
    print(f"   permiso {g.get('scope')}: {', '.join(ids) if ids else 'todas las del dueño'}")
    if g.get("scope") in ("whatsapp_business_management", "whatsapp_business_messaging"):
        cuentas.update(ids)
if os.environ.get("WABA"):
    cuentas.add(os.environ["WABA"])
    # Un token sin lista de cuentas alcanza las del portafolio: las propias y las que otros (Kelin) le comparten.
    dueno = graph(os.environ["WABA"], fields="owner_business_info").get("owner_business_info") or {}
    if dueno.get("id"):
        b = graph(dueno["id"], fields="name,verification_status")
        print(f"== portafolio {dueno['id']} «{b.get('name', dueno.get('name'))}»: "
              f"verificación={b.get('verification_status', b.get('_error', '?'))}")
        for borde, que in (("owned_whatsapp_business_accounts", "propias"),
                           ("client_whatsapp_business_accounts", "compartidas por otros portafolios")):
            lista = graph(f"{dueno['id']}/{borde}", fields="id,name")
            ids = [c["id"] for c in lista.get("data", [])]
            print(f"   cuentas de WhatsApp {que}: {', '.join(ids) or '(ninguna)'} {lista.get('_error', '')}")
            cuentas.update(ids)
encontrado = False
for waba in sorted(cuentas):
    info = graph(waba, fields="id,name,owner_business_info")
    if "_error" in info:
        print(f"== cuenta de WhatsApp {waba}: {info['_error']}")
        continue
    dueno = (info.get("owner_business_info") or {}).get("name", "?")
    print(f"== cuenta de WhatsApp {waba} «{info.get('name')}» (dueño: {dueno})")
    nums = graph(f"{waba}/phone_numbers",
                 fields="id,display_phone_number,verified_name,name_status,quality_rating,code_verification_status,platform_type,status")
    for n in nums.get("data", []):
        marca = ""
        if "".join(c for c in n.get("display_phone_number", "") if c.isdigit()).endswith(BUSCA):
            encontrado, marca = True, "   <== EL QUE BUSCAS"
        print(f"   número {n.get('display_phone_number')} id={n.get('id')} nombre=«{n.get('verified_name')}» "
              f"nombre_aprobado={n.get('name_status')} calidad={n.get('quality_rating')} plataforma={n.get('platform_type')} "
              f"estado={n.get('status')}{marca}")
    if "_error" in nums:
        print(f"   números: {nums['_error']}")
    for n in nums.get("data", []):
        # El nombre visible pedido y su revisión van aparte: name_status es el del nombre ACTUAL.
        nuevo = graph(n["id"], fields="new_display_name,new_name_status")
        if "_error" in nuevo:
            print(f"   nombre pedido de {n.get('display_phone_number')}: {nuevo['_error']}")
        else:
            print(f"   nombre pedido de {n.get('display_phone_number')}: «{nuevo.get('new_display_name') or '(ninguno)'}» "
                  f"revisión={nuevo.get('new_name_status') or '(ninguna)'}")
    apps = graph(f"{waba}/subscribed_apps")
    nombres = [a.get("whatsapp_business_api_data", {}).get("name") or a.get("name") or "?" for a in apps.get("data", [])]
    print(f"   apps suscritas a sus webhooks: {', '.join(nombres) if nombres else '(ninguna)'} {apps.get('_error', '')}")
print()
if encontrado:
    print(f"OK: el token del bot ya alcanza el {BUSCA}. Falta registrarlo en el bot (cuenta_canal) y la spec 025.")
else:
    print(f"NO: el token del bot no alcanza el {BUSCA}. Su dueño debe compartir con Renaser su cuenta de WhatsApp")
    print("y su cuenta de mensajería («Asignar socio» con el ID del portafolio de Renaser), y la app necesita acceso")
    print("avanzado a whatsapp_business_management y whatsapp_business_messaging (ver specs/Draft/025-…/research.md).")
PY
EOF
)
[ -z "${SOLO_ARMAR:-}" ] || { printf '%s\n' "$REMOTO"; exit 0; }   # solo muestra lo que correría en la instancia
ID=$(aws ssm send-command --profile "$PERFIL" --region "$REGION" --instance-ids "$INSTANCIA" --document-name AWS-RunShellScript \
  --comment "revisar números de Meta (solo lectura)" \
  --parameters "$(python3 -c 'import json,sys; print(json.dumps({"commands":[sys.stdin.read()]}))' <<<"$REMOTO")" \
  --query Command.CommandId --output text)
for _ in $(seq 1 30); do
  E=$(aws ssm get-command-invocation --profile "$PERFIL" --region "$REGION" --command-id "$ID" --instance-id "$INSTANCIA" \
      --query Status --output text 2>/dev/null || echo Pending)
  case "$E" in Success|Failed|Cancelled|TimedOut) break ;; esac; sleep 2
done
aws ssm get-command-invocation --profile "$PERFIL" --region "$REGION" --command-id "$ID" --instance-id "$INSTANCIA" \
  --query '[Status,StandardOutputContent,StandardErrorContent]' --output text
