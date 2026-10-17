# Data Model: Flujos por campaña en el bot

Dos migraciones, solo aditivas, después de respaldo: CRM **`V38__recorridos_campana.sql`** (última en `main`:
V37) y bot **`019_recorridos.sql`** (última: 018). Identificadores nuevos UUIDv7. Toda operación sobre
recorridos deja rastro en auditoría de solo inserción.

## CRM (V38) — autoridad de la definición

### `crm.recorrido_flujo` (uno por campaña)

| Campo | Tipo | Regla |
|---|---|---|
| `id` | uuid PK | UUIDv7 |
| `campana_id` | uuid FK `campana` | **único** |
| `tipo` | text | check `GRATUITO|PAGADO` (otros tipos quedan para después) |
| `borrador` | jsonb null | definición en edición; valida contra `contracts/recorrido-definicion.schema.json` al guardar (forma) y al publicar (completo) |
| `borrador_revision` | bigint not null default 0 | bloqueo optimista de la edición |
| `version_vigente_id` | uuid null FK `recorrido_version` | null = la campaña no tiene conversación propia |
| `creado_por`, `creado_en`, `actualizado_en` | | |

### `crm.recorrido_version` (inmutable)

| Campo | Tipo | Regla |
|---|---|---|
| `id` | uuid PK | |
| `flujo_id` | uuid FK | |
| `numero` | int | único por `flujo_id`, creciente desde 1 |
| `definicion` | jsonb not null | copia validada; **trigger que impide UPDATE/DELETE** |
| `huella` | text | SHA-256 de `definicion` canónica |
| `aprobada_por`, `aprobada_en`, `motivo` | | `motivo` 0–300 |

### `crm.recorrido_auditoria` (solo inserción)

`id`, `flujo_id`, `accion` (`BORRADOR_CREADO|BORRADOR_GUARDADO|PUBLICADA|VUELTA_ATRAS|RETIRADA`), `version_id`,
`actor`, `motivo`, `en`.

### `crm.recorrido_persona` (proyección desde el bot, no autoridad)

`recorrido_id` uuid PK (id del bot), `campana_id`, `contacto_id` null, `conversacion_id`, `version`,
`paso`, `estado_canonico`, `abierto` bool, `motivo_cierre`, `actualizado_en`, `ultimo_evento_id` (dedupe,
único). Índice `(campana_id, estado_canonico)` para el conteo.

### Cambio aditivo en el contrato de `/registros`

Campo opcional `pago_confirmado` (bool): `true` solo si el registro proviene de `compra_hotmart` en estado
`APROBADA`; `false` si `ANULADA`; ausente en gratuitos.

## Bot (019) — autoridad de la ejecución y la política de envío

### `recorrido_version` (copia local inmutable)

`campana_id` uuid, `version` int, PK `(campana_id, version)`; `codigo` text; `tipo`; `huella`; `definicion`
jsonb; `vigente` bool (solo una por campaña, la última recibida por el feed); `recibida_en`. Trigger que
impide modificar `definicion`. Una versión se puede purgar solo si no es vigente y no tiene recorridos
abiertos (worker de retención existente).

### `recorrido`

| Campo | Tipo | Regla |
|---|---|---|
| `id` | uuid PK | |
| `ambito`, `conversacion_id` | | como `atribucion_campana` |
| `campana_id` | uuid | |
| `version` | int | FK `(campana_id, version)` a `recorrido_version`; **fija** durante el recorrido |
| `paso` | text | id del paso actual |
| `estado_canonico` | text | check de la lista abajo |
| `abierto` | bool | |
| `motivo_cierre` | text null | `CAMBIO_DE_CAMPANA|TERMINADO|BAJA|CAMPANA_RETIRADA|VENCIDO` |
| `datos` | jsonb | lo captado en este recorrido (nombre, ciudad…), **solo** de esta campaña |
| `recordatorio_en` | timestamptz null | siguiente recordatorio del paso, si el flujo lo define |
| `revision` | bigint | bloqueo optimista |
| `creado_en`, `actualizado_en` | | |

Restricciones: **único parcial** `(conversacion_id) where abierto`; **único** `(conversacion_id, campana_id)`.

### `recorrido_evento` (solo inserción, también outbox `recorrido.cambio`)

`id`, `recorrido_id`, `tipo` (`ABIERTO|REABIERTO|PASO|ESTADO|CERRADO|ACCION`), `de`, `a`, `mensaje_id`
(entrada que lo causó), `accion`, `hecho_crm_ref`, `en`.

### `calendario_contacto` (configuración por cuenta)

`cuenta_id` PK, `zona` default `America/Lima`, `hora_inicio` default 08:00, `hora_fin` default 20:00,
`tope_comercial_dia` default 1, `tope_comercial_semana` default 3, `tope_transaccional_dia` default 3,
`revision`, `actualizado_por`, `actualizado_en`. Check: topes ≥ 0, `hora_inicio < hora_fin`.

### `calendario_decision` (solo inserción)

`id`, `cuenta_id`, `interlocutor`, `envio_id` null, `recorrido_id` null, `campana_id` null, `clase`
(`TRANSACCIONAL|COMERCIAL`), `decision` (`PERMITIDO|REPROGRAMADO|SUPRIMIDO`), `motivo`, `retry_after` null,
`en`. Índice `(cuenta_id, interlocutor, en)` para contar el día y la semana.

### Cambio aditivo en `SolicitudEnvio` (`POST /v1/envios`)

Campos opcionales `campaign_id` y `event_id` (para el registro de decisiones). `ResultadoEnvio` gana
`retry_after` opcional. Motivos nuevos: `calendario_fuera_de_horario`, `calendario_tope_persona`,
`calendario_tope_transaccional`.

## Definición del recorrido (JSON)

```json
{
  "tipo": "GRATUITO",
  "inicio": "bienvenida",
  "pasos": [
    {
      "id": "bienvenida",
      "titulo": "Bienvenida",
      "estado": "INTERES",
      "mensaje": {"texto": "¡Hola! Gracias por escribir sobre {{evento}} del {{fecha}} en {{lugar}}."},
      "opciones": [
        {"id": "o1", "texto": "Quiero inscribirme", "accion": {"tipo": "INSCRIBIR"}},
        {"id": "o2", "texto": "Más detalles", "accion": {"tipo": "IR_A_PASO", "paso": "detalles"}}
      ],
      "recordatorio": null
    }
  ]
}
```

Reglas (esquema en [contracts/recorrido-definicion.schema.json](contracts/recorrido-definicion.schema.json)):
1–12 pasos; `mensaje` = `{texto}` (1–1024 caracteres con marcadores de la lista cerrada) **o**
`{plantilla: nombre}` aprobada; ≤ 3 opciones como botones (texto ≤ 20) o ≤ 10 como lista (texto ≤ 24);
todo `IR_A_PASO` apunta a un paso existente; todos los pasos alcanzables desde `inicio`; `recordatorio`
= `{tras_horas: 2–72, plantilla}` (fuera de ventana solo con plantilla). `PAGO_CONFIRMADO` y `CHECKIN` no
pueden ser destino de una opción (solo se alcanzan por hecho CRM).

## Estados canónicos y transiciones

| Tipo | Orden | Lo fija |
|---|---|---|
| GRATUITO | `INTERES → INSCRIPCION → CONFIRMACION → CHECKIN → EXPERIENCIA → SIGUIENTE_PASO` | `INTERES`, `EXPERIENCIA`, `SIGUIENTE_PASO`: el paso. `INSCRIPCION`, `CONFIRMACION`, `CHECKIN`: hecho CRM |
| PAGADO | `INTERES → CONDICIONES → CHECKOUT → PAGO_CONFIRMADO → PREPARACION → CHECKIN` | `INTERES`, `CONDICIONES`, `CHECKOUT`, `PREPARACION`: el paso. `PAGO_CONFIRMADO` (Hotmart `APROBADA`), `CHECKIN`: hecho CRM |

Solo avanza. Excepción: Hotmart `ANULADA` → `PAGO_CONFIRMADO` vuelve a `CHECKOUT` (evento `ESTADO` con
`hecho_crm_ref`). `CHECKIN` cancela `recordatorio_en`.
