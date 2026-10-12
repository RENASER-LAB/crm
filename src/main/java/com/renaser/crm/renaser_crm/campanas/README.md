# campanas — P2 + P3

El HTML de cada landing por evento: se guarda, se revisa contra el CRM y se entrega listo para
registrar (`specs/001-campanas-landing-html/`). Desde la spec 003, también el flyer de cada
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
La ruta del bot por campaña se comparte con P1: `campanas` resuelve de dónde viene la persona y
`agentclient` decide qué contestar.

## Paquetes

| Paquete | Qué hay |
|---|---|
| `dominio/` | Entidades y repos: `Campana`, `Variante`, `Version`, `Revision`, `Hallazgo`, `Atribucion`, `CodigoPublico` |
| `aplicacion/` | Casos de uso: `GestionCampanas`, `GestionVariantes`, `Aprobacion`, `AtribucionCampanas`, `OrigenDelContactoDb`, `EmbudoCampanas`, `RutaDeCampana`. `EventosDeCampanas` es lo único que lee de `attendee` (evento y días) |
| `revision/` | `LectorLanding` (jsoup: texto visible, formulario, opciones del selector), los detectores, `RevisorIa` y `RevisorLanding` |
| `montaje/` | `MontadorLanding` (HTML de diseño → HTML final, con reemplazos de texto y sin reserializar) y `GuionRegistro` (lee `static/landing/registro.{js,css}`) |
| `infraestructura/` | Almacén del HTML (S3 o disco), revisor con IA (HTTP o falso) y los puertos nulos |
| `web/` | `CampanasAdminController` y `VariantesAdminController` bajo `/api/admin` (solo con `renaser.gestion-eventos=true`); `ManejadorCampanas` traduce los errores |

## Puertos

**Expone** (en `shared/ports`, para que nadie dependa de `campanas`):

| Puerto | Lo consume | Qué hace |
|---|---|---|
| `AtribucionSink` | `intake` (landing: `origen.campana`) y la inscripción por chat | Vincula un registro con campaña, variante, versión y UTM. Un código desconocido no hace nada y nunca lanza: un registro no se pierde por la atribución |
| `OrigenDelContacto` | `agentclient` (`EntradaPorCampana`, `MenuDelBot`) | De dónde viene quien escribe: `(c:código)` del mensaje → atribución → registro en un evento próximo → interesado → recorrido de 24 h. Corta en la primera que encuentra |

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
| `bot` | `RENASER_CAMPANAS_BOT` | `false` | Ruta del bot por campaña, enlaces `(c:…)` y búsqueda de origen. Apagado, el bot se comporta exactamente como en `main` |
| `revision-async` | — | `true` | La revisión corre en su propio hilo y la consola sondea. En los tests es `false` para leer el resultado sin esperar |

Otros: `max-bytes` (5 MB), `revision-timeout-ms` (50 s; el agente corta a los 45 s),
`consentimiento.{version,texto}` y `prefijo-pais` (`+51`). Pasar de fake a real se hace siempre
por configuración, nunca en el código.

## Flyer

La pieza de Instagram de cada campaña (`specs/003-flyers-de-campana/`). La IA escribe el texto y
el CRM pone las fechas, horas y sedes de los días de la campaña. La consola compone el flyer en
SVG y lo baja como PNG. Vive en `flyer/` (`dominio/`, `aplicacion/` e `infraestructura/`) y sus
rutas en `web/FlyerAdminController`, bajo `/api/admin/campanas/{id}/flyer` (`contracts/flyers-api.yaml`
en la spec, fusionado en `contracts/openapi-crm.yaml`). Tablas: V21, V22 y V23.

```
Campaña → Flyer (uno) → Versión (v1, v2…; IA, a mano o del chat) → vista previa y PNG en la consola
                      → hallazgos, foto o fondo, días anunciados, ponente, rol, cupos y modalidad
                      → conversación del chat con el agente
```

- **Versión.** Inmutable: su ángulo («El espejo», «Lo que recupera», «El caso»), su diseño, su
  contenido, su dirección de foto, su origen y su costo. Una sola está en uso. La primera entra en
  uso sola si no tiene hallazgos, y una corrección (a mano o del chat) de la que está en uso la
  reemplaza si sale sin hallazgos.
- **Generar** (`GeneracionFlyer`, `POST /generaciones`) crea **cuatro versiones a la vez**, cada una
  con su ángulo y su diseño: espejo en editorial, recupera en dorado, caso en claro y otra de espejo
  en retrato. Es idempotente por `idPeticion` (cada pieza deriva el suyo) y repetirlo solo pide las
  que faltaron. Mientras una generación está en curso, otra petición da 409.
- **Diseños** (FR-038). El editorial es la maqueta de UHGO; el dorado, el claro y el retrato salen
  de los tres ejemplos del dueño. Se dibujan solo en la consola
  (`crm-ui/src/app/features/campanas/flyer/plantilla.ts` y `diseno-*.ts`). El servidor guarda el
  diseño de cada versión y los datos que pintan: el programa (`evento.nombre`), el rol, los cupos y
  la modalidad.
- **Revisión** (`RevisionFlyer`). Determinista: fechas con el día de la semana, el mes o el año
  equivocados, o fuera de los días anunciados; horas y sedes distintas; y contactos en la imagen.
  Cada hallazgo bloquea la descarga hasta corregir o descartarlo con motivo. Las cifras sin respaldo
  las frena antes el agente, con sus guardas. `RevisionDeNuevo` vuelve a revisar al cambiar los días y al descargar,
  porque los días cambian sin tocar el flyer.
- **Chat** (`ChatFlyer`, `GET` y `POST /chat`). La persona pide un cambio de texto sobre la versión
  que ve. El agente responde con un **cambio** (versión nueva, con el ángulo y el diseño de la base
  y las mismas comprobaciones), una **respuesta** o un **«no se puede»** (fechas, sedes, contactos,
  el diseño o la foto). La conversación queda guardada. Sin agente, 503 y no se guarda ningún mensaje.
- **Costo** (`CostoIa`). Cada llamada que llegó a la IA queda en `uso_ia`, también la que no dio
  texto, con el precio de `precios` según la hora (pico o valle). Un costo que no se conoce queda
  en nulo, nunca en 0.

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
- No inicia conversaciones: la ruta del bot solo contesta al mensaje que acaba de llegar.
- **El flyer no se publica.** Se descarga como PNG y se sube a mano a Instagram. El servidor no
  compone la imagen: lo hace la consola, para que el PNG sea idéntico a la vista previa.
- **La IA no escribe los datos.** Las fechas, horas y sedes salen de los días de la campaña, y el
  rol, los cupos y la modalidad los escribe el equipo. El chat cambia solo el texto: el diseño, la
  foto y los datos se cambian en la pantalla.
