# Research: Automatizaciones de redes

**Fecha**: 2026-10-15 · Complementa [research-openreply.md](research-openreply.md) (análisis del código ajeno).

## R0. Lo que ya existe y no se duplica

| Pieza | Dónde | Cómo la usa la 014 |
|---|---|---|
| Cuenta y identidad por canal | `conversation-service/migrations/001_base.sql:2-15` — `cuenta_canal(ambito, proveedor, cuenta_externa, fase, bot_pausado)` e `identidad_canal(cuenta_id, interlocutor, crm_contact_id, evidencia)` | Ya son **multicuenta y multiproveedor** (`proveedor text DEFAULT 'whatsapp'`). Instagram/Messenger/TikTok = nuevos valores de `proveedor`. No se crea otra tabla de cuentas: se añade `cuenta_red` con lo propio de redes. |
| Contrato de canal | `dominio/contratos.py`: `SujetoCanal.interlocutor` con patrón `^[0-9]{5,20}$` (`:58-61`) y `AtribucionCRM.canal: Literal["WHATSAPP"]` (`:256`) | Se amplía de forma **opcional y compatible**: `canal` admite más valores y el interlocutor alfanumérico solo cuando `canal != WHATSAPP`. El contrato de WhatsApp queda idéntico (test de contrato). |
| Canal de WhatsApp | `infraestructura/meta.py`: `MetaFake`, `MetaCloud.enviar(envio)->id`, `RechazoCanal`, `RECHAZOS_DEFINITIVOS`, `canal_configurado` | Es el **primer adaptador**; se envuelve, no se reescribe (R1). Ya modela «éxito / rechazo definitivo / incierto». |
| Outbox y despachador | `workers/envios.py` (`Despachador.una_vez`: lease vencido → `INCIERTO`; bloqueo sujeto→cuenta→conversación→envío; un envío en vuelo por conversación) | El bot sigue siendo el único emisor; para `destino_remoto='portero'` su despachador delega en el portero (cola y cupos por cuenta allí) y recibe el acuse. |
| Política de envío | `dominio/politica.py:115-128` (ventana 24 h, `ventana_cerrada`, campaña necesita plantilla y consentimiento) | Se parametriza la ventana por canal (capacidades). |
| Atribución por campaña | `dominio/contratos.py:AtribucionCRM`, `015_atribucion_campana.sql`, trabajo `atribucion.campana`; enlace `(c:<código>)` | El **puente a WhatsApp** reutiliza `(c:…)` tal cual. |
| Recorridos | spec 012: `RECORRIDO` en el feed, motor `dominio/recorridos.py`, ids de botón `paso:<campana>:<version>:<paso>:<opcion>` | Independiente del canal salvo las capacidades de botón; se reutiliza. |
| Calendario de contacto, baja | spec 012 / principio II; `supresion` | Aplican por persona **vinculada**. |
| Grupos por ciudad | spec 013, `dominio/grupos.py` | Acción `ENVIAR_GRUPO`. |
| Captación desde redes | `dominio/captacion.py` (RED regex, nombre → ciudad → grupo) | Se conserva como respaldo del botón de la publicación. |
| Lectura de redes en el CRM | `redes/infraestructura/ClienteGraphMeta.java` (solo GET, `SoloLecturaMetaTest`), `LectorInstagramMeta`, `LectorFacebookMeta`, `ClienteTiktok`, `CifradoDeTokens`, `ConexionesTiktok` | Se reutilizan para publicaciones, selector de «publicación» y salud de lectura. La **escritura** nunca vive en `redes/` (R3). |
| Bandeja azul | spec 011: `BandejaController`, `BandejaConversacion`, `crm-ui/features/conversations/*` | Se añade `canal`/`red` como campo opcional. |
| Contactos / etiquetas / interesados | `V12` interesado, `V14` `contacto_etiqueta(telefono_normalizado, etiqueta)`, `V17` `interesado.campana_id` | Destino del contacto vinculado. |
| Ajustes y Redes | `crm-ui/features/settings/*` (ya `grupos-whatsapp.ts`, `calendario-contacto.ts`), `features/redes/*` | Ahí viven las pantallas nuevas. |

## R1. Patrón Adapter: puerto `Canal`

**Decisión (coordinador, 15/10/2026)**: puertos y adaptadores en el **portero de redes**, un proceso nuevo con la
misma imagen del bot y otro entrypoint (`python -m renaser_conversacion.portero`). WhatsApp se queda en el bot
(`infraestructura/meta.py`); el motor lo trata con el mismo puerto. Paquete nuevo
`conversation-service/src/renaser_conversacion/portero/canales/`:

```
canales/
  puerto.py        # Protocol Canal, Capacidades, Salud, EventoEntrante (unión etiquetada), Resultado
  registro.py      # RegistroCanales: red -> fábrica(cuenta) -> CanalCuenta (cacheado, con credencial)
  instagram.py     # MetaInstagram (Instagram Login), webhooks, Send API, comments/replies
  messenger.py     # MetaMessenger (Facebook Login con Página)
  tiktok.py        # TiktokNegocio (capacidades por cuenta, apagadas por defecto)
  falsos.py        # un Falso por red, determinista, con ráfagas y fallos programables
  errores.py       # tablas de clasificación por red -> Resultado
```

Forma del puerto (Python `Protocol`, sin herencia obligada):

| Método | Responsabilidad |
|---|---|
| `verificar(cabeceras, cuerpo_crudo) -> bool` | firma del proveedor (HMAC-SHA256 con secreto de la app) |
| `normalizar(carga) -> list[EventoEntrante]` | traduce el JSON del proveedor a eventos: `ComentarioRecibido`, `MensajeRecibido`, `BotonPulsado`, `MensajeLeido`, `MencionRecibida`; descarta ecos y propios |
| `enviar(cuenta, destinatario, contenido, contexto) -> Resultado` | DM o respuesta privada (el `contexto` trae `comentario_id` si es privada) |
| `responder_comentario(cuenta, comentario_id, texto) -> Resultado` | respuesta pública |
| `capacidades(cuenta) -> Capacidades` | `comentarios_webhook`, `respuesta_publica`, `respuesta_privada`, `dm_a_quien_escribio`, `botones_max`, `titulo_boton_max`, `ventana_mensaje_h`, `ventana_privada_dias`, `verifica_seguidor`, `sondeo`, `historias` |
| `salud(cuenta) -> Salud` | token, webhook, último error, límites |
| `renovar(cuenta) -> Credencial` | solo si el proveedor lo soporta (Instagram sí) |

`Resultado` = `ENTREGADO(id_externo)` / `RECHAZADO_DEFINITIVO(motivo)` / `REINTENTABLE(motivo, despues)` /
`INCIERTO(motivo)`. Es la generalización de `RechazoCanal`/excepción de `MetaCloud`.

**Por qué no heredar de una clase base**: tres proveedores con formas de evento distintas; un `Protocol` evita una
jerarquía rígida y permite el falso sin ceremonias. **Por qué un portero y no dentro del bot**: los webhooks públicos y los picos de una cuenta viral no deben poder
frenar WhatsApp; se despliega, se escala y se apaga solo. **Por qué no en el CRM**: el bot es la autoridad de
mensajes y el único emisor por conversación (V, VIII). El portero **ejecuta**: el bot decide qué decir y le delega
el envío (`POST /interno/v1/envios`), y el portero devuelve el acuse. Las respuestas públicas a comentarios no son
mensajes de conversación y las envía el portero directamente.

**Opciones evaluadas**: A) todo dentro del bot; **C) portero propio** — elegida. Decisión del dueño: producto
propio, sin SaaS de terceros ni como plan B. A acopla los picos de redes con WhatsApp.

**Alternativas descartadas**: (a) una clase por red con `if red == …` en el motor: lo que hace OpenReply, no escala
a 3 redes; (b) un servicio de «redes» con su propia autoridad de mensajes: dos emisores por conversación.

## R2. Patrón Strategy: disparadores

**Decisión**: `dominio/disparadores.py` define `Disparador` (Protocol) con
`evaluar(evento, regla, contexto) -> Decision`, `Decision = Coincide(datos) | NoCoincide(motivo)` y un
`REGISTRO: dict[str, Disparador]`. El **motor** (`dominio/redes.py`) hace siempre lo mismo:

1. Resolver cuenta y capacidades → 2. reglas candidatas por alcance → 3. para cada una, `REGISTRO[regla.disparador].evaluar`
→ 4. ordenar coincidencias por prioridad → 5. aplicar guardas (propio, ya respondido, límite 1 privada) →
6. ejecutar **acciones** (otra estrategia: `Accion` Protocol: `planificar(interaccion, regla) -> list[Envio|Efecto]`)
→ 7. registrar `interaccion_red` con el porqué.

Dos Strategy independientes (disparador y acción) → `n + m` clases, no `n × m`. Cada una es una función pura sobre
datos, testeable sin red ni base. Las acciones **solo planifican** (insertan en `envio`/efectos en la misma
transacción); el despachador ejecuta (outbox). Añadir `RESPUESTA_A_HISTORIA` = una clase + una línea en el registro.

La coincidencia de texto vive en `dominio/normalizacion.py` (función pura `coincide(texto, palabras, modo, excluir)`)
con tabla de pruebas (FR-013). Adopción desde OpenReply: `keyword-matcher.ts:106-228` (R-OR §4), sin la parte
árabe/persa.

## R3. Quién es dueño de qué: CRM autor, bot ejecutor, feed versionado

Mismo patrón que 012 y 013 (principio V, «integración por contratos, sin acceso directo a tablas»):

| Dato | Autor (autoridad) | Ejecutor | Cómo llega |
|---|---|---|---|
| Cuentas conectadas, OAuth, renovación, credencial cifrada | **CRM** (`redes/automatizacion`) | portero | catálogo versionado (la credencial viaja cifrada) |
| Reglas, respuestas, etiquetas, campaña de origen | **CRM** (consola) | portero | catálogo versionado |
| Publicaciones y su metadato | CRM (`LectorInstagram/Facebook`, ya existe) | consola | lectura |
| Webhooks, interacciones, cupos, ejecución del envío por red | **portero** | CRM (lectura) | sobre `red.interaccion` (agregados y eventos de contacto) hacia `POST /api/integraciones/conversacion/v1/redes/…` |
| Conversación, identidades, historial, único emisor | **bot** | portero ejecuta el envío | `POST /interno/v1/envios` y acuse |
| Contacto de red y su vínculo con un teléfono | CRM | bot aporta la evidencia vía portero | `vinculos` (el CRM confirma y propaga etiquetas) |

**Por qué las credenciales en el CRM**: ya tiene `CifradoDeTokens`, el módulo `redes`, el OAuth de TikTok
(`AutorizacionTiktok`) y la consola; el portero funciona con la última copia si el CRM cae (VIII), por eso la
credencial **viaja al portero cifrada** (AES-GCM, clave compartida por entorno), nunca en claro ni en logs. El
descifrado ocurre en memoria al enviar. Alternativa descartada: guardar el token solo en el portero: obligaría a que el
portero haga OAuth y duplicaría `AutorizacionTiktok`/`CifradoDeTokens`.

**Consecuencia para `SoloLecturaMetaTest`**: hoy veta cualquier cliente HTTP fuera de `ClienteGraphMeta` y cualquier
no-GET. El intercambio de código por token (POST a `api.instagram.com/oauth/access_token`) y la suscripción
(`POST /{id}/subscribed_apps`) **no son GET**. Se crea `ClienteOAuthMeta` (clase propia) y se actualiza la prueba
para permitir **solo** esa clase y **solo** esos tres puntos (token corto→largo, `ig_refresh_token` es GET,
suscripción). Va en la tabla de complejidad del plan.

## R4. Meta: permisos, webhooks, roles, revisión, verificación y ventanas

*Verificado el 15/10/2026 en developers.facebook.com (páginas `instagram-platform/overview` y
`instagram-platform/private-replies`); lo marcado «(T003)» se revalida al empezar a construir.*

| Tema | Regla | Efecto en el diseño |
|---|---|---|
| Permisos Instagram Login | `instagram_business_basic`, `instagram_business_manage_comments`, `instagram_business_manage_messages` (más `…_manage_insights` para métricas; OpenReply la pide, nosotros no la necesitamos) | OAuth pide los tres. |
| Permisos Facebook Login (Messenger) | `pages_messaging`, `pages_manage_metadata`, `pages_read_engagement`, `pages_manage_engagement`, `pages_show_list` (T003: confirmados con fuente solo `pages_messaging` y `pages_manage_metadata`; los otros tres no aparecen en las páginas de webhooks y respuestas privadas, se piden como es habitual y se confirman al pasar la app a Live) | OAuth de Página. |
| Webhooks Instagram | suscribir `comments` y `live_comments` (verificado), `messages`, `messaging_postbacks`, `messaging_seen`, `messaging_referral`, `mentions` (T003: `mentions` de Instagram sigue sin confirmar en la documentación consultada; se mantiene suscrito y el parser lo tolera) | Normalizador con esos campos. |
| Webhooks Página | objeto `page`: `feed` (comentarios), `messages`, `messaging_postbacks` (T003 confirmado: `feed` entrega `comment_id`, `post_id`, `from`, `message`, `parent_id`, `verb=add`; no se envían webhooks de anuncios, pero sí de sus comentarios; todo exige `pages_manage_metadata` de un admin con tarea MODERATE; `mention` de Página existe, con reservas de permisos) | idem. |
| **Respuesta privada** | dentro de **7 días** del comentario; **solo un mensaje** al comentador; seguimiento solo si la persona responde y dentro de **24 h** de su respuesta (verificado). Soporta publicaciones, reels, historias, Live (solo durante la transmisión) y anuncios. | `ventana_privada_dias=7`, restricción `UNIQUE` por comentario, estado `VENCIDA`. |
| Ventana de mensajes | responder en **24 h** al último mensaje de la persona; etiqueta `human_agent` extiende a **7 días** solo para atención humana (verificado) | Nunca etiqueta para campañas; `human_agent` solo desde la Bandeja con humano (fase 3, opcional). |
| Límites | **Private Replies: 750/h** por cuenta para publicaciones y reels (100/s para Live); **Send API: 100/s** texto/enlaces, 10/s audio/video; **Conversations API: 2/s** (verificado) | Cupo por cuenta 600/h por defecto (80 %), en tabla `portero_cupo` (R8). Regla del dueño: un private reply por comentarista dentro de 7 días; luego 24 h si responde; Human Agent 7 días solo con humano. |
| Acceso estándar vs avanzado | **Estándar**: por defecto, basta si la app la usan solo personas con rol en la app. **Avanzado**: para cuentas que no son tuyas o personas sin rol; exige **revisión de app y verificación del negocio** (verificado) | Renaser hoy: sin verificación → **solo cuentas propias con rol**. La consola lo dice. Un aliado externo = proyecto aparte. |
| Roles | Cuenta de Instagram profesional conectada por una persona con **rol en la app** (admin/desarrollador/probador) | Cada dueño de cuenta debe ser agregado a la app antes de conectar. |
| Modo de la app | En desarrollo solo entrega webhooks de cuentas con rol; para producción real hay que pasar la app a «Live», lo que exige URL de política de privacidad y de **eliminación de datos** | FR-042; tarea del dueño. |
| Revisión de app (si algún día) | `META_APP_REVIEW.md` de OpenReply sirve de plantilla: justificación por permiso y un video de 2–3 min | Se guarda como guía en `quickstart.md` (apéndice). |

**Qué debe hacer el dueño en Meta** (se repite en el informe y en `quickstart.md`): (1) tener una **app de Meta**
con el producto Instagram y otro de Messenger, en modo desarrollo al inicio; (2) agregar a los dueños de cada cuenta
como administradores/probadores de la app; (3) pasar cada cuenta a profesional (negocio/creador) y, para Facebook,
tener una Página; (4) cargar `INSTAGRAM_APP_ID/SECRET`, `META_VERIFY_TOKEN`, URL de webhook (EC2, HTTPS); (5) publicar
URL de privacidad y eliminación de datos; (6) decidir si inicia la **verificación del negocio** (necesaria solo si se
quiere conectar cuentas ajenas); (7) activar el pago pendiente de Meta (error 131042) si el WhatsApp lo exige.

*T003 revalidado el 15/10/2026 en developers.facebook.com: `messenger-platform/webhooks`, `messenger-platform/discovery/private-replies`, `graph-api/webhooks/reference/page`, `facebook-login/guides/access-tokens/get-long-lived`.*

## R5. Identidad por red unida al contacto del CRM solo con dato verificado

Hecho: el contacto del CRM se llama por **teléfono normalizado** (`contacto_etiqueta.telefono_normalizado`, V14);
Instagram/Messenger/TikTok **no entregan teléfono**. Por eso:

1. `identidad_canal` ya guarda `(cuenta, interlocutor)` (IGSID/PSID/`open_id`) y tiene `crm_contact_id`.
2. En el CRM nace un **`contacto_red`** (sin teléfono) con red, cuenta, usuario visible, campaña, etiqueta. Es lo que
   el equipo ve en «Contactos» como «de red».
3. **Vínculo verificado**: el DM de «continúa por WhatsApp» lleva un botón `wa.me/<número>?text=Hola… (r:<token>)`.
   `token` es de un solo uso, 8 caracteres, expira en 7 días y se emite por identidad. Cuando el bot recibe en
   WhatsApp un mensaje con `(r:token)`, **el teléfono sale del propio canal de WhatsApp (ya verificado por Meta)** y
   se enlaza a la identidad de red del token. Evidencia: `token_hash`, mensaje de WhatsApp, fecha. No hay búsqueda
   por nombre, usuario ni parecido (FR-026, SC-004).
4. Segundo camino: si la persona ya es contacto por teléfono y en la red pide algo que exige teléfono, se le manda
   el mismo enlace; sin el mensaje de WhatsApp no hay vínculo.
5. Al vincular, el CRM copia la etiqueta a `contacto_etiqueta` y la campaña a `interesado` (si no existía); no
   sobrescribe campaña de un interesado que ya la tenía (primera atribución manda; se guarda la segunda como
   «contacto adicional» en la ficha).
6. **No** se usa el nombre de pila de Instagram para llamar a la persona por su nombre real en WhatsApp.

Alternativas descartadas: pedir el teléfono en el DM y fiarse (puede ser ajeno → riesgo de enviar a un tercero, viola
I); coincidencia por nombre (falsos positivos, viola SC-004).

## R6. Credenciales y renovación

- Instagram Login: token corto → largo (60 días) → `ig_refresh_token` antes de vencer (`client.ts:782-813` de
  OpenReply). La renovación necesita token con ≥ 24 h de vida y sin vencer: si vence, hay que reconectar.
- Trabajo diario del CRM (`@Scheduled`, ya hay patrones en el CRM) renueva los que vencen en ≤ 10 días, escribe
  nueva revisión de `CUENTA_RED` y alerta en el panel si falla. Latido visible.
- Página de Facebook: token de Página derivado de un token de usuario largo: «no tiene fecha de expiración y solo vence o se invalida bajo ciertas condiciones» (T003 confirmado).
- **Clave existente**: el dueño ya tiene una clave de Meta de larga duración («permanente»); la fase 1 **no depende de
  pedir credenciales** ni de renovar. Aun así se verifica su salud por cuenta (llamada ligera `GET /me` y `debug_token`
  cuando aplique, cada hora y antes de cada ráfaga): puede invalidarse por cambio de contraseña, permisos revocados
  o rol quitado. Si falla: `REQUIERE_RECONEXION`, aviso en el panel y en «Registro», envíos en espera.
- Revocación (190/10/200): `estado=REQUIERE_RECONEXION`, envíos en espera.
- Clave de cifrado: reutiliza el esquema de `CifradoDeTokens`; clave de **tránsito** compartida bot/CRM por entorno
  `REDES_CLAVE_TRANSITO` (rotable: el feed lleva `kid`).

## R7. Qué cubre cada red hoy (matriz de capacidades, base de los adaptadores)

| Capacidad | WhatsApp | Instagram | Messenger | TikTok |
|---|---|---|---|---|
| Recibir comentarios por webhook | – | Sí (`comments`, `live_comments`) | Sí (`feed`) (T003 confirmado) | **No confirmado** (R9) |
| Respuesta pública | – | Sí (`POST /{comment}/replies`) | Sí (`/{comment}/comments`) (T003 sin cambio) | Posible con Business API (R9) |
| Respuesta privada a comentario | – | Sí, 1 por comentario, ≤ 7 días | Sí (`recipient.comment_id` en `POST /PAGE-ID/messages`), ≤ 7 días, un solo mensaje, token de Página con tarea MESSAGING (T003 confirmado) | **No confirmado** |
| DM a quien escribió | Sí (24 h) | Sí (24 h) | Sí (24 h) | Solo respuesta dentro de ventana, según región (R9) |
| Botones | Sí (respuesta, 3) | Sí (≤ 3; título ≤ 20) | Sí (≤ 3) | No confirmado |
| ¿Sigue la cuenta? | – | `is_user_follow_business` (a veces nulo) | – | – |
| Historias | – | mención/respuesta vía `messages` | – | – |
| Sondeo de reserva | – | Sí (comentarios por medio) | Sí | Sí si hay `comment.list` |
| Renovación de token | – | Sí | n/a (Página) | Sí (refresh) |

Cada celda es un valor por defecto de `capacidades()`; la cuenta puede tener menos (permiso no concedido).

## R8. Colas, cupos y aislamiento

**Problema** (de OpenReply): una cola global con concurrencia 5; el cupo es por cuenta pero el cuello de botella se
comparte.

**Decisión**: el bot sigue con su `envio` (outbox, único emisor); la cola **por cuenta** es `portero_envio` en el
portero (Postgres), con `no_antes_de`, `prioridad` (respuestas a botones antes que las de reglas). El despachador del
portero toma «el siguiente de **cada cuenta con cupo**» en rotación:

```sql
-- una fila por cuenta, la más antigua pendiente cuya cuenta tiene cupo; SKIP LOCKED para varios workers
SELECT DISTINCT ON (e.cuenta_id) e.* FROM portero_envio e
JOIN portero_cupo q ON q.cuenta_id=e.cuenta_id AND q.clase=e.clase AND q.ventana=date_trunc('hour',now())
WHERE e.estado='PENDIENTE' AND e.no_antes_de<=now() AND q.usados<q.tope
ORDER BY e.cuenta_id, e.prioridad, e.created_at
FOR UPDATE OF e SKIP LOCKED
```

Reserva atómica del cupo (`UPDATE portero_cupo SET usados=usados+1 WHERE … AND usados<tope RETURNING`), devuelta si el
resultado es `RECHAZADO_DEFINITIVO` (idea de `rate-limiter.ts:45-60`). Cupos por cuenta: respuesta privada 600/h
(80 % de 750), DM 3 000/h, respuesta pública 300/h y una por persona y publicación por hora (anti-spam). Todos
editables por cuenta (Ajustes).

**Tabla de clasificación de errores (Meta; igual para IG y Messenger, base `delivery-errors.ts:31-47`)**:

| Código / situación | Resultado | Acción |
|---|---|---|
| 200 con id | `ENTREGADO` | — |
| 190 (token), 102 | `RECHAZADO_DEFINITIVO` + cuenta `REQUIERE_RECONEXION` | pausar cuenta, mantener cola |
| 10, 200, 100 (permiso/parámetro), 551 (persona no disponible), 2534014/«fuera de ventana», comentario inexistente | `RECHAZADO_DEFINITIVO` | registrar motivo en llano, sin reintento |
| 4, 17, 32, 613, 368 (límite/bloqueo temporal) | `REINTENTABLE` con `no_antes_de` creciente (30 min, 1 h, 2 h) y **freno de cuenta** | máx. 3; luego «saltado: cupo» |
| 1, 2, 5xx, red, tiempo, respuesta rara | `INCIERTO` | no reintentar; mostrar «mira el mensaje directo» |
| Botón rechazado (100 con plantilla/botón) | reintento **una vez** como texto con enlace | si falla, su propio resultado |

El intento se cuenta en la base (`intentos`), tope 3 por comentario y pierna, para que ningún trabajo nuevo reinicie
el contador (`delivery-retries.md:15-18`).

**Freno de cuenta (circuit breaker)**: tras N rechazos por límite/bloqueo en una hora, la cuenta pasa a `LIMITADA`
una hora (`no_antes_de` para todos sus envíos) y alerta. Nunca insistir (miedo a baneo).

## R9. TikTok: lo que dice su documentación oficial hoy

*Consultado el 15/10/2026 (WebFetch a developers.tiktok.com y a business-api.tiktok.com) y complementado con
búsqueda web.*

**Lo confirmado en la documentación oficial para desarrolladores (developers.tiktok.com)**:
- Productos listados en `https://developers.tiktok.com/doc/overview`: Login Kit, Data Portability API, Share Kit,
  **Content Posting API**, Green Screen Kit, **Display API**, Embed Videos, Research API, Commercial Content API,
  TikTok GO. **Ninguno** es de comentarios ni de mensajes directos.
- `https://developers.tiktok.com/doc/content-posting-api-get-started`: publicar videos/fotos (`video.publish`); lo
  único relacionado con comentarios es la opción `disable_comment` y el campo `comment_disabled`. Sin lectura ni
  moderación de comentarios, sin mensajes. Las apps sin auditoría publican solo en privado.
- `https://developers.tiktok.com/doc/tiktok-api-v2-video-list`: Display API, alcance `video.list`; **sin campos de
  comentarios ni webhooks**.
- `https://developers.tiktok.com/doc/scopes-overview` nombra `user.info.basic`; no lista alcance de comentarios ni
  de DM en lo recuperado.
- Esto coincide con lo que **ya** usa el CRM (`ClienteTiktok`, `LectorTiktok`: perfil y video list, spec 007).

**Lo que aparece en la línea separada «TikTok API for Business» (`business-api.tiktok.com`)**: el portal lista una
sección **Comments** (obtener comentarios de un video propio, respuestas, actualizar estado, **responder**, borrar) y
una **Business Messaging API** («intercambiar mensajes directos entre cuentas de negocio autorizadas y usuarios»).
**No pude leer el cuerpo de esas páginas** (el portal se renderiza con JavaScript y la herramienta solo devolvió el
título). Lo poco que se vio en el resultado de búsqueda: el endpoint «Reply to a comment» pide `advertiser_id`,
`ad_id` y `tiktok_item_id` y solo admite el tipo `REPLY`, es decir, está pensado para **comentarios de anuncios**,
no para orgánicos.

**Lo que dicen terceros (no oficial, contradictorio, para verificar)**: la Business Messaging API solo permite
**responder** dentro de una ventana (≈ 48 h) que abre el usuario al escribir, **no iniciar** conversaciones; el
«comentario a mensaje» existe pero **restringido por mercado y cuenta**; **no hay webhook de comentarios orgánicos**
que permita una respuesta privada como la de Instagram; cuentas del EEE, Suiza y Reino Unido excluidas; desde
marzo de 2026 se exige el formulario de acceso a la Accounts API y la revisión de la app. El PR #75 cerrado de
OpenReply (14/10/2026) lo intentó con `comment.list`, `comment.list.manage` y un webhook `COMMENT`, pero admite que
**no probó el flujo real** y que el DM está restringido por región.

**Conclusión honesta**: con la API pública de desarrolladores **no se puede automatizar comentarios ni mensajes de
TikTok**. Con TikTok API for Business **podría** haber respuesta a comentarios y mensajes de respuesta, **sujeto a
acceso aprobado, región y tipo de cuenta, y sin garantía de DM iniciado por comentario**; es una investigación y una
solicitud de acceso, no una función segura.

**Decisión de diseño**:
1. El adaptador `TiktokNegocio` existe desde la fase 1 como **esqueleto con todas las capacidades en `false`** y
   falso de pruebas; el estudio de mercado del coordinador concluye que la **Business Messaging API** (beta en LatAm,
   con aprobación) **solo responde DMs que inicia el usuario, dentro de 48 h**, y que **no hay API oficial de
   comentarios→DM**; por eso en la fase 4 el adaptador declara solo `dm_entrante` + respuesta en 48 h, y los
   comentarios se llevan a WhatsApp con código de campaña. **Nada de scraping** ni de automatizar la app.
   el motor ya lo trata igual que a cualquier red, así que activar una capacidad después es
   cambiar una bandera de la cuenta, no código del motor.
2. **Puente universal por enlace/QR** (FR-038): la consola genera por campaña un enlace `wa.me` con `(c:código)` y su
   QR para poner en la biografía, el video o el comentario fijado, y cuenta las entradas (la atribución ya existe).
   Es la ruta de TikTok **hoy** y funciona igual para Instagram y Facebook.
3. Fase 4 se divide: **4a** puente + medir (sin dependencia externa, se entrega con la fase 1); **4b** solicitar
   acceso a la Business Messaging API, leer la documentación autenticada en el portal y activar `dm_entrante` por
   cuenta (la respuesta pública a comentarios solo si TikTok la confirma para cuentas orgánicas). 4b **no tiene
   fecha**: depende de la aprobación de TikTok y de la región.
4. Tarea del dueño: crear/usar la cuenta de TikTok for Business, rellenar el formulario de acceso y entregar el
   resultado; hasta entonces, TikTok = puente + lectura.

## R10. Papel de la IA (DeepSeek): la IA entiende, el código actúa

| Tarea | ¿Usa IA? | Cómo |
|---|---|---|
| Decidir si un comentario dispara una regla | No | `normalizacion.coincide` (determinista) |
| Redactar la respuesta pública | No | variaciones aprobadas |
| Elegir qué acción ejecutar | No | reglas del equipo |
| Entender un DM libre («¿cuánto cuesta y dónde es?») | **Sí**, acotada | modo cerrado de la 012: `elegir_opcion(texto, opciones)` → id o `NINGUNA`; respuesta general dentro del flujo con el mismo coordinador y presupuesto de IA |
| Detectar intención de derivar («quiero hablar con alguien») | Sí, como entrada al disparador `PALABRA_DE_DERIVACION` con respaldo de palabras | si la IA falla → palabras |
| Extraer nombre/ciudad | Sí (ya existe, observaciones) | sin cambios |
| Vincular identidades | **Nunca** | código de un solo uso |
| Texto de terceros dentro del prompt | datos, delimitados, sin herramientas, ≤ 500 caracteres | FR-040 |

Una caída de IA → `NINGUNA` → respuesta general o derivación, nunca un envío no aprobado (VII).

## R11. Consola: dentro de lo existente

- **Redes sociales** (`features/redes/`) pasa a tener pestañas «Contenido» (existe) y **«Automatizaciones»** nueva
  con cuatro vistas internas: **Cuentas** (tarjetas de salud), **Reglas** (lista + editor lateral + simulador),
  **Registro** (tabla de interacciones con el porqué) y **Embudo** (por publicación). Sin ruta nueva en la barra
  lateral.
- **Bandeja** (`features/conversations/`): chip de red en cada fila y en la cabecera del hilo (icono de Instagram,
  Facebook, TikTok, WhatsApp; texto «Instagram · @renaser.pe» junto al icono, no solo color), filtro «Red», y la
  tarjeta «Vino de» con el comentario y la regla.
- **Ajustes**: tarjeta «Redes: límites y avisos» (cupos por cuenta, margen de 80 %, modo prueba, quién recibe los
  avisos) como `settings/redes-limites.ts`.
- **Diseño**: azul de la 004; R13 de la spec 011: lista por frecuencia (abrir hilo sin animación; confirmaciones
  150–200 ms), botones ≥ 40 px, `:active scale(0.97)`, solo `transform/opacity`, sin `confirm()` del navegador,
  indicadores con palabra, tooltips de estado con texto. Skills: `emil-design-eng` (decisión de animación por
  frecuencia, detalles invisibles), `design-taste-frontend` y `redesign-existing-projects` (auditar contra patrones
  genéricos antes de añadir tarjetas) — se ejecutan en T0xx de F5 **antes** de escribir los componentes y se
  repasan al cierre.
- Simulador: botón «Probar» que ejecuta el motor con el canal falso y devuelve la lista de decisiones; lo más
  valioso para un equipo no técnico.

## R12. Embudo por publicación

Etapas y fuente: (1) comentarios con coincidencia — bot (`interaccion_red`); (2) respuesta pública enviada — bot;
(3) DM entregado — bot; (4) botón pulsado — bot; (5) pasó a WhatsApp (mensaje con `(r:…)`/`(c:…)`) — bot
`atribucion_campana`/vínculo; (6) inscrito — CRM (`interesado`→inscripción por campaña); (7) asistió — CRM
(`checkin`). El bot envía **agregados diarios** por `(cuenta, publicación, regla, etapa)` y eventos de vínculo; el
CRM une las etapas 6–7 por contacto vinculado. Personas únicas con identidad (no clics). Un reporte no público.

## R13. Riesgos y mitigaciones

| Riesgo | Mitigación |
|---|---|
| Baneo o limitación de la cuenta por respuestas en masa (miedo del dueño) | solo reactivo; tope 80 %; una pública por persona/publicación/hora; variaciones; freno de cuenta; arranque con una cuenta y modo prueba |
| Webhooks que no llegan | sondeo de reserva + alerta «sin eventos hace X h» |
| Token vencido en silencio | renovación + alerta + estado `REQUIERE_RECONEXION` |
| Duplicados (reintento tras código 1) | `INCIERTO`, reclamo previo, únicos por comentario |
| Bucle por eco | parser descarta; prueba adversarial |
| Vincular a la persona equivocada | solo código de un solo uso |
| Datos personales de terceros en logs | límite de largo, sin cuerpo en firma inválida, borrado a petición |
| Cambios de política de Meta/TikTok | capacidades por cuenta en configuración, adaptadores aislados, versiones de API en entorno |
| Acceso avanzado/verificación (no hecha) | fuera de alcance: solo cuentas propias; la consola lo explica |
| Alcance enorme | fases con MVP independiente; **criterio de parada** tras 4 semanas de medición (< 2 000 contactos/mes o sin inscripciones); TikTok 4b sin fecha |
| Falla del portero | proceso aparte: WhatsApp sigue; alerta de latido; los eventos que Meta reintenta se recogen al volver, más el sondeo de reserva |
| Una instancia chica (hoy) | fase 0 sube a `t3.medium` (4 GB, `deploy/landings.md` §1) y agrega alertas y respaldo a S3 antes de cualquier cuenta real |

## R14. Migraciones (verificado en el árbol el 15/10/2026)

CRM: última `V39__grupos_whatsapp.sql` → **`V40__redes_automatizaciones.sql`**. Bot: última `020_grupos_whatsapp.sql`
→ **`021_redes.sql`**. Si otra rama toma el número antes, el frente dueño la renumera al rebasar (nota en
tasks.md). Solo `CREATE TABLE`, `ADD COLUMN` opcional, `CREATE INDEX`; ningún `DROP` ni `NOT NULL` sin valor por defecto.

## R15. Pruebas sin tocar Meta ni DeepSeek

Falsos deterministas por red (`falsos.py`, `MetaInstagramFalso`, …) con: ráfagas, fallos programables por código,
firma válida/ inválida, reintento del mismo evento, eco; fixtures de payloads reales **anonimizados** copiados de la
documentación de Meta (no de OpenReply). Motor de IA falso del bot. Playwright local con el CRM en perfil `dev`
(puerto falso de redes). Nada contra 5433/5434; bases de ensayo 15434/15435.

## R16. Decisiones tomadas sin preguntar (el dueño puede cambiarlas)

1. Sin Redis ni cola externa. 2. Credenciales en el CRM, viajan cifradas al bot. 3. Vínculo solo por código de un
solo uso. 4. IA no escribe comentarios públicos. 5. Cuentas propias con rol de app; terceros fuera de alcance.
6. TikTok: puente + esqueleto sin capacidades hasta tener acceso. 7. Una sola respuesta pública por persona y
publicación por hora. 8. Arranque en modo prueba con una cuenta.

## R4-bis. Instagram con «Facebook Login» y un token de System User (decisión del dueño, 16/10/2026)

**Decisión.** Instagram deja la variante «Instagram API with Instagram Login» (`graph.instagram.com`, OAuth por cuenta,
token de 60 días con renovación) y pasa a **«Instagram API with Facebook Login»** (`graph.facebook.com`), como Facebook:
**un solo token permanente de System User** de la app principal (permisos `instagram_basic`, `instagram_manage_comments`,
`instagram_manage_messages`, `pages_show_list`, `pages_read_engagement`, `pages_manage_metadata`, `pages_messaging`,
`pages_manage_engagement`). Todas las cuentas son de la empresa y cada Instagram profesional está vinculado a una Página.

**Por qué.** (1) Una sola credencial sin caducidad: se acaba la renovación a los 60 días, el `ig_refresh_token`, la
reconexión por token vencido y el OAuth por cuenta (menos piezas que fallan un domingo). (2) Instagram y Facebook se
conectan con el mismo flujo en la consola. (3) Los webhooks de las dos redes se firman con la misma clave, la de la app
principal. (4) No se necesita rol en la app para nadie.

**Cómo queda.**

| Pieza | Antes | Ahora |
|---|---|---|
| Conectar | OAuth o clave pegada + usuario y número a mano | `GET /me/accounts?fields=id,name,access_token,instagram_business_account{id,username}` con el token (el del servidor, `RENASER_REDES_META_TOKEN`, o uno pegado) ▸ se elige la cuenta ▸ se guarda cifrado el token de la **Página**, el id de la Página (`red_cuenta.id_pagina`, V41) y el id del usuario de IG (`id_externo`) |
| Suscripción | `POST graph.instagram.com/{ig}/subscribed_apps` | `POST graph.facebook.com/{page-id}/subscribed_apps` (`messages,messaging_postbacks,feed,mention`); los campos del objeto `instagram` se eligen en el panel Webhooks de la app |
| Portero, DM y respuesta privada | `POST graph.instagram.com/{ig}/messages` | `POST graph.facebook.com/{page-id}/messages` con `recipient.id` (IGSID) o `recipient.comment_id` |
| Respuesta pública | `POST /{comment}/replies` | igual, por `graph.facebook.com` |
| Sondeo | `/me/media`, `/{media}/comments` | `/{ig-user-id}/media`, `/{media}/comments` |
| Salud | `/me?fields=user_id,username` | `/{ig-user-id}?fields=username` (CRM: `/me` para Facebook) |
| Vencimiento | 60 días, renovación a ≤ 10 días | no vence; solo se verifica (`REQUIERE_RECONEXION` si Meta lo rechaza) |
| Firma del webhook | secreto de la app de Instagram | clave de la app principal; `META_APP_SECRET_IG` = `META_APP_SECRET_FB` (solo configuración) |

**Webhook.** El formato es el mismo: `object: "instagram"`, `entry[].id` = id del usuario de IG, `changes` (`comments`,
`mentions`) y `messaging` (`messages`, `messaging_postbacks`). Única diferencia hallada: Meta documenta la clave
`comment_id` del comentario en la variante Facebook Login; el parser acepta `id` y `comment_id`.

**Se quita.** OAuth de Instagram y de Facebook (inicio y vuelta, `EstadosOAuth`, `ampliar`/`ig_refresh_token`,
`debug_token`), las variables `RENASER_REDES_APP_ID_*`, `RENASER_REDES_APP_SECRET_*`, `RENASER_REDES_OAUTH_REDIRECT_URI` y
`RENASER_REDES_CONSOLA_URL`, y `InstagramFalso.renovar`/`MetaInstagram.renovar` en el portero. Las cuentas de Instagram ya
conectadas con Instagram Login pasan a «Requiere reconexión» (V41) y conservan sus reglas.

**Qué sigue siendo cierto de R4:** ventanas (7 días / 24 h), límites por hora, una respuesta privada por comentario, Acceso
Avanzado solo si no llegan los webhooks de personas comunes.

*Documentación consultada el 16/10/2026: `instagram-platform/instagram-api-with-facebook-login/{get-started,comment-moderation}`,
`instagram-platform/webhooks`, `instagram-platform/instagram-graph-api/reference/{ig-comment,ig-user}`,
`messenger-platform/instagram/features/{send-message,webhook,private-replies}`, `graph-api/reference/page/subscribed_apps`,
`facebook-login/guides/access-tokens/get-long-lived` (los tokens de Página «no tienen fecha de expiración») y
`marketing-api/get-started/authentication` (los de System User no expiran). Que el token de Página sacado de un
System User no venza es la suma de esas dos fuentes: Meta no lo afirma en una sola frase; el Depurador de tokens lo
confirma (campo «Expires: Never») y la verificación horaria avisa si se invalida.*

## R17. Traer las conversaciones recientes (historial importado): dónde vive y por qué (16/10/2026)

**Qué se pidió.** Hoy solo se ven los mensajes que llegan después de conectar. El dueño quiere ver en la Bandeja los DMs
recientes de cada cuenta conectada. Es **solo historia**: nunca dispara reglas, bot, respuestas, DMs, embudo, cupo ni
vínculo con WhatsApp, y nunca se trata como evento nuevo.

**Endpoint (documentación oficial de Meta, consultada el 16/10/2026).**

| Qué | Dato | Fuente |
|---|---|---|
| Listar | `GET /{page-id}/conversations?platform=instagram` (o `messenger`), con el token de Página; `graph.facebook.com` | [Conversations API](https://developers.facebook.com/documentation/business-messaging/messenger-platform/conversations) · [Page/conversations](https://developers.facebook.com/docs/graph-api/reference/page/conversations/) |
| Campos | `participants`, `updated_time`, `messages.limit(N){id,message,from,to,created_time}` (expansión de campos estándar de Graph; `from`/`to` traen `id` y, en Instagram, `username`) | [Conversations API](https://developers.facebook.com/documentation/business-messaging/messenger-platform/conversations) · [Instagram: Get Conversations](https://developers.facebook.com/docs/instagram-platform/instagram-api-with-instagram-login/conversations-api) |
| Permisos Instagram | `instagram_basic`, `instagram_manage_messages`, `pages_manage_metadata`; token de Página de quien tenga la tarea MESSAGING; app de un negocio verificado | [Page/conversations](https://developers.facebook.com/docs/graph-api/reference/page/conversations/) |
| Permisos Messenger | `pages_messaging`, `pages_read_engagement`, `pages_manage_metadata` | ídem |
| Límites | **solo se leen los 20 mensajes más recientes** de cada conversación (los más viejos devuelven «borrado»); las de la carpeta «Solicitudes» inactivas 30 días no se devuelven; sin paginación por tiempo | [Conversations API](https://developers.facebook.com/documentation/business-messaging/messenger-platform/conversations) · [Page/conversations](https://developers.facebook.com/docs/graph-api/reference/page/conversations/) |
| Errores | 100 parámetro, 190 token, 200 permiso, 230 permisos, 368 bloqueo, 613 y 80006 límite de ritmo | [Page/conversations](https://developers.facebook.com/docs/graph-api/reference/page/conversations/) |
| Interruptor de Instagram | Configuración ▸ Mensajes y respuestas a historias ▸ Controles de mensajes ▸ Herramientas conectadas ▸ **Permitir acceso a los mensajes** | [Instagram Messaging: Getting started](https://developers.facebook.com/documentation/business-messaging/instagram-messaging/get-started) |

*Lo que la documentación no dice y se asume (a confirmar con una cuenta real; no se pudo probar sin tocar Meta):* que el `id`
del mensaje de la Conversations API es el mismo `mid` que llega por el webhook (de eso depende que un mensaje importado y
luego entregado por webhook no se duplique; si fueran distintos, el aviso en vivo entraría como mensaje nuevo, nunca se
perdería); y el error exacto cuando «Permitir acceso a los mensajes» está apagado (se traduce `100`, y una lista vacía en
Instagram sale con el aviso de revisar ese interruptor). `participants` y `messages.limit(){}` no aparecen en los ejemplos
de la documentación, pero son expansión estándar de Graph; si Meta los rechazara, el error `100` sale como aviso en
llano y no se guarda nada.

**Límites que se aplican.** 20 conversaciones, actualizadas en los últimos 30 días; hasta 20 mensajes cada una (más no
se puede leer); paginación **por el cursor `after`** (nunca se sigue la URL `next`, que podría llevar un token), máximo 3
páginas; los mensajes de los últimos 2 minutos no se importan (todavía pueden llegar por el webhook y deben ser
atendidos). «Respetar el cupo» se entiende así: no gasta el cupo de envíos (no envía nada) y respeta el límite de
llamadas de Meta: una pausa de 5 minutos por cuenta entre importaciones (también hace de candado), tope de 3 llamadas,
y ante `4/17/32/613/80006/368` se detiene con un aviso, sin tocar el estado de la cuenta.

**Decisión: dónde vive la lógica. El portero lee, el CRM manda y el bot guarda.**

- *Opciones.* (a) un worker/acción del portero disparado por el CRM vía `/interno/v1/...`; (b) que el CRM llame a Meta y
  entregue al bot.
- *Elegida: (a).* La regla de la casa es «el CRM es dueño de las credenciales; el portero habla con Meta». El portero ya
  tiene el token de Página descifrado en memoria (catálogo), el adaptador `Canal` por red con su cliente HTTP, la
  traducción de errores de Meta y el canal falso para pruebas. La opción (b) obligaría al CRM a hablar con Meta para
  leer mensajes: rompería `SoloLecturaMetaTest` (en `redes` solo `ClienteGraphMeta`, `ClienteConexionMeta` y
  `ClientePortero` tocan HTTP), sacaría el token del CRM hacia un cliente nuevo y duplicaría el parseo de mensajes. En (a)
  el CRM solo avisa «importa esta cuenta» y no maneja ni un token.
- *Cómo.* `Canal.conversaciones_recientes` (solo GET), luego `workers/historial.py` (`Importador`), luego `POST /v1/redes/historial`
  del bot. Se dispara de dos formas: el trabajador `historial` (cada 2 min) importa **una sola vez** las cuentas con
  credencial y `historial_estado` vacío (y reintenta hasta 3 veces solo los fallos pasajeros, con 15 min de pausa); y el
  botón «Traer conversaciones recientes», que llama al CRM `POST /cuentas/{id}/importar-conversaciones`, que llama al portero
  `POST /interno/v1/cuentas/{cuenta}/importar-recientes` (token de servicio existente). Una cuenta reconectada con otra
  credencial vuelve a quedar pendiente. Las cuentas ya conectadas antes de este cambio también se importan una vez al
  desplegarlo (es solo lectura).
- *Migraciones.* Solo el bot: `023` (`mensaje.procedencia`, estado de la importación en `portero_cuenta`). El CRM **no**
  necesita `V42`: no guarda nada nuevo (el resultado vive en el portero y viaja en la salud de la cuenta); el número
  `V42` queda libre.

**Cómo se garantiza que no responde a lo importado (defensa en capas).**

1. El importador **no importa ni escribe** en nada que decida o envíe: ni `workers/eventos` (reglas, embudo, vínculo), ni
   `workers/envios`, ni `workers/cupos`; no escribe en `portero_evento`, `portero_envio`, `portero_interaccion` ni
   `portero_cupo`. Una prueba revisa sus imports y su SQL.
2. Entrega al bot por un endpoint **distinto** de `/v1/redes/eventos`; lo que llega nunca es un `EventoRed`.
3. El bot lo guarda con `procedencia='IMPORTADO'` y **sin tocar** `ultima_entrada` (no abre la ventana de 24 h),
   `ultima_entrada_secuencia` ni `procesada_hasta` (ningún turno pendiente); no crea `envio`, `autorizacion_envio`,
   atribución ni baja (un «STOP» antiguo no da de baja a nadie).
4. Todas las lecturas que alimentan turnos, recorridos, evidencia de consentimiento y métricas piden `procedencia='VIVO'`:
   aunque llegue un mensaje en vivo a una conversación importada, el bot solo lee lo vivo.
5. **Idempotencia:** `inbox(cuenta, provider_message_id)` con la misma clave del webhook (`<red>:<cuenta>:<mid>`): importar dos
   veces no duplica; si el webhook trae después un mensaje ya importado, se da por repetido (sin 409). Una conversación
   que ya tiene tráfico en vivo no se toca (sus mensajes quedarían fuera de orden); una ya importada solo suma lo posterior.
6. Una persona que pidió borrar sus datos (`tombstone`) no se reimporta.

**Privacidad.** El token solo vive descifrado en memoria del portero y va en la cabecera `Authorization`, nunca en la URL
ni en logs ni en respuestas. De Meta solo se guardan `id`, `username` público, texto y hora: el nombre y el correo que
Messenger devuelve en `from`/`participants` se descartan al leer. Los errores de Meta se traducen a avisos en llano
(permiso faltante, token vencido, «Permitir acceso a los mensajes» apagado, límite de ritmo); nunca se muestra el texto
ni el `fbtrace_id` de Meta.

**Hallazgo aparte.** El CRM publica el `source_id` de una Página como `cuenta:facebook:<id>` pero el portero guarda la red
como `messenger` (restricción de `portero_cuenta`); `separar_cuenta` ahora las unifica. Sin eso, una cuenta de Facebook
no habría podido sincronizar ni importar.
