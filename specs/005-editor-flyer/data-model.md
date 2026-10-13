# Data Model: Editor del flyer, simple y tipo Canva

**Fase 1 de** [plan.md](plan.md) · **Fecha**: 2026-10-09

## Qué cambia en la base

**Migración V24**, solo aditiva y aplicada después de un respaldo:
- una tabla nueva, `flyer_maquetacion`;
- dos acciones nuevas de auditoría, que solo existen en código (`Acciones.java`);
- ninguna columna de `flyer_version` ni de `flyer` cambia, ni ninguna restricción de V21, V22 y V23.

Como en las migraciones anteriores, el JSON va en `text` para que las pruebas sobre H2 sigan
funcionando, y el id es un UUIDv7 (`shared/Uuid7`).

```text
campana (existe) 1 ──── 0..* flyer_version (existe; inmutable salvo la valoración)
flyer_version     1 ──── 0..3 flyer_maquetacion   (V24; una por formato)
```

Hay que añadir `flyer_maquetacion` a `PruebaDeIntegracion.TABLAS`, delante de `flyer_version`.

---

## flyer_maquetacion

Es la maquetación de una versión en un formato: solo lo que la persona cambió respecto del diseño
(research R1). La fila se crea al primer guardado o a la primera descarga, y se actualiza en cada
guardado. Es la única parte de una versión que cambia (FR-124).

| Campo | Tipo | Regla |
|---|---|---|
| `id` | uuid, PK | UUIDv7 |
| `campana_id` | uuid | Con `version_id`, FK compuesta a `flyer_version(campana_id, id)`, como `fk_flyer_version_en_uso`. Así una versión nunca recibe la maquetación de otra campaña |
| `version_id` | uuid | Ver la fila anterior |
| `formato` | text | `CHECK (formato IN ('VERTICAL','CUADRADO','HISTORIA'))`, igual que `DescargasFlyer.Formato` y el esquema `Formato` del contrato |
| `bloques` | text | JSON con los ajustes de cada bloque (ver abajo). `'{}'` cuando no hay ninguno |
| `fondo` | text, nulo | `#RRGGBB`. Nulo deja el fondo del diseño |
| `huella` | text | sha256 de `bloques` y `fondo` normalizados. Si un guardado trae la misma, no sube la revisión ni deja rastro (FR-126) |
| `revision` | integer | Empieza en 0 y sube de uno en uno con cada guardado que cambia algo. `@Version` de JPA (research R4) |
| `actualizado_en` | timestamptz | |
| `actualizado_por` | text | Hasta 60 caracteres: el `actor` del cuerpo, o «consola» |
| `descargada_en` | timestamptz, nulo | La última descarga de esta versión en este formato (research R5) |
| `descargada_revision` | integer, nulo | La revisión que tenía esa descarga |
| `creado_en` | timestamptz | |

**Restricciones**: `UNIQUE (version_id, formato)`, `CHECK (revision >= 0)` y
`CHECK (descargada_revision IS NULL OR descargada_revision <= revision)`.

### El JSON de `bloques`

Cada clave es el id estable de un bloque (research R1): `antetitulo`, `titular`, `bajada`,
`pregunta`, `etiquetas`, `puntos`, `boton`, `pie`, `nota`, `datos`, `marca`, `ponente`, `programa`,
`tarjeta` o `foto`. Los campos de cada bloque son opcionales; si falta uno, ese aspecto sale del
diseño.

```json
{
  "titular": { "x": 96, "y": 410, "escala": 1.15, "colores": ["#f3f7f1", "#e0b85a"], "letra": "PLAYFAIR" },
  "boton":   { "x": 96, "y": 1180, "colores": ["#e0b85a", "#14110d"] },
  "foto":    { "x": 0, "y": 0, "ancho": 540, "alto": 1350 }
}
```

| Campo | Regla |
|---|---|
| `x`, `y` | Número entre −2160 y 3840. Es la esquina superior izquierda de la caja del bloque, en píxeles del lienzo del formato. Se puede salir del lienzo (FR-116 avisa), pero dentro de unos límites |
| `escala` | Entre 0,2 y 5. Es la misma en los dos ejes y es también el tamaño de letra (FR-115). En `foto` no se usa |
| `ancho`, `alto` | Solo en `foto`: entre 40 y 3840 |
| `colores` | Lista de 1 a 4 colores `#RRGGBB`, uno por papel del bloque. En el titular, mitad A y mitad B. En el botón, relleno y texto. En la tarjeta, borde, texto y acento |
| `letra` | `GEIST`, `INSTRUMENT_SERIF` o `PLAYFAIR` (research R10). En `foto` no se usa |

Un bloque sin ningún campo no se guarda, porque es lo mismo que no tenerlo. El servidor rechaza con
422:
- un JSON de más de 16 KB;
- una clave fuera de la lista;
- un campo desconocido;
- un valor fuera de rango;
- un color mal escrito.

### Estados de una fila

```text
(sin fila) ──guardado o descarga──► revision 0..n
    revision n ──guardado con cambios──► revision n+1
    revision n ──guardado igual (misma huella)──► revision n, sin rastro
    revision n ──guardado con revision ≠ n──► 409, sin cambios
    revision n ──restablecer el formato (bloques {} y fondo nulo)──► revision n+1
    cualquiera ──descarga──► descargada_en = ahora, descargada_revision = n
```

- **Campaña archivada**: ningún guardado se acepta (409, FR-127).
- **Versión nueva**:
  - si nace del texto (corrección a mano, texto en el lienzo o chat), **el servidor** copia las
    filas de su base en la misma transacción que la crea, con `revision` 1 y sin las marcas de
    descarga (FR-118, research R4);
  - si nace de una generación o de otro diseño, no tiene filas.

## flyer_version: sin cambios en la base

**Nada cambia en la tabla.** Lo que se lee de ella amplía la respuesta de la API, de forma aditiva:

- **`maquetaciones`**: las filas de la versión (0 a 3), con `formato`, `bloques`, `fondo`,
  `revision`, `actualizadoEn` y `actualizadoPor`. Va en `VersionFlyer` y en `VersionResumen`, para
  que la tira pinte cada miniatura con su maquetación sin una petición por versión.
- **`maquetacionCambiada`**: los formatos en los que `revision > descargada_revision` (research R5).

## flyer: la imagen elegida (V25, FR-130)

**Migración V25** (`V25__flyer_imagen_elegida.sql`), solo aditiva: la columna nula `imagen` en
`flyer`, con `CHECK (imagen IS NULL OR imagen IN ('FOTO','FONDO'))`.

- **FOTO**: el flyer usa la foto subida; **FONDO**: la imagen con IA; **nula**: la regla de la 003
  (la foto si la hay; si no, la imagen con IA).
- Subir una foto elige FOTO; generar una imagen con IA elige FONDO; quitar la imagen elegida vuelve a
  nula. Elegir a mano usa `PUT …/flyer/imagen` y audita `FLYER_IMAGEN`.
- La vista del flyer lleva `imagen`, la imagen efectiva, y la usan el lienzo, la tira, Diseños y la
  descarga.

## Acciones de auditoría nuevas

Se añaden a `shared/audit/Acciones.java`. Las dos usan la entidad `FLYER_VERSION`, y el `idPeticion`
va en `clave`.

| Acción | Cuándo | Detalle |
|---|---|---|
| `FLYER_MAQUETACION` | Un guardado de maquetación que cambia algo, o un restablecimiento | «v3 · HISTORIA · titular (sitio, escala), boton (color)» o «v3 · HISTORIA · restablecida» |
| `FLYER_DISENO` | El mismo texto en otro diseño (FR-108) | «v7 · a partir de v3 · CLARO · en uso» |

**El actor** de las dos sale del `actor` del cuerpo, o «consola» si viene vacío. Desde esta spec,
`POST /versiones/manual` también acepta `actor` (research R7).

## En la consola, sin guardar en el servidor

- **Pila de deshacer**: fotos de `bloques` y `fondo` por versión y formato, hasta 50, en memoria
  (research R3).
- **Cajas de los bloques**: la que tiene cada bloque en el diseño y la que tiene ya maquetado,
  calculadas por la plantilla (research R2). De ellas salen los avisos (research R6).
- **Estado del guardado**: `GUARDADO`, `GUARDANDO`, `SIN_GUARDAR` o `CONFLICTO`.
