# Data Model: Campañas con landing HTML (migración V17, solo aditiva)

Todos los `id` nuevos son UUIDv7 generados en Java (`Uuid7.nuevo()`), igual que el resto del
esquema: sin `DEFAULT` en la base.

## campana

| Columna | Tipo | Reglas |
|---|---|---|
| id | uuid PK | v7 |
| evento_id | uuid NOT NULL FK → evento | una campaña, un evento |
| nombre | text NOT NULL | 1–120 caracteres, único por evento (`UNIQUE (evento_id, lower(nombre))`) |
| codigo | text NOT NULL UNIQUE | 8 caracteres en Crockford base32, inmutable |
| estado | text NOT NULL | `BORRADOR` · `PUBLICADA` · `PAUSADA` · `ARCHIVADA` |
| version_vigente | int NULL | la última subida |
| version_publicada | int NULL | la que sirve `/c/{codigo}` |
| mapeo | jsonb NOT NULL DEFAULT '[]' | `[{etiqueta, diaEventoId, confirmado}]` |
| duplicada_de | uuid NULL FK → campana | trazabilidad de la reutilización |
| creado_por, creado_en, actualizado_en | text, timestamptz, timestamptz | |

**Transiciones de `estado`** (lo que se publica, independiente de la revisión):

```
BORRADOR ──publicar──▶ PUBLICADA ──pausar──▶ PAUSADA ──reanudar──▶ PUBLICADA
    │                      │                    │
    └──────archivar────────┴──────archivar──────┴──▶ ARCHIVADA (final)
```

- `publicar` exige: `version_vigente` no nula, la revisión de esa versión vigente (no
  `DESACTUALIZADA` ni `EN_CURSO`), cero hallazgos `BLOQUEANTE` en `ABIERTO`, un mapeo con todas
  las opciones del `<select>` confirmadas contra días que existen, y
  `confirmoRevisionManual = true` si la revisión es `NO_DISPONIBLE`.
- Publicar de nuevo (estando `PUBLICADA`) solo mueve `version_publicada`.

**Etiqueta de la consola** (derivada, no se guarda): Borrador · En revisión · Con hallazgos ·
Lista · Publicada (vN) · Publicada con cambios sin publicar · Requiere revisión · Pausada ·
Archivada.

## campana_version

| Columna | Tipo | Reglas |
|---|---|---|
| id | uuid PK | v7 |
| campana_id | uuid NOT NULL FK | |
| numero | int NOT NULL | `UNIQUE (campana_id, numero)`: consecutivo, se asigna con `SELECT … FOR UPDATE` sobre la campaña |
| clave_objeto | text NOT NULL | clave en S3 |
| sha256 | char(64) NOT NULL | si es igual al de la vigente, no se crea versión (FR-004) |
| bytes | int NOT NULL | ≤ 5 242 880 |
| opciones | jsonb NOT NULL | etiquetas del `<select>` detectadas al subir |
| subido_por, subido_en | text, timestamptz | |

Es inmutable: no tiene `UPDATE`.

## campana_revision

| Columna | Tipo | Reglas |
|---|---|---|
| id | uuid PK | v7 |
| version_id | uuid NOT NULL FK → campana_version | una versión puede tener varias (relanzar) y vale la última |
| estado | text NOT NULL | `EN_CURSO` · `SIN_HALLAZGOS` · `CON_HALLAZGOS` · `NO_DISPONIBLE` |
| huella_evento | char(64) NOT NULL | sha256 de los datos del evento usados; si no coincide con la actual, se muestra `DESACTUALIZADA` |
| motor | text NOT NULL | `DETERMINISTA` o `DETERMINISTA+IA` |
| mapeo_propuesto | jsonb | lo que propuso el agente, con su confianza |
| error | text NULL | por qué quedó `NO_DISPONIBLE` |
| iniciada_en, terminada_en | timestamptz | |

## campana_hallazgo

| Columna | Tipo | Reglas |
|---|---|---|
| id | uuid PK | v7 |
| revision_id | uuid NOT NULL FK | |
| tipo | text NOT NULL | `DIA_SEMANA_INCORRECTO` · `FECHA_FUERA_DEL_EVENTO` · `ANIO_INCORRECTO` · `MES_INCORRECTO` · `HORA_DISTINTA` · `SEDE_DISTINTA` · `OPCION_SIN_DIA` · `OTRO` |
| severidad | text NOT NULL | `BLOQUEANTE` o `AVISO` |
| origen | text NOT NULL | `DETERMINISTA` o `IA` |
| fragmento | text NOT NULL | subcadena literal del texto visible |
| esperado | text NOT NULL | lo que dice el CRM |
| sugerencia | text NOT NULL | la corrección propuesta |
| estado | text NOT NULL | `ABIERTO` · `DESCARTADO` · `RESUELTO` (cuando llega una versión nueva) |
| motivo_descarte, descartado_por, descartado_en | text, text, timestamptz | obligatorios si el estado es `DESCARTADO` (CHECK) |

## campana_atribucion

| Columna | Tipo | Reglas |
|---|---|---|
| id | uuid PK | v7 |
| asistente_id | uuid NOT NULL FK → asistente | |
| campana_id | uuid NOT NULL FK | `UNIQUE (asistente_id, campana_id)` |
| version_numero | int NOT NULL | |
| primera | boolean NOT NULL | true en la primera campaña de ese asistente |
| utm | jsonb NOT NULL DEFAULT '{}' | `utm_source`, `utm_campaign`, `utm_content`, `ctwa_clid` |
| creado_en | timestamptz NOT NULL | |

## campana_visita

| Columna | Tipo | Reglas |
|---|---|---|
| campana_id | uuid FK | PK (campana_id, dia) |
| dia | date | en la zona del evento |
| visitas | int NOT NULL | `INSERT … ON CONFLICT DO UPDATE SET visitas = visitas + 1` |

## Auditoría (tabla `auditoria` existente)

Acciones nuevas en `Acciones`: `CAMPANA_CREADA`, `CAMPANA_VERSION_SUBIDA`,
`CAMPANA_HALLAZGO_DESCARTADO`, `CAMPANA_MAPEO_CONFIRMADO`, `CAMPANA_PUBLICADA`,
`CAMPANA_PUBLICADA_SIN_IA`, `CAMPANA_PAUSADA`, `CAMPANA_REANUDADA`, `CAMPANA_ARCHIVADA`,
`CAMPANA_DUPLICADA`, `CAMPANA_TOQUE_WHATSAPP`.
