# Data Model: Flyers del evento desde la campaña

**Fase 1 de** [plan.md](plan.md) · **Fecha**: 2026-10-01

Migración **V20**, solo aditiva: cuatro tablas nuevas, y nada existente cambia. Como en V17, los
campos JSON van en `text`, para que las pruebas sobre H2 en modo PostgreSQL sigan funcionando. Los
identificadores nuevos son UUIDv7 (`shared/Uuid7`).

Migración **V21**, también solo aditiva, para la ampliación del 07/10 (historias 6 y 7, R19):
columnas nuevas con valor por defecto o nulas, y la tabla `flyer_mensaje`. No cambia ninguna
restricción de V20.

Migración **V22**, para el cuarto diseño (R20): amplía el CHECK de `flyer_version.diseno` de V21
con `RETRATO`. Ninguna fila deja de cumplirlo, y no toca datos, columnas ni otras restricciones.

```text
campana (existe) 1 ──── 0..1 flyer
campana (existe) 1 ──── 0..* flyer_version ──── 0..* flyer_hallazgo
campana (existe) 1 ──── 0..* uso_ia
campana (existe) 1 ──── 0..* flyer_mensaje                       (V21)
flyer.version_en_uso_id ──► flyer_version
flyer_version.version_base_id ──► flyer_version   (si es una corrección a mano)
flyer_mensaje.version_base_id, version_creada_id ──► flyer_version   (V21)
```

---

## flyer

Uno por campaña. Guarda lo que no cambia de versión a versión: la foto, el fondo, los días
anunciados y la última descarga.

| Campo | Tipo | Regla |
|---|---|---|
| `campana_id` | uuid, PK | FK a `campana(id)` |
| `version_en_uso_id` | uuid, nulo | FK a `flyer_version(id)`. Solo una versión sin hallazgos bloqueantes abiertos |
| `dias_anunciados` | text, nulo | JSON con ids de `dia_evento`. Nulo significa todos los días de la campaña que aún no terminaron, o todos si ya terminaron (FR-027, entrevista de T032) |
| `nombre_ponente` | text, nulo | Hasta 60 caracteres (supuesto de la especificación), sin teléfonos, enlaces, correos, @usuarios ni QR (FR-029) |
| `foto_clave` | text, nulo | Clave en el almacén: `campanas/<campanaId>/flyer/foto-<sha>.<ext>` (R7) |
| `foto_tipo` | text, nulo | `image/png`, `image/jpeg` o `image/webp`, decidido por los primeros bytes |
| `foto_bytes` | integer, nulo | Como mucho 7 340 032 (7 MB) |
| `foto_foco` | text | `IZQUIERDA`, `CENTRO` o `DERECHA`; por defecto `CENTRO` |
| `fondo_clave` | text, nulo | Clave del fondo sintético en el almacén: `campanas/<campanaId>/flyer/fondo-<idPeticion>.<ext>`, que lo hace idempotente (T043) |
| `fondo_escena` | text, nulo | La descripción con la que se pidió, hasta 500 caracteres |
| `rol_ponente` | text, nulo | **V21.** Hasta 60 caracteres, sin datos de contacto (FR-029, FR-039). Sale en el diseño dorado |
| `cupos` | integer, nulo | **V21.** Mayor que 0 (FR-039) |
| `modalidad` | text, nulo | **V21.** `PRESENCIAL` o `VIRTUAL` (FR-039) |
| `ultima_descarga_huella` | text, nulo | Huella de los datos en la última descarga (R11). Desde la ampliación incluye el ponente y los datos de FR-039 (R16) |
| `ultima_descarga_en` | timestamptz, nulo | |
| `creado_en`, `actualizado_en` | timestamptz | |

## flyer_version

Inmutable: corregir crea otra fila.

| Campo | Tipo | Regla |
|---|---|---|
| `id` | uuid, PK | UUIDv7 |
| `campana_id` | uuid | FK a `campana(id)` |
| `numero` | integer | 1, 2, 3… dentro de la campaña. Único con `campana_id` |
| `angulo` | text | `ESPEJO`, `RECUPERA` o `CASO` |
| `contenido` | text | JSON con los campos de FR-002; ver [abajo](#contenido-json) |
| `foto_ideal` | text | La dirección de foto (FR-037) |
| `origen` | text | `IA` o `PERSONA` (FR-012) |
| `diseno` | text | **V21.** `EDITORIAL`, `DORADO`, `CLARO` o, desde **V22**, `RETRATO`; por defecto `EDITORIAL`: así quedan las versiones anteriores (FR-038) |
| `desde_chat` | boolean | **V21.** Verdadero si la escribió el agente desde el chat (FR-012). Por defecto falso |
| `version_base_id` | uuid, nulo | La versión que se corrigió, si `origen` es `PERSONA`. Las del chat no lo usan, porque `ck_flyer_version_base` lo prohíbe en las de la IA: su base está en `flyer_mensaje` (R17) |
| `sin_caso` | boolean | Verdadero si «El caso» no encontró ningún caso verificable (FR-006) |
| `titular_sobra` | integer, nulo | Palabras de más tras dos intentos de acortar (FR-008) |
| `veredicto` | text, nulo | `SIRVE` o `NO_SIRVE` (FR-014). Es lo único que cambia de una versión |
| `motivo_valoracion` | text, nulo | Hasta 300 caracteres |
| `valorado_en` | timestamptz, nulo | |
| `id_peticion` | uuid | Único con `campana_id`: repetir la petición devuelve esta fila (R10). En una generación, cada pieza (ángulo y diseño) guarda uno derivado del de la petición (R15, R20) |
| `creado_en` | timestamptz | |

### Contenido (JSON)

Los límites son los de FR-002. El servidor los vuelve a comprobar en las correcciones a mano, no
solo el redactor.

| Clave | Tipo | Límite |
|---|---|---|
| `antetitulo` | string | 2 o 3 palabras |
| `titular` | string | 45 caracteres |
| `titularAcento` | string | 45 caracteres |
| `bajada` | string | 100 caracteres |
| `pregunta` | string o nulo | 70 caracteres |
| `etiquetas` | string[] o nulo | Hasta 4, de una palabra cada una |
| `puntos` | string[] | 1 o 2, de hasta 46 caracteres cada uno |
| `accion` | string | 30 caracteres |
| `pie` | string o nulo | 60 caracteres |
| `notaMargen` | string o nulo | De 3 a 5 palabras |

El contenido **no** lleva fechas, horas ni sedes: esas filas las calcula el servidor desde la
campaña en cada lectura (R4).

## flyer_hallazgo

| Campo | Tipo | Regla |
|---|---|---|
| `id` | uuid, PK | UUIDv7 |
| `version_id` | uuid | FK a `flyer_version(id)` |
| `tipo` | text | Un valor de `Hallazgo.Tipo` (los que ya existen, más `CONTACTO_EN_IMAGEN`) |
| `severidad` | text | `BLOQUEANTE` en esta versión |
| `origen` | text | `DETERMINISTA` en esta versión |
| `campo` | text | El campo del contenido donde está: `titular`, `bajada`, `pie`… |
| `fragmento` | text | El texto que lo provoca, por ejemplo «domingo 27» |
| `esperado` | text, nulo | Lo que dice la campaña, por ejemplo «sábado 26 de setiembre» |
| `estado` | text | `ABIERTO` o `DESCARTADO` |
| `motivo_descarte` | text, nulo | Obligatorio para descartar; de 5 a 500 caracteres (entrevista de T008–T011) |
| `descartado_por` | text, nulo | El actor de la consola |
| `descartado_en` | timestamptz, nulo | |

## flyer_mensaje (V21)

La conversación del chat de una campaña (FR-042). Solo inserción.

| Campo | Tipo | Regla |
|---|---|---|
| `id` | uuid, PK | UUIDv7 |
| `campana_id` | uuid | FK a `campana(id)` |
| `autor` | text | `PERSONA` o `AGENTE` |
| `texto` | text | De 1 a 500 caracteres si es de la persona; la respuesta del agente, hasta 1000 |
| `tipo` | text, nulo | Solo en los del agente: `CAMBIO`, `RESPUESTA` o `NO_PERMITIDO` |
| `version_base_id` | uuid | FK a `flyer_version(id)`: la versión que se veía al pedir |
| `version_creada_id` | uuid, nulo | FK a `flyer_version(id)`: la que creó el cambio, si hubo |
| `id_peticion` | uuid, nulo | En los de la persona: único con `campana_id`, para no repetir un envío (FR-033) |
| `actor` | text, nulo | En los de la persona: el nombre de Ajustes o `consola`, como en los descartes |
| `en_respuesta_a` | uuid, nulo | FK a `flyer_mensaje(id)`. En los del agente: el mensaje de la persona al que contesta, uno solo por mensaje. Ordena la conversación, porque la pareja se guarda con la misma hora (T055) |
| `creado_en` | timestamptz | |

## uso_ia

| Campo | Tipo | Regla |
|---|---|---|
| `id` | uuid, PK | UUIDv7 |
| `campana_id` | uuid | FK a `campana(id)` |
| `version_id` | uuid, nulo | La versión que salió de este uso, si es texto. Nula si la llamada no dio un texto válido: el uso se registra igual (FR-031) |
| `tipo` | text | `TEXTO_FLYER` o `FONDO_FLYER` |
| `modelo` | text | Lo que informa el agente, sin el proveedor: por ejemplo `deepseek-flash`. Es la clave de su tarifa en `renaser.campanas.flyers.precios` |
| `tokens_entrada` | integer, nulo | Toda la entrada, incluida la servida de la caché |
| `tokens_entrada_cache` | integer, nulo | La parte de la entrada que el proveedor sirvió de su caché. Nula si no la informó: entonces toda la entrada se cobra sin caché |
| `tokens_salida` | integer, nulo | |
| `costo` | numeric(12,6), **nulo** | Nulo si no se conoce. **Nunca 0 por defecto** (FR-031). Se calcula al registrar, con el precio de hora pico o de valle que regía a esa hora |
| `moneda` | text | `USD` |
| `creado_en` | timestamptz | |

---

## Estados

### Versión

```text
creada ──(sin hallazgos ABIERTOS)──► utilizable ──(se elige)──► en uso
   │                                      ▲
   └──(con hallazgos ABIERTOS)──► bloqueada ──(todos DESCARTADOS)──┘
```

- Una versión **bloqueada** no se puede poner en uso ni descargar (FR-011).
- Mientras la campaña no tiene ninguna versión en uso, **la primera** entra en uso sola al quedar
  utilizable: al crearse sin hallazgos o al descartarse el último (FR-013, entrevistas de T027 y
  T028), salvo que esté marcada «no sirve». Las siguientes se eligen siempre a mano.
- La **corrección de la versión en uso** la reemplaza en uso si sale sin hallazgos (entrevista de
  T040). Igual con un **cambio del chat** sobre la versión en uso (entrevista del 07/10).
- En una **generación de cuatro**, si no hay ninguna en uso, entra la primera utilizable en el orden
  editorial, dorado, claro y retrato (FR-013, R20).
- Una versión **«no sirve»** no se puede poner en uso, y marcar «no sirve» la que está en uso la
  saca de uso: la campaña se queda sin versión en uso hasta elegir otra (entrevista de T037).
- Poner una versión en uso, o descargarla, la revisa antes con los días de ese momento
  (entrevistas de T032 y T033).
- Corregir no desbloquea la versión: crea otra, que se revisa desde cero.
- Solo cambia de una versión su valoración; el contenido nunca.

### Hallazgo

`ABIERTO` → `DESCARTADO`, con motivo, quién y cuándo. No hay vuelta atrás. Los que deja de
producir una revisión de nuevo se cierran solos, firmados por `sistema`; si vuelven a aparecer,
se abre uno nuevo (T032). `RESUELTO`, que sí
existe en las landings, aquí no se usa: lo que corrige un hallazgo es una versión nueva.

### Campaña archivada

Si la campaña está archivada (`campana.archivada`), todo lo de esta página es de solo lectura,
salvo descargar (FR-035).

## Reglas de validación

| Regla | Requisito |
|---|---|
| Para generar, la campaña necesita al menos un día con fecha, hora de inicio y sede | FR-004 |
| Límites del contenido, comprobados también en el servidor | FR-002 y FR-015 |
| La foto, hasta 7 MB, y su tipo por los primeros bytes | FR-017 |
| El encuadre, uno de `IZQUIERDA`, `CENTRO` o `DERECHA` | FR-018 |
| Una versión en uso por campaña, y sin hallazgos bloqueantes abiertos | FR-011 y FR-013 |
| El motivo, obligatorio para descartar un hallazgo | FR-011 |
| `costo` nulo cuando no se conoce | FR-031 |
| La misma `id_peticion` en una campaña no crea otra versión | FR-033 |
| `diseno`, uno de `EDITORIAL`, `DORADO`, `CLARO` o `RETRATO`; el de una corrección es el de su base | FR-038 |
| `rol_ponente` hasta 60 caracteres y sin contacto; `cupos` mayor que 0; `modalidad`, `PRESENCIAL` o `VIRTUAL` | FR-039 |
| El mensaje de la persona, de 1 a 500 caracteres; el chat no escribe en una campaña archivada | FR-040 a FR-042 |

## Auditoría

Se usa la que ya existe (`AuditoriaService.registrarSiempre`), con estas acciones nuevas en
`shared/audit/Acciones.java`: `FLYER_GENERADO`, `FLYER_CORREGIDO`, `FLYER_VALORADO`,
`FLYER_EN_USO`, `FLYER_DIAS`, `FLYER_FOTO`, `FLYER_FOTO_ENCUADRE`, `FLYER_FONDO`,
`FLYER_FONDO_QUITADO`, `FLYER_HALLAZGO_DESCARTADO` y `FLYER_DESCARGADO`. La ampliación del 07/10
añade `FLYER_CHAT` (cada mensaje enviado, con el tipo de respuesta y la versión creada) y
`FLYER_DETALLES` (rol, cupos y modalidad). Cada una de las cuatro versiones de una generación deja su
`FLYER_GENERADO`. El tipo de entidad es
`CAMPANA` y el id, el de la campaña.
