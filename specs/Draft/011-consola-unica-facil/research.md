# Research: Consola única y fácil de usar

**Fecha**: 2026-10-14 · **Spec**: [spec.md](spec.md) · **Plan**: [plan.md](plan.md)

Abreviaturas de rutas: **B** = `conversation-ui/src/app` (bandeja aparte, «blanca»), **UI** = `crm-ui/src/app`
(consola azul), **J** = `src/main/java/com/renaser/crm/renaser_crm`, **CS** =
`conversation-service/src/renaser_conversacion`, **LS** = `landing-service`.

Hallazgo de partida: la pantalla «Conversaciones» de la consola **no muestra nada del bot nuevo**. Lee y
escribe el chat del bot antiguo (`J/api/ConversacionesController.java` → `J/api/WhatsAppLector.java`, SQL
sobre `crm.conversacion` y `crm.mensaje`). En la fase NUEVO el webhook va al bot
(`deploy/Caddyfile.chatbot:7-8`), así que la lista, la campana, el globo del menú, Inicio y la sección «El
bot» de KPIs están congelados desde el 13/10, y el bot rechaza las respuestas que manda la consola
(`operador_no_responsable`, `deploy/chatbot-corte-retorno.md:107-108`).

---

## R1. Inventario: función de la bandeja blanca → destino en la consola azul

Decisión: **una sola pantalla «Conversaciones»** (la azul, `UI/features/conversations/conversation-list.ts`)
con dos pestañas: **«Bandeja»** (el bot nuevo, vía el proxy del CRM de R2) e **«Historial»** (el chat
heredado, de solo lectura, FR-008). Lo que solo tiene la blanca se agrega a la pantalla azul que ya existe.

| # | Función de la blanca (evidencia) | ¿En azul? (evidencia) | Decisión | Archivos azules |
|---|---|---|---|---|
| 1 | Login/logout por operador: `B/app.ts:login 102-115`, `logout 116-128` · `POST/DELETE /v1/sesion` | Parcial: `UI/core/auth/sesion.ts:entrar 64-81` (Basic de Caddy, usuario `puerta`) | **No hace falta** (FR-007): el CRM actúa con credencial de servicio (R2) | — |
| 2 | Restaurar sesión y rotar CSRF: `B/app.ts:ngOnInit 84`, `B/api.ts:10-12` | No | **No hace falta**: sin cookie del bot en el navegador | — |
| 3 | Vistas y botones por scope: `B/app.ts:49-63`, `B/presentation.ts:hasScope 58-60` | No | **No hace falta**: un solo rol de consola; la credencial fija los scopes; si el bot niega, se muestra el error | — |
| 4 | Cuentas y «bot pausado»: `B/app.ts:loadAccounts 151-166` · `GET /v1/cuentas` | Parcial: estado del canal en el lateral, `UI/app.ts:137-158` | **Agregar** «Bot pausado» al estado del canal; el selector no hace falta (una sola cuenta, la resuelve el proxy) | `UI/app.ts`, `UI/app.html` |
| 5 | Lista con cursor y «Cargar más»: `B/app.ts:loadConversations 167-187`, `mergeConversations 290` · `GET /v1/conversaciones` | Sí: `conversation-list.ts:cargarLista 708-739` (página fija) | **Reutilizar** la lista azul, con fuente `/api/bandeja/conversaciones` y «Cargar más» por cursor | `conversation-list.ts`, `UI/core/conversaciones/bandeja-api.ts` (nuevo) |
| 6 | Sondeo cada 5 s, pausado con acción incierta: `B/app.ts:91-96` | Sí: lista e hilo cada 12 s, `conversation-list.ts:618-622` | **Reutilizar**, a 5 s en la pestaña Bandeja y con la pausa de la blanca | `conversation-list.ts` |
| 7 | Filtro por estado (AUTOMATICA, PENDIENTE_HUMANO, TOMADA, CERRADA): `B/app.html:84-90` | No (vistas sobre el chat heredado, `UI/core/conversaciones/filtros.ts:VISTAS 35-41`) | **Agregar** como chips en llano: «Esperan a una persona», «Tomadas», «Las atiende el bot», «Resueltas» | `filtros.ts`, `conversation-list.ts` |
| 8 | «Pendientes»: `B/app.html:91` · `pending=true` | Parcial: vista «Por atender» | **Reutilizar** ese chip (por defecto) mapeado a `pending=true` | `filtros.ts` |
| 9 | «Postulantes»: `B/app.html:92`, `B/api.ts:28` · `postulantes=solo` (por defecto `excluir`, `CS/api/conversaciones.py:67-73`) | No | **Agregar** chip «Postulantes» | `filtros.ts`, `conversation-list.ts` |
| 10 | Búsqueda por teléfono: `B/app.html:77-81` · `search=` | Sí: `conversation-list.ts:buscar 636` | **Reutilizar**; en Bandeja busca por teléfono (el bot no tiene el nombre) | `filtros.ts` |
| 11 | Fila: teléfono, hora, estado, «A tu cargo»: `B/app.html:99-107` | Sí: `conversation-list.ts:223-247` | **Reutilizar** la fila; el nombre lo pone el proxy desde el contacto del CRM; estado con `shared/ui/etiqueta` | `conversation-list.ts` |
| 12 | Historial paginado y «Ver mensajes anteriores»: `B/app.ts:loadMessages 199-216` · `GET /v1/conversaciones/{id}/mensajes` | Sí, sin cursor: `conversation-list.ts:cargarHilo 776-784` | **Reutilizar** el hilo y agregar el cursor | `conversation-list.ts` |
| 13 | Cuerpo del mensaje por tipo: `B/presentation.ts:messageBody 26-39` | Sí, otro modelo: `conversation-list.ts:277-310` | **Reutilizar** la burbuja, adaptando `content` del bot | `UI/features/conversations/presentacion.ts` (nuevo, portado) |
| 14 | Estado de ejecución y entrega: `B/presentation.ts:deliveryLabel 40-46` | Sí: `estadoLegible`, `fallido()` en `conversation-list.ts:693-696` | **Reutilizar** el sitio en la burbuja con las etiquetas de la blanca (aceptado ≠ entregado ≠ leído; «sin confirmar» para INCIERTO) | `presentacion.ts`, `conversation-list.ts` |
| 15 | Tomar: `B/app.ts:command 217-246` · `POST …/atencion {TOMAR}` | No | **Agregar** a la cabecera del hilo | `UI/features/conversations/atencion.ts` (nuevo) |
| 16 | Devolver al bot: `B/app.html:127` | No | **Agregar** (ídem) | `atencion.ts` |
| 17 | Resolver (CERRAR): `B/app.html:128` | No | **Agregar** (ídem), con confirmación dentro de la página | `atencion.ts` |
| 18 | «Verificar acción» si la respuesta se perdió: `B/app.ts:221-223, 239` | No | **Agregar**: reintento con la misma clave y la misma revisión | `atencion.ts`, `responder.ts` |
| 19 | Avisos en el hilo (ventana, esperando, «la tiene otra persona», errores): `B/app.html:134-140` | Parcial: ventana, `conversation-list.ts:265-272` | **Agregar** el resto al bloque de avisos del hilo | `conversation-list.ts` |
| 20 | Responder texto: `B/app.ts:send 247-289`, `B/presentation.ts:canSend 7-12` · `POST …/mensajes` | Sí: `responder.ts:enviar 351-394` (POST al chat heredado) | **Reutilizar** Responder (respuestas rápidas, Enter, contador, «Enviando…») con el cuerpo `SolicitudEnvio` | `responder.ts` |
| 21 | Ventana de 24 h: `B/app.ts:windowOpen 46` | Sí: `responder.ts:motivoVentanaCerrada 39-45` | **Reutilizar**, con `window_until` del bot | `responder.ts` |
| 22 | Idempotencia (UUIDv7, `Idempotency-Key`): `B/id.ts:newId 2-13`, `B/api.ts:40,44` | No | **Agregar** `shared/id.ts` y usarlo en toda escritura | `UI/shared/id.ts` (nuevo) |
| 23 | Revisión esperada y 409 sin perder el borrador: `B/app.ts:47-48, 242, 282-285` | No | **Agregar** | `responder.ts`, `atencion.ts` |
| 24 | Mensajes de error por código: `B/presentation.ts:errorMessage 13-25, errorCode 48-53` | Parcial: `errorLegible` en `UI/core/eventos/gestion-eventos.ts` | **Reutilizar** el patrón, con los códigos del bot en `presentacion.ts` | `presentacion.ts` |
| 25 | Franja: pendientes, «más de 15 min», fuera de horario Lima: `B/conversaciones/avisos.ts:calcularAvisos 42-62` | Parcial: campana con 10 pendientes, `UI/app.ts:cargarAvisos 200-208` | **Agregar** demoradas y horario a la cabecera de Conversaciones y a la campana | `UI/features/conversations/avisos.ts` (portado), `conversation-list.ts`, `UI/app.html` |
| 26 | «(N)» en el título: `B/conversaciones/avisos.ts:tituloPestana 65-67` | Sí: `UI/core/conversaciones/atencion-pendiente.ts:tituloConContador 14-17` | **Reutilizar** | `atencion-pendiente.ts` |
| 27 | Contador (menú, campana, móvil, Inicio) | Sí: `UI/core/navegacion/navegacion.ts:42`, `UI/app.html:41-43`, `UI/shared/menu-movil.ts:37`, sobre `/api/conversaciones?pendientes=true` cada 30 s | **Reutilizar** `AtencionPendiente`, con fuente `/api/bandeja/pendientes` cada 5 s (SC-005) | `atencion-pendiente.ts` |
| 28 | Nombre del responsable: `B/seguimiento/reglas.ts:responsableLabel 68-71` | Parcial: nombre libre en Ajustes | **Agregar** etiqueta: «Consola del equipo» si es el operador de la consola; «Otra persona» si no | `presentacion.ts` |
| 29 | Crear seguimiento desde la conversación: `B/app.ts:followUp 137-140` · `POST /v1/seguimientos` | No | **Agregar**: botón «Programar seguimiento» que abre el seguimiento de la persona (R4) | `conversation-list.ts` (botón), `UI/features/contactos/seguimientos-persona.ts` (nuevo) |
| 30 | Lista de seguimientos (abiertos, vencidos): `B/seguimiento/seguimiento.ts:load 75-91` · `GET /v1/seguimientos` | No | **Agregar a la ficha de contacto**; los vencidos, como tarjeta en Inicio | `UI/features/contactos/contacto-ficha.ts`, `seguimientos-persona.ts`, `UI/features/inicio/inicio-page.ts` |
| 31 | Acciones de seguimiento (asignar, liberar, resolver, cancelar, reprogramar, verificar): `B/seguimiento/reglas.ts:25-48` · `PATCH /v1/seguimientos/{id}` | No | **Agregar a la ficha** (mismo componente) | `seguimientos-persona.ts` |
| 32 | Conocimiento FAQ (sobre con hash, `entity_id`): `B/conocimiento/conocimiento.ts:publish 50-77`, `B/conocimiento/sobre.ts` · `POST /v1/publicaciones` | No: «Base de conocimiento» está en «Próximamente» (`UI/core/navegacion/navegacion.ts:86`) | **Agregar a Ajustes** como «Lo que el bot sabe en general», guardado en el CRM y publicado por su feed (R5) | `UI/features/settings/settings-page.ts`, `UI/features/settings/faq-bot.ts` (nuevo) |
| 33 | Conocimiento EVENTO y CAMPANA (mismo formulario) | Sí, automático: «Lo que el bot sabe» en `UI/features/eventos/evento-editor.ts:231-245`, publicado por `J/conversationclient/PublicacionesConversacion.java:160-212` | **No hace falta**: duplicaría lo que ya publica el CRM (FR-007a) | — |
| 34 | Métricas del bot: `B/metricas/metricas.ts:load 43-60` · `GET /v1/metricas` | Parcial: «El bot» en `UI/features/kpis/kpis-page.ts:109-130` lee el chat heredado (`J/api/KpisLector.java:100-141`) | **Agregar a KPIs**, sección «El bot», con fuente `/api/bandeja/metricas`; `metrics-panel.ts` (sala) no se toca | `kpis-page.ts`, `UI/core/kpis/kpis.ts` |

**Resumen**: 34 funciones de la blanca → **13 se reutilizan** (5, 6, 8, 10–14, 20, 21, 24, 26, 27), **17 se agregan
a pantallas azules existentes** (4, 7, 9, 15–19, 22, 23, 25, 28–32, 34) y **4 no hacen falta** (1–3, 33).
Ninguna pantalla nueva: Conversaciones, ficha de contacto, Ajustes, KPIs e Inicio ya existen.

Además, **un requisito que ninguna de las dos cumple hoy**: enviar una plantilla aprobada fuera de la ventana de
24 h (FR-002, escenario 1.3). La blanca solo dice «Espera un nuevo mensaje» (`B/app.html:160`). Ver R3.

Lo que solo tiene la azul se conserva: respuestas rápidas (se reutilizan en Bandeja), resumen con IA, filtros por
evento, temperatura y etiqueta (quedan en «Historial», porque leen el chat heredado), atribución y observaciones en
la ficha. Sonido o notificación del navegador: no existe en ninguna; no hace falta.

Pruebas de la blanca que se portan (comportamiento, no archivos): toma con revisión y clave originales; reintento
con el mismo `request_id`; no enviar si la revisión cambió; 409 conserva el borrador; bloquear cambio de
conversación con envío incierto; «Postulantes» viaja en la paginación; ignorar páginas tardías; aceptado ≠
entregado; texto sin interpretar HTML; UUIDv7 válido; avisos en hora de Lima; seguimientos (acciones válidas,
revisión vista, solo vencidos abiertos, vencimiento futuro); métricas (costo desconocido nunca es 0). Fuentes:
`B/*.spec.ts`, `B/*/*.spec.ts`.

Alternativas descartadas: dejar la blanca como respaldo (el dueño lo descartó: dos pantallas, dos inicios de
sesión); que la azul llame `/v1` directo desde el navegador con cookie del bot (exige segundo login y CSRF).

---

## R2. Autenticación CRM → bot sin segundo inicio de sesión

**Decisión**: el bot **no cambia su autenticación**. El CRM expone un proxy `/api/bandeja/**` con una lista
cerrada de rutas (contrato en [contracts/bandeja-crm.yaml](contracts/bandeja-crm.yaml)), protegido igual que el
resto de la consola, y llama al bot con una **credencial de servicio Bearer** actuando en nombre de un operador
fijo **«consola»** (nombre visible: «Consola del equipo»).

Evidencia:
- `CS/api/acceso.py:principal 8-20`: con `Authorization: Bearer` usa `Autenticacion.servicio` y no pide CSRF.
- `CS/infraestructura/autenticacion.py:139 alta_servicio` crea credenciales (`credencial_servicio`,
  `migrations/001_base.sql:119`) con scopes y cuentas; vence a 30 días (l. 146); `deploy/chatbot.remoto.sh:139-154`
  ya aprovisiona una (`channel:send`) y la alarga a 365 días.
- Delegación ya resuelta: TOMAR/DEVOLVER/CERRAR por servicio exige `operador_id` (`CS/dominio/atencion.py:68-74`);
  responder envía en nombre de `conversacion.operador_id` con `chat:send` revalidado
  (`CS/dominio/bandeja.py:212-216`, `CS/workers/envios.py:28-71`); seguimientos exigen `responsable` con
  `followup:write` (`CS/dominio/seguimiento.py:47`). Cubierto por `tests/integration/test_api_conversaciones.py:240`
  y `test_seguimientos.py:236`.
- Registro (FR-006): `auditoria(actor, accion, datos, created_at)` solo inserción (`001_base.sql:145-153`), con
  `atencion:*` (`atencion.py:162`) y `mensaje:manual` (`bandeja.py:339`); `datos.operador_id` = consola;
  `envio.operador_envio`, `comando_atencion`. El CRM no guarda copia (principio V).
- La consola no tiene usuario por persona: Caddy `basic_auth` con un único usuario `puerta`
  (`deploy/crm.caddy`, `@interno`), `UI/core/auth/sesion.ts`, `sesion.interceptor.ts`; el CRM ya registra el
  actor fijo `"consola"` (`J/api/RespuestaConsola.java:25-36`). Por eso «Consola del equipo» es lo máximo que se
  puede registrar hoy, y es lo que pidió el dueño.

Cambio mínimo:
1. **Bot (solo datos)**: alta del operador `consola` (`conversation-service/tools/operadores.py alta`, scopes
   `chat:read chat:assign chat:send followup:read followup:write`, contraseña aleatoria descartada) y de una
   credencial de servicio con `chat:read chat:assign chat:send followup:read followup:write metrics:read` (sin
   `channel:send` ni `knowledge:publish`), 365 días. Va en `deploy/chatbot.remoto.sh` y `deploy/chatbot-una-base.md`.
2. **CRM**: `J/conversationclient/BandejaConversacion.java` (cliente; reutiliza las reglas de
   `ConversationClient`: HTTPS salvo loopback, sin redirecciones, timeout 2–5 s) y `J/api/BandejaController.java`.
   El proxy: (a) reenvía query, cuerpo e `Idempotency-Key`; (b) **inyecta** `account_id`, `operador_id` (atención)
   y `responsable` (seguimientos, solo `null` o consola), para que el navegador no elija; (c) **convierte** 401/403
   del bot por credencial en `502 bandeja_credencial` y la caída o el timeout en `503 bandeja_no_disponible`, para
   que el interceptor de la consola no cierre la sesión del panel; (d) pasa 409/422/429 con su código de dominio;
   (e) enriquece cada conversación con `contacto {id, nombre}` buscando el teléfono E.164 en los contactos del CRM
   (autoridad del CRM, no copia de mensajes).
3. **Configuración**: `renaser.conversacion.bandeja.{habilitada,token,operador-id,cuenta-id,timeout-ms}` con
   valores por defecto en su clase `@ConfigurationProperties`; `base-url` reutiliza
   `renaser.conversacion.envios.base-url`. En `dev` hay un `BandejaFalsa` (principio VI). Variables
   `RENASER_CONVERSACION_BANDEJA_*` en `deploy/compose.yaml` y `deploy/env.ejemplo`, y `/api/bandeja*` dentro de
   `@interno` en `deploy/crm.caddy` (sin esto la ruta quedaría pública).

Alternativas descartadas: cabecera `X-Renaser-Actor` con el nombre de la persona (no hay identidad por persona; se
deja para cuando exista); que el navegador hable con `/v1` con un token emitido por el CRM (expone la credencial);
SSE (el bot no lo tiene; el sondeo a 5 s cumple SC-005).

Riesgos: quien tenga la clave de Caddy actúa como «consola» (igual que hoy con el CRM); la credencial vence si no
se alarga; los cursores van ligados al id de la credencial (`bandeja.py:88,152`), al rotarla se reinician; las
conversaciones ya tomadas por operadores de la 8443 dan `responsable_ajeno` hasta que se devuelvan (paso de corte
en quickstart); cada consulta cruza el Caddy público porque el cliente exige HTTPS.

---

## R3. Plantilla aprobada fuera de la ventana de 24 h

**Decisión**: cambio pequeño en el bot. La política ya admite plantillas con la ventana cerrada
(`CS/dominio/politica.py:94-106`: con ventana cerrada solo pasa `type=template` APROBADA, vigente, de la misma
finalidad y con las variables exactas). Lo que falta:
1. `CS/dominio/atencion.py:139` solo crea la autorización `SERVICIO` si la ventana está abierta. Se amplía: si la
   ventana está cerrada **y la persona pidió atención humana** (estado previo PENDIENTE_HUMANO o TOMADA por la
   consola), TOMAR crea una autorización `SERVICIO` con evidencia `proposito=atencion_humana_solicitada`,
   `message_id` del último entrante y `solo_plantilla=true`, vigente 24 h desde la toma. La política ya obliga a
   que sea plantilla (`ventana_cerrada` para texto).
2. Nuevo `GET /v1/plantillas?account_id=` (`chat:read`): plantillas `APROBADA`, vigentes y de finalidad `SERVICIO`
   de la cuenta, con nombre, idioma y variables (`plantilla_autorizada`, `migrations/005_*.sql:9`). Sin migración.
3. Contrato en `contracts/openapi-conversation.yaml` (se regenera con `tools/exportar_openapi.py`; lo vigila
   `tests/contract/test_openapi.py`). Propuesta: [contracts/conversation-cambios.yaml](contracts/conversation-cambios.yaml).

Principio I: la base es la petición de la propia persona (finalidad SERVICIO) y solo con plantillas de servicio;
no habilita campañas. Alternativa descartada: usar el catálogo de plantillas del CRM (`UI/core/plantillas`), porque
la autoridad de envío y de plantillas autorizadas es el bot (principio V).

---

## R4. Seguimiento en la ficha de la persona

**Decisión**: un componente `UI/features/contactos/seguimientos-persona.ts` dentro de la ficha
(`contacto-ficha.ts`), que también se abre desde la conversación con «Programar seguimiento». Los vencidos de todo
el equipo aparecen como tarjeta en Inicio («lo que necesita atención»), que enlaza a la ficha.

Cambio en el bot: `GET /v1/seguimientos` solo filtra por cuenta (`CS/api/seguimientos.py:30-40`). Se agrega el
filtro opcional `conversation_id` (y `abiertos=true`) en `CS/api/seguimientos.py` y `CS/dominio/seguimiento.py`.
El proxy resuelve contacto → teléfono → conversación (`/v1/conversaciones?search=<E.164>`). Si la conversación no
tiene contacto en el CRM, el seguimiento se programa desde la conversación y se ve ahí.

Alternativa descartada: filtrar en el proxy recorriendo todas las páginas (lento y frágil con el cursor).

---

## R5. Lo que el bot sabe en general (FAQ)

**Decisión**: las FAQ se guardan en el CRM y se publican por el **mismo feed** que ya usa para eventos y campañas
(`J/conversationclient/PublicacionesConversacion.java:listar`, que el worker `CS/workers/conocimiento.py` consulta
cada 60 s). El contrato de publicación del bot ya acepta `type: FAQ` con `palabras` (≤ 100) y `respuesta`, sin caducidad
obligatoria (`CS/dominio/contratos.py:417-440`). Se edita en
**Ajustes**, sección «Lo que el bot sabe en general», con el mismo patrón de «Lo que el bot sabe» del evento; se
quita «Base de conocimiento» de «Próximamente».

Tabla nueva `crm.conocimiento_faq` en V37 (ver [data-model.md](data-model.md)). Sin hash en el navegador: el CRM
calcula revisión y tombstone como hace con eventos. Antes del corte se cuentan las FAQ publicadas desde la 8443 en
la base del bot; si hay alguna, se importan al CRM y se retiran las viejas con un tombstone de su misma
`source`/`external_entity` (una sola vez; la fuente del feed del CRM es otra, así que no se pisan solas).

Alternativa descartada: portar `sobre.ts` y un proxy a `POST /v1/publicaciones` (dos caminos de publicación y la
credencial de la consola necesitaría `knowledge:publish`).

---

## R6. Métricas del bot

**Decisión**: la sección «El bot» de KPIs (`UI/features/kpis/kpis-page.ts:109-130`) pasa a leer
`/api/bandeja/metricas` (proxy de `GET /v1/metricas`). Se muestra lo de la blanca (`B/metricas/metricas.html`):
conversaciones, captados, conversiones confirmadas, pendientes, costo conocido (nunca 0 si es desconocido),
latencia p50/p95, derivadas, envíos fallidos o sin confirmar y presupuestos. Los números del chat heredado de
`J/api/KpisLector.java:100-141` dejan de mostrarse (están congelados). `features/metrics/metrics-panel.ts` (sala) no
se toca.

---

## R7. Alta de evento y campaña (historias 2 a 5): qué existe y qué falta

Recorrido de hoy (coincide con el BPMN v2: 36 acciones, 12 vistas, 3 herramientas): `/eventos` → `/eventos/nuevo`
(`evento-editor.ts:guardar`, `POST /api/admin/eventos`) → `/eventos/:id/campanas` (`campana-form.ts`) →
`/variantes/:id` → generador en `:8444` (asistente de 4 pasos que vuelve a pedir ciudad, lugar, fechas, cupos,
quién dirige, acceso, precio) → `/variantes/:id` (revisión, `aprobar.ts`, enlace y QR) → `/campanas/:id/flyer`
(vuelve a pedir ponente, rol, cupos, modalidad) → `/eventos/:id` (encender «Publicado» e inscripción) → terminal
(`encender-chatbot.sh sombra`, reinicia el CRM).

| FR | Hoy | Decisión |
|---|---|---|
| 010 | No: 3 llamadas en 3 pantallas | `POST /api/admin/altas` (una transacción, `Idempotency-Key`) que usa `GestionEventos.crear`, `GestionCampanas.crear` y `GestionVariantes`; pantalla en la ruta existente `/eventos/nuevo` (y «Nueva campaña» del evento abre el mismo formulario con el evento elegido) |
| 011 | Parcial: quién dirige, rol, cupos y modalidad solo en `flyer` (V21/V22); acceso y precio solo en el `brief.json` de LS; no hay ciudad | V37: `evento.quien_dirige`, `quien_dirige_rol`; `campana.ciudad`, `cupos`, `modalidad`, `acceso`, `precio`, `moneda`, `enlace_pago`, `como_llegar`, `quien_dirige` (si cambia), `hora_registro`. El flyer (`DatosDelFlyer`) y el brief de LS leen de ahí |
| 012 | Parcial: el mapeo de `aprobar.ts` permite «Otro día»; LS deja editar sesiones | El mapeo se limita a los días de la campaña; LS muestra sesiones y planes de solo lectura si la landing viene del CRM |
| 013 | Parcial: valores existen (`MENSAJERIA_POR_DEFECTO`, `PLANTILLAS_POR_DEFECTO`, `slugDesde`, `CoordenadasDeMaps`) pero dentro de `<details>Opciones avanzadas` (`evento-editor.ts:279-339`) | Filas «Mensajes automáticos: los de siempre · Cambiar»; sin `<details>`; latitud y longitud salen solo de Maps |
| 014 | Parcial: quedan «variante», «slug», «(c:…)», «HTML», «mapeo», `CORS` | Repaso de textos con la lista de términos prohibidos del escenario 2.4 y una prueba que la recorre |
| 015 | No (solo duplicar variante) | `copiarDe` en el alta: copia todo menos los días, incluidos los datos del flyer |
| 016 | Parcial: guía por variante (`guia-variante.ts`, `Situaciones.motivos`) | `GET /api/admin/campanas/{id}/preparacion` que reúne landings, flyer, enlace y QR, evento publicado, inscripción y «el bot lo reconoce»; se muestra en `/eventos/:id/campanas` |
| 017 | No: `Aprobacion.aprobar` solo aprueba la versión | `POST /api/admin/campanas/{id}/publicar {publicarAhora}`: publica el evento y enciende la inscripción por WhatsApp si es gratis (apagada si es de pago); «No publicar todavía» deja todo listo |
| 018 | No (ver R8) | `"eventos":"*"` en la credencial del bot |
| 019 | Sí casi completo (motivo 5–500, auditoría) | Se conserva; el autor sigue siendo «consola» |
| 020 | No: landing solo a mano desde LS; flyer síncrono (~50 s) | Orquestador asíncrono en el CRM (R9) |
| 021 | Sí en el diseño (flyer calcula fechas en `DatosDelFlyer`); hueco en LS (precios y sesiones editables) | El brief se arma desde el CRM; fechas, sedes y precios se muestran fijos |
| 022 | Parcial: etapas solo dentro de LS (`LS/panel/src/estado.ts:TEXTO_ETAPA`) | El CRM guarda la etapa en `borrador_ia` y la lista la muestra en palabras |
| 023 | Parcial: «+ Añadir variante» pide nombre | Botón de un clic «Otra landing para otro anuncio» con nombre por defecto, código propio y borrador IA opcional |

Se reutiliza lo hecho en las specs 001 (campañas, revisión, `(c:)`, embudo), 003 y 005 (flyer), 009 (Hotmart) y 010
(generador). Esta spec reemplaza las tareas T031–T036 y T040–T041 de la 004; los flujos `e2e/maestro/01-03` se
actualizan, no se borran.

### Inventario del alta (BPMN v2, 37 elementos) → destino en la pantalla única

| id | Elemento | Nivel | Hoy se escribe… | Destino |
|---|---|---|---|---|
| a1 | Nombre del evento | evento | editor y generador | Escribir |
| a2 | Programa | evento | una vez | Escribir (opcional), base de la IA |
| a3 | Fechas y horario | campaña | campaña, generador, LS | Escribir |
| a4 | Sede, dirección y Maps | campaña | campaña, lugar del evento, generador | Escribir (Maps opcional) |
| a5 | Subir HTML | landing | una vez | Alternativa visible «Subir landing hecha afuera» |
| a6 | Revisión, arreglar, mapeo, aprobar | landing | una vez | Automático, acción en la lista |
| a7 | Enlace de WhatsApp, saludo y QR | campaña | saludo en campaña y variante | Automático; saludo por defecto con «Cambiar» |
| a8 | Enlace de registro | evento | — | Automático |
| a9 | Pestañas Evento, Campañas, Tablero | — | — | Se quedan |
| a10 | Foto, versiones y chat del flyer | campaña | una vez | Automático (IA); foto opcional |
| b1 | Quién dirige | evento (cambiable por campaña) | flyer y generador | Escribir |
| b2 | Rol | evento | solo flyer | Por defecto con «Cambiar» |
| b3 | Ciudad | campaña | generador, lugar del evento | Escribir |
| b4 | Cupos | campaña | flyer y generador | Por defecto «sin límite» con «Cambiar» |
| b5 | Modalidad | campaña | solo flyer | Por defecto «Presencial» con «Cambiar» |
| b6 | Acceso, precio, enlace de pago | campaña | generador y SQL de Hotmart | Por defecto «Gratis» con «Cambiar»; si es de pago se escribe |
| b7 | Lugar por defecto del evento | evento (legado) | duplica a4 | Heredado y oculto (eventos antiguos) |
| b8 | Cómo llegar y horario para el bot | campaña | horario duplica a3 | «Cómo llegar» se escribe (opcional); horario automático |
| b9 | Duplicar landing | landing | — | Un clic «Otra landing para otro anuncio» |
| c1 | «Publicado» | evento | se vuelve al editor | Automático al aprobar y publicar |
| c2 | Inscripción por WhatsApp | evento | se vuelve al editor | Automático: gratis encendida, pago apagada |
| c3 | Identificador (slug) | evento | una vez | Por defecto con «Cambiar» (solo al crear) |
| c4 | Tope diario (8) | evento | una vez | Por defecto con «Cambiar» |
| c5 | Cierre del registro (−180 min) | evento | una vez | Por defecto con «Cambiar» |
| c6 | Latitud y longitud | campaña | a mano y Maps | Automático desde Maps |
| c7 | Flujo de mensajes y plantillas | evento | una vez | «Los de siempre» con «Cambiar» |
| c8 | Nombre de la landing | landing | formulario, archivo o LS | Por defecto con «Cambiar» |
| c9 | Saludo y enlace por landing | landing | repite a7 | Heredado |
| c10 | «Quiero mi entrada (slug)» | evento | — | Automático, secundario |
| c11 | Hora de registro | campaña | solo generador | Por defecto con «Cambiar» |
| c12 | Días del flyer | campaña | repite a3 | Heredado (todos los de la campaña) |
| c13 | Lista de eventos del bot | sistema | script por evento | Automático (R8) |
| d1 | Ayuda «SÍ, ACEPTO» | — | corregida (c9a7096) | Hecho |
| d2 | Aviso del «mini formulario» | — | corregido (c9a7096) | Desaparece con c2 automático |
| d3 | «Para la landing, el identificador es…» | evento | `evento-editor.ts:273-274` | Desaparece con el rediseño del alta |
| d4 | `cambiarRuta`, `copiarRutaDelEvento` | — | quitados (2e3453c) | Hecho |
| d5 | `ruta_activa` en el feed | campaña | `PublicacionesConversacion.campanas()` | Fuera de alcance: rama de limpieza (spec, Assumptions) |

Escribir: 7 (a1, a2, a3, a4, b1, b3, b8). Todo lo demás es por defecto, heredado o automático. SC-003 (0 campos
repetidos) se comprueba con esta tabla.

---

## R8. El bot reconoce un evento publicado sin pasos técnicos (FR-018)

Hoy el bot **sí** consulta el feed del CRM cada 60 s (`CS/workers/conocimiento.py:INTERVALO_S`), pero el CRM solo
resuelve los eventos de la lista fija de la credencial (`J/conversationclient/IntegracionCredenciales.java`,
`RENASER_CONVERSACION_INTEGRACION_CREDENCIALES`), leída al arrancar. La arma `deploy/chatbot.remoto.sh:credencial_crm`
con un SELECT y reinicia el CRM. La misma lista bloquea inscribir (`OperacionesConversacion`, 403
`evento_no_autorizado`), entradas, flujos, atribuciones, consultas y proyecciones.

**Decisión**: `IntegracionCredenciales` acepta `"eventos":"*"`; `Permiso.eventos()`/`evento(id)` se calculan contra
`crm.evento` en cada petición con caché de 30 s. `credencial_crm` escribe `"*"`; se corre una última vez. Sin
migración. El feed sigue publicando solo eventos publicados con días futuros. El bot lo ve en ≤ 60 s; la lista
para publicar marca «El bot ya lo reconoce» solo cuando existe la revisión vigente de `evento:<id>` en
`crm.conversacion_publicacion` (fila que se escribe cuando el bot consultó el feed), así que es una confirmación
real y SC-007 se prueba después de esa marca.

Alternativa descartada: tabla de eventos autorizados llenada al crear cada evento (más código; con una sola cuenta
equivale a «todos»). Nota: la spec 002 pedía eventos explícitos
(`specs/Draft/002-chatbot-independiente/evidencia-operaciones-crm.md:26`); queda superado aquí, con este motivo.

---

## R9. Borradores con IA en paralelo y su avance

**Decisión**: orquestador asíncrono en el CRM (`J/campanas/aplicacion/BorradoresIA.java`) con estado persistido en
`crm.borrador_ia` (V37). Al crear la campaña con «Preparar con IA» (marcado por defecto) lanza dos trabajos:
- **Flyer**: llama a `GeneracionFlyer.generar` (hoy síncrono, ~50 s, idempotente por `idPeticion`, 409 si ya está
  en curso, 422 `FaltanDatos` sin fecha, hora y sede) en un hilo virtual, después de guardar los días.
- **Landing**: cliente nuevo `J/landingclient/GeneradorLandings.java` hacia LS por la red de Docker: crea el trabajo
  con el brief armado desde el CRM y `crm_variante_id`, sigue `GET /api/trabajos/:id` y traduce la etapa
  (`LS/panel/src/estado.ts:TEXTO_ETAPA`: «Diseñando las páginas», «Revisando que todo funcione») a
  `borrador_ia.etapa`; al terminar pide `POST /api/eventos/:evento/crm/publicar`, que sube el sitio a la variante y
  dispara la revisión de siempre. Nada se publica solo.
- Fallo o más de 15 min: `estado=FALLIDO` con motivo en llano; «Reintentar» o «Subir landing hecha afuera». Si LS
  está apagado (perfil `landings`), el borrador falla al instante con «El diseñador de landings no está encendido».
- En `dev`, `GeneradorLandingsFalso` y el flyer de siempre (principio VI).

Riesgos: LS procesa de uno en uno y cuesta hasta 2,5 USD por diseño; LS exige ponentes de `marca.json` (quién
dirige es texto libre en el CRM): LS acepta un ponente sin foto cuando viene del CRM.

---

## R10. Concurrencia, idempotencia y duplicados

- Alta: `Idempotency-Key` (UUIDv7 del navegador, guardado en borrador local) en `crm.alta_idempotencia` (V37). Un
  reintento devuelve el mismo evento, campaña y landing (edge case «cierra la pestaña»): hoy `slugLibre` crearía
  otro evento.
- Edición concurrente de campaña: columna `campana.version` (V37) y `expectedVersion` en el guardado → 409 «Otra
  persona cambió esta campaña. Recarga para ver sus cambios». Hoy no hay control (gana el último).
- Bandeja: `expected_revision` del bot en el cuerpo y 409 `revision_obsoleta` (no se usa `If-Match`).
- Límite conocido: `uq_dia_evento_fecha (evento_id, fecha)` (V1) impide dos campañas del mismo evento el mismo
  día; no se toca (migraciones solo aditivas). Mensaje en llano: «Ese día ya tiene una campaña de este evento».

---

## R11. Migraciones

Siguientes libres: **`src/main/resources/db/migration/V37__consola_unica.sql`** (renumerada de V36: la
`V36__campanas_recorrido.sql` llegó antes por `main`) y **`conversation-service/migrations/019_*`** (la última es `018_postulantes_ex.sql`).
El bot **no necesita migración** (R2, R3 y R4 usan tablas existentes). V37 es una sola, aditiva, con todo el esquema
de la spec, para que no haya dos frentes peleando el número.

---

## R12. Enmienda del principio VIII (constitución 3.0.0)

Hoy VIII exige «permitir atención humana sin CRM disponible», que era justo la razón de la 8443. Al quitarla, la
atención humana depende de la consola del CRM. **Decisión del dueño**, MAJOR (redefine un principio):

> El nuevo bot MUST iniciar, guardar entradas, mantener historial y **seguir atendiendo** sin CRM disponible. La
> atención humana se hace desde la consola del CRM, que habla con el bot solo por contrato; si el CRM no responde,
> nada se pierde: el bot conserva lo que espera a una persona, lo devuelve al bot pasado su plazo y todo aparece en
> la consola cuando el CRM vuelve. (El resto de VIII no cambia.)

Mitigaciones que ya existen: el webhook llega directo al bot por Caddy (no pasa por el CRM); devolución automática
al bot a los 10 min (`CS/settings.py:25`, `devolver_al_bot_min`); la API `/v1/sesion` del bot se conserva para
pruebas y herramientas, sin pantalla. La prueba de SC-006 es la evidencia.

---

## R13. Criterios de interacción (Emil Kowalski) → reglas concretas para la consola

Base: `/home/ricardo/.claude/skills/emil-design-eng/SKILL.md`. Aplican a todo lo que toca esta spec.

| # | Regla | Cómo se aplica aquí | Requisito |
|---|---|---|---|
| 1 | La frecuencia decide si algo se anima | Decenas de veces al día → **sin animación**: abrir conversación, cambiar pestaña o chip, copiar enlace, descargar flyer, enviar respuesta, «Cargar más». Ocasional (aviso, confirmación dentro de la página) → 150–200 ms. Raro (campaña publicada) → un detalle ≤ 300 ms | FR-025 |
| 2 | Respuesta inmediata al presionar | Todo botón y fila clicable: `:active { transform: scale(0.97) }`, 100–160 ms `ease-out` (la consola ya usa 0.98 en `styles.scss:527,558`; se unifica). Al pulsar, el botón cambia al instante a su verbo en curso («Tomando…», «Enviando…», «Creando…») y se deshabilita | FR-024 |
| 3 | Respuesta optimista donde es segura | La respuesta aparece en el hilo al instante con «Enviando»; luego «Aceptado», «Entregado», «Leído» o «No salió · Reintentar». La fila creada aparece en la lista antes de que termine la IA | FR-024 |
| 4 | Ningún indicador sin texto | Todo spinner o esqueleto lleva palabra («Cargando conversaciones…», «Diseñando las páginas»); estados de entrega con icono **y** texto, nunca solo color o palomitas | FR-024, FR-022 |
| 5 | Curvas y duraciones | Entrar y salir: `cubic-bezier(0.23, 1, 0.32, 1)`; moverse en pantalla: `cubic-bezier(0.77, 0, 0.175, 1)`; nunca `ease-in`; ≤ 250 ms; tokens `--ease-out`, `--dur-rapida` (120 ms), `--dur-media` (200 ms) en `styles.scss` | FR-026 |
| 6 | Solo `transform` y `opacity`; nunca `transition: all` | Revisión en cada PR de los archivos tocados | FR-026 |
| 7 | Nada aparece desde `scale(0)` | Avisos y confirmaciones entran desde `scale(0.97)` + `opacity: 0`; los diálogos se quedan centrados | FR-026 |
| 8 | Reducir movimiento = menos, no cero | Cambiar la regla global de `styles.scss:333-340` (hoy anula **todas** las transiciones): con `prefers-reduced-motion: reduce` se quitan `transform` y desplazamientos y se **conservan** opacidad y color | FR-026, edge case |
| 9 | Hover solo con puntero fino | `@media (hover: hover) and (pointer: fine)` para efectos de hover | FR-027 |
| 10 | Transiciones interrumpibles | CSS `transition`, no `@keyframes`, para lo que se repite (contador, filas nuevas, estado del botón) | FR-026 |
| 11 | La lista no salta | Mensajes nuevos con la persona escribiendo: no mover el hilo; aviso «2 mensajes nuevos · Ver» al pie. En la lista, las filas nuevas entran arriba sin mover la que está seleccionada | edge case |
| 12 | El contador cambia sin rebote | Solo cambia el número (cifras tabulares, ya en `styles.scss`) | FR-005 |
| 13 | Confirmar solo lo que no se deshace, dentro de la página | «Resolver», «Descartar con motivo», «Aprobar y publicar»: confirmación en línea, nunca `confirm()` del navegador. Tomar, devolver, copiar: sin confirmación | FR-025 |
| 14 | Objetivos amplios y texto legible | Botones ≥ 40 px de alto, filas ≥ 48 px, cuerpo ≥ 15 px; a 1366 px sin desplazamiento lateral; truncado con «…» y texto completo en `title` | FR-027, edge cases |
