# Tareas: G1 a G9 · grupos, clases y testimonios (spec 044)

Un commit por pieza terminada (por qué, qué cambia y cómo se probó), **sin atribución** (nada de Co-Authored-By ni «Generated with»), en español
de Perú, con el ID del requisito en el título. **Método (skill `ub-mode`, plan §1.9): cada tarea empieza por su prueba que falla**, se ve fallar
por la razón esperada, y solo entonces se escribe el cambio mínimo; después se limpia (causa raíz, sin duplicar, funciones puras, validar donde
entra, idempotencia). Se abre PR; fusiona Ricardo. Nada se prueba en el número real ni con la clave de pago ni con transcripción real. Lo
pesado con `~/.config/renaser-e2e/herramientas/pesado.sh`, de uno en uno; hasta 4 agentes de código en paralelo, uno por carril. Nada de landing
ni postulantes. Puertos 5433/5434/8080/4200 prohibidos. Todo **apagado por defecto**. **G10 a G14 no se tocan.**

Carriles **Bot**, **CRM**, **Consola** y **Agent-service**: **no comparten archivos** y van a la vez tras T00. Después, E2E y Playwright.
Lo que depende de Kelin o Ricardo (`spec.md`, «Preguntas para aclarar») es dato o configuración; nada se decide por ellos. Las tareas marcadas
**[Q-G…]** cambian de forma según la respuesta; se implementa la recomendada y se anota.

## T00 · Contrato y esqueleto (bloquea a los carriles, un solo commit)

- [ ] **T00** **Prueba que falla primero:** la validación de OpenAPI de `scripts/verificar.sh` y una prueba de contrato
  (`conversation-service/tests/contract`) piden las rutas y esquemas nuevos y un test pide `041` y `V75` y no los encuentra. Luego: rutas, esquemas
  y campos opcionales del plan §4, migraciones `041_grupos_clases.sql` y `V75__grupos_clases_testimonios.sql` (plan §3), `contracts/mensajes-automaticos.json`
  (vacío con su esquema), esqueletos con `package-info.java` de `crm/leccion` y `crm/testimonios`.
  **Archivos:** `contracts/openapi-conversation.yaml`, `openapi-crm.yaml`, `openapi-chatbot-integration.yaml`, `openapi-agent.yaml`,
  `conversation-service/migrations/041_grupos_clases.sql`, `src/main/resources/db/migration/V75__grupos_clases_testimonios.sql`.
  **Prueba verde:** los OpenAPI validan (descripciones con coma o dos puntos entre comillas); las migraciones aplican sobre 040/V74 en Postgres y H2 y son
  solo aditivas; una campaña sin nada de esto y una solicitud de envío sin `purpose` siguen válidas; confirmar con
  `git fetch -q origin && git ls-tree --name-only origin/main conversation-service/migrations/ src/main/resources/db/migration/` que 041 y V75 siguen libres.

## Carril Bot (Python) — `conversation-service/src/renaser_conversacion/`

- [ ] **B-01 (G3, FR-13, FR-14) Regla de conectores.** **Prueba que falla:** `tests/arquitectura/test_sin_conectores_no_oficiales.py` recorre
  `pyproject.toml`, el código y `deploy/*.yaml` y falla ante cualquier nombre de la lista (`baileys`, `whatsapp-web.js`, `evolution`, `venom`, `wppconnect`,
  `pywhatkit` y similares) o un `via` fuera de `("meta","ycloud")`; una prueba con un `pyproject` de ensayo con el paquete la hace fallar. **Archivos:**
  `dominio/conectores.py`, el test. Independiente.
- [ ] **B-02 (G9, FR-36 a FR-38) Variantes comunes.** **Prueba que falla:** `tests/unit/test_variantes.py`, **de propiedad**: la misma semilla da siempre
  el mismo texto; 3 000 semillas reparten entre 30 % y 37 % por cada una de 3 variantes; los hechos (marcadores) son iguales en todas; vectores fijos
  que el CRM repite (paridad). **Archivo:** `dominio/variantes.py` (envuelve `elegir_variante`, `experimento.py:14`). Independiente.
- [ ] **B-03 (G9) Textos fijos con variantes.** **Prueba que falla:** `tests/unit/test_textos_con_variantes.py`: el enlace del grupo
  (`dominio/grupos.py`), el pedido de ciudad y el agradecimiento de «Publicado» tienen 2 o 3 redacciones; una persona recibe siempre la misma; dos
  personas distintas, redacciones distintas; los hechos intactos; los tests existentes de `grupos` siguen verdes. **Archivos:** `dominio/grupos.py`
  (solo las constantes de texto y su elección), `dominio/variantes.py`. Después de B-02.
- [ ] **B-04 (D-05) Propósito del envío.** **Prueba que falla:** `tests/integration/test_proposito_envio.py`: un envío con `purpose` lo guarda; sin
  `purpose` queda nulo y todo igual; `pedido_abierto` devuelve el último envío con propósito sin respuesta posterior y nada si la persona ya contestó.
  **Archivos:** `dominio/proposito.py`, `workers/cola.py` y `dominio/seguimiento_recorrido.py` (solo escriben la columna), `dominio/contratos.py`
  (`purpose`, `purpose_ref` opcionales). Después de T00.
- [ ] **B-05 (G2, FR-09, FR-10) Plan de niveles.** **Prueba que falla:** `tests/unit/test_publicador_asistido.py` con reloj sintético: nivel 1 al vencer, 2 a
  +30, 3 a +60; el 2 llega a la administradora y al segundo administrador; el 3 solo al `JEFE`; sin `JEFE` → `OMITIDA(sin_jefe)`; baja → `OMITIDA(baja)`; silencio;
  ya marcada → ningún nivel; minutos editables (1 a 120). **Archivo:** `dominio/publicador_asistido.py` (importa de `escalamiento.py`, **no lo modifica**). **[Q-G3]**
  Independiente.
- [ ] **B-06 (G2, FR-07, FR-11, FR-12) Worker del publicador.** **Prueba que falla:** `tests/integration/test_publicador.py` con CRM falso, reloj y canal falso:
  modo `apagado` no llama al CRM ni escribe; una publicación vencida se entrega **una vez** aunque corran dos workers; con ventana abierta sale el mensaje listo y
  «Publicado»; con ventana cerrada, la plantilla y, tras `gpub:ver`, el mensaje; el nivel 1 con más de 3 h de atraso → `FALLIDA(atraso)`; el estado se informa al
  CRM sin perderse si el CRM se cae. **Archivos:** `workers/publicador.py`, `infraestructura/crm_grupos.py`, `workers/main.py` (una línea), `settings.py`
  (`CONVERSATION_PUBLICADOR_MODO`). Después de B-04 y B-05.
- [ ] **B-07 (G2, FR-08) Botón «Publicado».** **Prueba que falla:** `tests/unit/test_boton_publicado.py` y `tests/integration/test_publicado_turnos.py`: `gpub:ok:<id>`,
  «publicado» y «listo» (como respuesta a ese aviso) marcan una vez; dos veces no duplica; un mensaje común del equipo **no** abre pase ni lo toma el bot (FR-15 de la
  042); un `gpub:` de otra persona no marca. **Archivos:** `dominio/boton_publicado.py`, gancho en `api/webhook.py` (cerca de `:81`). Después de B-06.
- [ ] **B-08 (G6, FR-25) Audio cuando la transcripción está apagada.** **Prueba que falla:** `tests/unit/test_medios_resumen.py`: con pedido de resumen abierto y
  `stt_mode=disabled`, el audio recibe «por ahora cuéntamelo por escrito», **no** se deriva y el pedido sigue abierto; sin pedido, el comportamiento de hoy
  (`AUDIO_NO_PROCESABLE`) no cambia; con `fake`, el texto sustituye al audio. **Archivo:** `infraestructura/medios.py` (solo `propuesta_por_medios`, `:360`). Después de B-04.
- [ ] **B-09 (G7, FR-29) Reconocer el permiso.** **Prueba que falla:** `tests/unit/test_permiso_testimonio.py`, **de propiedad y de tabla**: «sí, con mi nombre» y sus
  variantes → `CON_NOMBRE`; «anónimo», «sin nombre» → `ANONIMO`; «no», «mejor no» → `SIN_PERMISO`; «sí» a secas, «ok» o texto largo ambiguo → `DUDOSO`; el botón gana al
  texto; mayúsculas y tildes no importan. **Archivo:** `dominio/permiso_testimonio.py`. **[Q-G8]** Independiente.
- [ ] **B-10 (G6, D-07) Cita verificada.** **Prueba que falla:** `tests/unit/test_cita_verificada.py`, **de propiedad**: toda cita entre « » que sea subcadena
  normalizada del resumen pasa; cualquier palabra que no esté, falla; más de 15 palabras falla; sin « » pasa. **Archivo:** `dominio/cita_verificada.py`. Independiente.
- [ ] **B-11 (G6, G7, D-06) Máquina del testimonio.** **Prueba que falla:** `tests/unit/test_testimonio.py`: `RESUMEN_PEDIDO` → texto o audio → `RESUMEN_RECIBIDO` →
  (propone el agente) `PERMISO_PEDIDO` → `CON_NOMBRE`/`ANONIMO` → `VIDEO_PEDIDO` con las 3 preguntas, o `SIN_PERMISO` y nada más; `DUDOSO` repregunta con botones; `REVOCADO`
  desde cualquier estado; sin `pedir` de la marca o sin resumen no se pide permiso; el agente **no** puede otorgar el permiso. **Archivo:** `dominio/testimonio.py`.
  Después de B-09 y B-10.
- [ ] **B-12 (G6, G7) Gancho en el turno y entrega al CRM.** **Prueba que falla:** `tests/integration/test_testimonio_turnos.py` con CRM falso: audio de resumen
  (transcriptor falso) → resumen guardado y respuesta del agente falso con cita verificada; cita inventada → respuesta fija; modelo apagado → respuesta fija; «sí, con mi
  nombre» → evidencia (texto, hora, versión) y las 3 preguntas; la entrega al CRM se reintenta sin duplicar; el texto de la conversación **no** lleva teléfono ni dato
  delicado al modelo. **Archivos:** `infraestructura/testimonios.py`, `workers/testimonios.py` (`EntregaCRM`, `workers/atribuciones.py:34`), `dominio/agente_contexto.py`
  (solo el hecho `pedido`), `dominio/agente_herramientas.py` (`proponer_testimonio`), `dominio/agente_salida.py` (lista cerrada), `workers/main.py`, `settings.py`
  (`CONVERSATION_TESTIMONIOS_MODO`). Después de B-11, B-08 y B-04. **[Q-G6, Q-G8]**
- [ ] **B-13 (G8, FR-33) Video del testimonio.** **Prueba que falla:** `tests/integration/test_video_testimonio.py` con canal de medios falso: con pedido de video abierto el
  bot descarga por `media_id` un `video/mp4` de hasta 16 MB y lo sube al CRM; no deja copia local; 16 MB + 1 se rechaza con mensaje claro; sin pedido abierto, el video
  se reconoce y deriva **como hoy**. **Archivos:** `infraestructura/medios.py` (ampliar, mismo descargador), `workers/testimonios.py`. Después de B-12. **[Q-G7]**
- [ ] **B-14 (G4, FR-15 a FR-17) Puerto de grupos oficiales.** **Prueba que falla:** `tests/unit/test_grupos_oficiales.py`: `GruposFalso` crea un grupo de 3 e invita
  solo a quien consintió; 9 se rechaza; un mensaje interactivo a un grupo se rechaza; un número sin la marca `oficial` se rechaza; modo `apagado` no hace nada;
  `real` lanza `NoImplementado`. **Archivo:** `dominio/grupos_oficiales.py`, `settings.py` (`CONVERSATION_GRUPOS_API`). **[Q-G1]** Independiente.
- [ ] **B-15 (G5, FR-21) Avisar que la persona respondió.** **Prueba que falla:** `tests/integration/test_leccion_pendiente_aviso.py`: un mensaje entrante de una
  persona (o `leccion:ver`) llama **una vez** a `POST …/lecciones/pendientes/entregar`; un fallo del CRM no frena el turno y se reintenta. **Archivos:** `infraestructura/crm.py`
  (una llamada), `workers/testimonios.py` o el gancho común (una línea). Después de T00.
- [ ] **B-16 Cierre del carril.** Compuertas de calidad, `scripts/verificar.sh --rapido`, cobertura de lo nuevo, código muerto fuera. Después de B-01 a B-15.

## Carril CRM (Java) — `src/main/java/com/renaser/crm/renaser_crm/`

- [ ] **C-01 (G9, D-08) `Variantes` del CRM.** **Prueba que falla:** `shared/VariantesTest` con los **mismos vectores fijos** que `test_variantes.py` (paridad con el bot) y una de
  reparto 30–37 % con 3 000 semillas. **Archivo:** `shared/Variantes.java`. Independiente.
- [ ] **C-02 (G1, FR-01) Publicación y estados.** **Prueba que falla:** `grupos/dominio/EstadoDePublicacionTest` (tabla de transiciones válidas e inválidas) y
  `PublicacionDeGrupoTest` (≤ 1 024, 1 a 3 redacciones, `IMAGEN`/`AUDIO` exigen pieza, el audio no lleva pie, un grupo de otra marca se rechaza). **Archivos:**
  `grupos/dominio/*`. Después de T00.
- [ ] **C-03 (G1, FR-02, FR-04) Gestión del calendario y administradoras.** **Prueba que falla:** `grupos/aplicacion/GestionPublicacionesIT`: crear 3, listar por rango y
  grupo, editar con revisión (409 `revision_obsoleta`), `Idempotency-Key`, no se edita una `ENTREGADA`, cancelar; sin administradora → `SIN_ADMIN`; teléfono normalizado y
  único por grupo y puesto. **Archivos:** `grupos/aplicacion/GestionPublicaciones.java`, `AdministradoresDeGrupo.java`, `grupos/infraestructura/GruposJdbc.java`,
  `grupos/web/PublicacionesAdminController.java`, `ManejadorGrupos.java` (ya existe: se amplía con los mismos códigos). Después de C-02.
- [ ] **C-04 (G2, FR-12) Lo vencido y el estado que informa el bot.** **Prueba que falla:** `conversationclient/web/IntegracionGruposControllerIT`: `vencidas` devuelve
  solo las `PROGRAMADA` y `ENTREGADA` con administradora, redacción elegida estable, enlace firmado y minutos de la marca; sin credencial de servicio 401; `estados` es
  idempotente por `(id, estado)` y respeta las transiciones (`PUBLICADA` no vuelve a `ENTREGADA`); apagado el interruptor de la campaña, no devuelve nada. **Archivos:**
  `grupos/aplicacion/PublicacionesVencidas.java`, `RegistrarEstadoDePublicacion.java`, `conversationclient/web/IntegracionGruposController.java` (+ errores en
  `IntegracionConversacionErrores.java`). Después de C-03, C-01.
- [ ] **C-05 (G1, FR-05) Calendario del playbook.** **Prueba que falla:** `grupos/aplicacion/CopiarCalendarioDePlaybookIT`: crear una campaña desde un playbook trae sus
  publicaciones con fechas reales a partir de la fecha del evento (offsets), **no programa nada** con el interruptor apagado, y editar la copia no cambia el modelo.
  **Archivos:** `grupos/aplicacion/CopiarCalendarioDePlaybook.java` y una línea en `campanas/aplicacion/AltaCampana.java`. Después de C-03. **[Q-G12]**
- [ ] **C-06 (G5, D-02) Caracterizar y extraer el paso con respaldo.** **Prueba que falla (de caracterización):** `scheduling/application/EnvioBienvenidaCaracterizacionTest`
  fija lo que hoy hace `EnvioBienvenida` (libre con ventana abierta; plantilla de respaldo con la cerrada; sin plantilla → `SUPRIMIDO(VENTANA_CERRADA_SIN_PLANTILLA)`; reintento
  acotado; calendario). Verde **antes y después** de extraer `EnvioDePasoConRespaldo`. **Archivos:** `scheduling/application/EnvioDePasoConRespaldo.java` (nuevo),
  `EnvioBienvenida.java` (delega). Independiente.
- [ ] **C-07 (G5, FR-18) Lección y su validador.** **Prueba que falla:** `leccion/dominio/ValidadorDeLeccionTest`: sin pregunta no vale; la pregunta termina en «?» y ≤ 200;
  orden 1 a 30 único por campaña; la pieza admite audio, video, PDF o imagen; la plantilla de respaldo es opcional; 1 a 3 redacciones. **Archivos:** `leccion/dominio/*`.
  Después de T00.
- [ ] **C-08 (G5, FR-19 a FR-23) Programar y enviar lecciones.** **Prueba que falla:** `scheduling/application/AgendaLeccionesIT` y `EnvioLeccionIT` con reloj y canal falsos:
  confirmar la inscripción programa **una fila por lección** una sola vez (aunque llegue el aviso dos veces); con `lecciones_activas=false` no programa nada; una lección
  vencida al inscribirse sale **en orden, una por vez**; ventana abierta → mensaje libre (pieza + texto con la pregunta); ventana cerrada → plantilla de respaldo; sin respaldo →
  `SUPRIMIDO`; editar una lección ya programada cambia lo que sale; baja y tope del calendario se respetan; evento **gratuito y de pago**. **Archivos:**
  `scheduling/application/AgendaLecciones.java`, `EnvioLeccion.java`, una rama por prefijo en `EnvioEjecutor.java:167`, `leccion/aplicacion/GestionLecciones.java`,
  `leccion/infraestructura/LeccionesJdbc.java`, `leccion/web/LeccionesController.java`. Después de C-06, C-07, C-01. **[Q-G4]**
- [ ] **C-09 (G5, FR-21) Lección de audio con la ventana cerrada.** **Prueba que falla:** `leccion/aplicacion/EntregarLeccionesPendientesIT`: ventana cerrada → plantilla `leccion_aviso`
  y fila en `leccion_pendiente`; `POST …/lecciones/pendientes/entregar` entrega el audio como mensaje libre **una sola vez**; llamarlo dos veces no duplica; sin pendientes responde 204.
  **Archivos:** `leccion/aplicacion/EntregarLeccionesPendientes.java`, `conversationclient/web/IntegracionLeccionesController.java`. Después de C-08. **[Q-G5]**
- [ ] **C-10 (G6, FR-24) Pedido de resumen.** **Prueba que falla:** `scheduling/application/PedidoDeResumenIT`: una lección `PEDIDO_RESUMEN` sale con `purpose=PEDIDO_RESUMEN`; el pedido
  automático al terminar el último día sale 3 h después de la hora de fin dentro del horario de contacto (reloj controlado) y **una sola vez** por persona; el evento que ya
  terminó antes de inscribirse no genera nada. **Archivos:** `scheduling/application/AgendaLecciones.java` (`alTerminarElEvento`), `EnvioLeccion.java` (`purpose`). Después de C-08.
  **[Q-G11]**
- [ ] **C-11 (G7, G8) Banco: registrar, otorgar y revocar.** **Prueba que falla:** `testimonios/aplicacion/GestionTestimoniosIT`: la entrega `RESUMEN` crea el testimonio; `PERMISO`
  guarda la evidencia y deja `CON_PERMISO`; el `ANONIMO` no guarda nombre (el CHECK lo impide); `REVOCACION` lo deja `REVOCADO` y fija el borrado del archivo a 7 días; repetir
  la misma entrega no duplica. **Archivos:** `testimonios/dominio/Testimonio.java`, `testimonios/aplicacion/GestionTestimonios.java`, `testimonios/infraestructura/TestimoniosJdbc.java`,
  `conversationclient/web/IntegracionTestimoniosController.java`. Después de T00. **[Q-G9]**
- [ ] **C-12 (G8, FR-33, FR-35) Archivo y consulta del banco.** **Prueba que falla:** `testimonios/aplicacion/ConsultarBancoIT`: la subida acepta `video/mp4` y `video/3gpp` hasta 16 MB y rechaza 16 MB + 1 y
  otros tipos; el banco **por defecto** lista solo con permiso; el filtro por la marca RENASER no mezcla otras marcas; el filtro «sin permiso» exige administrar la marca; nada de teléfono en
  la respuesta; el enlace del archivo vence a los 15 min y alterado da 404; revocado no se lista. **Archivos:** `testimonios/aplicacion/ConsultarBanco.java`,
  `testimonios/web/TestimoniosController.java`, uso de `EnlacesFirmados`. Después de C-11. **[Q-G7]**
- [ ] **C-13 (G8) Borrado tras revocar.** **Prueba que falla:** `testimonios/aplicacion/TareaDeTestimoniosIT` con reloj: el archivo de un testimonio revocado se borra al cumplirse
  `borrar_archivo_antes_de`, una sola vez aunque corran dos instancias (ShedLock); los no revocados no se tocan. **Archivo:** `testimonios/aplicacion/TareaDeTestimonios.java`
  (patrón de `cupos/TareaDeCupos.java`). Después de C-11.
- [ ] **C-14 (G9, FR-37) Bienvenida con variantes.** **Prueba que falla:** `campanas/bienvenida/BienvenidaVariantesIT`: un paso con 3 redacciones envía una por persona, estable y repartida;
  un paso con una sola redacción envía **igual que hoy** (compatibilidad); la caracterización de C-06 sigue verde. **Archivos:** `campanas/bienvenida/PasoBienvenida.java`
  (campo opcional), `GestionBienvenidas.java`, `shared/ports/BienvenidaDe.java`. Después de C-01 y C-06.
- [ ] **C-15 (G9, FR-36) Inventario de mensajes automáticos.** **Prueba que falla:** `contracts/MensajesAutomaticosTest` carga `contracts/mensajes-automaticos.json` y falla si el código declara un
  mensaje automático (bienvenida, lección, publicación, textos fijos del bot, plantillas) que no figura, o si uno de texto libre no tiene variantes ni la marca `variantes_no_aplica`.
  **Archivos:** el JSON y el test (un lado Python en `conversation-service/tests/contract`). Después de C-14 y B-03.
- [ ] **C-16 (G3, FR-14) Regla de conectores en Java.** **Prueba que falla:** `arquitectura/SinConectoresNoOficialesTest` lee `pom.xml` y el código y falla con la lista de
  nombres prohibidos y con un `via` fuera de `meta`/`ycloud`; una prueba con un `pom` de ensayo la hace fallar. **Archivo:** el test. Independiente.
- [ ] **C-17 (D-10) Interruptores y publicación a la marca.** **Prueba que falla:** `marcas/.../InterruptoresIT`: nacen apagados (`publicador_asistido`, `lecciones_activas`,
  `pedir_testimonios`); cambiarlos exige revisión e idempotencia y quien administra; `facts.testimonios` viaja en la publicación de la marca **sin teléfonos**; los minutos 30 y 60 se
  editan y 60 > 30. **Archivos:** `marcas/aplicacion/*` (una operación más), `conversationclient/FactsDeMarca.java` (un hecho más), controladores de consola. Después de C-03.
- [ ] **C-18 Cierre del carril.** `./mvnw -B -ntp verify` con `pesado.sh`, OpenAPI al día, suites de bienvenida y recordatorios intactas, código muerto fuera. Después de C-01 a C-17.

## Carril Consola (Angular) — `crm-ui/src/app/`

- [ ] **U-01 (G1, FR-02, FR-03) Calendario de grupos.** **Prueba que falla:** `features/grupos/calendario-grupos.spec.ts`: dibuja la semana con 3 publicaciones, estado por publicación,
  crear/editar/mover/cancelar con revisión, aviso «el grupo no tiene administradora», interruptor del publicador, sin teléfono en el DOM; texto en llano. **Archivos:**
  `features/grupos/calendario-grupos.ts`, `core/grupos/publicaciones-api.ts` (+ spec), una línea en `features/campanas/campanas-evento.ts`. Después de T00.
- [ ] **U-02 (G1, G2, FR-04) Administradoras.** **Prueba que falla:** `features/grupos/administradoras-grupo.spec.ts`: cargar la administradora y el segundo administrador, teléfono validado,
  desactivar. **Archivos:** `features/grupos/administradoras-grupo.ts`, una línea en `features/settings/grupos-whatsapp.ts`. Después de U-01.
- [ ] **U-03 (G5, FR-18) Lecciones.** **Prueba que falla:** `features/lecciones/lecciones-campana.spec.ts`: crear 2 lecciones; **sin pregunta no se guarda** y el mensaje dice por qué; elegir pieza
  de la biblioteca (audio, video, PDF, imagen); elegir plantilla de respaldo; vista previa; interruptor; reutiliza las piezas de `bienvenida-editor.ts` (sin copiarlas).
  **Archivos:** `features/lecciones/lecciones-campana.ts`, `core/lecciones/lecciones-api.ts` (+ specs). Después de T00.
- [ ] **U-04 (G8, FR-35) Banco de testimonios.** **Prueba que falla:** `features/testimonios/banco-testimonios.spec.ts`: con filtro de marca RENASER lista solo los que tienen permiso; la
  tarjeta anónima no muestra nombre; sin teléfono; editar transcripción; revocar los oculta; el filtro «sin permiso» solo aparece a quien administra la marca. **Archivos:**
  `features/testimonios/banco-testimonios.ts`, `core/testimonios/testimonios-api.ts`, `app.routes.ts` (una ruta `testimonios`), `core/navegacion/navegacion.ts` (una entrada y su spec).
  Después de T00.
- [ ] **U-05 (D-10) Interruptores de la marca.** **Prueba que falla:** `features/marcas/testimonios-marca.spec.ts`: interruptor `pedir_testimonios` y minutos 30/60, con validación
  (el segundo mayor que el primero). **Archivos:** `features/marcas/testimonios-marca.ts`, una línea en `marca-detalle.ts`. Después de T00.
- [ ] **U-06 Cierre del carril.** `npm run lint`, pruebas y build de producción de `crm-ui`; el cliente generado al día (`core/api`). Después de U-01 a U-05.

## Carril Agent-service (Python) — `agent-service/src/event_agent/` (solo G6 y G7)

- [ ] **A-01 (G6, D-07) Modo `resumen_clase` con cita.** **Prueba que falla:** `agent-service/tests/test_conversacion_resumen.py` con el modelo falso: con `modo="resumen_clase"` la
  respuesta lleva una cita entre « » que es subcadena del resumen; una cita inventada devuelve `disponible=false` con motivo `guarda:cita`; sin `modo`, **la salida es idéntica a la de la
  041** (compatibilidad). **Archivos:** `agents/conversacion/{schemas,prompts,guards}.py`. Después de T00.
- [ ] **A-02 (G7, FR-28) Herramienta `proponer_testimonio`.** **Prueba que falla:** `agent-service/tests/test_proponer_testimonio.py`: la herramienta está en la lista cerrada; el modelo
  falso la propone solo cuando el resumen muestra un cambio; nunca trae permiso ni nombre; datos delicados fuera del contexto. **Archivos:** `agents/conversacion/{schemas,prompts}.py`.
  Después de A-01.
- [ ] **A-03 Cierre del carril.** Evals con el juez falso sin diferencias para la 041 y para la 043; `ruff` y pruebas del servicio. Después de A-01 y A-02.

## Integración

- [ ] **I-01 Revisión cruzada de contratos.** Un verificador independiente compara los OpenAPI con los DTO de los cuatro carriles (nombres, opcionales, códigos de error) y corre
  `scripts/verificar.sh --rapido`. Después de B-16, C-18, U-06 y A-03.
- [ ] **I-02 Plantillas.** Crear los 6 JSON de `meta/plantillas/` (plan §6) con `crear-entrada-evento.sh` como modelo, validarlos con el README de la carpeta y sumar las filas a
  `contracts/templates.md`. **No se envían a Meta** sin Ricardo. Independiente (después de T00).

## E2E

- [ ] **E-01 Escenario `grupos-clases`.** **Prueba que falla primero:** el escenario se escribe y falla (nada existe en el despacho). Luego se implementa `probar_grupos_clases` en
  `conversation-service/tools/probar_integracion_crm.py` (plan §8) con GC0 a GC10, **evento gratuito y de pago**, bases de ensayo 15434/15435, sin número real ni claves de pago.
  Correr con `~/.config/renaser-e2e/herramientas/pesado.sh` y `flock` del candado de bases y puertos:
  `python conversation-service/tools/probar_integracion_crm.py grupos-clases`. Después de I-01. Guardar `resumen.json` como evidencia del PR. Antes, **correr de nuevo** `numeros`,
  `interesados` y `bienvenida` (el perfil del arnés las pide) para probar la compatibilidad.
- [ ] **E-02 Datos de la pila.** Ampliar `e2e/playwright/pila-grupos.py` (publicador `falso`, testimonios `falso`, lecciones habilitadas, transcriptor y modelo falsos) y crear
  `e2e/playwright/sembrar-grupos-clases.py` (marca RENASER y otra marca, grupo con administradora, 3 testimonios de ensayo). Sin tocar lo que usan `coach.spec.ts` ni `grupos.spec.ts`.
  Después de I-01.

## Playwright (prueba de pantalla, I-002)

- [ ] **P-01 `e2e/playwright/tests/grupos-clases.spec.ts`.** **Prueba que falla primero:** el archivo se escribe antes que la pantalla y falla. Luego pasa con los 6 pasos del plan §9
  (calendario y 3 publicaciones, publicador con «Publicado» y los dos avisos, lecciones con la pregunta obligatoria, resumen y permiso en la Bandeja, banco filtrado por RENASER, interruptores
  de la marca), evento **gratuito y de pago**, y falla si un teléfono aparece en pantalla. Correr:
  `E2E_NAVEGADOR=chromium E2E_SPECS=tests/grupos-clases.spec.ts flock <candado> e2e/playwright/correr-grupos.sh <carpeta>`, guardar el registro y confirmar con
  `.arnes/chequear-playwright.sh e2e/playwright/tests/grupos-clases.spec.ts <registro>` (**debe decir OK**: sin eso no se pasa a «logs» ni a «pr»). Después de E-02 y U-06.

## Cierre

- [ ] **Z-01 Verificación y registros.** `~/.config/renaser-e2e/herramientas/pesado.sh scripts/verificar.sh` en **0** (backend, consola, bot y agente, con las pruebas de G3), E-01 aprobado, P-01 en OK.
  Registrar en `.arnes/PROGRESO.md`, `.arnes/funcionalidades.json` y Renaser OS (cada funcionalidad con horario y estado, un estado por vez). Si algo salió mal:
  `arnes incidente "<qué pasó>"` y una mejora concreta.
- [ ] **Z-02 PR con la evidencia.** Subir la rama y abrir el PR con: las 9 pruebas literales y su evidencia, `resumen.json` del E2E, capturas de Playwright, el estado de G4 (con el falso;
  con Meta real, pendiente de OBA), la lista de plantillas por aprobar y las respuestas a Q-G1 a Q-G12. **Solo Ricardo aprueba, fusiona y despliega.** G10 a G14 siguen fuera.
