# Data Model: Consola única y fácil de usar

**Spec**: [spec.md](spec.md) · **Research**: [research.md](research.md)

Una sola migración del CRM, **`V36__consola_unica.sql`**, solo aditiva (columnas nuevas con valor por defecto o
nulas, tablas nuevas). El servicio de conversación **no cambia su esquema** (R2–R4). El CRM **no guarda copia** de
conversaciones, mensajes, tomas ni seguimientos (principio V): se leen del bot por el proxy.

## Evento (`crm.evento`, existente) — lo que no cambia entre fechas

| Campo nuevo | Tipo | Regla |
|---|---|---|
| `quien_dirige` | text null | 2–120 caracteres. Se escribe al crear; los eventos antiguos sin dato se muestran igual y lo piden solo al crear una campaña nueva |
| `quien_dirige_rol` | text null | ≤ 80; por defecto se muestra «Facilitador» con «Cambiar» |

Existentes que se reutilizan: nombre, slug (por defecto `slugDesde(nombre)`), descripción (programa), `publicado`,
inscripción por WhatsApp, tope diario (8), cierre del registro (−180 min), flujo de mensajes y plantillas por
defecto. Una campaña de pago **nunca** enciende la inscripción por WhatsApp.

## Campaña (`crm.campana`, existente) — cuándo, dónde y cuánto

| Campo nuevo | Tipo | Regla |
|---|---|---|
| `ciudad` | text null | ≤ 80; obligatorio en el alta nueva |
| `cupos` | integer null | null = «sin límite»; si viene, 1–100000 |
| `modalidad` | text not null default `'PRESENCIAL'` | `PRESENCIAL` \| `VIRTUAL` \| `MIXTA` |
| `acceso` | text not null default `'GRATIS'` | `GRATIS` \| `PAGO` |
| `precio` | numeric(10,2) null | obligatorio y > 0 si `acceso=PAGO`; null si `GRATIS` |
| `moneda` | text null | ISO 4217 (por defecto `PEN` si hay precio) |
| `enlace_pago` | text null | URL https; obligatorio si `acceso=PAGO` |
| `como_llegar` | text null | ≤ 1000; lo publica el feed como dato de la campaña |
| `quien_dirige` | text null | solo si cambia para esta campaña; si es null se hereda del evento |
| `hora_registro` | time null | por defecto 30 min antes del inicio, con «Cambiar» |
| `version` | bigint not null default 0 | concurrencia optimista: el guardado manda `expectedVersion` → 409 si no coincide |

Días, sede, dirección y Maps siguen en `dia_evento`/`campana_dia` (existentes); latitud y longitud salen solo del
enlace de Maps (`CoordenadasDeMaps`). Restricción heredada: `uq_dia_evento_fecha (evento_id, fecha)` impide dos
campañas del mismo evento el mismo día. Las landings **siempre** heredan días y sede de su campaña (FR-012).

## Landing (`crm.campana_variante`, existente; en pantalla se llama «landing»)

Sin columnas nuevas. Nombre por defecto: «Landing 1», «Landing 2»… o el nombre del anuncio. Código propio
(`codigo`, `/l/<codigo>/`, `(c:codigo)`) y atribución (`campana_atribucion`) ya existen. El mapeo de días se limita a
los días de su campaña.

## Borrador con IA (`crm.borrador_ia`, nueva)

| Campo | Tipo | Regla |
|---|---|---|
| `id` | uuid PK | UUIDv7 |
| `campana_id` | uuid FK not null | |
| `variante_id` | uuid FK null | solo para `tipo=LANDING` |
| `tipo` | text not null | `LANDING` \| `FLYER` |
| `estado` | text not null | `EN_COLA` → `PREPARANDO` → `LISTO` \| `FALLIDO`; `FALLIDO` → `EN_COLA` (reintento) |
| `etapa` | text null | texto llano de la etapa («Diseñando las páginas», «Revisando que todo funcione») |
| `motivo` | text null | por qué falló, en llano |
| `trabajo_externo` | text null | id del trabajo en el generador de landings o `idPeticion` del flyer |
| `intentos` | integer not null default 0 | máx. 3 reintentos manuales |
| `creado_en`, `actualizado_en` | timestamptz | |

Única por `(campana_id, variante_id, tipo)` con estado no terminal. `LISTO` **no** publica: la landing pasa por la
revisión y la aprobación de siempre.

## Clave de alta (`crm.alta_idempotencia`, nueva)

| Campo | Tipo | Regla |
|---|---|---|
| `clave` | uuid PK | `Idempotency-Key` del navegador (UUIDv7) |
| `huella` | text not null | hash del cuerpo; misma clave con otro cuerpo → 409 `clave_reutilizada` |
| `evento_id`, `campana_id`, `variante_id` | uuid not null | lo creado; un reintento devuelve lo mismo |
| `creado_en` | timestamptz | |

## Lo que el bot sabe en general (`crm.conocimiento_faq`, nueva)

| Campo | Tipo | Regla |
|---|---|---|
| `id` | uuid PK | UUIDv7; `entity_id` en el feed = `faq:<id>` |
| `pregunta` | text not null | 5–300; título para el equipo («¿Dónde quedan?») |
| `palabras` | text[] not null | 1–100 palabras o frases con que la gente lo pregunta (cada una 2–60); va a `content.palabras` del feed |
| `respuesta` | text not null | 5–2000 (`content.respuesta`, máx. 4096 en el bot) |
| `revision` | bigint not null default 1 | sube en cada cambio; el feed publica la última |
| `retirada` | boolean not null default false | retirar = tombstone en el feed |
| `aprobada_por`, `aprobada_en` | text, timestamptz | quién aprobó (hoy «consola») y cuándo (principio VII) |
| `importada_de` | text null | `source` + `external_entity` de la FAQ publicada antes desde la bandeja aparte, si se importó (la vieja se retira con un tombstone de su misma fuente) |

Auditoría de solo inserción (existente, `AuditoriaService.registrar`) para: `ALTA_COMBINADA`, `CAMPANA_PUBLICADA`,
`CAMPANA_PREPARADA_SIN_PUBLICAR`, `BORRADOR_IA_LANZADO`, `BORRADOR_IA_FALLIDO`, `FAQ_PUBLICADA`, `FAQ_RETIRADA`.

## Lista para publicar (calculada, sin tabla)

`GET /api/admin/campanas/{id}/preparacion` devuelve una lista de piezas, cada una con `estado` (`LISTO`,
`PENDIENTE`, `EN_CURSO`, `FALLIDO`), `motivo` en llano y `accion` (`ARREGLAR`, `DESCARTAR`, `REINTENTAR`, `SUBIR`,
`APROBAR`, `GENERAR_ENLACE`, `ESPERAR`):
- una por landing (revisión y aprobación: `Situaciones.motivos`, hallazgos que bloquean);
- flyer (`ConsultaFlyer.FlyerVista`, borrador IA);
- enlace de WhatsApp y QR;
- evento publicado e inscripción (gratis encendida, pago apagada);
- «el bot lo reconoce»: existe revisión vigente no retirada de `evento:<id>` en `crm.conversacion_publicacion`.

`lista = todas LISTO` habilita «Aprobar y publicar».

## Conversación (autoridad: servicio de conversación; el CRM no la guarda)

Vista que da el proxy: `ResumenConversacion` del bot (`conversation_id`, `interlocutor` E.164, `state` en
`AUTOMATICA` | `PENDIENTE_HUMANO` | `TOMADA` | `CERRADA`, `revision`, `operador_id`, `window_until`, última actividad)
+ `contacto {id, nombre}` del CRM si el teléfono coincide. Transiciones (del bot): `AUTOMATICA → PENDIENTE_HUMANO`
(el bot deriva) → `TOMADA` (TOMAR) → `AUTOMATICA` (DEVOLVER o plazo de 10 min sin tomar) | `CERRADA` (CERRAR);
`CERRADA` + mensaje nuevo → `PENDIENTE_HUMANO`. Responsable mostrado: «Consola del equipo» u «Otra persona».

## Persona del equipo

Sin entidad nueva: quien entra a la consola con la clave del panel actúa como el operador `consola` del bot
(nombre visible «Consola del equipo»). Fecha y hora quedan en la auditoría del bot.

## Historial heredado

`crm.conversacion` y `crm.mensaje` (existentes), solo lectura en la pestaña «Historial». Responder desde ahí queda
deshabilitado.
