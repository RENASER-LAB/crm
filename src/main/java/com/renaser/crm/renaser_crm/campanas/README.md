# campanas — P2 + P3

El HTML de cada landing por evento: se guarda, se revisa contra el CRM y se entrega listo para
registrar (`specs/001-campanas-landing-html/`).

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

## Qué NO hace

- **No sirve la landing.** No hay URL pública: el CRM entrega un archivo y el despliegue en un
  dominio es otra funcionalidad. Por eso el embudo empieza en «registros» y no en «visitas».
- **El agente no edita el HTML.** Propone hallazgos y el mapeo. Lo que se entrega lo aprueba una
  persona, y los descartes y las aprobaciones sin IA quedan en la auditoría (constitución VII).
- No ejecuta el HTML subido en el origen de la consola: la vista previa va en un iframe aislado.
- No escribe fuera de sus tablas. El registro de asistentes sigue siendo de `intake`.
- No inicia conversaciones: la ruta del bot solo contesta al mensaje que acaba de llegar.
