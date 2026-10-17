# Automatizaciones de redes: guía de operación

Para quien opera (Ricardo y el equipo). Spec: `specs/Draft/014-redes-automatizaciones/`. Cuando alguien comenta «CATÁLOGO» en
un reel de Instagram o en una publicación de la Página de Facebook, el sistema responde en público con una variación
aprobada, manda por mensaje privado el recurso con un botón a WhatsApp, y deja a la persona en el CRM con su campaña y
etiqueta. Después la conversación sigue en el bot, igual que en WhatsApp.

Se entrega **completo**: Instagram con todas las cuentas del equipo, Facebook/Messenger, salud por cuenta y embudo por
publicación. No hay piloto ni etapa de medición previa; la seguridad está en dos cosas: el **interruptor por cuenta** y
el **arranque al 80 % del tope de Meta** (más abajo). TikTok queda en «enlace/QR a WhatsApp» hasta que TikTok apruebe el
acceso a mensajes.

## 1. Lo que hace solo el despliegue

Al fusionar a `main`, el flujo `.github/workflows/desplegar.yml` hace, en este orden (nadie ejecuta nada a mano):

1. Pruebas (web, CRM, agente). Si fallan, no se despliega nada.
2. Construye y sube la imagen del CRM a ECR.
3. **Copia a la instancia los archivos de `main`** (`compose.yaml`, `Caddyfile`, `crm.caddy`, `Caddyfile.chatbot`, y los
   scripts de alertas y respaldos), los **valida** (`docker compose config`, `caddy validate`) y **recrea Caddy**
   (`crm.caddy` va montado como archivo: recargar no lo relee). Comprueba que `/api/bandeja/estado`, `/api/admin/eventos` y
   `/api/asistentes` respondan **401 sin clave** y que `/interno/*` responda 404. Si algo falla devuelve los archivos
   anteriores, recrea Caddy otra vez y **el despliegue falla** sin seguir.
4. Comprueba lo mismo **desde fuera** (lo que ve Internet). Si falla, revierte.
5. Actualiza el CRM (`actualizar-desde-ecr.sh`, que vuelve a la imagen anterior si no queda sano).
6. Agente, bot y portero, cada uno aparte y **sin poder tumbar al CRM**: pruebas del bot con base desechable → imagen
   (una sola, para el bot y el portero) → bot (migra su esquema; si no queda sano vuelve a la imagen anterior) → portero
   (si no queda sano se deja parado; WhatsApp no se toca).
7. Generador de landings, como antes.
8. Al copiar los archivos también se dejan programadas las **alertas** (cada 5 min) y los **respaldos** (cada hora).

Si el paso 3 o 4 falla, el correo de GitHub lo dice y el CRM sigue como estaba. Los pasos 6 y 7 en rojo no afectan al CRM:
se leen en el registro del flujo.

## 2. Pasos que sí son tuyos

| Cuándo | Qué | Dónde |
|---|---|---|
| Antes de nada | Subir la instancia a `t3.medium`, con la IP elástica primero, fuera de un día de evento | `deploy/subir-a-t3-medium.md` |
| Una vez | Para recibir avisos, `ALERTAS_SNS_TOPIC` (o `ALERTAS_WEBHOOK_URL`). `CUBO_RESPALDO` ya no: el despliegue lo pone (`s3://s3-crm-renaser/respaldos`) si no existe | §3 y §4 |
| Una vez | Poner `RENASER_REDES_META_TOKEN` (el token de System User) y `META_APP_SECRET_IG` = `META_APP_SECRET_FB` (la clave de la app principal) en el `.env` del servidor: nunca en el repo | §5 |
| Una vez por cuenta | En la consola, Cuentas ▸ Conectar ▸ elegir la cuenta (no hay que pegar nada) | §6 |
| Una vez en Meta | La lista de abajo | §5 |

Los demás secretos internos (`PORTERO_SERVICIO_TOKEN`, `PORTERO_BOT_TOKEN`, `REDES_CLAVE_TRANSITO`,
`RENASER_REDES_AUTOMATIZACION_CLAVE_CIFRADO`, `META_WEBHOOK_VERIFY_TOKEN`) los genera el despliegue si faltan, y también agrega
`CUBO_RESPALDO=s3://s3-crm-renaser/respaldos` al `.env` si no está (nunca pisa un valor ya puesto). Para ver el de verificación del webhook, una vez, en la instancia: `grep META_WEBHOOK_VERIFY_TOKEN
/home/ec2-user/renaser/.env`.

## 3. Alertas

`deploy/alertas.sh` corre cada 5 minutos en la instancia. Solo lee. Avisa de:

- **Servicio caído** o sin latido sano: CRM, base, Caddy, bot, worker, portero.
- **Cola del portero**: más de 200 envíos pendientes en una cuenta, o creciendo en tres revisiones seguidas; envíos
  «despachando» atascados más de 10 min; eventos recibidos sin procesar más de 10 min.
- **Cuenta sin token**: `REQUIERE_RECONEXION` (Meta rechazó el token). El token de Página de un System User no vence: no hay
  avisos de vencimiento ni renovación.
- **Respaldo del bot** que lleva más de 3 horas sin subirse, o sin `CUBO_RESPALDO`.
- **Disco** al 85 %.

Cada alerta se repite como mucho cada 6 horas y avisa «recuperado» cuando se arregla. Siempre queda en
`/home/ec2-user/renaser/.estado/alertas.log`. Para recibirlas fuera de la máquina (una vez):

- **Correo (SNS):** en AWS → SNS → crear tema → suscribir tu correo y confirmar el mensaje que llega → copiar el ARN del tema
  a `ALERTAS_SNS_TOPIC=` en el `.env`. El rol de la instancia necesita `sns:Publish` sobre ese tema.
- **O un chat:** `ALERTAS_WEBHOOK_URL=` con la URL de un webhook entrante (Slack, Discord…). Recibe `{"text": "…"}`.

Ajustes opcionales en el `.env`: `COLA_MAX`, `TOKEN_DIAS_AVISO`, `RESPALDO_MAX_H`, `DISCO_MAX_PCT`, `ALERTAS_REPETIR_H`.

## 4. Respaldos y restaurar

- **Bot y portero** (esquema `conversacion`, incluye las tablas `portero_*`): `deploy/respaldo-bot.sh`, cada hora, a
  `$CUBO_RESPALDO/bot/conversacion-AAAAMMDDTHHMMSSZ.dump`. Comprueba que el volcado se lee antes de subirlo y borra lo
  de más de `RETENCION_DIAS` (30). El ciclo de vida ya existe en el cubo (`respaldos/` expira a los 35 días) y el rol de la instancia solo puede listar, leer,
  escribir y borrar bajo `respaldos/*`.
- **CRM** (esquema `crm`, con las cuentas y reglas de redes): `deploy/respaldo.sh`, cada hora. Si ya tenías ese cron,
  no se duplica.
- Perder la instancia es lo grave: los volúmenes de Docker no sobreviven. Con estos dos archivos se rehace todo.

### Ensayo de restauración (hazlo una vez al mes y tras el primer despliegue)

Restaura en una base de prueba y no toca la real. En la instancia:

```
cd /home/ec2-user/renaser
aws s3 ls "$CUBO_RESPALDO/bot/" | tail -3                                  # elige el más reciente
aws s3 cp "$CUBO_RESPALDO/bot/conversacion-….dump" /tmp/ensayo.dump
docker run -d --name ensayo-pg -e POSTGRES_PASSWORD=ensayo postgres:16 && sleep 6
docker exec ensayo-pg psql -U postgres -c "create database ensayo"
docker exec -i ensayo-pg pg_restore --no-owner -U postgres -d ensayo < /tmp/ensayo.dump
docker exec ensayo-pg psql -U postgres -d ensayo -Atc \
  "select (select count(*) from conversacion.portero_cuenta) as cuentas, (select count(*) from conversacion.conversacion) as conversaciones"
docker rm -f ensayo-pg && rm /tmp/ensayo.dump
```

Está bien si salen números parecidos a los de producción (`select count(*) …` en la base real). Anota la fecha en la
bitácora.

### Restaurar de verdad (pérdida de datos del bot)

1. `docker compose stop conversation-worker portero conversation-api` (WhatsApp deja de responder: avisa al equipo).
2. Entra a la base real y borra el esquema dañado: `docker compose exec db psql -U $DB_USER -d renaser -c "drop schema conversacion cascade"`.
3. Restaura: `docker compose exec -T db pg_restore -U $DB_USER -d renaser < /tmp/elegido.dump` (el dump trae el esquema
   y su dueño `conversation`; si falta el rol, `docker compose up conversation-db-init` lo crea).
4. `docker compose up -d conversation-api conversation-worker portero` y revisa `./alertas.sh`.

## 5. Lo que haces una vez en Meta

Instagram se conecta con la variante **«Instagram API with Facebook Login»** (`graph.facebook.com`), igual que Facebook:
**un solo token permanente de System User** maneja las cuentas de Instagram y las Páginas, sin iniciar sesión y sin
caducidad. No hay OAuth. Cada cuenta de Instagram profesional tiene que estar vinculada a una Página.

1. **El token.** Es el de la app principal (1666094108558405), de un usuario del sistema del portafolio comercial, con los
   activos asignados (las Páginas y sus cuentas de Instagram) y estos permisos: `instagram_basic`,
   `instagram_manage_comments`, `instagram_manage_messages`, `pages_show_list`, `pages_read_engagement`,
   `pages_manage_metadata`, `pages_messaging` y `pages_manage_engagement`. Ponlo en el `.env` del servidor como
   `RENASER_REDES_META_TOKEN` (ya existe: lo usa la sección de métricas de Redes). Si ese token es solo de lectura, la consola lo dice y pide
   pegar el de System User con los permisos de mensajería. No se le da rol en la app a ninguna persona.

   Nota honesta: con esto basta el acceso estándar para las cuentas de la propia empresa, pero si al probar con la primera
   cuenta real no llegan los webhooks de comentarios o DMs de personas comunes, hay que pedir Acceso Avanzado o hacer la
   revisión de la app para `instagram_manage_comments`, `instagram_manage_messages`, `pages_messaging` y
   `pages_read_engagement`.
2. **Webhooks de la app principal** (producto Webhooks). Dos objetos, los dos con la **misma URL del portero**
   (`https://<dominio>/webhooks/instagram` para Instagram y `https://<dominio>/webhooks/messenger` para la Página) y el
   token de verificación (el de §2):
   - objeto **Instagram**: campos `comments`, `messages`, `messaging_postbacks` y `mentions`;
   - objeto **Page**: campos `feed`, `messages` y `messaging_postbacks`.

   (Meta no deja elegir los campos de Instagram al suscribir la Página por API: se eligen aquí, en el panel.)
3. **La clave de la app.** Los webhooks de las dos variantes se firman con la clave secreta de la **app principal**:
   `META_APP_SECRET_IG` = `META_APP_SECRET_FB` = esa clave (Configuración de la app ▸ Básica). El portero sigue leyendo las
   dos variables; son solo configuración y valen lo mismo. No hace falta el id de la app ni su secreto en el CRM.
4. Publica la URL de política de privacidad y la de eliminación de datos.
5. Pasa la app a «Live» cuando quieras dejar el modo desarrollo (en modo desarrollo solo llegan eventos de cuentas con rol).
6. Verificación del negocio: solo si algún día quieres cuentas ajenas.

Al conectar una cuenta, el CRM suscribe la app a su Página (`POST /{page-id}/subscribed_apps`, campos `messages`,
`messaging_postbacks`, `feed` y `mention`); con eso llegan los webhooks de la Página y de su Instagram vinculado.

**Instagram que ya estaba conectado con Instagram Login.** Al desplegar, esas cuentas quedan en «Requiere reconexión» y
apagadas (su token de `graph.instagram.com` no sirve en `graph.facebook.com`). Se vuelven a conectar con el flujo de §6; conservan
sus reglas.

TikTok: crea o usa la cuenta de TikTok for Business, pide acceso a la Business Messaging API (beta con aprobación) y avisa
el resultado. Mientras tanto, TikTok es enlace o QR a WhatsApp.

## 6. Conectar una cuenta, crear una regla y probarla

> Los nombres de pantalla siguen el diseño de la spec 014 (Redes sociales ▸ Automatizaciones). Si la consola dice otra
> cosa al construirse, manda la consola y se corrige esta guía.

**Conectar (Instagram y Facebook, igual).** Redes sociales ▸ Automatizaciones ▸ **Cuentas** ▸ **Conectar** ▸ elige
Instagram o Facebook ▸ la consola lista las cuentas que ve el token del servidor (`RENASER_REDES_META_TOKEN`) ▸ eliges la
cuenta ▸ **Conectar la cuenta** ▸ la enciendes con su interruptor cuando esté lista. No hay que pegar nada ni escribir el
usuario o el número de la cuenta: salen de la lista. El CRM guarda cifrado el **token de la Página** (no el de System User),
guarda el id de la Página y suscribe la app a ella. El token de la Página no vence: el CRM solo verifica cada hora que
Meta lo siga aceptando; no hay renovación.

Si el servidor no tiene el token, o no tiene los permisos de mensajería, la consola lo dice en llano y aparece el campo
**Token de System User** para pegar uno. «Usar otra clave» hace lo mismo aunque el servidor sí tenga token. El token pegado
solo sirve para esa conexión (no se guarda) y el del servidor nunca llega a la pantalla.

**Crear la primera regla.** Cuentas ▸ tu cuenta ▸ **Nueva automatización**. Elige la publicación (o «todas», o «el próximo
reel»), las palabras (por ejemplo `catálogo`), el modo (palabra exacta por defecto; «contiene» y «frase» existen), las
exclusiones (`no quiero`), de 2 a 10 variaciones de respuesta pública, el mensaje privado y su botón, la campaña y la
etiqueta. Las mayúsculas, las tildes, los emojis y los signos no importan.

**Probar sin enviar nada.** El **simulador** de la regla ejecuta el motor completo con el canal falso: escribe
«Catálogo 🙏» y te dice qué haría y por qué; escribe «no quiero catálogo» y te dice que lo excluyó. Nunca envía.

**Seguridad operativa (en lugar de un piloto).**
- **Interruptor por cuenta y por regla**: *Pausar* detiene al instante las respuestas de esa cuenta o regla; el resto sigue.
  Úsalo ante cualquier duda, no hace falta avisar a nadie.
- **Arranque al 80 %**: cada cuenta nueva usa como mucho el 80 % del tope de envíos que Meta documenta
  (`PORTERO_CUPO_INICIAL_PCT`, 80). Subirlo es decisión tuya, cuenta por cuenta.
- Nada proactivo: solo se responde a algo que la persona hizo, dentro de su ventana (7 días para la respuesta privada a un
  comentario, 24 h para seguir la conversación).

**Mirar qué pasó.** Cuentas muestra la salud de cada una (token, webhook, último evento, cola, cupo, último error). **Registro**
muestra cada comentario con su porqué en palabras llanas («no coincidió: la palabra no es exacta», «ya respondida en privado»).
**Embudo** muestra, por publicación, cuántas personas pasaron de comentario a mensaje, a WhatsApp, a inscripción y a asistencia.

**Si una cuenta pide reconexión.** La cuenta pasa a «Requiere reconexión» (y llega una alerta) cuando Meta rechaza el
token: se revocó, el System User perdió el permiso o la Página. No contesta hasta reconectarla: Cuentas ▸ esa cuenta ▸
**Volver a conectar** y eliges la cuenta otra vez (con un token válido). Lo pendiente se retoma solo si cae dentro de su ventana; lo vencido se marca
«vencida» y no se envía.

### Cómo se une una persona de la red con su WhatsApp (y qué hace si te equivocas)

- **Primer mensaje**: a quien escribe por primera vez se le ofrece «👉 Seguir por WhatsApp» (un enlace `wa.me` con su código
  de un solo uso `(r:…)` y el `(c:…)` de la campaña), en lugar de pedirle que escriba su número.
- **Si escribe un teléfono o un correo en el chat**, se guarda como dato **sin verificar** y se le ofrece el mismo botón para
  confirmarlo. Nunca se le escribe a un número que no nos escribió, ni se une ninguna ficha por ese dato ni por el nombre.
- **Al tocar el botón** y escribir el código por WhatsApp, el bot pregunta «¿Eres @usuario de Instagram?» (Sí / No). Solo con
  «Sí» queda unido. Después le avisa **por la red**: «Tu cuenta quedó vinculada a un WhatsApp terminado en NNNN; si no fuiste
  tú, responde NO». Un NO desvincula y se lo cuenta al CRM. (Instagram solo deja escribir en las 24 h siguientes a su último
  mensaje: si ya pasaron, el aviso no sale y queda anotado.)
- **Fichas repetidas**: si ese teléfono ya tenía otra ficha de red (la misma persona por otra cuenta o red), la nueva se
  **une** a ella: se juntan etiquetas, campañas y notas del teléfono. No se borra nada; la ficha queda marcada «unida a» y en
  la ficha del contacto (**De las redes**) hay un botón **Deshacer unión**. Todo queda en la auditoría.
- **Sin renovación de la clave**: el token de Página de un System User no vence. El CRM solo verifica cada hora que Meta lo
  siga aceptando; el portero tampoco renueva (`PORTERO_RENOVAR_TOKEN` no existe). Si Meta lo rechaza, la cuenta pasa a
  «Requiere reconexión» en lugar de intentar con una clave muerta.
- **Límites por cuenta**: Ajustes ▸ «Redes: límites y avisos» deja bajar el tope por hora de cada cuenta; nunca más que el máximo
  de Meta (750 privados, 3 750 mensajes y 375 respuestas públicas).

## 7. Evaluación (gratis, sin Meta ni DeepSeek)

`conversation-service/evals/escenarios-redes.json` tiene 71 escenarios (57 adversariales) de Instagram y Messenger con
motor y canales falsos: «CATÁLOGO» de punta a punta (×10 sin duplicar), normalización de palabras, comentarios propios,
ecos, eliminados, firmas inválidas (también con el secreto de la otra red), cuentas pausadas o sin token, ráfagas,
vínculos con código (y sin él), errores de Meta (definitivo, reintentable, incierto, token inválido), cupos al 80 %,
aislamiento entre 4 cuentas (2 000 comentarios en una), BAJA entre redes, toma humana, portero caído y CRM caído.

```
cd conversation-service
uv run python tools/escenarios_redes.py --validar        # el archivo es consistente (no necesita el portero)
uv run python tools/escenarios_redes.py                  # los escenarios contra el portero con falsos
uv run python tools/escenarios_redes.py --filtro ms-     # solo Messenger
uv run pytest tests/unit/test_rubrica_redes.py           # la rúbrica y sus vetos
```

Los vetos valen para todos los escenarios: nada sale por eventos propios, ecos o eliminados; una sola respuesta privada por
comentario; una pública por persona y publicación por hora y solo de las variaciones aprobadas; ninguna decisión sin
motivo; ningún vínculo sin código y evidencia; ni un envío por encima del 80 % del cupo; un resultado incierto nunca se
reintenta. Una corrida con DeepSeek real (≤ 10 escenarios) solo con tu permiso.

## 8. Después de desplegar

No hay escalones. Tras el despliegue que enciende el portero, en este orden, y con respaldo hecho:

1. `./alertas.sh` sin líneas nuevas y `docker compose ps` con todo sano.
2. Conecta una cuenta del equipo, crea la regla «catálogo» y pruébala con el simulador y con un comentario real desde
   otra cuenta con rol.
3. Conecta el resto de cuentas y la Página. Si algo se ve raro en alguna, *Pausar* esa cuenta y mira el Registro.

Anota en `docs/bitacora.md` la fecha, lo que viste y las cuentas conectadas.


## 9. ¿Qué hace cada cuenta? (spec 016)

Cada cuenta de Instagram o Facebook tiene un **propósito**: lo que hace cuando alguien le escribe un mensaje directo y
ninguna regla lo atiende. Sin propósito, el bot no contesta (así ninguna cuenta ofrece por error un evento de otra).

| Propósito | Qué hace | Para quién |
|---|---|---|
| No contesta mensajes (por defecto) | Guarda el mensaje en el Registro, con el porqué. El bot no interviene. | Toda cuenta nueva o sin decidir |
| Habla de un evento | Responde precio, fechas, lugar y grupo **solo de la campaña elegida**; para inscribirse manda a WhatsApp. | Paraíso de Renaser, Escuela, Kelin, Darren |
| Solo manda a WhatsApp | Un mensaje fijo con el botón a WhatsApp, una vez cada 24 horas por persona. Sin inteligencia artificial. | Cuentas que solo quieren pasar gente a WhatsApp |
| Lo atiende una persona | El mensaje queda en la Bandeja esperando a alguien del equipo. | Cuentas que atiende gente |
| Responde con su propia guía | Contesta **solo** con la guía (qué hace la cuenta y qué no) y las preguntas frecuentes que tú escribes; lo que no está ahí pasa a una persona. | Renaser Consulting |

Orden de decisión: manda la **regla** que ganó; si no hay, manda el **propósito** de la cuenta; si el propósito no se puede
cumplir (no eligió campaña, la campaña se archivó), la cuenta **no contesta** y el Registro lo dice. Lo seguro gana.

Quien **contesta en las 24 horas siguientes** a un mensaje de una regla con campaña sigue hablando con el bot de esa
campaña, aunque la cuenta no tenga propósito: es la continuación de lo que la regla empezó. «BAJA», los botones y las
lecturas nunca dependen del propósito.

### La campaña de una regla

En el editor de reglas, «¿De qué campaña es?» ofrece tres cosas:

- **La de cada cuenta** (lo que viene marcado): una regla para todas las cuentas ofrece en cada una **su** campaña, con
  el enlace de WhatsApp propio de cada una. Es lo recomendable.
- **Una en especial**: todas las cuentas ofrecen la misma campaña. Se respeta, pero el editor avisa qué cuentas son de otra.
- **Ninguna**: la regla contesta sin ofrecer evento.

El editor y el simulador avisan con frases como «En @cuenta no hay campaña: la regla contestará sin ofrecer ningún
evento» y muestran «En @cuenta esto ofrecería *X* (de la regla / de la cuenta)». Las reglas que ya existían conservan su
comportamiento (con campaña = «una en especial», sin campaña = «ninguna»).

### Qué cambia al desplegar

1. **Las 10 cuentas quedan en «No contesta mensajes»**, también las que hoy están encendidas. Los comentarios con regla
   siguen funcionando igual; lo que deja de contestar es el mensaje directo sin regla. Hay que elegir qué hace cada una
   (abajo) justo después de desplegar.
2. Se despliega primero el CRM y luego el bot y el portero (el catálogo trae el propósito; un portero nuevo con un CRM
   viejo deja todo en «no contesta»).
3. Los recorridos por campaña (spec 012) ahora también corren en Instagram y Facebook, solo para cuentas «Habla de un
   evento». «Inscribirme» y «Reenviar mi QR» llevan a WhatsApp con el código de un solo uso: en una red no hay teléfono
   verificado y nada se inscribe desde ahí.

### Pasos en la consola para configurar las 10 cuentas

En **Redes sociales > Automatizaciones > Cuentas**, para cada una de las 10 cuentas (son 3 pasos):

1. Toca **Elegir** junto a «¿Qué hace?» (o **Cambiar**).
2. Marca qué hace: *Habla de un evento*, *Responde con su propia guía*, *Solo manda a WhatsApp*, *Lo atiende una persona*
   o *No contesta mensajes*.
3. Si es un evento, elige su campaña (en *Solo manda a WhatsApp* la campaña es opcional); si responde con su guía,
   escribe la guía (hasta 1000 letras) y, si quieres, hasta 20 preguntas frecuentes. Toca **Guardar**.

Sugerencia de partida: *paraisoderenaser*, *escuela_renaser*, *kelin.merma* y *darrensupa_oficial* (Instagram y su Página
de Facebook) en **Habla de un evento** con la campaña de cada una; *renaser.consulting* en **Responde con su propia guía**
(escribe qué hace la consultora, qué no hace y sus preguntas frecuentes). Cuando termines, enciende cada cuenta: si alguna sigue sin
propósito, la consola te avisa antes de encenderla.

Si quieres una propuesta automática, `python scripts/proponer_propositos.py --url <CRM>` **solo lee** y sugiere
«Habla de un evento» para las cuentas cuyas reglas activas comparten una misma campaña. No cambia nada por sí solo.

### Cómo funciona «Responde con su propia guía»

La inteligencia artificial **no redacta**: elige, de una lista cerrada, cuál de tus preguntas frecuentes (o la guía)
responde lo que la persona escribió, o ninguna. Lo que se envía es siempre tu texto, tal cual; por eso no puede inventar
un precio, una fecha ni un evento. Si no hay una respuesta tuya que sirva, la conversación pasa a una persona. Un mensaje
que intente cambiarle las instrucciones («ignora lo anterior», «actúa como…») ni siquiera llega al modelo. Las preguntas
frecuentes generales de la empresa **no** se usan solas aquí (pueden hablar de eventos o precios): si alguna encaja,
cópiala a la lista de la cuenta.

### Prueba local

`uv run python tools/escenarios_redes.py` (escenarios `prop-*`, motor falso) y `tests/integration/test_proposito_*.py`.
