# Research: Flujos por campaña en el bot

Base revisada en `origin/main` eeb6331 (15/10/2026). Rutas abreviadas como en [tasks.md](tasks.md):
`J/` Java del CRM, `CS/` `conversation-service/src/renaser_conversacion/`, `UI/` `crm-ui/src/app/`.

## R0. Lo que ya existe y no se duplica

| Pieza | Qué hace hoy | Qué hace esta spec con ella |
|---|---|---|
| `CS/dominio/campanas.py` (`CODIGO`, `codigo_en`, `sin_codigo`, `registrar_atribucion`), tabla `atribucion_campana` (015) | Lee `(c:código)`, lo guarda y avisa al CRM (`atribucion.campana`) | **Se reutiliza** como entrada para elegir el flujo. No se cambia el formato del código |
| `J/conversationclient/AtribucionesConversacion.java`, `crm.conversacion_atribucion` (V31) | Resuelve código → campaña/variante, rechaza desconocidos | Sin cambios; la ficha sigue mostrando la entrada por campaña |
| `CS/dominio/menu.py`, `CS/dominio/captacion.py` | Menú de 3 botones y captación de redes, deterministas | **Quedan** para conversaciones sin flujo (FR-009). El motor de flujos va **antes** en la cadena de `CS/workers/turnos.py` y, si no hay recorrido activo, deja pasar |
| `CS/dominio/operaciones.py` (`HerramientasNegocio`, `PropuestaInteractiva`, `_inscribible`) | Inscripción comercial, QR, confirmación con el CRM | **Se reutiliza** como ejecutor de las acciones `INSCRIBIR` y `REENVIAR_QR`: el flujo no reimplementa la inscripción |
| `CS/agentes/coordinador.py` (`MotorFake`, `MotorPydantic`) | El modelo propone `Accion` + texto | Se agrega un modo **cerrado**: elegir una opción de una lista dada o `NINGUNA`. Sin texto |
| `CS/dominio/politica.py::rechazar` | Política común de envío: baja, revisión, toma humana, tope por hora, autorización, plantilla, ventana | Se agrega el **calendario de contacto** como un paso más de esta misma política (R3) |
| `CS/dominio/flujos.py`, tabla `flujo_respuesta` (016) | Respuestas de **WhatsApp Flows** (`nfm_reply`) | Nada que ver; para no confundir, el término de código de esta spec es **recorrido** (`recorrido_*`), no «flujo» |
| `J/conversationclient/PublicacionesConversacion.java` y `CS/dominio/publicaciones.py` | Feed `FAQ`/`EVENTO`/`CAMPANA` con fuente, revisión y vigencia | Se agrega el tipo **`RECORRIDO`** (R2) |
| `J/scheduling/application/ReglasSupresion.java`, `PolicyGate` (`tope_mensajes_dia` en `evento`, `MotivoDecision.TOPE_DIARIO`) | Reglas por envío programado y tope **por evento** | Se mantienen como primer filtro en el CRM; el tope **por persona** lo aplica el bot (R3) |
| `UI/features/eventos/flujo-mensajes.ts` | Diagrama de los mensajes **programados del evento** (registro, recordatorio, encuesta) | No se toca. En pantalla se llama «Mensajes automáticos»; lo nuevo se llama «Conversación del bot» para no confundir |
| `J/shared/ports/RecorridoBot.java`, `bot_recorrido` (V13/V17) | Pasos del bot antiguo de Spring (histórico) | No se reutiliza (es del bot retirado); la proyección nueva va en tabla propia (R5) |
| `/registros` y `/asistencias` de `J/api/IntegracionConversacionController.java` | El bot consulta inscripciones y asistencias por conversación/evento | **Fuente** de los estados canónicos confirmados (R4) |
| `J/pagos/PagoHotmartService.java` (spec 009) | `APROBADA` → asegura inscripción y emite entradas | El «pago confirmado» se lee de aquí vía `/registros` (R4) |
| `UI/features/campanas/lista-publicar.ts`, `campana-form.ts`, `campanas-evento.ts` (spec 011) | Lista de lo que falta y publicación de la campaña | Se agrega la sección «Conversación del bot» y su renglón en la lista (R6) |
| `conversation-service/evals/escenarios-whatsapp.json` (112, `contiene`/`no_contiene`), `tools/escenarios_whatsapp.py`, `evals/run.py` | Escenarios por cadenas, sin rúbrica | Se agrega rúbrica y una suite de flujos ≤ 50 (R7) |

## R1. Modelo del flujo: pasos con saltos por botón, no grafo libre

- **Decision**: un flujo es una lista ordenada de **pasos**; cada paso tiene un mensaje (texto aprobado con
  marcadores o plantilla de WhatsApp aprobada), un `estado_canonico` que representa y hasta 3 botones (o lista
  de hasta 10). Cada opción apunta a una **acción** de un catálogo cerrado: `IR_A_PASO(paso)`,
  `DATO_EVENTO(campo)`, `INSCRIBIR`, `ENLACE_PAGO`, `UNIRSE_GRUPO`, `REENVIAR_QR`, `DERIVAR`, `TERMINAR`.
  La definición es un JSON validado con esquema (`contracts/recorrido-definicion.schema.json`).
- **Rationale**: cubre gratuito y pagado; se edita en una lista vertical, entendible a los 40 años; se valida
  completo (alcanzabilidad, opciones con acción) antes de publicar. Los nodos del documento de arquitectura
  (Condición, Esperar, Experimento…) quedan fuera por pedido del dueño (sin editor tipo n8n).
- **Alternatives**: grafo libre de nodos (descartado: alcance y usabilidad); textos por paso sin catálogo de
  acciones (descartado: la IA terminaría decidiendo efectos).

## R2. Dónde vive el flujo y cómo llega al bot: CRM autor, bot ejecutor, feed con versión

- **Decision**: el **CRM** guarda el flujo y sus versiones (V38: `crm.recorrido_flujo`, `crm.recorrido_version`)
  porque la campaña y sus textos aprobados son su autoridad (principio V). Publicar crea una versión inmutable
  (`numero` creciente, `definicion` JSON, `aprobada_por`, `motivo`, `huella` SHA-256) y mueve el puntero
  `version_vigente_id`. «Volver a la anterior» solo mueve el puntero (nueva fila de auditoría, no copia).
  El feed de publicaciones gana el tipo `RECORRIDO` con `source_id = recorrido:<campana_id>`, `revision` =
  número de versión y `facts = {campana_id, codigo, tipo, version, huella, definicion}`; retirar = tombstone.
  El **bot** guarda **cada versión que recibe** en su tabla `recorrido_version` (019), inmutable por
  `(campana_id, version)`, y no la borra mientras haya recorridos abiertos que la usen (FR-016, FR-017).
- **Rationale**: reutiliza el canal ya probado (cursor, revisiones, retiradas, ≤ 60 s); el bot sigue sin CRM
  con lo que ya recibió; las conversaciones en curso conservan su versión aunque el feed avance.
- **Alternatives**: el bot consulta el flujo al CRM en cada turno (descartado: rompe principio VIII); flujo
  guardado en el bot y editado por la consola vía proxy (descartado: los textos aprobados y la campaña son del
  CRM).

## R3. Calendario de contacto: en la política de envío del bot

- **Decision**: el calendario vive en el **bot**, dentro de `CS/dominio/politica.py`, porque para el número
  migrado el bot es la autoridad de la política de envío y es el único despachador (principio V): es el único
  lugar que ve **todos** los envíos proactivos de una persona, de todas las campañas y eventos, vengan del CRM
  (`POST /v1/envios` con `origin` `AGENDA`/`INSCRIPCION`/`CAMPANA`) o del propio motor de recorridos
  (recordatorio de paso). Orden: baja → horario → tope transaccional (`TRAMITE`) → tope comercial
  (`CAMPANA`, entre todas) → reglas existentes. «Proactivo» = `origin` distinto de `RESPUESTA`/`MANUAL`.
  Prioridad: un envío comercial no puede consumir el cupo diario si hay un transaccional pendiente para esa
  persona y ese día (se reserva 1 cupo). Resultado: `RECHAZADO` con `reason` en
  `calendario_fuera_de_horario` | `calendario_tope_persona` | `calendario_tope_transaccional`, y el campo
  opcional nuevo `retry_after` (siguiente momento permitido). El **CRM reprograma** sus envíos (dueño de la
  agenda) y marca `SUPRIMIDO` con ese motivo cuando ya no tiene sentido; el bot reprograma sus propios
  recordatorios. Configuración por cuenta en la tabla del bot `calendario_contacto` (019), con valores por
  defecto; la consola la edita en Ajustes vía el proxy de la spec 011. Cada decisión queda en
  `calendario_decision` (019) para la ficha.
- **Rationale**: ponerlo en el CRM (junto a `ReglasSupresion`) no vería los envíos que origina el bot y
  duplicaría el despachador; ponerlo en el bot cumple «supresión y frecuencia coordinadas por persona» (doc.
  IX) con un único punto de decisión.
- **Alternatives**: tope por persona en `PolicyGate` del CRM (descartado: ciego a envíos del bot); servicio
  aparte de calendario (descartado: otra pieza que operar).

## R4. Estados canónicos: el bot los lleva, el CRM los confirma

- **Decision**: cada `recorrido` del bot tiene `estado_canonico`. Los estados «blandos» (interés, condiciones,
  checkout, siguiente paso, experiencia) los fija el **paso** alcanzado. Los «duros» solo se fijan con un
  hecho del CRM leído por el worker `CS/workers/recorridos.py` desde `/registros` y `/asistencias`
  (ya existentes): inscripción registrada → `INSCRIPCION`; confirmación de asistencia → `CONFIRMACION`;
  registro con `pago_confirmado=true` (campo **opcional nuevo** del registro, `true` solo si viene de una
  compra Hotmart `APROBADA`) → `PAGO_CONFIRMADO`; asistencia → `CHECKIN`. Un estado nunca retrocede salvo
  hecho explícito (`ANULADA` de Hotmart → vuelve a `CHECKOUT`). Al ver `CHECKIN` se cancelan los recordatorios
  del recorrido. «Grupo no es inscripción»: `UNIRSE_GRUPO` no cambia el estado duro.
- **Rationale**: respeta «la IA no afirma resultados no confirmados» (VII) y usa contratos existentes en vez de
  un canal nuevo de hechos personales.
- **Alternatives**: el CRM empuja hechos al bot (descartado por ahora: otra cola y otro contrato; el pull ya
  existe y basta con ≤ 60 s).

## R5. Ver el estado en la consola: proyección en el CRM

- **Decision**: cada cambio de recorrido (abre, avanza, cambia estado, cierra) sale del bot como sobre
  `recorrido.cambio` por la misma integración ordenada que hoy lleva `atribucion.campana`; el CRM lo recibe en
  `POST /api/integraciones/conversacion/v1/recorridos` (nuevo, idempotente) y lo proyecta en
  `crm.recorrido_persona` (V38). La ficha y el conteo por estado en la campaña leen esa proyección. Las
  decisiones del calendario se leen por el proxy de la bandeja (`GET /api/bandeja/calendario?contacto=`).
- **Rationale**: la proyección no es autoridad (principio V) y permite contar por campaña sin llamar al bot.

## R6. Edición en la consola: dentro de la campaña, sin pantalla nueva

- **Decision**: en `UI/features/campanas/campanas-evento.ts`, cada campaña gana la sección plegable
  «Conversación del bot» (componente nuevo `UI/features/campanas/conversacion-bot/conversacion-bot.ts` montado
  ahí, no ruta nueva). Estados: «Sin conversación propia (el bot responde como siempre)» → botones «Empezar con
  la plantilla de evento gratuito/de pago» (la sugerida según `acceso`) → lista vertical de pasos: tarjeta con
  el mensaje (textarea con contador de caracteres y botones «Insertar fecha/lugar/precio…»), los botones del
  paso (texto ≤ 20, «¿Qué hace?» con un desplegable de acciones en llano: «Pasa a: …», «Inscribe a la
  persona», «Envía el enlace de pago», …). Avisos en palabras junto al paso. «Ver como en WhatsApp» muestra la
  burbuja. En `lista-publicar.ts` un renglón «Conversación del bot: lista / falta …»; «Aprobar y publicar»
  publica también el flujo si hay borrador válido; en la sección, «Publicar cambios» y «Volver a la versión
  anterior» (confirmación en línea, R13 regla 13 de la spec 011). Ajustes: tarjeta «Calendario de contacto»
  en `UI/features/settings/`.
- **Rationale**: FR-012; reutiliza `lenguaje-llano.spec.ts` y los tokens de interacción de la 011.

## R7. Rúbrica de 10 criterios y costo

- **Decision**: `conversation-service/evals/rubrica.py` define los 10 criterios (0–2) y los 4 vetos. **Sin
  modelo**: vetos (precio/cupo/fecha distintos de los `facts` publicados; afirmar inscripción/pago sin hecho
  CRM; envío tras BAJA; teléfono/nombre de otra persona) y «estado CRM» (estado canónico esperado) y
  «permisos» (política). **Con modelo** (juez, DeepSeek, solo cuando se pide): intención, respuesta directa,
  memoria, voz, veracidad, encaje, siguiente paso, cuidado. Suite nueva `evals/escenarios-recorridos.json`
  (≈ 30 escenarios: cruce de campañas, sin código, retomar, pago sin cobro, grupo sin inscripción, calendario,
  BAJA en medio, versión en curso). `tools/escenarios_whatsapp.py` gana `--archivo`, `--rubrica` y `--max`
  (por defecto 50; más requiere `--confirmo-costo`). Los 112 existentes siguen como no-regresión con su
  verificación por cadenas.
- **Rationale**: el criterio de Ricardo de ≤ ~50 llamadas al modelo por corrida; lo crítico (vetos) no depende
  del juez.
- **Alternatives**: juez sobre los 112 + 30 (descartado: costo); solo cadenas (descartado: no mide calidad).

## R8. Elegir el flujo y no cruzar campañas

- **Decision** (en `CS/dominio/recorridos.py`, determinista):
  1. Mensaje con código válido de campaña con recorrido vigente → si hay recorrido abierto de **otra** campaña,
     se cierra (`CAMBIO_DE_CAMPANA`); si existe recorrido de **esa** campaña (abierto o cerrado), se reabre en
     su paso (o paso final); si no, se crea con la versión vigente. Índice único parcial: un solo recorrido
     abierto por conversación; único `(conversacion_id, campana_id)` → nunca duplica.
  2. Sin código y recorrido abierto → sigue ese.
  3. Sin código y sin recorrido abierto (decisión del dueño 15 oct, R8.3, opción B): candidatas = campañas con
     recorrido vigente, evento publicado y fechas futuras **con las que la persona tiene relación**: recorridos
     previos no terminados, enlace con código de los últimos 30 días (`atribucion_campana`) o inscripción vigente
     en el CRM por teléfono (identidad + `/registros`, timeout 2 s; el lead de landing no se expone: mejora).
     0 → comportamiento actual (menú); 1 → se OFRECE «¿Me escribes por el {evento}?» (`rec:<id>` / `menu:eventos`),
     nunca se abre sola; ≥ 2 → la IA en modo
     cerrado intenta elegir **una** por el texto (lista de `{campana_id, evento, ciudad, fecha}`); si devuelve
     `NINGUNA`, se envía «¿Sobre cuál evento?» (texto fijo aprobado) con botones `rec:<campana_id>` (≤ 3) o lista
     (≤ 10, ordenadas por fecha, + «Otro evento» → derivar).
  4. Botón `rec:<campana_id>` o `paso:<campana_id>:<version>:<paso>:<opcion>` → la referencia manda (botón
     viejo de otra campaña = cambio de campaña, regla 1).
  Los datos captados se guardan con `recorrido_id` (y por tanto `campana_id`); la inscripción va con el código
  de la campaña del recorrido (`AtribucionesConversacion.codigoPara` ya lo resuelve por evento).
- **Rationale**: cumple las decisiones del dueño sin adivinar; el id en el botón hace trazable cada clic.

## R9. Marcadores y veracidad de datos

- **Decision**: los textos usan marcadores `{{fecha}}`, `{{hora}}`, `{{lugar}}`, `{{como_llegar}}`,
  `{{precio}}`, `{{enlace_pago}}`, `{{grupo}}`, `{{quien_dirige}}` que el bot llena al enviar con los `facts`
  vigentes de `CAMPANA`/`EVENTO`; si falta un dato, ese paso no se envía y se deriva (nunca se envía «{{precio}}»
  ni se inventa). Al publicar, el CRM bloquea cifras, fechas o montos escritos a mano que no coinciden con la
  campaña (FR-013), y sugiere el marcador.
- **Rationale**: el texto aprobado no envejece si cambia la fecha; cumple «ninguna landing ni mensaje inventa
  condiciones».

## R10. Plantillas por tipo de recorrido

- **Decision**: dos plantillas como recursos del CRM: `src/main/resources/recorridos/gratuito.json` (Bienvenida
  [interés] → Detalles [interés] → Inscribirme [→ INSCRIBIR, inscripción] → Listo/confirmar [confirmación] →
  Día del evento [check-in] → Gracias y siguiente paso [siguiente paso]) y `pagado.json` (Bienvenida [interés]
  → Condiciones con `{{precio}}` [condiciones] → Pagar [ENLACE_PAGO, checkout] → Pago recibido [pago
  confirmado, solo se alcanza por hecho CRM] → Preparación [preparación] → Día del evento [check-in]). Textos
  de ejemplo en español llano, revisados por el dueño antes de la primera publicación real.
