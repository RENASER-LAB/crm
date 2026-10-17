# Data Model: Campañas (migración V17, solo aditiva) · v2

Ids nuevos: UUIDv7 generados en Java (`Uuid7.nuevo()`), sin `DEFAULT` en la base. JSON guardado
como `text` (los tests corren la misma migración en H2). No hay índices por expresión ni
`ON CONFLICT DO UPDATE` (H2).

```
evento 1───N campana 1───N campana_variante 1───N campana_version 1───N campana_revision 1───N campana_hallazgo
   │            │ (dia_evento_id opcional)          │
   │            └──N bot_respuesta (campana_id)     └──N campana_atribucion N───1 asistente
   └──N dia_evento
```

## Tablas nuevas

### campana

| Columna | Tipo | Reglas |
|---|---|---|
| id | uuid PK | v7 |
| evento_id | uuid NOT NULL FK evento | |
| dia_evento_id | uuid NULL FK dia_evento | tiene que ser del mismo evento (lo comprueba la aplicación) |
| nombre | text NOT NULL | 1–120 caracteres, `UNIQUE (evento_id, nombre)` + comprobación sin mayúsculas en la aplicación |
| codigo | text NOT NULL UNIQUE | 8 caracteres de Crockford base32. Espacio compartido con `campana_variante.codigo` |
| estado | text NOT NULL | `ACTIVA` o `ARCHIVADA` |
| ruta_activa | boolean NOT NULL DEFAULT false | ruta del bot propia encendida |
| saludo_wa | text NULL | saludo del enlace de WhatsApp general de la campaña |
| creado_por, creado_en, actualizado_en | | |

### campana_variante

| Columna | Tipo | Reglas |
|---|---|---|
| id | uuid PK | v7 |
| campana_id | uuid NOT NULL FK | |
| nombre | text NOT NULL | 1–80 caracteres, `UNIQUE (campana_id, nombre)` |
| codigo | text NOT NULL UNIQUE | igual que en campaña |
| estado | text NOT NULL | `ACTIVA` o `ARCHIVADA` |
| version_vigente | int NULL | la última subida |
| version_aprobada | int NULL | la que se descarga como HTML final |
| mapeo | text NOT NULL DEFAULT '[]' | JSON `[{etiqueta, diaEventoId, confirmado, confianza}]` |
| saludo_wa | text NULL | saludo del enlace de WhatsApp de la variante |
| duplicada_de | uuid NULL FK campana_variante | |
| creado_por, creado_en, actualizado_en | | |

**Estado mostrado en la consola** (se deriva, no se guarda):

| Estado | Cuándo |
|---|---|
| Sin HTML | no hay versión vigente |
| En revisión | la revisión de la vigente está `EN_CURSO` |
| Revisión desactualizada | la huella de la revisión no coincide con la del evento |
| Con hallazgos | hay hallazgos `BLOQUEANTE` en `ABIERTO` |
| Mapeo pendiente | hay opciones sin confirmar |
| Lista para aprobar | ninguno de los anteriores |
| Aprobada vN | `version_aprobada` = vigente |
| Aprobada vN · vM sin aprobar | la vigente es más nueva que la aprobada |
| Archivada | estado `ARCHIVADA` |

**Aprobar** (FR-015) exige que la vigente tenga revisión terminada y no desactualizada, cero
bloqueantes abiertos y el mapeo completo. Mapeo completo significa que cada opción del
`<select>` tiene un `diaEventoId` confirmado que pertenece al evento. Si no hay selector, la
campaña tiene que tener día. Si la revisión quedó `NO_DISPONIBLE`, además hace falta
`confirmoRevisionManual`.

### campana_version

`id, variante_id FK, numero (UNIQUE (variante_id, numero)), clave_objeto, sha256 char(64),
bytes (1…5 242 880), opciones text (JSON), subido_por, subido_en`. Es inmutable. El número se
asigna con `SELECT … FOR UPDATE` sobre la variante.

### campana_revision

`id, version_id FK, estado (EN_CURSO | SIN_HALLAZGOS | CON_HALLAZGOS | NO_DISPONIBLE),
huella_evento char(64), motor (DETERMINISTA | DETERMINISTA+IA), mapeo_propuesto text, error,
iniciada_en, terminada_en`. Vale la última de cada versión.

### campana_hallazgo

`id, revision_id FK, tipo, severidad (BLOQUEANTE | AVISO), origen (DETERMINISTA | IA), fragmento,
esperado, sugerencia, estado (ABIERTO | DESCARTADO | RESUELTO), motivo_descarte, descartado_por,
descartado_en`, con `CHECK` de que un descarte lleva motivo, autor y fecha.

Tipos: `DIA_SEMANA_INCORRECTO`, `FECHA_FUERA_DEL_EVENTO`, `ANIO_INCORRECTO`, `MES_INCORRECTO`,
`HORA_DISTINTA`, `SEDE_DISTINTA`, `FORMULARIO_INCOMPLETO`, `DIA_DE_CAMPANA_AUSENTE`,
`OFRECE_OTROS_DIAS` (siempre `AVISO`) y `OTRO`.

### campana_atribucion

| Columna | Tipo | Reglas |
|---|---|---|
| id | uuid PK | v7 |
| asistente_id | uuid NOT NULL FK asistente | |
| campana_id | uuid NOT NULL FK | |
| variante_id | uuid NULL FK | null si llegó por el enlace general de la campaña |
| version_numero | int NULL | solo desde el HTML final |
| canal | text NOT NULL | `LANDING` o `WHATSAPP` |
| primera | boolean NOT NULL | |
| desde_archivada | boolean NOT NULL | |
| utm | text NOT NULL DEFAULT '{}' | JSON |
| creado_en | timestamptz NOT NULL | |

Lleva `UNIQUE (asistente_id, campana_id, variante_id)`. H2 y Postgres tratan los `NULL` como
distintos, así que la aplicación comprueba el caso en que `variante_id` es nulo.

## Columnas nuevas en tablas existentes (nullable, sin romper nada)

| Tabla | Columna | Uso |
|---|---|---|
| `bot_respuesta` | `campana_id uuid NULL FK campana` | respuesta de la ruta de una campaña. Las consultas por evento pasan a filtrar `campana_id IS NULL` |
| `bot_recorrido` | `campana_id uuid NULL`, `variante_id uuid NULL` (sin FK, como el resto de la tabla) | recorrido por campaña (FR-024) y rastro para `OrigenDelContacto` |
| `interesado` | `campana_id uuid NULL`, `variante_id uuid NULL` | de dónde vino quien aún no se inscribió |
| `inscripcion_chat` | `campana_id uuid NULL`, `variante_id uuid NULL`, `dia_evento_id uuid NULL` | la inscripción por chat termina atribuida y en el día correcto |

Pasos nuevos de `bot_recorrido.paso`: `CAMPANA_ENTRADA` y `PROXIMOS_OFRECIDOS`.

## Índices

`campana (evento_id)`, `campana_variante (campana_id)`, `campana_version (variante_id)`,
`campana_revision (version_id)`, `campana_hallazgo (revision_id)`,
`campana_atribucion (asistente_id)`, `campana_atribucion (campana_id)`, `bot_respuesta (campana_id)`.

## Auditoría (tabla `auditoria` existente)

`CAMPANA_CREADA`, `CAMPANA_EDITADA`, `CAMPANA_ARCHIVADA`, `CAMPANA_RUTA_ACTIVADA`,
`CAMPANA_RUTA_DESACTIVADA`, `CAMPANA_RUTA_COPIADA`, `VARIANTE_CREADA`, `VARIANTE_DUPLICADA`,
`VARIANTE_ARCHIVADA`, `VARIANTE_VERSION_SUBIDA`, `VARIANTE_MAPEO_CONFIRMADO`,
`VARIANTE_APROBADA`, `VARIANTE_APROBADA_SIN_IA`, `VARIANTE_HTML_DESCARGADO`,
`HALLAZGO_DESCARTADO`, `CAMPANA_ATRIBUIDA`.
