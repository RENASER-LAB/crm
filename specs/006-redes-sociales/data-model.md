# Data Model: Redes sociales en el CRM

**Fase 1 de** [plan.md](plan.md) · **Fecha**: 2026-10-10

## Qué cambia en la base

Hay **una migración**, solo aditiva y aplicada después de un respaldo:

- crea dos tablas nuevas, `redes_copia` e `idea_contenido`;
- no cambia ninguna tabla ni restricción que ya exista.

Como en el resto del proyecto, el JSON va en `text`, para que las pruebas sobre H2 en modo PostgreSQL
funcionen, y los ids nuevos son UUIDv7.

**El número de la migración no se fija hasta la fusión** (research R4). En la rama se llama
`V30__redes_sociales.sql`, para no chocar con las V20–V22 de la 003, que ya están aplicadas en la
base local de desarrollo. Antes del PR se renombra al primer número libre en `main`.

```text
evento (existe)  1 ──── 0..* idea_contenido   (evento_id, opcional)
campana (existe) 1 ──── 0..* idea_contenido   (campana_id, opcional)
redes_copia: sin relaciones (una fila por clave de caché)
```

Hay que añadir `idea_contenido` y `redes_copia` a `PruebaDeIntegracion.TABLAS`.

Lo que se lee de Meta (cuentas, perfiles, totales, publicaciones) **no se guarda** como datos propios.
Solo se guarda la última respuesta buena, para mostrarla si Meta falla.

---

## redes_copia

Es la última respuesta buena de Meta para cada clave de caché (research R3). Cada respuesta buena la
pisa. Es una copia de respaldo, no un historial.

| Campo | Tipo | Regla |
|---|---|---|
| `clave` | text, PK | `cuentas` o `resumen:{igId}:{dias}`. `igId` son solo dígitos y `dias` es 7, 14 o 30 |
| `datos` | text | El JSON de la respuesta tal como lo devuelve la API (`ResumenCuenta` o la lista de `CuentaInstagram`). Nunca lleva la clave de Meta |
| `generado_en` | timestamptz | Cuándo respondió Meta |

**Restricciones**: `CHECK (clave = 'cuentas' OR clave LIKE 'resumen:%')`.

## idea_contenido

Es una idea del pipeline del equipo (FR-016 a FR-023).

| Campo | Tipo | Regla |
|---|---|---|
| `id` | uuid, PK | UUIDv7 |
| `titulo` | text | Obligatorio. `CHECK (char_length(titulo) BETWEEN 1 AND 200)`. Se recorta de espacios |
| `formato` | text | `CHECK (formato IN ('REEL','CARRUSEL','HISTORIA','ANUNCIO'))` |
| `objetivo` | text | `CHECK (objetivo IN ('AGENDA','DM_PALABRA_CLAVE','REGISTRO','VENTA','PERFIL'))` |
| `etapa` | text | `CHECK (etapa IN ('IDEA','GUION','GRABADO','PROGRAMADO'))`. Por defecto `IDEA` |
| `guion` | text, nulo | `CHECK (guion IS NULL OR char_length(guion) <= 4000)` |
| `publicar_en` | timestamptz, nulo | La fecha y hora de publicación. La consola la escribe y la lee en la hora de Lima |
| `evento_id` | uuid, nulo | FK a `evento(id)` |
| `campana_id` | uuid, nulo | FK a `campana(id)`. Si está, `evento_id` es el de la campaña: lo comprueba el servicio con `EstadoDeCampanas` y responde 422 si no coincide |
| `id_peticion` | uuid | `UNIQUE`. Es la idempotencia de la creación |
| `quitada_en` | timestamptz, nulo | Si no es nulo, la idea está quitada: no sale en el pipeline ni en el calendario (FR-019) |
| `quitada_por` | text, nulo | Hasta 60 caracteres |
| `creado_en`, `actualizado_en` | timestamptz | |
| `creado_por`, `actualizado_por` | text | Hasta 60 caracteres: el `actor` del cuerpo, o «consola» |

**Restricciones**:
- `CHECK (campana_id IS NULL OR evento_id IS NOT NULL)`;
- `CHECK (quitada_en IS NULL OR quitada_por IS NOT NULL)`;
- `CHECK` de longitud de los campos de actor;
- índices en `(quitada_en, etapa)` y `(quitada_en, publicar_en)`.

### Estados

```text
IDEA ⇄ GUION ⇄ GRABADO ⇄ PROGRAMADO        (avanzar y volver, de uno en uno o a cualquiera)
cualquier etapa ──quitar──► quitada        (no vuelve en esta spec; queda en la base y en la auditoría)
```

- **Cambiar a la misma etapa** no deja rastro.
- **Editar o mover una idea quitada** da 409.
- **Quitar una idea ya quitada** responde 204 sin otro rastro.
- **El calendario** muestra las ideas sin quitar que tienen `publicar_en`, de cualquier etapa. «Sin
  fecha» lista las de `PROGRAMADO` sin `publicar_en` (FR-022).

## Acciones de auditoría nuevas

Se añaden a `shared/audit/Acciones.java`. Las cuatro usan la entidad `IDEA_CONTENIDO` y el id de la
idea.

| Acción | Cuándo | Detalle |
|---|---|---|
| `IDEA_CREADA` | Al crear una idea. El `idPeticion` va en `clave` | «REEL · AGENDA · Por qué tus clientes no renuevan» |
| `IDEA_EDITADA` | Al editarla, si algo cambió | Los campos cambiados: «título, fecha de publicación, campaña» |
| `IDEA_ETAPA` | Al cambiar de etapa | «GUION → GRABADO» |
| `IDEA_QUITADA` | Al quitarla | El título |

## Lo que se lee de Meta (no se guarda)

Son los tipos que devuelve la API, en [contracts/redes-api.yaml](contracts/redes-api.yaml).

| Tipo | Qué lleva |
|---|---|
| **EstadoRedes** | `modo` (`fake` o `meta`), `clave` (`FALTA`, `VALIDA`, `TEMPORAL` o `INVALIDA`) y `venceEn` (instante, o nulo) |
| **CuentaInstagram** | `igId`, `paginaId`, `paginaNombre`, `usuario` y `seguidores` |
| **ResumenCuenta** | `generadoEn`, `periodo` (`dias`, `desde` y `hasta`), `cuenta`, `totales`, `anterior`, `crecimientoSeguidores`, `serieAlcance`, `alcancePorFormato`, `publicaciones`, `conversaciones`, `copia` y `copiaMotivo` |
| **Totales** | Los 13 de `TOTAL_METRICS`: alcance, visualizaciones, cuentas que interactuaron, interacciones, visitas al perfil, toques en enlaces, clics al sitio, me gusta, comentarios, guardados, compartidos, respuestas y reposts. **Cada uno puede ser nulo**: nulo es «no disponible», nunca cero (FR-012) |
| **Publicacion** | `id`, `texto` (primera línea, hasta 120 caracteres), `tipo` (`REEL`, `CARRUSEL`, `VIDEO` o `POST`), `publicadaEn`, `enlace`, `alcance`, `visualizaciones`, `guardados`, `compartidos`, `meGusta`, `comentarios`, `interacciones` y `segundosMedios`. Cada métrica puede ser nula |
| **Conversaciones** | `cantidad` (o nulo) y `motivo` (o nulo) |
