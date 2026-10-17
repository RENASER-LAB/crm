# Data Model: Automatizaciones de redes

Solo aditivo. Ids nuevos UUIDv7. Verificado el 15/10/2026: CRM última `V39`, bot última `020`. Tres dueños de datos:
**CRM** (cuentas, reglas, campañas, contactos de red), **portero** (tablas `portero_*`: eventos, interacciones,
cupos, cola por cuenta, tokens de vínculo) y **bot** (conversaciones; sin cambio de forma). El portero y el bot
comparten imagen y Postgres del servicio de conversación pero **no se leen las tablas**: hablan por HTTP (contrato).

## Portero y bot — `conversation-service/migrations/021_portero_redes.sql`

Reutiliza sin cambio de forma: `cuenta_canal` (nuevos valores de `proveedor`: `instagram`, `messenger`, `tiktok`),
`identidad_canal`, `conversacion`, `mensaje`, `inbox`, `envio`, `acuse`, `observacion`, `supresion`,
`atribucion_campana`.

**Cambios a tablas existentes (opcionales / con valor por defecto)**
- `envio`: `+ destino_remoto text NULL` (`NULL` = el despachador del bot envía por WhatsApp como hoy; `'portero'` =
  lo delega al portero) y `+ contexto jsonb NULL` (`comentario_id`, `ventana`). Nada más: la cola, los cupos y la
  rotación entre cuentas viven en el portero.
- `SujetoCanal` (contrato) no cambia; se añade `SujetoRed` (interlocutor alfanumérico) en `contratos.py`.

**Tablas del portero (prefijo `portero_`)**

| Tabla | Columnas clave | Notas |
|---|---|---|
| `portero_cuenta` | `id`, `red`, `id_externo`, `usuario`, `cuenta_canal_id` FK, `estado` (`ACTIVA|PAUSADA|LIMITADA|REQUIERE_RECONEXION`), `credencial_cifrada bytea`, `kid`, `vence_en`, `webhook_suscrito`, `capacidades jsonb`, `limites jsonb`, `modo_prueba bool DEFAULT true`, `sondeo bool`, `revision bigint`, `ultimo_evento_en`, `ultimo_error`, `ultimo_error_en` | copia local del catálogo del CRM; `UNIQUE(red, id_externo)` |
| `portero_regla` | `id`, `cuenta_id` NULL, `alcance` (`PUBLICACION|TODAS|PROXIMO|ANUNCIO`), `publicacion_externa`, `disparador`, `parametros jsonb`, `acciones jsonb`, `prioridad`, `campana_codigo`, `etiqueta`, `variaciones text[]`, `activa`, `vigente_*`, `version` | copia del catálogo; índice `(cuenta_id, activa)` |
| `portero_evento` | `id`, `cuenta_id`, `id_externo`, `tipo`, `payload jsonb` (acotado), `estado` (`PENDIENTE|PROCESADO|FALLIDO`), `error`, `recibido_en` | `UNIQUE(cuenta_id,id_externo,tipo)`: «guardar antes de procesar». Retención 30 días |
| `portero_interaccion` | `id`, `cuenta_id`, `regla_id`, `persona_externa`, `tipo`, `id_externo`, `publicacion_externa`, `texto` (≤ 500), `resultado` (`COINCIDIO|NO_COINCIDIO|IGNORADO|DERIVADO`), `motivo`, `pierna_publica`, `pierna_privada` (`NA|PENDIENTE|ENVIADA|FALLIDA|INCIERTA|SALTADA|VENCIDA`), `envio_publico_id`, `envio_bot_id`, `creado_en` | `UNIQUE(cuenta_id,id_externo,regla_id)` e índice único parcial: una respuesta privada por comentario |
| `portero_envio` | `id` (= `envio.id` del bot o propio para públicas), `cuenta_id`, `clase` (`PRIVADA|DM|PUBLICA`), `cuerpo jsonb`, `estado` (`PENDIENTE|DESPACHANDO|ENTREGADO|RECHAZADO|INCIERTO`), `intentos`, `no_antes_de`, `prioridad`, `resultado`, `lease_until` | cola **por cuenta**; idempotente por `id`; rotación entre cuentas |
| `portero_cupo` | `cuenta_id`, `clase`, `ventana` (hora), `usados`, `tope` | reserva atómica; purga a 7 días |
| `portero_vinculo_token` | `id`, `persona_externa`, `cuenta_id`, `token_hash`, `expira_en`, `usado_en` | `(r:XXXXXXXX)` de un solo uso |
| `portero_embudo_dia` | `fecha`, `cuenta_id`, `publicacion_externa`, `regla_id`, `etapa`, `personas` | agregado para el CRM |
| `portero_sobre` | `id`, `tipo`, `cuerpo jsonb`, `estado`, `reintentos` | cola hacia el CRM (patrón de `recorrido_evento`) |

El **vínculo** con el teléfono lo registra el bot en `identidad_canal.crm_contact_id`/`evidencia` (ya existen)
cuando recibe en WhatsApp el mensaje con `(r:…)`; el portero solo emite y valida el token.

## CRM — `V40__redes_automatizaciones.sql`

| Tabla | Columnas clave | Notas |
|---|---|---|
| `red_cuenta` | `id`, `red`, `id_externo`, `usuario`, `estado`, `credencial_cifrada`, `kid`, `vence_en`, `webhook_suscrito`, `limites jsonb`, `modo_prueba`, `revision`, `created_at` | autor del catálogo; `UNIQUE(red,id_externo)` |
| `red_regla` | `id`, `cuenta_id` NULL, `alcance`, `publicacion_externa`, `publicacion_titulo`, `disparador`, `parametros jsonb`, `acciones jsonb`, `prioridad`, `campana_id` FK, `etiqueta`, `activa`, `version`, `vigente_*` | versionada |
| `red_regla_variacion` | `regla_id`, `orden`, `texto` | respuestas públicas aprobadas |
| `contacto_red` | `id`, `red`, `cuenta_id`, `id_externo_hash`, `usuario`, `campana_id`, `regla_id`, `publicacion_externa`, `etiquetas text[]`, `telefono_normalizado` NULL, `vinculado_en`, `primera_vez`, `ultima_vez` | sin teléfono hasta el vínculo; `UNIQUE(red,cuenta_id,id_externo_hash)` |
| `red_embudo_dia` | `fecha`, `cuenta_id`, `publicacion_externa`, `regla_id`, `etapa`, `personas` | del portero; etapas 6–7 se unen por contacto vinculado |
| `red_interaccion_resumen` | últimas N interacciones con motivo | para «Registro» sin consultar al portero; límite por cuenta |

Al vincularse: `contacto_etiqueta` (V14) y, si no existía, `interesado` con `campana_id` (V17); primera atribución
manda. Auditoría: `RED_CUENTA_*`, `RED_REGLA_*`, `RED_VINCULO_*` en la tabla común.

## Estados

- **Cuenta**: `ACTIVA` → `LIMITADA` (1 h por freno) → `ACTIVA`; `ACTIVA` ↔ `PAUSADA`; cualquiera →
  `REQUIERE_RECONEXION` (190/10/200 o token vencido) → `ACTIVA` al reconectar.
- **Pierna**: `PENDIENTE → ENVIADA | FALLIDA | INCIERTA | SALTADA | VENCIDA` (solo privada). `INCIERTA` y `ENVIADA`
  no se reenvían.
- **Vínculo**: sin vínculo → vinculado → revocado (no borra rastro).

## Integridad

Un comentario ⇒ a lo sumo una respuesta privada · un evento externo ⇒ un procesamiento · un token ⇒ un uso ·
un contacto de red ⇒ a lo sumo un teléfono (cambiar exige revocar con motivo) · credenciales nunca en
`portero_evento`, `portero_interaccion` ni logs.
