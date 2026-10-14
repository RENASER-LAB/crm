# Chatbot nuevo en la misma instancia, la misma base y el mismo dominio del CRM

El servicio de conversaciones (specs/002) corre junto al CRM en el EC2: **una sola base** (`renaser`),
**un solo Caddy** y **el mismo dominio**. No hace falta DNS nuevo ni tocar la app de Meta.
`conversation-prod.compose.yaml` (base y Caddy propios) queda para una instancia aparte.

| Pieza | Dónde | Dueño |
| --- | --- | --- |
| Tablas del CRM | base `renaser`, esquema `crm` | usuario del CRM (`DB_USER`), Flyway |
| Tablas del bot | base `renaser`, esquema `conversacion` | rol `conversation`, migraciones del bot |
| CRM ↔ bot | solo HTTPS: `https://DOMINIO/api/integraciones/conversacion/v1` y `https://DOMINIO/v1/*` | nunca SQL |
| Webhook de Meta | la URL de siempre, `https://DOMINIO/webhooks/whatsapp` | Java, o el bot en NUEVO |
| Bandeja | `https://DOMINIO:8443` (mismo certificado) | operadores |

El rol `conversation` (`conversation-db-init.sql`) no puede leer `crm`, no puede crear esquemas y
tiene tope de 25 conexiones. Dentro de la red de compose el dominio apunta al propio Caddy: CRM y bot
se llaman con TLS sin salir de la máquina. Todo va en el perfil `chatbot`; sin él, la instancia
arranca lo de siempre, y el despliegue automático solo cambia la imagen del CRM.

## Requisitos

1. El CRM desplegado trae la integración (Flyway en **V32**): se fusiona la rama del chatbot a `main`
   y el CI lo despliega. `chatbot.remoto.sh` lo comprueba y se detiene si no.
2. **Puerto 8443** abierto en el grupo de seguridad de la instancia (solo para la bandeja).
3. En el `.env` de la instancia ya existen `WHATSAPP_PHONE_NUMBER_ID`, `WHATSAPP_TOKEN`,
   `META_APP_SECRET`, `WEBHOOK_VERIFY_TOKEN` y `DEEPSEEK_API_KEY`: el bot usa los mismos.

## Encender (desde tu máquina)

```bash
PERFIL=prod INSTANCIA=i-... ./deploy/encender-chatbot.sh sombra    # el bot decide y NO envía
PERFIL=prod INSTANCIA=i-... ./deploy/encender-chatbot.sh nuevo     # el bot nuevo contesta a todos
PERFIL=prod INSTANCIA=i-... ./deploy/encender-chatbot.sh retorno   # webhook al CRM: guarda y NO contesta solo
PERFIL=prod INSTANCIA=i-... ./deploy/encender-chatbot.sh estado
```

`sombra` construye la imagen del bot con la bandeja y los archivos de deploy dentro, la sube a ECR
(`renaser-conversation`) y, por SSM, en la instancia: respalda `compose.yaml`, `Caddyfile` y `.env`
(`*.antes-chatbot-<hora>`), deja los archivos nuevos, completa el `.env` (clave del rol, credenciales
CRM ↔ bot, DeepSeek si `DEEPSEEK_API_KEY` es válida), crea rol y esquema, migra, arranca API y
worker, da de alta el número en SOMBRA, valida el Caddyfile y reinicia CRM y Caddy (~1 minuto).
Es idempotente: **repetirlo tras crear un evento** actualiza la lista de eventos que el bot puede
operar.

`nuevo` pone la cuenta del bot en NUEVO, manda el webhook al bot (`WEBHOOK_AL_BOT` en el `.env`,
Caddy lo enruta) y reinicia el CRM en NUEVO: desde ahí el CRM no llama a Meta y le entrega al bot sus
envíos (agenda, QR). `retorno` hace lo inverso, pero **el CRM ya no tiene bot propio** (se quitó el
14 oct, `docs/limpieza-bot-antiguo.md`): en `retorno` el CRM guarda cada mensaje, sigue procesando
CONFIRMO/NO_PODRE, los Flows y la baja, y nadie recibe respuesta automática; el equipo contesta desde
`/conversaciones`.

## Cómo se comporta

- **La IA entiende, el código actúa.** DeepSeek (`deepseek-flash`) lee cada mensaje, con el historial
  reciente, y elige una acción: RESPONDER (con una publicación aprobada), SALUDO, EVENTOS, INSCRIBIR,
  TERCERO, PERSONA, RECLAMO, CORTESIA, BAJA u OTRO. El texto de cada acción es fijo
  (`dominio/menu.py`): la IA no redacta lo que se envía ni inventa precios o fechas. No hay una regla
  por frase: cualquier forma de pedir algo cae en su acción.
- **Guarda los datos solo.** De cualquier mensaje («soy Ana de Cusco», «Ana Torres», «desde Lima») toma
  nombre, ciudad e interés si son de la propia persona; llegan a la ficha del CRM (interesado,
  etiquetas, nota).
- **No se cierra.** Lo que no sabe responde con el menú y la opción «🙋 Una persona». Solo pasa al
  equipo si se pide, si es un reclamo o si llega una imagen o un documento; y si nadie del equipo la
  toma, cuando la persona vuelve a escribir pasados `CONVERSATION_DEVOLVER_AL_BOT_MIN` (10) minutos la
  retoma el bot.
- **Lo determinista:** la baja (escrita tal cual), los botones del menú y 1-2-3, el saludo simple, la
  captación desde redes paso a paso y la inscripción por botones del CRM.
- **Conocimiento:** eventos vigentes del feed del CRM cada minuto; precios, formas de pago o «qué es
  RENASER» se publican como preguntas frecuentes desde la bandeja (`knowledge:publish`).
- **Postulantes de EX (spec 007):** apagado (`CONVERSATION_EX_MODE=disabled`); sus variables
  `CONVERSATION_EX_*` en el `.env`, como en `deploy/env.ejemplo`.
- Tope de IA: `CONVERSATION_PRESUPUESTO_MODELO_USD_MES` (10 USD por defecto), asegurado cada mes.
  Referencia: ~2 s y ~0,005 USD por mensaje que pasa por la IA.
- **Antes de cada cambio**, los 110 escenarios: `python tools/escenarios_whatsapp.py --jar … --llaves …
  --clave-modelo-de … [--con-evento]` (CRM real, DeepSeek y canal falso).

## Operadores de la bandeja

```bash
docker compose exec conversation-api /app/.venv/bin/python tools/operadores.py alta <login> \
  --ambito renaser --cuenta <cuenta> --scope chat:read --scope chat:assign --scope chat:send \
  --scope knowledge:publish --scope metrics:read --scope followup:read --scope followup:write
```

La contraseña se pide por teclado (`docker compose exec` con terminal) y se guarda solo como hash:
no hay usuario ni contraseña por defecto, y nadie puede recuperarla después. `<cuenta>` es el UUID de
`CONVERSATION_CRM_CUENTAS` en el `.env`. Sin `chat:assign` el operador no puede tomar una
conversación, y sin tomarla la bandeja no le deja responder.

## Volver atrás

- **Que el bot nuevo deje de contestar:** `encender-chatbot.sh retorno`. Ojo: ya no hay bot de Java que
  tome el relevo; los mensajes quedan en `/conversaciones` para que los conteste una persona.
- **Apagar el bot:** quitar `chatbot` de `COMPOSE_PROFILES`, `CADDYFILE` y
  `RENASER_CONVERSACION_ENVIOS_HABILITADO` del `.env`, `docker compose stop conversation-api
  conversation-worker` y `docker compose up -d app caddy`. O restaurar los `*.antes-chatbot-<hora>`.
- **Borrarlo del todo** (borra el historial del bot): `DROP SCHEMA conversacion CASCADE; DROP ROLE
  conversation;` con el usuario dueño.

## Respaldos

`respaldo.sh` vuelca toda la base `renaser`: CRM y bot juntos. Para restaurar uno sin tocar el otro,
`pg_dump -Fc` y `pg_restore -n crm` o `-n conversacion`.

## Prueba local (2026-10-13)

Simulada una instancia con el compose y el Caddyfile de `main`, el CRM ya en V32 y canal falso:
`sombra` (salud 200 en CRM, bot y bandeja; el menú de Java reflejado como `RECHAZADO modo_sombra`),
`nuevo` por **la misma URL del webhook** («qué eventos hay» respondido por DeepSeek con el evento del
CRM; captación completa con Rosa Pérez como interesado REDES y etiquetas instagram y cusco; el CRM sin
envíos propios) y `retorno` (en esa fecha Java volvía a contestar; desde el 14 oct el CRM ya no
contesta solo).
