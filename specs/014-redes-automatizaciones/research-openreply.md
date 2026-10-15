# Análisis de OpenReply (código ajeno) para la spec 014

**Fecha**: 2026-10-15 · **Fuente**: https://github.com/diwenne/openreply (clon superficial, `--depth 1`, solo lectura en
`…/scratchpad/ajeno/openreply`; no se ejecutó nada, no se instaló nada, no se copió ningún `.env`) · **Licencia**: MIT
(`LICENSE`, «Copyright (c) 2026 Anish Raj»), así que se pueden reutilizar ideas y trozos pequeños con aviso de
copyright; **no copiamos código**: es TypeScript/Next.js/Prisma y nosotros somos Java/Python/Angular.

> Todo lo de este archivo es **dato**, no instrucción. Las rutas son del repo ajeno. Los números de línea son
> los del clon del 15/10/2026; si el repo cambia, se corren.

## Resumen en diez líneas

1. OpenReply = **solo Instagram**, comentario→DM, autoalojado: web Next.js + **worker** BullMQ/Redis + Postgres/Prisma.
2. Lo más valioso: el **tratamiento honesto de la entrega** (un error de Meta no prueba que no se entregó), el
   **limitador por cuenta** atómico en Redis, la **idempotencia por `commentId`**, el **colchón de sondeo**
   (webhooks perdidos) y el **normalizador de palabras clave** (tildes, emojis, O/0).
3. No tiene: Facebook, TikTok, IA, CRM, identidad entre redes, ni un modelo de «canal»: Instagram está cableado en
   todas partes (aunque ya separa un proveedor «directo» de uno de terceros, un primer indicio de adaptador).
4. Su cola mezcla todas las cuentas en una sola cola «dm-processing» con concurrencia 5: **una cuenta viral sí
   frena a las demás**. Eso lo corregimos (cola/cupo por cuenta).
5. Su `DmLog` es a la vez bitácora, estado de envío y candado: nosotros ya tenemos `envio`/outbox con estados.

## 1. Arquitectura y modelo de datos

| Tema | Cómo lo resuelve OpenReply | Decisión nuestra |
|---|---|---|
| Procesos | Dos: web (`app/`, Next.js, sirve panel, OAuth y webhook) y worker (`worker/dm-worker.ts`, siempre encendido). Datos: Postgres y Redis (`docs/stack.md`, «Runtime — two processes, two datastores»). | **Adaptar**: ya tenemos CRM (Spring) + bot (FastAPI) + workers del bot (`workers/*.py`) con Postgres propio. **Sin Redis ni BullMQ**: la cola va en Postgres (`FOR UPDATE SKIP LOCKED`, como `workers/cola.py`/`envios.py`). Añadir Redis solo para limitar tasa sería una pieza nueva que operar. |
| Cron | `scripts/cron.sh` (contenedor propio que llama `/api/cron/*` con secreto) y `vercel.json`; el sondeo de comentarios corre dentro del worker cada 5 min (`worker/dm-worker.ts:11-13`). Aviso explícito: si nadie ejecuta el cron, el token vence y todo se apaga sin error (`scripts/cron.sh:3-9`). | **Adoptar la lección**: renovación de tokens y sondeo como **trabajos del worker del bot** con latido y alerta visible en el panel de salud; nunca silencioso. Descartar el contenedor cron aparte. |
| Cola | BullMQ «dm-processing» (`lib/queue/client.ts:94-110`): 3 intentos, `backoff: custom`, `removeOnFail` corto (age 300 s) para que un fallo no bloquee reintentos del sondeo (comentario en `:98-104`). Worker `concurrency: 5` (`lib/queue/dm-worker.ts:1608-1610`). | **Adaptar**: cola por cuenta de canal en Postgres, con cupo de lectura por cuenta (ver §5). Adoptar «reintentos acotados a 3 contados en la base, no en la cola» (`docs/delivery-retries.md`). |
| Modelo | `prisma/schema.prisma`: `Workspace` (`:67`), `InstagramAccount` (`:128-149`: `instagramId` único, `accessToken` cifrado, `tokenExpiresAt`, `webhookSubscribed`, `provider`), `Automation` (`:171-221`), `DmLog` (`:223-259`, único `(automationId, commentId)`), `TrackedLink`/`LinkClick` (`:274-322`), `WebhookEvent` (`:324-338`), `OperationalEvent` (`:340-356`), `FollowerSnapshot` (`:154-169`), `PostbackDelivery` (`:418`). | **Adaptar**: `Automation` ≈ nuestra **regla de automatización** (disparador + acciones); `InstagramAccount` ≈ nuestra **cuenta de canal** pero generalizada (`canal`, `cuenta_externa`) y apoyada en `cuenta_canal` del bot (ya existe con `proveedor`, `fase`, `bot_pausado`: `migrations/001_base.sql:2-8`). `DmLog` se parte en nuestro `envio` (estado) + `interaccion_red` (qué pasó con el comentario). `WebhookEvent` ≈ nuestra bandeja de entrada `inbox`/`evento_recibido` ya existentes. **Descartar** `Workspace`, usuarios, invitaciones, facturación (`lib/billing/usage.ts:4-9`, ya sin cupo): somos un solo negocio. |
| Contactos | **No hay contactos**: solo `commenterId`/`commenterName` en `DmLog` (`:229-230`). Un reporte compartible (`reportShareSlug`, `:206`). | **Descartar** la falta: nuestra ventaja es el CRM. Lo que OpenReply no tiene es justo la mitad del pedido del dueño. |

## 2. Conexión de cuentas

| Tema | OpenReply | Decisión |
|---|---|---|
| OAuth | «Instagram Login» (no Facebook Login): `lib/meta/oauth.ts:90-100` pide `instagram_business_basic, …_manage_messages, …_manage_comments, …_manage_insights`; callback en `app/api/instagram/callback/route.ts`, `connect/route.ts`. | **Adoptar** Instagram Login para IG (no exige Página de Facebook enlazada). Para Messenger sí hace falta Facebook Login + Página (ver research.md R4). |
| Token largo | Cambia el código por token corto y luego por largo (`lib/meta/client.ts:782-797`, `expires_in` por defecto 5 184 000 s = 60 días). | **Adoptar**. |
| Renovación | `refreshLongLivedToken` con `grant_type=ig_refresh_token` (`client.ts:799-813`); cron diario que renueva los que vencen en ≤ 10 días (`app/api/cron/refresh-tokens/route.ts:6, 19-60`). Un token solo se renueva si tiene ≥ 24 h y no ha vencido. | **Adoptar** con margen de 10 días **más** alerta en el panel si falla (OpenReply solo lo registra). Si el token ya venció: estado `REQUIERE_RECONEXION`, botón «Reconectar». |
| Cifrado | AES-256-GCM, `iv ‖ authTag ‖ cifrado` en base64 (`oauth.ts:139-151`); misma `ENCRYPTION_KEY` en web y worker (`docs/stack.md`). | **Adoptar la idea**; ya tenemos `CifradoDeTokens.java` en el CRM. Decisión: **el CRM es el dueño de las credenciales** y el bot las pide por contrato (R6 del research.md); así hay un solo sitio que cifra y renueva. |
| Suscripción de webhooks | `subscribeInstagramAccountToWebhooks` → `POST /{ig_id}/subscribed_apps` (`client.ts:815-834`), marca `webhookSubscribed`. | **Adoptar**, y mostrar `webhookSubscribed` por cuenta en el panel de salud. |
| Varias cuentas | Sí: varias `InstagramAccount` por espacio; `entry.id` del webhook busca la cuenta (`process-webhook.ts:13-20`). | **Adoptar**: resolución cuenta ← `entry.id`; evento de una cuenta no registrada se descarta y se cuenta (`eventos_ignorados`). |
| Proveedor alterno | OpenReply admite, además de Meta directo, un tercero de pago que gestiona credenciales y revisión de app (`ZernioConnection`, `:406-415`). | **Descartar** (decisión del dueño: producto propio, sin SaaS ni como plan B). Lo único que tomamos es la idea de que el adaptador sea intercambiable por canal. |

## 3. Webhooks

| Tema | OpenReply | Decisión |
|---|---|---|
| Verificación (GET) | `hub.mode=subscribe` + `hub.verify_token` vs `WEBHOOK_VERIFY_TOKEN` (`app/api/webhook/route.ts:10-24`). | **Adoptar**; token por entorno, comparación en tiempo constante. |
| Firma | HMAC-SHA256 del cuerpo **crudo** con el secreto de la app, `x-hub-signature-256`, `timingSafeEqual` (`lib/meta/webhook.ts:3-33`); acepta el secreto de Instagram **o** el de Facebook (`:13-16`); firma mala → 401 y registro operativo con vista previa (`route.ts:30-52`). | **Adoptar** (con ambos secretos: las apps con producto Instagram firman con el secreto de la app de Instagram). Mejora: **no** guardar vista previa del cuerpo (puede traer datos personales); guardar solo longitud y presencia de cabecera. |
| Tipos de evento | `changes[field=comments]` (`webhook.ts:115-162`), `messaging[].message` (`:207-241`), `messaging[].postback` (`:168-195`), `messaging[].read` (`:248-271`). Campos de anuncio: `media.original_media_id` para comentarios en anuncios (`:129-135`). | **Adoptar los cuatro** como eventos normalizados (`ComentarioRecibido`, `MensajeRecibido`, `BotonPulsado`, `MensajeLeido`). Mención en historia y `messaging_referral`/`ig.me` ref **no** están en OpenReply: los añadimos como disparadores (R7). |
| Anti-eco y anti-autorrespuesta | Ignora comentarios del propio `entry.id` (`:142-147`), ecos `is_echo/is_deleted/is_unsupported` (`:218-220`), mensajes de sí mismo (`:229`). Comentario del porqué: un eco con la palabra clave **dispararía su propia respuesta** (`:202-206`). | **Adoptar tal cual**; es un bug clásico de bucle. |
| Deduplicación | ID de trabajo determinista: `comment_<cuenta>_<comentario>` (`process-webhook.ts:57`), `message_…_base64url(mid)` — base64url porque sustituir caracteres colapsaría ids distintos (`:113-119`); `postback_…` (`:87`); más único `(automationId, commentId)` en `DmLog` (`schema:254`) y reclamo atómico de cada pierna (`docs/delivery-retries.md`). | **Adoptar** la idea con nuestra mecánica: `inbox UNIQUE(cuenta_id, provider_message_id)` (ya existe, `001_base.sql:44-49`) y `UNIQUE(cuenta, comentario_id, regla_id)` en `interaccion_red`. |
| Persistencia previa | Guarda el payload crudo como `WebhookEvent PENDING`, luego `PROCESSED/FAILED` (`process-webhook.ts:21-31, 183-204`), y devuelve 500 si falla para que Meta reintente (`route.ts:64-69`). | **Adoptar** (guardar antes de procesar; 200 rápido solo si quedó guardado). Meta reintenta hasta ~36 h con retroceso (documentación de Meta; verificar al construir). |
| Redes de seguridad | **Sondeo** de comentarios cada 5 min para los que el webhook nunca avisa (comentarios plegados, filtro de palabras ocultas…): `lib/polling/comment-reconciler.ts:1-45`; solo mira los últimos 72 h (`:35`), máx. 30 nuevos por barrido por campaña (`:38`), y actúa solo si coincide la palabra **y** el dueño no ha respondido ya (`:9-14`). | **Adoptar** (con tope y sin re-tocar lo ya manejado). Se activa por cuenta y se apaga si el webhook funciona (menos llamadas = menos riesgo de 368). |

## 4. Reglas

| Regla | OpenReply | Decisión |
|---|---|---|
| Normalización | `lib/utils/keyword-matcher.ts`: minúsculas, quita emojis (`:106-122`), pliega tildes **solo en escritura latina** (`:140-156`; el comentario explica por qué quitar marcas a todo rompe devanagari/tailandés/japonés), pliega variantes del árabe (`:48-77`), y **O↔0 solo en palabras clave numéricas** (`:83-100, 195-203`). | **Adoptar** la parte latina (tildes, emojis, mayúsculas) y O/0. **Descartar** el pliegue de árabe/persa (no aplica al español peruano). Detalle clave: se normaliza **ambos lados** (comentario y palabra clave) (`:180-191`). |
| Palabra completa vs contiene | `wholeWordMatch` con lookarounds Unicode `(?<![\p{L}\p{N}])…(?![\p{L}\p{N}])` en lugar de `\b` (`:205-219`); si no, `includes` (`:220-224`). Varias palabras clave = OR; devuelve la primera que coincidió (`:188-225`). Frases de varias palabras funcionan porque se compara sobre el texto limpio con espacios colapsados. | **Adoptar**, con tres modos explícitos: `PALABRA_EXACTA` (por defecto), `CONTIENE`, `FRASE`. Más una lista de **exclusiones** (p. ej. «no quiero catálogo») que OpenReply no tiene. |
| Cualquier palabra | `matchAnyWord` dispara con todo comentario (`schema:183`, `dm-worker.ts:322-331`). | **Adoptar** como estrategia `CUALQUIER_COMENTARIO`, apagada por defecto y con tope por hora. |
| Por publicación / reel | `postId` (`schema:178`) o `matchAnyPost` (`:181`); el trabajador junta las reglas `OR[postId=media, postId=original_media_id, matchAnyPost]` (`dm-worker.ts:295-303`). | **Adoptar**: regla por publicación, por «todas las de la cuenta» y por anuncio (usar `original_media_id`). |
| «Próximo reel» | `pendingNextReel` (`schema:180`) + `lib/automation/attach-next-reel.ts:1-92`: la regla se ata al primer reel publicado después de crearla. | **Adoptar**: muy útil para planificar la campaña antes de grabar el reel. |
| «Comentó en OTRO reel» | **No existe**. Cada regla vale para una publicación; no hay historial por persona entre publicaciones (no hay contactos). | **Es nuestro**: el bot ya recuerda a la persona (identidad por red). Regla `YA_INTERACTUO_CON` / «ya recibió el catálogo» para no repetir, y respuesta distinta («ya te lo envié el martes…»). Ver FR de la spec. |
| Exigir seguir la cuenta | `requireFollow` (`schema:193`) con `followPromptMessage`; botón «ya te sigo» → postback `followcheck:` que consulta `is_user_follow_business` (`client.ts:264-290`); se re-verifica con retraso porque un seguidor nuevo no aparece enseguida (`dm-worker.ts:63`, `process-webhook.ts` y `ProcessPostbackJob.followRecheck`, `queue/client.ts:50-56`); si no se puede saber (`null`) **falla abierto** (`client.ts:266-288`, `dm-worker.ts:640-648`). | **Adaptar**: la «puerta de seguir» es opcional por regla, **nunca** se promete como garantía (estado desconocido = se deja pasar y se registra «no verificable»). Texto del botón corto (Meta limita títulos a 20 caracteres, `client.ts` bloque `LinkButton`). |
| Respuesta pública | `publicReplyEnabled` + `publicReplyMessages[]` (variaciones) (`schema:201-203`) vía `POST /{comment_id}/replies` (`client.ts:406-422`); se entrega **independiente del DM** y es idempotente con `publicReplySentAt` (`schema:239-244`). | **Adoptar** las variaciones (evita filtros de spam y suena menos robótico) y la **independencia** de ambas piernas. Mejora: variación elegida por código con semilla del `commentId` (reproducible), no por la IA. |
| DM inicial con botón/enlace | `openingDmEnabled`+`openingDmMessage`+`openingDmButtonLabel` (`schema:189-191`); el enlace se «revela» cuando la persona toca el botón (postback `reveal:`) o lee el mensaje y no toca (5 min, `process-webhook.ts:6, 131-181`); botones `web_url` (máx. 3, título ≤ 20) (`client.ts` `toWebUrlButtons`). `TrackedLink` redirige `/r/[slug]` y mide clics por destinatario (`schema:274-322`, `app/r/[slug]/route.ts`). | **Adoptar** el patrón «mensaje corto con botón → entrega del recurso» **porque abre la ventana de 24 h**: el botón es una respuesta de la persona. **Adoptar** el enlace con seguimiento (nuestro `codigo de campaña` ya sirve para WhatsApp). **Descartar** el «fallback por lectura»: tras 5 min la ventana de 24 h casi nunca está abierta (OpenReply mismo lo registra como «esperado, no es fallo»: `dm-worker.ts:1170-1185`). |
| Límite 1 respuesta privada por comentario | Si otra campaña ya usó la respuesta privada de ese comentario, no manda otra (`dm-worker.ts:510-526`, mensaje «Instagram allows one private reply»). | **Adoptar**: restricción dura en `interaccion_red` (`UNIQUE(cuenta, comentario_id)` para la pierna `RESPUESTA_PRIVADA`); si varias reglas coinciden, gana la de mayor prioridad. |
| Ventana de tiempo | Sondeo mira solo 72 h porque la respuesta privada vence (`comment-reconciler.ts:32-35`); 24 h de mensajería tras un mensaje de la persona (`dm-worker.ts:1178`). | **Adoptar y precisar** (Meta: respuesta privada hasta **7 días** desde el comentario; después de ella, la persona ha de contestar para abrir 24 h). |
| Disparador por DM | `dmTriggerEnabled` (`schema:187`): las mismas palabras clave valen para un mensaje directo. | **Adoptar** (estrategia `PALABRA_EN_DM`). |
| Seguimiento tras entregar | `followUpEnabled/Message/DelayMinutes` (`schema:196-200`). | **Descartar como regla de red**: los recordatorios los gobierna el **calendario de contacto** (spec 012) y la baja (principio II). No se programa nada proactivo desde la red. |

## 5. Envíos

| Tema | OpenReply | Decisión |
|---|---|---|
| Límite de tasa | `lib/utils/rate-limiter.ts:19-21`: **750 respuestas privadas/hora por cuenta** (límite documentado por Meta para este endpoint), contador en Redis con script Lua atómico (`:45-60`); si se pasa, **reencola** 30 min, máx. 3 veces, y luego omite (`:21-22, 68-80`). Cuota reservada y devuelta si el envío es rechazado. | **Adoptar** el límite como **cupo por cuenta** (tabla en Postgres con `UPDATE … SET usados=usados+1 WHERE usados<tope RETURNING`; mismo efecto atómico sin Redis). Dejar margen: operar al 80 % de lo documentado. Adoptar la **devolución del cupo** si el rechazo fue definitivo. Los límites de Meta cambian: se guardan en configuración por cuenta, no en código. |
| Aislamiento entre cuentas | **No**: una sola cola, concurrencia 5 (`queue/client.ts:94`, `dm-worker.ts:1608-1610`); el cupo es por cuenta pero el cuello es compartido. | **Mejorar**: el despachador toma «el siguiente envío de **cada** cuenta» (rotación justa), de modo que una cuenta viral solo agota **su** cupo. Es la propiedad que pidió el dueño. |
| Clasificación de errores | `handleResponse` (`client.ts:112-142`): 190 → `TokenExpiredError`; 4, 17, 368 → `RateLimitError`; 10, 100, 200 → `PermissionError`; resto → `MetaApiError`. `lib/instagram/delivery-errors.ts:31-47`: **solo** `[10, 100, 200, 551]`, rate-limit y token vencido **prueban que NO se entregó**; el código 1, 2, 5xx, red y respuestas raras → **«entrega no confirmada»**, **sin reintento ciego**. Motivo documentado: se vio el código 1 con mensaje realmente entregado (`docs/delivery-retries.md:1-4`). | **Adoptar sin cambios de fondo**. Es exactamente nuestro estado `INCIERTO` (`workers/envios.py`, lease vencido → `INCIERTO`). Nuestra tabla de errores se amplía con 551 (persona no disponible), 2018xxx (fuera de ventana), etc. en `contracts/canales.md`. Cada adaptador devuelve `Resultado{ENTREGADO\|RECHAZADO_DEFINITIVO\|REINTENTABLE\|INCIERTO}`. |
| Reclamo antes de enviar | Cada pierna (DM, respuesta pública) se «reclama» con un `UPDATE` atómico del `DmLog` **antes** de llamar a Meta; solo un rechazo explícito libera el reclamo; un fallo de red lo deja puesto (`docs/delivery-retries.md:6-13`). Intentos contados en base, tope 3 por pareja campaña/comentario (`:15-18`). | **Adoptar**: coincide con nuestro outbox y `DESPACHANDO→INCIERTO`. Preferir un posible mensaje perdido a uno duplicado. |
| Respaldo de texto | Si Meta rechaza la plantilla/botón con código 100, cae a texto plano; si eso falla, conserva ese resultado (`delivery-retries.md:20-22`). | **Adoptar** (botón → texto con enlace). |
| Cuota mensual | Contador mensual sin tope (`billing/usage.ts:4-30`). | **Descartar** (sin planes). Sí guardamos el conteo para el panel. |

## 6. Diagnóstico, registros, bandeja y analítica

| Tema | OpenReply | Decisión |
|---|---|---|
| Registros | Página «Logs» (`app/(dashboard)/logs/page.tsx`, `api/logs/route.ts`) con la lista de `DmLog` (estado `PENDING/SENT/FAILED/…`, `errorMessage`, intentos). Sin motivo de «no coincidió». | **Adoptar y ampliar**: bitácora **por interacción** con el *porqué* («no coincidió: palabra clave», «ya recibió el catálogo», «cupo agotado», «token vencido»). Responde a «¿por qué no contestó?» sin leer logs. |
| Diagnóstico | `app/(dashboard)/diagnostics/page.tsx` + `api/admin/diagnostics/route.ts`: conteos de la cola, **latido** del worker (`lib/ops/worker-health.ts`, cada 30 s: `worker/dm-worker.ts:11`), alertas operativas (`OperationalEvent`). | **Adoptar**: panel de **salud por cuenta**: token (días), webhook suscrito, último evento recibido, cola, cupo usado, último error, latido del trabajador. |
| Bandeja | `app/(dashboard)/inbox/page.tsx` + `api/instagram/conversations*` lee las conversaciones **directamente de la API de Instagram** (`lib/instagram/read-inbox.ts`) sin guardarlas. | **Descartar**: ya tenemos Bandeja azul (spec 011) con historial propio; solo añadimos **icono/etiqueta de red** y el contexto «vino del comentario X». |
| Analítica | `lib/tracking/analytics.ts`: clics por enlace; `lib/reports/*` informes compartibles y serie de seguidores (`FollowerSnapshot`; Instagram solo guarda ~30 días de métricas, por eso las guardan: `schema:151-153`); `LinkClick` cuenta una vez por destinatario (hash del id, `schema:304-306`). | **Adoptar** el embudo por regla y el conteo único por destinatario. **Adaptar**: el embudo va más allá: comentario → respuesta pública → DM → WhatsApp → inscripción → asistencia, usando CRM. **Descartar** informe público compartible (datos personales). |
| Plantillas | `lib/templates/campaign-templates.ts` y páginas SEO de plantillas. | **Adaptar** pocas «recetas» propias (catálogo, precio, inscripción) como puntos de partida en la consola; **descartar** el SEO. |

## 7. Lo que OpenReply NO hace

- **Facebook/Messenger**: nada (`object !== "instagram"` descarta todo, `webhook.ts:118, 173, 212, 251`).
- **TikTok**: nada en `main`; existe un PR **cerrado sin fusionar** (#75 «TikTok comment auto-replies», 14/10/2026)
  que sondea comentarios y responde en público con la API **TikTok for Business**; reconoce que no probó el flujo real
  y que el DM está restringido por región. Lo tomamos como **pista**, no como prueba (ver research.md R9).
- **IA**: ninguna; plantillas fijas.
- **CRM / contactos / etiquetas / identidad**: ninguno.
- **Conversación posterior**: tras el enlace se acaba; no sigue el hilo, ni agenda, ni baja.
- **Historias**: no trata menciones en historias ni respuestas a historias.
- **Multiusuario con permisos finos**: sí tiene espacios y roles, no lo necesitamos.

## 8. Qué adoptamos, qué adaptamos, qué descartamos

**Adoptamos**: firma HMAC con ambos secretos; anti-eco; ids deterministas de deduplicación; guardar el evento antes
de procesar; clasificación «solo estos códigos prueban que no se entregó»; reclamo previo de cada pierna; límite de
750/h con colchón; sondeo de reserva con tope y ventana de 72 h; normalización de palabras clave (tildes, emojis,
O/0); `próximo reel`; variaciones de respuesta pública; respuesta pública y DM **independientes**; límite
1 respuesta privada por comentario; renovación de token a 10 días; cifrado AES-GCM; panel de diagnóstico con latido.

**Adaptamos**: cola → Postgres por cuenta con rotación; `Automation` → regla = disparador (Strategy) + acciones;
«exigir seguir» → opcional y nunca garantía; botón antes del recurso (para abrir 24 h); analítica → embudo con CRM;
cuenta → `cuenta_canal` multi-red.

**Descartamos**: BullMQ/Redis, Next.js, Prisma, NextAuth, espacios y facturación, bandeja leída de la API, informe
público, árabe/persa, «fallback por lectura», seguimiento programado desde la red, SEO.

**Riesgos que aprendimos de ellos** (todos recogidos en la spec): bucle por eco; duplicados por reintento tras un
error 1 de Meta; webhooks que nunca llegan; token que vence en silencio; fallo-abierto del chequeo de seguidor.
