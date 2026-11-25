# campanas — P2 + P3

El HTML de cada landing por evento: se guarda, se revisa contra el CRM y se entrega listo para
registrar (`specs/Draft/001-campanas-landing-html/`). Desde la spec 003, también el flyer de cada
campaña: ver [Flyer](#flyer).

```
Evento (attendee) → Campaña (día opcional) → Variante → Versión (v1, v2…) → HTML final
```

- **Campaña**: un esfuerzo de captación dentro de un evento, por ejemplo «Riqueza · Mié 16».
- **Variante**: una landing concreta de la campaña («Hero negro», «Verde»), normalmente una por
  anuncio. Cada una tiene su código público de 8 caracteres.
- **Versión**: cada HTML subido. Es inmutable y va numerada. Si se sube el mismo archivo otra vez,
  no se crea versión.
- **HTML final**: la versión aprobada con el guion de registro, el endpoint de producción
  (`api-base + /api/intake`), el código de la variante y el mapeo opción → día ya incrustados.
  Es reproducible: dos descargas dan el mismo sha256.

**Dueños.** P2 lleva el dominio (tablas V17, revisión, aprobación, atribución). P3 lleva la consola
(`crm-ui/src/app/features/campanas/`) y el guion de la landing (`crm-ui/src/landing/registro.ts`).
`campanas` resuelve de dónde viene quien escribe con el enlace `(c:…)` (`OrigenDelContacto`) y
`conversationclient` lo atribuye; contesta el bot de `conversation-service`. La ruta del bot por
campaña del bot de Spring (`RutaDeCampana`, `/api/admin/campanas/{id}/ruta`) se quitó con él: la
columna `campana.ruta_activa` queda y la consola ya no la cambia (`docs/limpieza-bot-antiguo.md`).

## Paquetes

| Paquete | Qué hay |
|---|---|
| `dominio/` | Entidades y repos: `Campana`, `Variante`, `Version`, `Revision`, `Hallazgo`, `Atribucion`, `CodigoPublico` |
| `aplicacion/` | Casos de uso: `GestionCampanas`, `GestionVariantes`, `Aprobacion`, `AtribucionCampanas`, `OrigenDelContactoDb`, `EmbudoCampanas`. `EventosDeCampanas` es lo único que lee de `attendee` (evento y días) |
| `revision/` | `LectorLanding` (jsoup: texto visible, formulario, opciones del selector), los detectores, `RevisorIa` y `RevisorLanding` |
| `montaje/` | `MontadorLanding` (HTML de diseño → HTML final, con reemplazos de texto y sin reserializar) y `GuionRegistro` (lee `static/landing/registro.{js,css}`) |
| `infraestructura/` | Almacén del HTML (S3 o disco), revisor con IA (HTTP o falso) y los puertos nulos |
| `web/` | `CampanasAdminController` y `VariantesAdminController` bajo `/api/admin` (solo con `renaser.gestion-eventos=true`); `ManejadorCampanas` traduce los errores |

## Puertos

**Expone** (en `shared/ports`, para que nadie dependa de `campanas`):

| Puerto | Lo consume | Qué hace |
|---|---|---|
| `AtribucionSink` | `intake` (landing: `origen.campana`, e inscripción por el bot de conversación) | Vincula un registro con campaña, variante, versión y UTM. Un código desconocido no hace nada y nunca lanza: un registro no se pierde por la atribución |
| `OrigenDelContacto` | `conversationclient` (`AtribucionesConversacion`) | De dónde viene quien escribe: `(c:código)` del mensaje → atribución → registro en un evento próximo → interesado → recorrido de 24 h. Corta en la primera que encuentra |

Sin el módulo, `PuertosCampanasConfig` registra `AtribucionSink.NINGUNA` y
`OrigenDelContacto.NINGUNO`: quien consume no se entera.

**Consume** (propios, hacia afuera):

| Puerto | Real | Fake |
|---|---|---|
| `AlmacenLandings` | `AlmacenLandingsS3` (`almacen=s3`) | `AlmacenLandingsEnDisco` (`almacen=disco`, por defecto) |
| `RevisorIa` | `RevisorIaHttp` → `POST /agent/revisar-landing` (`renaser.agente.modo=http`) | `RevisorIaFalso` (`modo=fake`): responde `disponible=false` |

Además usa `shared/audit` (cada acción queda en `auditoria`) y el evento `VersionPorRevisar`, que
dispara la revisión.

## Flujo

```
subir  → POST /variantes/{id}/versiones     (multipart; valida HTML y tamaño; guarda en el almacén)
       → VersionPorRevisar, AFTER_COMMIT
revisar→ RevisorLanding: detectores (siempre) + IA (si está) → hallazgos y mapeo propuesto
       → la consola sondea; POST /variantes/{id}/revisiones la relanza
       → POST /hallazgos/{id}/descartar     (motivo obligatorio, queda en la auditoría)
       → PUT  /variantes/{id}/mapeo          (una persona confirma a qué día va cada opción)
aprobar→ POST /variantes/{id}/aprobar       (409 con motivos: revisión en curso o desactualizada,
                                             bloqueantes abiertos, mapeo incompleto…)
bajar  → GET  /variantes/{id}/html-final    (la versión aprobada, montada con el mapeo congelado)
         ?formato=fragmento                (sin doctype/html/head/body: lo que se pega en Systeme.io; la consola lo usa al copiar y al descargar)
```

- **Revisión.** Corre después del commit de la subida, en tres tiempos: leer (transacción corta),
  leer el HTML y preguntar a la IA (sin transacción) y guardar (otra transacción corta). De la IA
  solo entra lo que cita un fragmento que existe de verdad en el texto visible. Si el agente no
  está, la revisión queda `NO_DISPONIBLE` con lo determinista y aprobar pide marcar «revisé las
  fechas a mano». Si el almacén no devuelve el HTML, queda `EN_CURSO` y se relanza a mano.
- **Una v2 no pisa la aprobada.** Mientras la v2 no se apruebe, la descarga sigue siendo la v1.
- **Atribución.** `GET /campanas/{id}/embudo` cuenta registros → pidió la entrada → confirmados →
  asistieron, por campaña y por variante, más las entradas por el bot. Una persona atribuida a
  dos variantes cuenta en las dos y una sola vez en el total.
- **Recorrido en la landing.** Antes de registrarse: las landings del generador servidas en `/l/` mandan cada
  etapa del embudo del kit (entró, vio los precios, empezó el formulario…) a `POST /l/{código}/etapas`, con un id
  de visita al azar y las UTM, sin datos de la persona (`RecorridoLanding`, tabla `campana_etapa`, V36).
  `GET /campanas/{id}/recorrido` las cuenta por campaña, variante y versión.

## Añadir un detector

1. Implementar `revision.DetectorIncongruencias` como `@Component`. Tiene que ser determinista: sin
   red, sin modelo, el mismo resultado cada vez.
2. Devolver `HallazgoPropuesto` con `origen=DETERMINISTA` y un `fragmento` **literal** del texto
   visible (`LandingLeida.fragmentos()`). Sin fragmento literal, la consola no puede señalar qué
   corregir.
3. Si hace falta un tipo nuevo: añadirlo a `Hallazgo.Tipo` y su texto en
   `crm-ui/src/app/core/campanas/campanas-api.ts`. La columna `tipo` es `text` sin `CHECK`, así que
   no pide migración. Si la IA también debe poder devolverlo, cambiar además `TipoHallazgo` en
   `agent-service/src/event_agent/schemas.py` y `contracts/openapi-agent.yaml`.
4. Test unitario como `DetectorFechasTest` o `DetectorFormularioTest` (con `Fixtures`).

`RevisorLanding` recibe todos los beans del tipo y quita los duplicados por `(tipo, fragmento)`:
no hay que registrarlo en ningún otro sitio.

## Interruptores `renaser.campanas.*`

| Propiedad | Variable | Por defecto | Qué hace |
|---|---|---|---|
| `almacen` | `RENASER_CAMPANAS_ALMACEN` | `disco` | `disco` (dev y tests, en `disco-dir`, `target/campanas`) o `s3` (EC2, con el rol de instancia; `s3-bucket`, `s3-region`) |
| `api-base` | `RENASER_CAMPANAS_API_BASE` | `http://localhost:8080` | Origen del CRM que se escribe en el HTML final. Absoluto, porque el HTML vivirá en otro dominio. Ese dominio tiene que estar en `CORS_ORIGENES` |
| `dominio-landings` | `RENASER_CAMPANAS_DOMINIO_LANDINGS` | vacío | Subdominio propio de las landings, del generador o pegadas (`eventos.escuelarenaser.com`): cada landing con «Ruta URL» (V52) se abre en `https://<dominio>/<ruta>`, como en Systeme.io. Su origen entra solo en CORS. Caddy y DNS: `deploy/landings-subdominio.md` |
| `raiz-landings` | `RENASER_CAMPANAS_RAIZ_LANDINGS` | vacío | Adónde lleva la raíz de ese subdominio. Vacío, «Esta página no existe» |
| `otros-dominios-landings` | `RENASER_CAMPANAS_OTROS_DOMINIOS_LANDINGS` | vacío | Más dominios, separados por comas: cada landing elige el suyo y solo se abre en ese (V55). Entran solos en CORS |
| `raices-landings` | `RENASER_CAMPANAS_RAICES_LANDINGS` | vacío | La raíz de cada uno de esos, `dominio=url` separados por comas. El que falta, «Esta página no existe» |
| `bot` | `RENASER_CAMPANAS_BOT` | `false` | Enlaces `(c:…)` y búsqueda de origen: con él, la atribución del bot de conversación reconoce el código de la campaña |
| `revision-async` | — | `true` | La revisión corre en su propio hilo y la consola sondea. En los tests es `false` para leer el resultado sin esperar |

Otros: `max-bytes` (5 MB), `revision-timeout-ms` (50 s; el agente corta a los 45 s),
`consentimiento.{version,texto}` y `prefijo-pais` (`+51`). Pasar de fake a real se hace siempre
por configuración, nunca en el código.

## Flyer

La pieza de Instagram de cada campaña (`specs/Draft/003-flyers-de-campana/`), con el editor de
`specs/Draft/005-editor-flyer/`. La IA escribe el texto y el CRM pone las fechas, horas y sedes de los
días de la campaña. La consola compone el flyer en SVG y lo baja como PNG. Vive en `flyer/`
(`dominio/`, `aplicacion/` e `infraestructura/`) y sus rutas en `web/FlyerAdminController`, bajo
`/api/admin/campanas/{id}/flyer` (`contracts/flyers-api.yaml` de la 003 y
`contracts/maquetacion-api.yaml` de la 005, fusionados en `contracts/openapi-crm.yaml`). Tablas:
V21, V22 y V23 (003), V24 y V25 (005).

```
Campaña → Flyer (uno) → Versión (v1, v2…; IA, a mano, del chat o en otro diseño)
                      │   → maquetación de cada formato (vertical, cuadrado, historia) → lienzo y PNG
                      → foto, fondo con IA y cuál usa; días anunciados, ponente, rol, cupos y modalidad
                      → hallazgos de cada versión y conversación del chat con el agente
```

- **Versión.** Inmutable: su ángulo («El espejo», «Lo que recupera», «El caso»), su diseño, su
  contenido, su dirección de foto, su origen y su costo. Lo único que cambia sobre la misma versión
  es su maquetación (FR-124 de la 005, ver [Maquetación](#maquetación)). Una sola está en uso. La
  primera entra en uso sola si no tiene hallazgos, y una corrección (a mano, en el lienzo o del
  chat) de la que está en uso la reemplaza si sale sin hallazgos.
- **Generar** (`GeneracionFlyer`, `POST /generaciones`) crea **cuatro versiones a la vez**, cada una
  con su ángulo y su diseño: espejo en editorial, recupera en dorado, caso en claro y otra de espejo
  en retrato. Es idempotente por `idPeticion` (cada pieza deriva el suyo) y repetirlo solo pide las
  que faltaron. Mientras una generación está en curso, otra petición da 409.
- **Diseños** (FR-038). El editorial es la maqueta de UHGO; el dorado, el claro y el retrato salen
  de los tres ejemplos del dueño. Se dibujan solo en la consola
  (`crm-ui/src/app/features/campanas/flyer/plantilla.ts` y `diseno-*.ts`). El servidor guarda el
  diseño de cada versión y los datos que pintan: el programa (`evento.nombre`), el rol, los cupos y
  la modalidad. El diseño de una versión no cambia; desde la 005 se puede pedir **el mismo texto en
  otro diseño**, que es una versión nueva (ver abajo).
- **Revisión** (`RevisionFlyer`). Determinista: fechas con el día de la semana, el mes o el año
  equivocados, o fuera de los días anunciados; horas y sedes distintas; y contactos en la imagen.
  Cada hallazgo bloquea la descarga hasta corregir o descartarlo con motivo. Las cifras sin respaldo
  las frena antes el agente, con sus guardas. `RevisionDeNuevo` vuelve a revisar al cambiar los días y al descargar,
  porque los días cambian sin tocar el flyer.
- **Chat** (`ChatFlyer`, `GET` y `POST /chat`). La persona pide un cambio de texto sobre la versión
  que ve. El agente responde con un **cambio** (versión nueva, con el ángulo y el diseño de la base
  y las mismas comprobaciones), una **respuesta** o un **«no se puede»** (fechas, sedes, contactos,
  el diseño o la foto). La conversación queda guardada. Sin agente, 503 y no se guarda ningún mensaje.
  La versión del chat lleva la maquetación de su base (FR-118 de la 005).
- **Costo** (`CostoIa`). Cada llamada que llegó a la IA queda en `uso_ia`, también la que no dio
  texto, con el precio de `precios` según la hora (pico o valle). Un costo que no se conoce queda
  en nulo, nunca en 0.

### Pantalla

`/campanas/:id/flyer` es una sola vista tipo Canva (specs/005, FR-101 y FR-102; revisión del dueño
del 12/10) que reemplaza la página larga de la 003. Desde 1280 × 640 px la página no se desplaza:
solo por dentro una herramienta, la columna derecha y la tira. Por debajo se apila y la página se
desplaza (decisión del dueño del 12/10): la barra, el flyer arriba y grande con la columna de la
versión debajo, la tira y las herramientas; en 1024 × 625, con el menú lateral, las tres columnas
dejaban el lienzo en unos 80 px. La capa de edición sigue desde 1024 px de ancho, también apilada. El
estado lo lleva `panel-flyer.ts` (`crm-ui/src/app/features/campanas/flyer/`) y las piezas solo pintan
y avisan:

- **Arriba** (`barra-flyer.ts`): el nombre de la campaña con su costo de IA, el estado del guardado
  («Guardado», «Guardando…», «Sin guardar» con «Reintentar») con Deshacer y Rehacer, el formato en
  un desplegable (vertical, cuadrado o historia) y «Descargar», el botón más visible, que baja el
  formato que se ve; su flecha ofrece los otros dos y «Los tres formatos». Con hallazgos abiertos
  está desactivado con el motivo a la vista; con avisos de maquetación, recuerda que el flyer
  «sale tal como se ve», sin pedir confirmación.
- **A la izquierda** (`pestanas-flyer.ts`): un carril de herramientas con icono y nombre —
  **Diseños** (los cuatro con el texto de la versión abierta), **Texto** (la corrección a mano),
  **Foto** («El flyer usa:», la foto con su encuadre y la imagen con IA), **Datos** (los días, quien
  da la sesión, su rol, los cupos y la modalidad) y **Chat**— y al lado el panel de la abierta. La
  herramienta abierta se recuerda en la sesión del navegador.
- **Al centro** (`lienzo-flyer.ts`): la versión abierta, grande, y encima su **capa de edición**, un
  segundo `<svg>` con el mismo `viewBox` que nunca llega al PNG: un rectángulo por bloque, el marco
  con cuatro asas del elegido, las guías y el imán, el teclado (flechas, Mayús, Alt+↑/↓, Ctrl+Z) y
  el texto escrito sobre el bloque (doble clic o Intro; al confirmar nace una versión nueva, como
  una corrección a mano).
- **La columna derecha**: la cabecera de la versión abierta (número, ángulo, diseño, en uso, origen,
  fecha, costo y «Poner en uso»), los hallazgos con «Corregir» y «Descartar con motivo», y los
  avisos (datos o maquetación cambiados desde la última descarga, bloques fuera del lienzo, en las
  franjas de la historia, tapados, texto que no cabe o poco contraste; ninguno bloquea). Con un
  bloque elegido, la cabecera deja su sitio a la **barra del bloque**: posición, escala (o ancho y
  alto en la foto), colores y letra, y «Restablecer bloque» y «Restablecer formato». Sin bloque
  elegido, el color del fondo.
- **Abajo** (`tira-versiones.ts`): todas las versiones, de la más nueva a la más vieja, con su
  miniatura en el formato elegido y con su maquetación, su número, ángulo, diseño, «En uso» y si
  tiene hallazgos; y «Generar 4 nuevas con IA», que antes de empezar dice que son cuatro llamadas
  («Generar las cuatro») y al terminar abre la primera nueva.
- **Sin «sirve» ni «no sirve»** (FR-129): la valoración no se ve ni se pide. Las guardadas se
  conservan, y una versión que quedó «no sirve» ofrece «Recuperarla», que la vuelve a marcar
  «sirve» (`PUT /versiones/{id}/valoracion`, que sigue igual).

### Maquetación

Lo que la persona movió, agrandó o pintó respecto del diseño, en una versión y un formato
(specs/005, FR-110 a FR-115, research R1 y R4). Se guarda **sobre la misma versión**: no crea otra
ni llama a la IA (FR-113, FR-124).

- **Tabla `flyer_maquetacion` (V24).** Una fila por versión y formato (`UNIQUE (version_id,
  formato)`), con la misma campaña que su versión. `bloques` lleva solo los bloques cambiados y solo
  sus campos; `fondo`, un `#rrggbb` o nulo (el del diseño); `huella`, el sha256 de lo normalizado;
  `revision`, que sube de uno en uno; quién y cuándo; y la última descarga (`descargada_en`,
  `descargada_revision`). Sin fila, la del diseño, con la revisión 0. Solo aditiva: `flyer_version`
  sigue igual.
- **Los ajustes** (`AjustesDeBloque`). Quince ids de bloque, iguales en los cuatro diseños
  (`antetitulo`, `titular`… `tarjeta`, `foto`). Campos: `x` e `y` (de −2160 a 3840), `escala` (de
  0,2 a 5; la foto usa `ancho` y `alto`, de 40 a 3840), `colores` (de 1 a 4 `#rrggbb`) y `letra`
  (`GEIST`, `INSTRUMENT_SERIF` o `PLAYFAIR`; la foto no tiene). Hasta 16 KB. Todo lo que falla vuelve
  junto en un 422 con `fallas` (`bloques.titular.escala`, `fondo`…). Lo normaliza para que la misma
  maquetación dé siempre la misma huella.
- **Guardar** (`MaquetacionesFlyer.guardar`, `PUT /versiones/{versionId}/maquetaciones/{formato}`).
  La consola guarda sola 1,5 s después del último cambio, y también al cambiar de versión, de formato
  o de pantalla. `bloques: {}` con `fondo: null` restablece el formato.
  - **Idempotente** por `idPeticion`: si ya está en la auditoría, devuelve la vigente sin guardar.
    La misma huella tampoco sube la revisión ni deja rastro (FR-126).
  - **Concurrencia optimista**: `revision` es la que vio la consola (0 sin fila). Si no es la
    vigente, o dos guardados chocan a la vez (por `@Version`, o por el único cuando los dos son el
    primero), no guarda y responde **409** `application/problem+json` con la vigente en `actual`
    (`MaquetacionCambiada`, en `ManejadorCampanas`). La consola dice quién la guardó y ofrece
    «Cargar la suya» o «Quedarme con la mía».
  - 409 sin `actual` si la campaña está archivada: se ve y se descarga, pero no se cambia (FR-127);
    404 si la versión no es de la campaña.
- **La copia en el servidor** (`MaquetacionesFlyer.copiarDeBase`, FR-118). Una versión que nace de un
  cambio de texto (Texto o el lienzo, en `CorreccionFlyer`; el chat, en `ChatFlyer`) recibe las
  filas de los tres formatos de su base, con la revisión 1 y sin marcas de descarga, **dentro de la
  transacción que la crea**: si la copia falla, la versión no nace, y nunca queda sin la maquetación
  de su base aunque se cierre la pestaña. La consola solo la carga. Las versiones de una generación,
  las de otro diseño y las anteriores a V24 usan la de su diseño.
- **Descargar** (`DescargasFlyer`, FR-122 y FR-123). La descarga marca la fila de esa versión y ese
  formato con la hora y la revisión (y la crea sin ajustes si no había). Si después se guarda otra
  revisión, `maquetacionCambiada` de la versión lo avisa al abrir el flyer.

**El mismo texto en otro diseño** (`CorreccionFlyer.otroDiseno`, `POST /versiones/{versionId}/diseno`,
FR-108 y FR-128). Desde la herramienta Diseños: crea una versión nueva con el contenido, la dirección
de foto, el ángulo y `titularSobra` de la base, en el diseño pedido, con origen persona y sin llamar
a la IA. Se revisa como una corrección a mano y, si la base estaba en uso y sale sin hallazgos, pasa a
estar en uso. 201 la nueva, 200 si se repite el `idPeticion`, 422 si el diseño es el de la base.

### Imagen elegida

La imagen que usa el flyer, «Foto subida» o «Imagen con IA» (specs/005, FR-130; decisión del dueño
del 12/10). Cambia FR-021 de la 003, que daba siempre prioridad a la foto.

- **Columna `flyer.imagen` (V25)**: `FOTO`, `FONDO` o nula. Solo aditiva. Que la elegida exista lo
  comprueba el servidor, no la base.
- **Las dos se conservan.** Subir una foto la elige (`FotoFlyer`); generar un fondo también, aunque
  haya foto (`FondoFlyer`). Quitar el fondo elegido la vuelve nula. Nula vale la regla de antes: la
  foto si la hay, si no el fondo. `FlyerVista.imagen` trae la que se usa de verdad
  (`Flyer.imagenEfectiva()`), y con ella componen el lienzo, las miniaturas y la descarga.
- **Elegir** (`AjustesFlyer.elegirImagen`, `PUT /imagen`): 200 con el flyer; 422 si falta o si se
  elige una que no existe; 409 si la campaña está archivada. Elegir la que ya está no cambia nada ni
  deja rastro.
- La descripción de la imagen con IA la rellena la consola con el nombre del evento y la dirección
  de foto de la versión abierta, y se puede editar antes de generar.

### Quién firma y qué queda en la auditoría

Las rutas de la 005 y `POST /versiones/manual` aceptan `actor`, el nombre de Ajustes (hasta 60
caracteres; más, 422). Sin él se firma «consola». Lo mismo hacen ya el chat y el descarte.

| Acción | Cuándo | Detalle |
|---|---|---|
| `FLYER_MAQUETACION` | Cada guardado que cambia algo, con el `idPeticion` como clave | `v3 · HISTORIA · titular (sitio, escala), boton (color)` o `v3 · HISTORIA · restablecida` |
| `FLYER_DISENO` | El mismo texto en otro diseño | `v5 · a partir de v1 · CLARO`, con los hallazgos y si entró en uso |
| `FLYER_IMAGEN` | Elegir la imagen, o volver a subir la misma foto con el fondo elegido | «Foto subida» o «Imagen con IA» |
| `FLYER_CORREGIDO` y `FLYER_CHAT` | Una corrección (Texto o lienzo) o un cambio del chat | Desde la 005 terminan en `· maquetación copiada de vN` si la base tenía |

### Rutas que añade la 005

| Ruta | Qué hace |
|---|---|
| `PUT …/flyer/versiones/{versionId}/maquetaciones/{formato}` | Guarda la maquetación de un formato (`idPeticion`, `revision`, `bloques`, `fondo`, `actor`) |
| `POST …/flyer/versiones/{versionId}/diseno` | El mismo texto en otro diseño (`idPeticion`, `diseno`, `actor`) |
| `PUT …/flyer/imagen` | Elige la imagen del flyer (`imagen`: `FOTO` o `FONDO`, `actor`) |
| `POST …/flyer/versiones/manual` | Igual que en la 003, ahora con `actor` |

`GET …/flyer` trae además, en cada versión y en cada fila del historial, sus `maquetaciones` (una
por formato con fila) y `maquetacionCambiada`; en el flyer, `imagen`.

### Puertos e interruptores del flyer

**Consume:**

| Puerto | Real | Fake |
|---|---|---|
| `RedactorFlyer` | `RedactorFlyerHttp` → `POST /agent/redactar-flyer` (`renaser.agente.modo=http`) | `RedactorFlyerFalso`: un texto fijo por ángulo, y dos que alterna para «El espejo» |
| `CorrectorFlyer` | `CorrectorFlyerHttp` → `POST /agent/corregir-flyer` | `CorrectorFlyerFalso`: «no se puede» si nombra fechas, contactos, el diseño…; respuesta si es una pregunta; si no, cambia el titular |
| `GeneradorFondos` | `GeneradorFondosOpenAi` (con `fondos-ia=true` y `modo=http`) | `GeneradorFondosFalso` (un degradado) o `GeneradorFondosApagado` (`fondos-ia=false`, por defecto) |

La foto de marca va al mismo `AlmacenLandings` que el HTML de las landings. Los dos puertos del
agente nunca lanzan: devuelven «no disponible» con un motivo, y la consola ofrece escribir o
corregir a mano.

**Interruptores `renaser.campanas.flyers.*`:**

| Propiedad | Variable | Por defecto | Qué hace |
|---|---|---|---|
| `marca.nombre`, `marca.firma` | `RENASER_FLYERS_MARCA`, `RENASER_FLYERS_FIRMA` | `RENASER`, vacía | El bloque de marca del flyer |
| `redaccion-timeout-ms` | `RENASER_FLYERS_REDACCION_TIMEOUT_MS` | `50000` | Lo que espera el CRM al redactor y al corrector; el agente corta a los 45 s |
| `fondos-ia` | `RENASER_FLYERS_FONDOS_IA` | `false` | El fondo sintético con IA. Apagado, la consola lo dice y el flyer va sin fondo |
| `fondos.*` | `RENASER_FLYERS_FONDOS_*` | OpenAI, `gpt-image-1-mini` | El servicio de imágenes, solo con `fondos-ia` |
| `precios.<modelo>` | — | `deepseek-flash`, … | La tarifa por millón de tokens, en pico y valle, para `uso_ia` |

## Qué NO hace

- **No sirve la landing.** No hay URL pública: el CRM entrega un archivo y el despliegue en un
  dominio es otra funcionalidad. Por eso el embudo empieza en «registros» y no en «visitas».
- **El agente no edita el HTML.** Propone hallazgos y el mapeo. Lo que se entrega lo aprueba una
  persona, y los descartes y las aprobaciones sin IA quedan en la auditoría (constitución VII).
- No ejecuta el HTML subido en el origen de la consola: la vista previa va en un iframe aislado.
- No escribe fuera de sus tablas. El registro de asistentes sigue siendo de `intake`.
- No inicia conversaciones ni contesta: eso es del bot de `conversation-service`.
- **El flyer no se publica.** Se descarga como PNG y se sube a mano a Instagram. El servidor no
  compone la imagen: lo hace la consola, para que el PNG sea idéntico a la vista previa.
- **La IA no escribe los datos.** Las fechas, horas y sedes salen de los días de la campaña, y el
  rol, los cupos y la modalidad los escribe el equipo. El chat cambia solo el texto: el diseño, la
  foto y los datos se cambian en la pantalla.
- **La maquetación no cambia qué lleva el flyer.** Mueve, agranda y pinta los bloques del diseño,
  pero no añade ni quita ninguno ni cambia sus textos (FR-117 de la 005): un campo opcional se quita
  corrigiendo el texto.

## Variables y playbooks de fábrica (spec 039)

- **El enlace de la sesión virtual es del día** (`dia_evento.enlace_virtual`, V69), no de la campaña: se escribe desde la
  campaña (`DatosCampana.enlaceVirtual`, `DiaCampanaGuardar.enlaceVirtual`) con `EnlaceDeSesion` (https, hasta 500, sin
  espacios; presencial lo rechaza) y lo leen el recordatorio (`ParametrosPlantilla`, al enviar), el feed al bot y el marcador
  `{{enlace}}`.
- **Un playbook es una campaña modelo marcada** (`campana.playbook`, un modelo por tipo) dentro del evento archivado
  «Playbooks de fábrica». `SembradorDePlaybooks` lo crea al arrancar, sin repetir y sin tocar nada existente
  (`renaser.playbooks.sembrar=false` lo apaga); `CatalogoDePlaybooks` dice cuáles tienen contenido y qué variables piden.
- **No se mezcla con lo real:** el modelo no se publica (409 `campana_de_fabrica`) y se excluye (`playbook is null`, o el evento
  de fábrica) del feed al bot, la frase de entrada, las cifras y el conteo por marca y la lista de eventos del panel. Quien
  agregue una consulta que liste campañas o eventos debe hacer lo mismo.
- **Alta desde un playbook:** `copiarDe` de un modelo copia además el borrador de la conversación; un tipo sin contenido es 409
  `playbook_sin_contenido` y no crea nada.
