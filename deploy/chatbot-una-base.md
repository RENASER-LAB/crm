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
| Atención humana: Consola del equipo (spec 011) | «Conversaciones» del CRM → `https://DOMINIO/api/bandeja/*` (clave del panel) → `/v1/*` del bot | el equipo |

Desde la spec 011 se atiende **solo** desde la consola del CRM: la bandeja aparte y su puerto propio se retiraron
(decisión del dueño del 14/10/2026). El bot sigue atendiendo aunque el CRM esté caído; la atención humana se
reanuda cuando el CRM vuelve (lo pendiente sigue en «Esperan a una persona»).

El rol `conversation` (`conversation-db-init.sql`) no puede leer `crm`, no puede crear esquemas y
tiene tope de 25 conexiones. Dentro de la red de compose el dominio apunta al propio Caddy: CRM y bot
se llaman con TLS sin salir de la máquina. Todo va en el perfil `chatbot`; sin él, la instancia
arranca lo de siempre, y el despliegue automático solo cambia la imagen del CRM.

## Requisitos

1. El CRM desplegado trae la integración (Flyway en **V32**): se fusiona la rama del chatbot a `main`
   y el CI lo despliega. `chatbot.remoto.sh` lo comprueba y se detiene si no.
2. En el `.env` de la instancia ya existen `WHATSAPP_PHONE_NUMBER_ID`, `WHATSAPP_TOKEN`,
   `META_APP_SECRET`, `WEBHOOK_VERIFY_TOKEN` y `DEEPSEEK_API_KEY`: el bot usa los mismos.
3. Para el alta manual con `sombra`, la instancia debe haber recibido los archivos del despliegue
   automático. Ese paso crea `PORTERO_SERVICIO_TOKEN` si falta y distribuye el script de alertas. Con la URL
   predeterminada del portero, el trabajador de envíos necesita esa credencial para arrancar.

## Arranque del agente de WhatsApp

Con el perfil `chatbot`, cada despliegue del bot arranca `conversation-api`, `conversation-worker`
y `conversation-agente` con la misma imagen. Con `CONVERSATION_AGENTE_MODO=real`, el despliegue espera
que la API esté sana y comprueba que los dos trabajadores sigan en marcha diez segundos después,
sin reinicios. Esto comprueba el arranque del trabajador, sin enviar mensajes ni llamar al modelo.
Si falla, la actualización automática y la acción `actualizar` intentan restaurar la imagen anterior,
vuelven a comprobarla y marcan el despliegue como fallido. Las alertas avisan si el agente se cae después.

Si el modo queda vacío o es `apagado`, el contenedor termina con código 0 y no se exige que siga activo.
El despliegue conserva la configuración de cada número.

## Encender (desde tu máquina)

```bash
PERFIL=prod INSTANCIA=i-... ./deploy/encender-chatbot.sh sombra    # el bot decide y NO envía
PERFIL=prod INSTANCIA=i-... ./deploy/encender-chatbot.sh nuevo     # el bot nuevo contesta a todos
PERFIL=prod INSTANCIA=i-... ./deploy/encender-chatbot.sh retorno   # webhook al CRM: guarda y NO contesta solo
PERFIL=prod INSTANCIA=i-... ./deploy/encender-chatbot.sh estado
```

`sombra` construye la imagen del bot con los archivos de deploy dentro, la sube a ECR
(`renaser-conversation`) y, por SSM, en la instancia: respalda `compose.yaml`, `Caddyfile` y `.env`
(`*.antes-chatbot-<hora>`), deja los archivos nuevos, completa el `.env` (clave del rol, credenciales
CRM ↔ bot, DeepSeek si `DEEPSEEK_API_KEY` es válida), crea rol y esquema, migra, arranca API y
worker, da de alta el número en SOMBRA, valida el Caddyfile y reinicia CRM y Caddy (~1 minuto).
Es idempotente: **repetirlo tras crear un evento** actualiza la lista de eventos que el bot puede
operar. Con el CRM en **V37 o más** (spec 011) ya no hace falta: la credencial del bot hacia el CRM
lleva `"eventos":"*"` y el CRM la resuelve contra sus eventos en cada petición (con un CRM anterior la
lista sigue siendo explícita, porque ese CRM no arranca con `"*"`). La
[Consola del equipo](#consola-del-equipo) no tiene acción: se activa sola.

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
  RENASER» se escriben en Ajustes → «Lo que el bot sabe en general» y el CRM las publica por el mismo
  feed (`faq:<id>`).
- **Postulantes de EX (spec 007):** apagado (`CONVERSATION_EX_MODE=disabled`); sus variables
  `CONVERSATION_EX_*` en el `.env`, como en `deploy/env.ejemplo`.
- Tope de IA: `CONVERSATION_PRESUPUESTO_MODELO_USD_MES` (10 USD por defecto), asegurado cada mes.
  Referencia: ~2 s y ~0,005 USD por mensaje que pasa por la IA.
- **Antes de cada cambio**, los 110 escenarios: `python tools/escenarios_whatsapp.py --jar … --llaves …
  --clave-modelo-de … [--con-evento]` (CRM real, DeepSeek y canal falso).

## Consola del equipo

Desde la spec 011 el equipo atiende al bot nuevo en la pantalla «Conversaciones» del CRM, sin otro
usuario ni otra contraseña. La consola llama a `/api/bandeja/*` del CRM y el CRM llama a `/v1/*` del
bot con su **credencial de servicio** (la misma de los envíos, `RENASER_CONVERSACION_ENVIOS_TOKEN`), en
nombre de un operador fijo: **`consola`** (en pantalla, «Consola del equipo»). El bot sigue siendo el
dueño de mensajes, tomas y seguimientos; el CRM no guarda copia de nada.

**Se activa sola al desplegar.** No hay acción ni variables de la bandeja:

1. **El bot** (`infraestructura/consola.py`): su worker, al arrancar y luego cada minuto, se asegura de
   que exista el operador `consola` en la cuenta de `CONVERSATION_CRM_CUENTAS` (contraseña aleatoria que
   no se guarda: nadie puede entrar como «consola») y de que la credencial del CRM tenga los permisos de
   la bandeja y no venza (365 días, renovada sola cuando le quedan menos de 300). La credencial es la de
   `CONVERSATION_CONSOLA_TOKEN`, que compose llena con `RENASER_CONVERSACION_ENVIOS_TOKEN` (si no existe
   en la base, la crea); con un compose anterior, la única vigente con `channel:send` de esa cuenta.
   Idempotente: reiniciar no duplica nada y solo se escribe (y se audita) lo que cambia.
2. **El CRM**: si tiene la dirección y la credencial de los envíos, enciende la bandeja y le pregunta al
   bot una vez en nombre de quién actúa (`GET /v1/consola` → operador y cuenta). Sin bot, la consola dice
   «sin conexión»; en `dev` sin bot, la bandeja de ejemplo.

| Pieza | Para qué | Permisos |
| --- | --- | --- |
| Operador `consola` en el bot | a su nombre quedan tomas, respuestas y seguimientos | `chat:read chat:assign chat:send followup:read followup:write` |
| Credencial de servicio del CRM (Bearer) | envíos del CRM y consola; 365 días, renovada sola | `channel:send` + las del operador + `metrics:read` + `policy:write` (calendario de contacto, spec 012) + `crm:capturas` (leer y resolver las capturas de pago, spec 042); se agregan solos al arrancar el bot; **sin** `knowledge:publish` |
| `/api/bandeja*` en `@interno` de `crm.caddy` | la clave del panel delante del proxy: sin ella cualquiera leería y contestaría como la consola | — |

`sombra` comprueba que `https://DOMINIO/api/bandeja/estado` **sin clave responda 401**; si no, deja
`RENASER_CONVERSACION_BANDEJA_HABILITADA=false` (la consola apagada) en vez de dejarla abierta. `estado`
muestra esa misma línea (`consola /api/bandeja sin clave → 401`). En la auditoría del bot, el alta y los
cambios quedan como `consola:operador_alta`, `consola:operador_permisos`, `consola:credencial_alta` y
`consola:credencial` (actor `sistema:consola`).

Para tener en cuenta:

- **Qué queda registrado.** En la auditoría del bot, cada toma, devolución o cierre (`atencion:*`) y
  cada respuesta (`mensaje:manual`) llevan `datos.operador_id` = el operador `consola`, con fecha y hora:
  `select accion, datos->>'operador_id', created_at from conversacion.auditoria order by created_at desc limit 5`.
  No hay identidad por persona: quien tenga la clave del panel actúa como «Consola del equipo».
- **Rotar la credencial.** Poner otro `RENASER_CONVERSACION_ENVIOS_TOKEN` en el `.env` (`openssl rand -hex 32`),
  revocar la anterior (`update conversacion.credencial_servicio set revocada = true, revision = revision + 1
  where token_hash = '<sha256 del token viejo>'`) y `docker compose up -d conversation-api conversation-worker app`:
  el bot crea la nueva con sus permisos en el primer minuto. Una credencial u operador revocados no se
  reactivan solos. La lista de conversaciones empieza de nuevo (los cursores van ligados a la credencial);
  no se pierde nada.
- **Conversaciones que tomó un operador de la bandeja aparte.** La consola las ve como «La tiene otra
  persona» (`responsable_ajeno`) y no puede contestarlas. En el corte se sueltan: paso 4 de
  [chatbot-corte-retorno.md](chatbot-corte-retorno.md#5-retiro-de-la-bandeja-aparte-spec-011).
- **Apagar solo la consola.** `RENASER_CONVERSACION_BANDEJA_HABILITADA=false` en el `.env` y
  `docker compose up -d app`. El bot sigue atendiendo igual.

### FAQ heredadas de la bandeja aparte (una vez)

Lo que el bot sabe en general se edita en Ajustes → «Lo que el bot sabe en general» y lo publica el CRM por su
feed (`faq:<id>`). Si antes se publicaron FAQ desde la bandeja aparte (fuente `consola`), seguirían vigentes en el
bot sin que nadie pudiera cambiarlas. Antes de retirar la bandeja, se cuentan y, si hay alguna, se pasan al CRM:

```bash
# Contar (no cambia nada):
docker compose exec -T -e CRM_DB_URL="postgresql://$DB_USER:$DB_PASSWORD@db:5432/renaser" conversation-api \
  /app/.venv/bin/python tools/importar_faq_bandeja.py
# Si salió 1 o más: importar al CRM y retirarlas en el bot.
docker compose exec -T -e CRM_DB_URL="postgresql://$DB_USER:$DB_PASSWORD@db:5432/renaser" conversation-api \
  /app/.venv/bin/python tools/importar_faq_bandeja.py --aplicar
```

Con `--aplicar`, cada FAQ queda en `crm.conocimiento_faq` con `importada_de` = `consola/<entidad>` (y su
`FAQ_PUBLICADA` en la auditoría), y en el bot se retira con un tombstone de su misma fuente y entidad (revisión
siguiente, aprobada por `importada-al-crm`), con una credencial `knowledge:publish` que el propio paso revoca. En
≤ 60 s el bot contesta con la versión del CRM y la FAQ dice «El bot ya la conoce». Repetirlo no duplica nada.
Ensayado en local el 14/10 (pila de la paridad): la vieja «de 9 a 5» dejó de salir y, tras cambiarla en el CRM, el
bot respondió la versión nueva. La bandeja no guardaba la pregunta: se toma de la primera palabra (se puede
cambiar en Ajustes).

## Operadores del bot

Con la bandeja aparte retirada, el único operador que hace falta es `consola` (lo crea el bot solo,
arriba). Los operadores personales que se dieron de alta para la bandeja ya no tienen dónde
entrar: se revocan con `tools/operadores.py revocar <operador_id>` después de devolver al bot lo que
tuvieran tomado (`select id, login from conversacion.operador where activo and login <> 'consola'`).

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
`sombra` (salud 200 en CRM, bot y la bandeja de entonces; el menú de Java reflejado como `RECHAZADO modo_sombra`),
`nuevo` por **la misma URL del webhook** («qué eventos hay» respondido por DeepSeek con el evento del
CRM; captación completa con Rosa Pérez como interesado REDES y etiquetas instagram y cusco; el CRM sin
envíos propios) y `retorno` (en esa fecha Java volvía a contestar; desde el 14 oct el CRM ya no
contesta solo).
