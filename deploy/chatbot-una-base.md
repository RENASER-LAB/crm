# Chatbot nuevo en la misma instancia y la misma base del CRM

El servicio de conversaciones (specs/002) corre junto al CRM en el EC2, con **una sola base**
(`renaser`) y **un solo Caddy**. Reemplaza al despliegue aparte de `conversation-prod.compose.yaml`
(base y Caddy propios), que sigue en el repo por si algún día se separa de máquina.

| Pieza | Dónde | Dueño |
| --- | --- | --- |
| Tablas del CRM | base `renaser`, esquema `crm` | usuario del CRM (`DB_USER`), Flyway |
| Tablas del bot | base `renaser`, esquema `conversacion` | rol `conversation`, migraciones del bot |
| CRM ↔ bot | solo por HTTPS (`/api/integraciones/conversacion/v1`, `/v1/envios`) | nunca por SQL |
| Web | un Caddy: `DOMINIO` (consola) y `DOMINIO_BANDEJA` (bandeja, webhook del bot) | |

El rol `conversation` (`deploy/conversation-db-init.sql`) no puede leer `crm`, no puede crear
esquemas y tiene tope de 25 conexiones: un fallo del bot no deja al CRM sin base. Dentro de la red
de compose los dos dominios apuntan al propio Caddy, así que el CRM y el bot se llaman con TLS y
certificado válido sin salir de la máquina.

Todo va en el perfil `chatbot` de `compose.yaml`: sin `COMPOSE_PROFILES=chatbot`, la instancia
arranca exactamente lo de siempre. El despliegue automático tampoco lo enciende: cambia la imagen
de `app` y `agent`, no el compose ni el `.env` de la máquina.

## Antes de encender

1. **Respaldo** con `respaldo.sh`. Desde aquí ese respaldo lleva los dos esquemas.
2. **DNS:** `DOMINIO_BANDEJA` (p. ej. `atencion.<dominio>`) resolviendo a la IP de la instancia.
3. **Archivos en `/home/ec2-user/renaser`:** `compose.yaml`, `Caddyfile.chatbot` y
   `conversation-db-init.sql` de este directorio, y la bandeja compilada
   (`cd conversation-ui && npx ng build`; copiar `dist/conversation-ui/browser/` a `./bandeja`).
4. **Imagen del bot:** el CI aún no la construye. `docker build --platform linux/amd64 -t
   renaser-conversation:local conversation-service` en la máquina del equipo y llevarla (o subirla a
   ECR y poner `IMAGEN_CONVERSACION`).
5. **`.env`:** la sección «chatbot nuevo» de `env.ejemplo`. El token, el secreto y el número de
   Meta son los mismos del CRM; no hay credenciales nuevas de Meta.

## Encender en SOMBRA (el bot decide, no envía nada)

```bash
# En el .env: COMPOSE_PROFILES=chatbot y CADDYFILE=Caddyfile.chatbot
docker compose up -d                     # crea el rol, migra el bot, arranca API y worker
docker compose restart caddy             # lee Caddyfile.chatbot
docker compose ps                        # conversation-api healthy; db-init y migrar «exited (0)»
```

Dar de alta la cuenta del número en SOMBRA y la credencial con la que el CRM le entrega sus
envíos, dentro del contenedor del bot (código del propio servicio):

```bash
docker compose exec -T -e CUENTA=<uuidv7> -e PNID=<WHATSAPP_PHONE_NUMBER_ID> conversation-api \
  /app/.venv/bin/python - <<'PY'
import os; from uuid import UUID
from renaser_conversacion.settings import Settings
from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
cuenta = UUID(os.environ["CUENTA"]); store = Almacen(Settings()); store.abrir()
with store.conexion() as con:
    con.execute("INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase) VALUES(%s,'renaser',%s,'SOMBRA')",
                (cuenta, os.environ["PNID"]))
print(Autenticacion(store).alta_servicio("renaser", ["channel:send"], [cuenta]))
PY
```

El token impreso va en `RENASER_CONVERSACION_ENVIOS_TOKEN`; en el `.env`,
`RENASER_CONVERSACION_ENVIOS_HABILITADO=true` y
`RENASER_CONVERSACION_ENVIOS_NUMEROS='[{"phone_number_id":"<PNID>","account_id":"<cuenta>","fase":"SOMBRA"}]'`.
Luego `docker compose up -d app`. El log de `app` dice `conversacion.envios fase=SOMBRA`.

**Comprobar:** cada mensaje que manda el CRM deja en el bot un envío `RECHAZADO modo_sombra` y
nada más. El webhook de Meta sigue en `https://DOMINIO/webhooks/whatsapp`.

```sql
SELECT origen, estado, motivo, count(*) FROM conversacion.envio GROUP BY 1,2,3;
SELECT count(*) FROM pg_stat_activity WHERE usename = 'conversation';   -- lejos de 25
```

## Pasar a NUEVO (el bot nuevo reemplaza al viejo)

Sigue `chatbot-corte-retorno.md`, sin saltarse pasos. En esta instalación, además: la fase cambia
en `cuenta_canal` **y** en `RENASER_CONVERSACION_ENVIOS_NUMEROS`, y en la app de Meta el webhook
pasa a `https://DOMINIO_BANDEJA/webhooks/whatsapp` (mismo token de verificación). Un solo
emisor por número en todo momento.

## Volver atrás

- **A LEGADO** (el bot viejo vuelve a contestar): webhook de Meta a `https://DOMINIO/webhooks/whatsapp`,
  fase LEGADO en los dos lados (RETORNO de `chatbot-corte-retorno.md`).
- **Apagar el bot:** quitar `COMPOSE_PROFILES` y `CADDYFILE` del `.env`,
  `docker compose stop conversation-api conversation-worker` y `docker compose restart caddy`. El
  esquema `conversacion` queda intacto; el CRM no lo usa.
- **Borrarlo del todo** (solo con decisión expresa, borra el historial del bot):
  `DROP SCHEMA conversacion CASCADE; DROP ROLE conversation;` con el usuario dueño.

## Respaldos

`respaldo.sh` vuelca toda la base `renaser`: CRM y bot juntos. Para restaurar uno sin tocar el
otro: `pg_restore`/`psql` con `-n crm` o `-n conversacion` sobre un volcado con `pg_dump -Fc`.
`respaldo-conversacion.sh` es para la base aparte y aquí no aplica.

## Modelo y conocimiento

Con `CONVERSATION_MODEL_MODE=real` el bot contesta con DeepSeek (`deepseek-flash`, thinking apagado),
pero **solo afirma lo que el CRM publica**: el worker lee cada minuto el feed
`/api/integraciones/conversacion/v1/publicaciones` (eventos vigentes con sede, días y horas; campañas)
y lo guarda como conocimiento. Lo que no está publicado (precios, por ejemplo) pasa a una persona.
Para eso la credencial del CRM necesita `crm:knowledge:read` y los eventos en su lista `eventos`.

Sin presupuesto vigente el bot no llama al modelo y deriva. Fijar el tope del mes:

```bash
docker compose exec conversation-worker /app/.venv/bin/python tools/presupuesto.py --ambito renaser --usd 10
```

Referencia del ensayo: ~2 s y ~0,006 USD por respuesta (tarifa estimada 0,002 USD/1k tokens).

## Captación al CRM

Lo que capta el flujo de redes llega a la ficha como con el bot de Spring: la red deja un
interesado REDES con su etiqueta (`instagram`, `facebook`, `tiktok`), el nombre va a ese interesado y
la ciudad queda como etiqueta y nota «bot (redes)». A un asistente no se le crea interesado, y
repetir el mismo dato no duplica notas. Necesita `crm:capture` en la credencial del CRM.

## Antes de NUEVO

- **NUEVO contesta a cualquiera que escriba** (decisión de Ricardo del 2026-10-13: sin lista de
  números del equipo).
- **Meta 131042** (método de pago): sin él fallan las plantillas (agenda, QR) en cualquier fase.
- **El CRM de producción tiene que venir de esta rama** (endpoints de integración y V24–V29): hoy
  despliega `main`.

## Prueba local

Probado el 2026-10-13 con este compose y un override solo local (puertos en loopback, canal falso
en los dos lados, CA interna de Caddy para `crm.localhost` y `bandeja.localhost`): una base con
`crm` en V29 y `conversacion` con sus 34 tablas; el rol del bot sin acceso a `crm`; SOMBRA (el
menú del bot viejo reflejado como `RECHAZADO modo_sombra`); NUEVO (captación «vengo de Instagram»
→ nombre → ciudad → enlace del grupo, sin envíos del CRM), y el bot llamando al CRM por TLS
(credencial correcta aceptada, falsa con 401). API + worker ≈ 95 MB; 2 conexiones del bot.
