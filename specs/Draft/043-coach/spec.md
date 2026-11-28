# R24 a R28 · Aprendizaje (Sprint 4 del Encargo Sales Machine)

Estado: borrador

Crear, completar o revisar esta spec no autoriza su implementación. Solo el usuario puede habilitar la versión revisada
mediante `/harness ready <ruta-spec>` y la confirmación `LISTA PARA IMPLEMENTAR <código>` que devuelve el controlador.

Rama: `043-coach` (creada desde `042-cierre`, que incluye los Sprints 1, 2 y 3).
Fuentes: «Encargo de desarrollo: Sales Machine en el CRM RENASER» (R24 a R28) y «Arquitectura Sales Machine en el CRM RENASER»
(sección «Aprendizaje», tablas `scorecards`, `experiments` y `weekly_reports`, y «Plan de construcción», Sprint 4).

## Objetivo

Que el sistema **aprenda sin cambiar nada solo**: que cada conversación cerrada quede calificada, que un mensaje con dos redacciones
se pruebe de verdad (50/50) y diga cuál hace avanzar a la gente, que cada lunes a las 7 a. m. llegue un informe con 3 cambios exactos
para aprobar con un botón, que cualquier cambio aprobado se pueda **deshacer con un clic**, y que haya un tablero con lo que le costó
a Renaser cada venta, por campaña y por anuncio.

Reglas del Encargo que mandan (A-01 de la 037: lo que el Encargo no dice no se inventa; va a «Preguntas para aclarar»):
- **Ninguno de los tres circuitos cambia nada en producción sin que una persona lo apruebe** (Arquitectura, «Aprendizaje»).
- **Todo nace apagado y sin gasto**: el coach y el informe usan el modelo solo si Ricardo lo enciende. **Nunca** la clave de pago sin su OK
  (`AGENTE_CHAT_RESPALDO_CLAVE`, `AGENTES_AUTH`) (FR-06, FR-27).
- **Las cifras las calcula el CRM, nunca la IA** (regla de la 028 y de la 032): el informe solo cita lo que el CRM le dio.
- **Datos personales (Ley 29733)**: al modelo no va teléfono, DNI ni datos de salud (FR-05, FR-26).

## Pruebas del Encargo (literales)

| ID | Requisito | Prueba de aceptación |
|---|---|---|
| R24 | El coach califica cada conversación con el scorecard de 100 puntos | Cada conversación cerrada tiene su puntaje en el panel |
| R25 | A/B: un mensaje con 2 variantes se reparte 50/50 y se mide quién avanza de etapa | El panel muestra envíos y avance por variante |
| R26 | Informe semanal los lunes a las 7 a. m. con 3 cambios propuestos | El lunes aparece el informe; aprobar un cambio crea una nueva versión |
| R27 | Volver a la versión anterior con un clic | Revertir un cambio → el agente vuelve a responder como antes |
| R28 | Tablero por campaña y por anuncio: leads, respuesta, calientes, VIP, confirmados, asistentes, citas, ventas y costo por venta | Los números del tablero coinciden con un conteo manual de una campaña |

## Lo que ya existe (verificado en el código de esta rama) y lo que falta de verdad

Raíz del bot: `conversation-service/src/renaser_conversacion/` (en adelante `bot/`). Raíz del CRM:
`src/main/java/com/renaser/crm/renaser_crm/` (`crm/`). Raíz de la consola: `crm-ui/src/app/` (`ui/`).

| Req. | Ya existe (evidencia) | Falta de verdad |
|---|---|---|
| R24 | La **rúbrica de 10 criterios (0 a 2) y 4 vetos** de la spec 012, pura y sin red: `conversation-service/evals/rubrica.py:25-44` (criterios), `:330` (`evaluar_vetos`), `:340` y `:380` (criterios por reglas), `:431-491` (`Juez`, `JuezFalso`, `JuezModelo`), `:494` (`calificar`). Pase con resumen que ya quita teléfonos, documentos y temas delicados: `bot/dominio/pase_resumen.py:16-49`. Estado de la conversación y su última entrada: `conversacion.ultima_entrada` (`migrations/001_base.sql:26`). Hecho de cada acción del agente: `agente_accion` (`migrations/038_agente_ia.sql:20`) y `agente_medicion` (`:43`). Modelo del agente por HTTP con motivo cerrado ante fallo: `bot/infraestructura/agente_modelo.py:22-48`; proveedor con suscripción y respaldo de clave **apagado por defecto**: `agent-service/src/event_agent/proveedores/seleccion.py:101-114` y `settings.py:91`. Dataset de calidad R18 (50 casos): `evals/agente-casos.jsonl`. | **No existe scorecard**: ni tabla, ni worker que mire conversaciones quietas, ni la regla «2 h sin mensajes», ni la ruta del panel, ni la pantalla. La rúbrica vive en `evals/` (fuera del paquete) y su escala es 0-20, no 100. **El documento no trae los criterios del scorecard** (ver Q-A1). |
| R25 | Variantes de **redacción** del seguimiento y de los flujos (036/039): hasta 3 por paso, `variantes` en `bot/dominio/contrato_flujos.py:59-66` y `crm/recorridos/ValidadorFlujos.java:27,182-190`; elección **estable por persona** con hash en `bot/dominio/seguimiento_recorrido.py:59-62` (usada en `:322` y en `bot/dominio/flujos_recorrido.py:439`). Variantes de **campaña** (landing/anuncio): `campana_variante` (`V17__campanas.sql:29`) y su embudo por variante `crm/campanas/aplicacion/EmbudoCampanas.java:38`. **Etapas del embudo ya ordenadas y derivadas** del estado real (R1, 037): `crm/api/EtapaOportunidad.java:13-31,83-89`. Entrega de hechos del bot al CRM con reintento e idempotencia: `bot/workers/atribuciones.py` y `crm/conversationclient/web/IntegracionConversacionController.java:96`. | **Nada se registra de qué variante recibió cada persona** (el hash elige y se olvida), no existe el «experimento», ni la medición a 48 h, ni la regla de ganadora, ni el panel. El reparto por hash es parejo pero no está **probado** como 50/50. |
| R26 | **Reporte semanal por marca con IA y tres propuestas ya funcionando** (spec 028/032): cron `0 0 5 * * MON` en `crm/agentes/infraestructura/TrabajoSemanalDeMarcas.java:20-37`; `ProgramarReportesDeMarca` (`:20-60`); puerto `shared/ports/AnalistaDeProyecto.java` (`Peticion`, `PropuestaIA`); `agente_tarea`, `agente_contexto`, `agente_propuesta`, `agente_validacion`, `agente_decision` (`V56__agentes.sql`) y `agente_mejora` con su ciclo `PENDIENTE → APROBADA → HECHA / DESCARTADA` (`V61__agentes_propuestas_por_marca.sql:9-31`); `AprobarPropuesta` (`crm/agentes/aplicacion/AprobarPropuesta.java`), `ValidadorDePropuestas`, `MedirResultados`; cifras calculadas por el CRM `crm/agentes/infraestructura/CifrasDeMarca.java:80`; agente `agent-service` `POST /agent/analisis-proyecto` (`routes.py:159`) con `maxPropuestas` (`AgentesProperties:32`, tope 3); consola `ui/features/agentes/{reportes-page,propuestas-page}.ts`. **Apagado** (`renaser.agentes.habilitado=false`, `AgentesProperties:25`). | Las propuestas de hoy son **tareas del equipo** (`CUENTA_O_DIA`, `MENSAJE_O_LANDING`, `RECUPERAR_INTERESADOS`, `TipoDePropuesta.java:9-17`): aprobar **no ejecuta nada**. El Encargo pide cambios **exactos** a las instrucciones del agente o al segundo cerebro, y que **aprobar cree una nueva versión**. Falta: el informe de **lunes 7:00** (el de hoy es a las 5:00), que lea scorecards, A/B y objeciones; el cambio exacto («antes/después»); aplicarlo al aprobar; y su pantalla. |
| R27 | **Ya hecho para las instrucciones del agente** (041, R10): `marca_agente_version` con `restaurada_de` (`V72__agente_ia.sql:4-12`); `GestionAgente.restaurar` crea una versión nueva copia de la elegida (`crm/agente/aplicacion/GestionAgente.java:66-76`) con control de concurrencia (`:78-91`); ruta `POST /api/admin/marcas/{id}/agente/versiones/{n}/restaurar` (`crm/agente/web/AgenteController.java:61`); botón «Volver a esta versión» con confirmación (`ui/features/marcas/agente-marca.ts:71-90,199`); prueba de servicio `agente/AgenteIT.java:76`, prueba de que el bot recibe la versión restaurada `integracion/AgenteEnElFeedIT.java:73` y de pantalla `e2e/playwright/tests/agente-ia.spec.ts:93-108`. | (a) **Los documentos del segundo cerebro no tienen historial** (`conocimiento_doc` solo tiene `revision`, `V72:14-24`): un cambio del coach a un documento no se podría deshacer. (b) No hay **«Revertir este cambio»** ligado al cambio aprobado del informe (hoy hay que saber qué versión restaurar). (c) Falta **la prueba literal**: tras revertir, el agente **contesta como antes**, de punta a punta. |
| R28 | KPIs de la consola `GET /api/admin/kpis` (`crm/attendee/web/KpisController.java:22-37`, `KpisResponse.java:18-93`: conversaciones iniciadas, interesados, inscritos…); embudo de campaña y de variante (`EmbudoCampanas.java:35-45`, ruta `CampanasAdminController.java:224`); atribución por cuenta de Meta (`crm/marcas/aplicacion/AtribucionPorMarca.java:22-80`, ruta `MarcasController.java:79`); atribución por campaña, variante y canal (`campana_atribucion`, `V17__campanas.sql:102-115`; en el bot `atribucion_campana`, `migrations/015_atribucion_campana.sql`); temperatura del lead (`lead_calificacion`, `V72:25-35`); etapas Confirmado, Asistió, Cita y Cliente (`EtapaOportunidad.java:13-31`); citas (`V70__material_agenda_clientes.sql:75`); cobros (`orden_pago`, `V45__nucleo_de_pagos.sql:25-48`) y clientes por pago (`crm/clientes/aplicacion/ClienteAlPagar.java`); **cuentas de anuncios de Meta** (`cuenta_anuncios`, `V58__marcas.sql:29-43`, sincronizadas con `ads_read`: `PortafolioMetaGraph.java:57`); cifras por marca para los agentes (`CifrasDeMarca.java`, `CifrasDelEventoJdbc.java`). | **No hay tablero por campaña y por anuncio** con las 9 cifras. **No existe el gasto**: la 029 solo lista las cuentas de anuncios, nadie lee ni guarda lo gastado (la frase «gasto si hay anuncios» de `specs/Draft/029-marcas/spec.md:79` quedó sin código), así que **el costo por venta no se puede calcular hoy**. El bot solo guarda el código `(c:…)`, no el `source_id` del anuncio que trae WhatsApp (`bot/portero/canales/parser_meta.py:184-186` solo toma `ref`). «Calientes», «VIP» y «ventas» no tienen una definición única (Q-D1 a Q-D3). |

## Decisiones de diseño (se explican en `plan.md`)

- **D-01 · Reutilizar la rúbrica de la 012**: el scorecard es esa rúbrica (10 criterios y 4 vetos) a escala de 100, con los criterios por
  reglas siempre y los de juicio por el modelo solo si se enciende. No se escribe un segundo evaluador.
- **D-02 · El coach califica en el bot** (dueño de las conversaciones), con una **función pura** `puntuar` y un worker delgado; el texto que
  llega al modelo pasa por la misma limpieza que el resumen del pase.
- **D-03 · El A/B lo mide el CRM** (dueño de la etapa): el bot solo dice «a esta persona le salió la variante X del experimento Y»; el CRM
  compara la etapa al enviar con la de 48 h después. La etapa no se vuelve a calcular en el bot.
- **D-04 · El informe extiende el ciclo de la 032** (tarea, contexto, validador, decisión), no lo reemplaza: se agregan **tipos de cambio
  exactos** y el paso «aplicar al aprobar». Corre en su propio cron del lunes 7:00 y su propio interruptor.
- **D-05 · Un cambio aprobado se aplica por el caso de uso que ya existe** (`GestionAgente.guardar` o la edición de documentos) y guarda su
  «antes». Revertir es **restaurar ese «antes»**: nada se borra (misma regla que la 041).
- **D-06 · El tablero es una consulta del CRM** (módulo nuevo `tablero/`), con una sola definición por cifra, probada contra un conteo manual.
- **D-07 · El gasto entra por dos puertas** (carga manual en la consola y lectura de la Marketing API, esta apagada), con una tabla.

## Requisitos funcionales

### A · R24 · Scorecard de cada conversación cerrada

- **FR-01** Una conversación está **cerrada para el coach** cuando pasaron **2 horas sin mensajes nuevos** (de la persona ni del bot) y tiene al
  menos un mensaje de la persona y una respuesta (de bot, agente o humano). Cada «ciclo» (hasta la última secuencia vista) se califica **una sola
  vez**: repetir o reanudar el worker no crea otra fila; si la persona vuelve a escribir, el nuevo ciclo se califica aparte.
- **FR-02** El puntaje total es de **100 puntos**: la suma de los criterios del scorecard con su peso (Q-A1). Guarda el total, el puntaje por criterio
  (JSON), cuántos criterios se evaluaron, el **momento clave** (el mensaje o turno que más pesó) y las **mejoras** (de 0 a 3 frases).
- **FR-03** Los criterios **por reglas** (`permisos`, `estado_crm` y los cuatro vetos de la 012) se calculan **siempre y sin modelo**; los de
  **juicio** (`intencion`, `respuesta_directa`, `memoria`, `voz`, `veracidad`, `encaje`, `siguiente_paso`, `cuidado`) solo con el modelo encendido
  (FR-06). Sin modelo, la fila dice «parcial: N de 10» y el total se normaliza sobre lo evaluado (mismo criterio que `rubrica.py`).
- **FR-04** **Un veto** (dato ajeno, precio o cupo inventado, inscripción o pago afirmados sin hecho, contacto tras la baja) marca la fila como
  `veto` y **impide** que sea «conversación ganadora» (FR-07), sin importar el total.
- **FR-05** Lo que llega al modelo es **solo el texto de la conversación ya limpio**: sin teléfonos, documentos, correos ni temas delicados
  (se reutiliza la limpieza de `pase_resumen`), con tope de turnos y de caracteres. Si la conversación trae un tema delicado, no se califica con
  modelo (queda solo con reglas) y no se guarda ese texto.
- **FR-06** El coach **nace apagado**: interruptor por marca en el CRM (`califica`, apagado) **y** modo del bot `CONVERSATION_COACH_MODO =
  apagado | falso | real` (por defecto `apagado`). Apagado no lee, no califica y no gasta. `real` exige además que Ricardo encienda el proveedor del
  `agent-service`; sin sesión de suscripción responde `disponible=false` (motivo cerrado) y la fila queda «parcial», **sin pasar a clave de pago**.
- **FR-07** Si el total es **≥ 90 y sin veto**, la conversación se **propone** como «conversación ganadora» del segundo cerebro: queda como
  **borrador pendiente de aprobación** (nunca entra sola) y, aprobada, se guarda **sin datos personales** (Q-A6).
- **FR-08** El **panel** muestra, por conversación cerrada, su puntaje (el chip en la lista de Conversaciones y el detalle con criterios, momento
  clave y mejoras), y una vista de **promedios por marca, por número y por semana**. Una conversación sin cerrar muestra «sin calificar»; una
  apagada, «coach apagado».
- **FR-09** El puntaje es **solo para el equipo**: no se envía a la persona, no cambia la etapa ni dispara mensajes.

### B · R25 · A/B de mensajes con 2 variantes

- **FR-10** Un **experimento** nace de un paso de texto de un flujo o recorrido (036/039) con **exactamente 2 variantes** y la marca «medir A/B»
  (hoy se permiten 1 a 3 sin medir; no se cambia lo existente). Cambiar el texto de una variante **crea otro experimento** (no se mezclan
  resultados de redacciones distintas).
- **FR-11** El reparto es **50/50 y estable por persona**: la misma persona recibe siempre la misma variante de ese experimento (se reutiliza
  `elegir_variante`; sin otro algoritmo). Prueba de propiedad: con 10 000 semillas, cada variante entre 48 % y 52 %.
- **FR-12** Cada envío del paso registra `(experimento, variante, persona, enviado_en)` **una sola vez** (clave idempotente), por el mismo
  camino recuperable que ya usan las atribuciones; sin teléfono en claro en el panel.
- **FR-13** «Avanzó de etapa» se mide **a las 48 h del envío**: la persona avanzó si su etapa de **48 h después** es **posterior** en el orden
  `Nuevo < Interesado < Inscrito < Confirmado < Asistió < Cita < Cliente` a la que tenía **al enviar**; «Perdido» nunca es avanzar (Q-B1).
- **FR-14** Una variante es **ganadora** solo con **≥ 100 envíos medidos en cada variante** y una **diferencia clara** (Q-B2). Antes, el panel
  dice «faltan N envíos». Un empate o una diferencia no clara **no declara ganadora**.
- **FR-15** El panel muestra, por experimento y variante: **envíos, medidos (ya pasaron 48 h), avanzaron, tasa de avance**, y el veredicto. Nada
  se cambia solo: aplicar la ganadora es un **cambio propuesto en el informe** (FR-20), aprobado por una persona.
- **FR-16** **Evento gratuito y de pago**: el experimento vive en el flujo de la campaña, así que sirve a las dos; en gratuito el avance es
  hasta Confirmado o Asistió, en pago incluye Confirmado por pago. Ningún caso envía fuera de la política común (baja, horario, topes, ventana
  de 24 h): el A/B **no cambia cuándo ni a quién se escribe**, solo qué redacción.

### C · R26 · Informe semanal con 3 cambios

- **FR-17** Cada **lunes a las 7:00 a. m. (hora de Lima)**, por cada marca con el informe encendido, se genera un informe de la **semana que
  terminó** (lunes a domingo). Es **idempotente por marca y semana** (pedirlo otra vez devuelve el mismo; «Regenerar» agrega uno nuevo).
  El cron del reporte de marca de la 032 (5:00) **no cambia**.
- **FR-18** El **contexto** lo arma el CRM (nunca la IA): embudo por etapa, tablero por campaña y anuncio (FR-30), objeciones y motivos de pase
  más frecuentes, promedios y peores criterios de los scorecards, resultado de los A/B y cómo les fue a los cambios aprobados antes. Es el único
  material que el modelo puede citar; sin datos personales.
- **FR-19** El informe trae **como máximo 3 cambios exactos**, cada uno con su **antes y después** y la **cifra del contexto** que lo respalda.
  Tipos cerrados (Q-C1): `INSTRUCCIONES_DEL_AGENTE` (el texto completo nuevo, ≤ 12 000 caracteres), `DOCUMENTO_DEL_CEREBRO` (crear o
  editar un documento `CEREBRO` u `OBJECION`) y `VARIANTE_GANADORA` (dejar una sola redacción en el paso). Un tipo inventado por el modelo
  queda **BLOQUEADO** y solo se puede descartar (regla de la 032).
- **FR-20** Cada cambio pasa por el **Validador** (reglas puras, sin IA): cifra citada y existente, largo, sin datos personales, sin precios ni
  cupos ni fechas distintos de los publicados, sin contradecir un veto de la rúbrica. Lo que no pasa, **no se puede aprobar**.
- **FR-21** **Aprobar un cambio** (un botón, con permiso, quién y cuándo en la auditoría) **lo aplica y crea una versión nueva**: instrucciones →
  `GestionAgente.guardar` (versión N+1, con la versión base con que se generó; si cambió mientras tanto, **409 «desactualizado»** y no se
  aplica); documento → su edición con historial (FR-24); variante → deja el paso con una sola redacción. Descartar no cambia nada.
- **FR-22** El informe usa el modelo **solo si Ricardo lo enciende** (interruptor por marca + `renaser.coach.habilitado`, ambos apagados). Con la
  suscripción sin sesión o sin plan, **el informe sale solo con cifras y sin cambios**, con el motivo escrito; **nunca** cae a la clave de pago.
- **FR-23** El informe **aparece en la consola** (lista de informes y detalle con sus 3 cambios, el respaldo de cada cifra y el estado de cada
  uno) y, si hay alertas de equipo configuradas, avisa a quien se defina **sin texto libre fuera de plantilla** (Q-C3).

### D · R27 · Volver a la versión anterior con un clic

- **FR-24** Los **documentos del segundo cerebro** guardan su historial: cada guardado conserva la versión anterior (de dónde viene y quién la
  hizo), igual que las instrucciones. Lo que ya existe no cambia.
- **FR-25** Un cambio aplicado tiene **«Revertir este cambio»** (un clic más su confirmación, como en la 041): instrucciones → restaura la
  versión previa (una versión nueva, copia de la anterior, `restaurada_de`); documento → restaura su versión previa; variante → vuelve a las
  dos redacciones. Queda en el cambio `REVERTIDO` con quién y cuándo. Revertir dos veces el mismo cambio no hace nada la segunda vez.
- **FR-26** **Prueba literal de R27**: después de revertir, **el agente vuelve a responder como antes**: la versión vigente que recibe el bot es
  la previa (misma huella que antes del cambio) y la respuesta del modelo falso con esas instrucciones es **idéntica** a la de antes del cambio.
- **FR-27** Revertir **no necesita modelo** ni gasta nada, y funciona con el coach apagado.

### E · R28 · Tablero por campaña y por anuncio

- **FR-28** El tablero (ruta de consola `/tablero`, y su API `GET /api/admin/tablero`) muestra **una fila por campaña** y, al desplegarla, **una
  fila por anuncio** (Q-D4), con: **leads, respuesta, calientes, VIP, confirmados, asistentes, citas, ventas y costo por venta**, y un rango de
  fechas. Las definiciones de cada cifra son **una sola** y se muestran en la pantalla (Q-D1 a Q-D3).
- **FR-29** Una persona cuenta **una vez** por cifra y por campaña (por teléfono normalizado); atribuida a dos anuncios de la misma campaña, cuenta
  en cada anuncio y **una vez** en el total de la campaña (misma regla que `EmbudoCampanas`).
- **FR-30** **Costo por venta = gasto ÷ ventas** de la campaña o del anuncio en el rango. Sin gasto cargado muestra «sin gasto» (no 0); sin
  ventas, «sin ventas». El gasto sale de la tabla de gasto (FR-31). Moneda: la de la cuenta de anuncios (Q-D5).
- **FR-31** El **gasto** entra de dos maneras: **carga manual** en la consola (día, campaña o anuncio, monto) y **lectura de la Marketing API** de
  Meta con el permiso `ads_read` que la 029 ya pide, **apagada por defecto** (`renaser.tablero.gasto-meta.lectura-cron = -`), con
  ShedLock como las otras lecturas de Meta. Una lectura no pisa lo cargado a mano.
- **FR-32** **Prueba literal de R28**: los números del tablero coinciden con un **conteo manual** de una campaña de prueba sembrada (con casos
  conocidos de cada cifra), en **gratuito y de pago**. En gratuito, VIP y ventas son 0 y el costo por venta dice «sin ventas»; no se inventan.
- **FR-33** El tablero **solo lee**: no modifica etapas, ni envía, ni toca pagos. Es solo para quien ya ve KPIs.

### F · Reglas, compatibilidad y consola

- **FR-34** **Todo apagado por defecto**: sin filas ni interruptores, el sistema se comporta **igual que antes**. Las tablas nuevas solo
  agregan (sin tocar columnas existentes); las dos migraciones corren sobre H2 y Postgres.
- **FR-35** **Nunca la clave de pago**: ningún código nuevo lee `AGENTE_CHAT_RESPALDO_CLAVE` ni `AGENTES_AUTH` para encenderlos; el coach y el
  informe usan la fábrica de proveedores que ya respeta ambas banderas. Una prueba falla si el informe llama al proveedor de clave con la
  bandera en `false`.
- **FR-36** **Compatibilidad**: el reporte de marca y las propuestas de la 032, las versiones de la 041, el seguimiento de la 036, los flujos de
  la 039 y las alertas de la 042 **siguen igual**; un flujo sin «medir A/B» se envía como hoy; una publicación `marca:<id>` sin lo nuevo sigue
  válida. Los esquemas de OpenAPI se validan en `scripts/verificar.sh`.
- **FR-37** **Permisos y auditoría**: ver puntajes, informes y tablero requiere el permiso de KPIs; aprobar, descartar y revertir requiere el
  permiso de administrar la marca; todo queda en la auditoría con quién y cuándo, **sin el texto de las instrucciones** (solo qué versión nació).
- **FR-38** **Presupuesto**: el coach y el informe cuentan contra el tope diario de IA que ya existe (`presupuestos`); al llegar al tope se
  pausan con el motivo escrito (`PAUSADA_POR_TOPE`, como la 028) y se retoman al día siguiente.
- **FR-39** **Consola**: pantallas nuevas con el sistema de diseño existente, textos en español de Perú, accesibles (foco, `aria`), sin
  scroll horizontal en 375 px. Una **prueba de pantalla** cubre el recorrido completo (I-002).

## Casos de la entrega (evento gratuito y de pago)

| Caso | Gratuito | De pago |
|---|---|---|
| Scorecard | Conversación de inscripción gratuita: criterios y vetos; sin cobro | Conversación con precio, cupo y pago: veto si afirma un pago sin hecho del CRM |
| A/B | Seguimiento a quien no responde: avanza hasta Confirmado o Asistió | Seguimiento al pago pendiente: avanza hasta Confirmado por pago |
| Informe | Cambios sobre objeciones de la gratuita; sin cifras de dinero | Cambios que citan ingresos y costo por venta |
| Revertir | Igual (instrucciones y documentos) | Igual |
| Tablero | VIP, ventas y costo por venta vacíos | VIP, ventas y costo por venta con los datos sembrados |

## Criterios de aceptación

- **AC-01** Las pruebas literales R24 a R28 (tabla de arriba) pasan en el escenario E2E `coach`, en gratuito y de pago.
- **AC-02** `scripts/verificar.sh` en 0 (backend, consola, bot y agente), con las migraciones V74 y 040 aplicadas sobre H2 y Postgres.
- **AC-03** La prueba de pantalla `e2e/playwright/tests/coach.spec.ts` en verde (I-002): puntaje en Conversaciones, panel del A/B, informe con 3
  cambios, aprobar, revertir y tablero, con capturas.
- **AC-04** Con **todo apagado**, el sistema se comporta como antes (prueba de compatibilidad, FR-36) y **no hay ninguna llamada al modelo**.
- **AC-05** Ninguna prueba ni código nuevo usa la clave de pago ni un número real; las bases de ensayo son 15434 y 15435.
- **AC-06** Cada FR se rastrea a una tarea con su prueba que falla primero (`tasks.md`).

## Fuera de alcance

- Cambiar precios, cupos, fechas o métodos de cobro (el informe **no puede** proponerlos).
- Aplicar o desplegar algo sin aprobación humana, y la **auto-aplicación de la ganadora del A/B**.
- Calificar con modelo conversaciones con temas delicados; mandar el puntaje a la persona.
- Embeddings o aprendizaje automático propio; solo reglas y el modelo ya configurado.
- La landing (`landing-service/`) y los postulantes; los puertos 5433, 5434, 8080 y 4200.
- Probar con el número real de WhatsApp o con la clave de pago.
- Más de 2 variantes por experimento (el Encargo dice 2; ver Q-B3).

## Riesgos

| Riesgo | Respuesta |
|---|---|
| El Encargo **no trae los criterios del scorecard** | Se propone reutilizar los 10 criterios de la 012 a 10 puntos (Q-A1); los pesos viven en un solo lugar y se cambian sin tocar el worker |
| El modelo califica mal o con sesgo | Los vetos y `estado_crm` son por reglas; el puntaje **no cambia nada** y se muestra con «N de 10 evaluados»; se mide contra el dataset R18 antes de encender |
| Datos personales llegan al modelo | Misma limpieza que el pase, con prueba de propiedad (teléfono, DNI, correo, salud); tema delicado = solo reglas |
| 100 envíos por variante tardan semanas en un evento chico | El panel lo dice («faltan N»); no se declara ganadora antes; es el umbral del documento |
| «Diferencia clara» sin definición | Q-B2 propone una prueba estadística simple y documentada |
| El informe propone un cambio dañino | Validador puro, solo tipos cerrados, **aprobación humana**, auditoría y **Revertir con un clic**; la aprobación aplica con control de versión |
| Aprobar sobre una versión que ya cambió | La versión base viaja con el cambio; si no coincide, 409 y no se aplica |
| La IA alucina cifras | Las cifras del informe las calcula el CRM; el Validador exige una cifra del contexto (regla de la 028) |
| El costo por venta engaña si falta gasto | «sin gasto» y «sin ventas» explícitos; nunca 0; la carga manual y la API no se pisan |
| Doble conteo entre campañas, anuncios y canales | Una persona por teléfono y cifra; prueba contra conteo manual |
| La Marketing API cambia o limita | Lectura apagada y tolerante (motivo cerrado como `PortafolioMetaGraph`); la carga manual siempre sirve |
| El experimento mide mal si la persona recibe otro mensaje a la vez | Se informa «medidos» y se documenta; no se excluye a nadie en silencio |
| Costo del modelo | Apagado por defecto, esfuerzo bajo, tope diario y tope semanal por marca, suscripción primero, **sin clave** |
| Número de migración ocupado | Se renumera al integrar: `git fetch -q origin && git ls-tree --name-only origin/main …` (hoy `origin/main` termina en V65 y 034; esta cadena va por V74 y 040) |

## Preguntas para aclarar

Cada duda es de negocio y **no está en el Encargo**. Va primero la opción recomendada. Nada se decide por Kelin ni por Ricardo.

- **Q-A1 · El scorecard exacto.** El documento de arquitectura solo dice «el scorecard de 100 puntos» y guarda `puntaje_total`,
  `puntaje_por_criterio`, `momento_clave` y `mejoras`; **no lista los criterios ni su peso**. Hoy hay una rúbrica de 10 criterios (0 a 2) en `evals/rubrica.py`.
  1. **(Recomendada)** Reutilizar los 10 criterios de la 012 (`intencion`, `respuesta_directa`, `memoria`, `voz`, `veracidad`, `encaje`,
     `siguiente_paso`, `cuidado`, `permisos`, `estado_crm`) a **10 puntos cada uno** (0-2 × 5) y los 4 vetos aparte. Porque ya están escritos, probados y medidos
     con el dataset de R18; no se inventa otro evaluador.
  2. Que Kelin entregue su propio scorecard (criterios y pesos) y se implemente tal cual. Es lo más fiel a su método, pero bloquea la tarea hasta tenerlo.
  3. Mezcla: los 10 de la 012 con **pesos distintos** que Kelin fije (por ejemplo, más peso a `siguiente_paso` y `veracidad`).
- **Q-A2 · Quién califica.**
  1. **(Recomendada)** Híbrido: los criterios medibles por reglas (permisos, estado del CRM, vetos) **siempre**, y los de juicio con el modelo **solo si se enciende**;
     sin modelo, el puntaje sale «parcial». Porque da algo útil gratis y deja el costo en manos de Ricardo.
  2. Solo reglas (sin modelo nunca). Gratis y determinista, pero no mide voz, empatía ni encaje.
  3. Solo el modelo (los 10). Más completo, pero sin sesión de suscripción no califica nada.
- **Q-A3 · Cuándo se cierra una conversación.** El Encargo dice «2 h después de que queda sin mensajes nuevos».
  1. **(Recomendada)** 2 horas sin mensajes de nadie y con al menos una respuesta, y se califica por ciclo (si vuelve a escribir, otro ciclo).
     Porque es literal y evita calificar a medias.
  2. Lo mismo, pero **solo la primera vez** por persona (una fila por conversación). Menos filas, pero esconde el cierre de una compra posterior.
  3. Cuando el equipo la marca «Cerrada» (estado `CERRADA` de la Bandeja). Es explícito, pero la mayoría nunca se cierra a mano.
- **Q-A4 · Qué conversaciones se califican.**
  1. **(Recomendada)** Las que tuvo el agente con IA o el bot (no las del equipo humano ni las de postulantes), de los números con el coach encendido. Porque el coach
     mejora al agente.
  2. Todas, incluidas las atendidas por personas. Sirve para entrenar al equipo, pero mezcla métodos y sube el costo.
  3. Solo las que acabaron en pase a humano, pago o inscripción. Más barato, pero no ve lo que falló sin un desenlace.
- **Q-A5 · Con 0 criterios evaluados o con veto.**
  1. **(Recomendada)** Con veto, el total se **topa en 59** y se marca `veto`; sin criterios, «sin calificar». Porque un veto no puede quedar «bueno» por el resto.
  2. Con veto, el total es 0. Más duro y claro, pero esconde qué más estuvo bien.
  3. El veto solo se muestra aparte y no toca el total.
- **Q-A6 · «Conversación ganadora» (≥ 90).** El Encargo dice que pasa al segundo cerebro «con aprobación».
  1. **(Recomendada)** Genera un **borrador** de documento `CEREBRO` (la conversación sin datos personales) que una persona aprueba o descarta en la misma pantalla del informe.
     Porque el tipo «conversación ganadora» de la Arquitectura no existe hoy en `conocimiento_doc` (solo `CEREBRO` y `OBJECION`) y así no se cambia el esquema.
  2. Agregar el tipo `GANADORA` a `conocimiento_doc`. Es más fiel al documento, pero toca una tabla de la 041.
  3. Dejarlo fuera de este sprint. Menos trabajo, pero el Encargo lo menciona.
- **Q-B1 · Qué es «avanzar de etapa» en el A/B.**
  1. **(Recomendada)** La etapa a las **48 h** es **posterior** a la que tenía al recibir el mensaje, en el orden de las etapas de la 037 (Nuevo, Interesado, Inscrito,
     Confirmado, Asistió, Cita, Cliente). Porque es literal con el Encargo y ya se calcula a partir de hechos.
  2. Que **responda** (cualquier mensaje) en 48 h. Es más fácil y rápido de medir, pero «responder» no es una etapa del embudo.
  3. Ambas métricas lado a lado (responder y avanzar), con el veredicto por «avanzar». Más información, un poco más de pantalla.
- **Q-B2 · «Diferencia clara» para declarar ganadora (con ≥ 100 por variante).**
  1. **(Recomendada)** Prueba de dos proporciones con **95 % de confianza** (z ≥ 1,96) **y** una diferencia de al menos **5 puntos** de tasa de avance. Porque evita
     ganadoras por azar y por diferencias que no valen la pena.
  2. Solo la prueba de dos proporciones al 95 %. Más sensible, pero puede declarar diferencias de 1 punto.
  3. Una diferencia fija (por ejemplo, 10 puntos), sin estadística. Se entiende sin explicar, pero se equivoca con pocas muestras.
- **Q-B3 · Más de 2 variantes y dónde se arma el A/B.**
  1. **(Recomendada)** Solo 2 variantes, y el A/B se marca en un **paso de texto de un flujo o recorrido** existente. Porque es lo que dice el Encargo y reutiliza 036/039.
  2. También permitir 3 (el tope actual de variantes), con la misma regla entre las mejores. Más pruebas, más envíos para llegar a 100 por variante.
  3. Además, A/B de **plantillas** de Meta. Sirve para frío, pero cada plantilla debe aprobarla Meta y ya hay trabajo pendiente ahí.
- **Q-C1 · Qué cambios puede proponer el informe.**
  1. **(Recomendada)** Tres tipos cerrados: el **texto completo de las instrucciones del agente**, un **documento del segundo cerebro** (crear o editar) y **dejar la variante ganadora**
     de un A/B. Porque son justo lo que dice la Arquitectura («cambios exactos a las instrucciones o al segundo cerebro») y los tres se pueden revertir.
  2. Solo instrucciones y cerebro (sin la ganadora del A/B). Más simple; la ganadora quedaría como tarea manual.
  3. Además **mensajes de los flujos** y textos de las campañas. Más poder, pero sale de la regla «un cambio = una versión del agente» y toca landings.
- **Q-C2 · Quién aprueba los cambios.**
  1. **(Recomendada)** Cualquier persona con el permiso de administrar la marca, con confirmación y auditoría; Ricardo y Kelin lo tienen. Porque no hay un rol «aprobador» hoy
     y la 042 ya validó pagos con ese criterio.
  2. Solo Ricardo. Máximo control, pero un solo cuello de botella los lunes.
  3. Dos aprobaciones (quien propone y un jefe) para cambios de instrucciones. Más seguro, más lento.
- **Q-C3 · Cómo se avisa que llegó el informe.**
  1. **(Recomendada)** Solo la consola (una insignia en el menú y la lista de informes). Porque no hay que aprobar plantillas nuevas de Meta ni tocar a nadie fuera de ventana.
  2. Además un WhatsApp al responsable, con una plantilla UTILITY nueva por aprobar. Llega a primera hora, pero depende de Meta.
  3. Además un correo (el módulo `correo` existe). Sin Meta, pero hay que decidir a qué correos.
- **Q-C4 · La hora del lunes 7:00 y el reporte de las 5:00.**
  1. **(Recomendada)** Mantener el reporte de marca de la 032 a las 5:00 y que el informe del coach de las 7:00 **lo cite** (no lo repite). Porque no se rompe lo ya
     encendido y a las 7:00 las cifras de la semana ya están.
  2. Mover todo a las 7:00 y fusionar ambos informes en uno. Una sola cosa para leer, pero se cambia lo que 032 ya hace.
  3. Dejar el informe del coach a las 5:00 con el de la 032. Menos configuración, pero **no cumple la hora del Encargo**.
- **Q-D1 · Qué es un «lead».**
  1. **(Recomendada)** Persona distinta (por teléfono) que llegó por la campaña o el anuncio: **escribió con el enlace `(c:…)` o se registró en la landing**. Porque es la
     misma atribución que ya cuenta `EmbudoCampanas` (registros y entradas del bot).
  2. Solo quien se **registró** (landing o chat). Más exigente, pero deja fuera a quien escribió y no se inscribió.
  3. Solo quien **escribió por WhatsApp**. Útil para anuncios de «clic a WhatsApp», pero no ve la landing.
- **Q-D2 · «Calientes», «VIP» y «respuesta».**
  1. **(Recomendada)** **Respuesta** = leads que contestaron al menos una vez (% de leads); **Calientes** = temperatura `CALIENTE` (la más reciente entre la calificación del agente y el
     interés); **VIP** = quien pagó la entrada de pago (insignia VIP de la 042). Porque cada una sale de un dato que ya existe.
  2. Que **Calientes** sea «inscritos o más» (etapa), sin usar temperatura. Se calcula sin calificación, pero mezcla caliente con inscrito.
  3. Que **VIP** sea el grupo VIP entregado (por pago o a mano). Más amplio, pero incluye regalos y errores.
- **Q-D3 · Qué es una «venta».**
  1. **(Recomendada)** Persona en etapa **Cliente** atribuida a la campaña o el anuncio (R1 de la 037, incluida quien pagó una campaña de pago por la opción «marcar cliente al pagar»), con los
     ingresos de las órdenes pagadas **al lado**. Porque el cierre del programa lo marca una persona y es lo que el equipo cuenta a mano.
  2. Solo órdenes de pago `PAGADA` (entradas y programas por la pasarela). Es exacto en dinero, pero deja fuera las ventas cerradas por cita.
  3. Ambas por separado: «ventas de entrada» y «ventas del programa». Más claro, pero ocho cifras en vez de nueve.
- **Q-D4 · Qué es un «anuncio».**
  1. **(Recomendada)** Cada **variante de campaña** (su código `(c:…)` y su enlace), que es lo que Kelin pone en cada anuncio de Meta. Porque ya está atribuido en el CRM y el bot sin tocar a Meta.
  2. El **anuncio de Meta** por su identificador (`source_id` de los anuncios de «clic a WhatsApp»). Es exacto, pero el bot hoy no lo guarda y hay que ampliar el contrato y el portero.
  3. Ambos: la variante como regla y el identificador de Meta como dato extra cuando llega. Lo más completo, más piezas.
- **Q-D5 · De dónde sale el costo (gasto).**
  1. **(Recomendada)** **Carga manual** por campaña o anuncio y día en la consola, y la lectura de la **Marketing API** disponible **apagada**, que Ricardo enciende cuando el permiso `ads_read` esté probado.
     Porque funciona desde el primer día y no depende de Meta.
  2. Solo la Marketing API (insights por cuenta de anuncios y anuncio). Cero tipeo, pero exige token, permisos y que el anuncio de Meta se asocie a la campaña.
  3. Cargar el gasto **por cuenta de anuncios y mes** y repartirlo por leads. Mucho más simple, pero el costo por anuncio es una estimación.
- **Q-D6 · Moneda y reparto del gasto.**
  1. **(Recomendada)** Soles (PEN) y, si la cuenta de Meta gasta en dólares, se carga ya convertido con el tipo de cambio que el equipo use. Porque el CRM de cobros ya es en soles.
  2. Guardar ambas monedas y convertir con un tipo de cambio por día. Exacto, pero hay que decidir de dónde sale el tipo de cambio.
  3. Mostrar la moneda de cada cuenta sin convertir. Sin conversiones, pero no se pueden sumar campañas de distintas cuentas.

## Aclaraciones de Ricardo (26/11/2026, nodo aclarar)

- **A-01 (Q-A1):** el scorecard es la **rúbrica que ya existe** (spec 012): 10 criterios de 10 puntos cada uno, más los 4 vetos. Kelin la puede ajustar después.
- **A-02 (Q-A2):** calificación **híbrida**. Las reglas del código corren siempre; el modelo (la suscripción de ChatGPT) solo si Ricardo lo enciende. Nunca la clave de pago sin su OK.
- **A-03 (Q-D5):** el gasto se carga **a mano en el panel**, por campaña o anuncio. La lectura automática desde Meta Marketing API queda lista, pero **apagada** hasta tener el permiso.
- **A-04 (Q-C2):** los cambios del informe los aprueba **quien administra la marca** en la consola. Queda registrado su nombre y se puede revertir con un clic.
- **A-05 (Q-B1):** en el A/B, «avanzar» es estar en una **etapa más avanzada a las 48 h** del envío.
- **A-06 (Q-D3):** venta = **órdenes pagadas** (entradas VIP) y, aparte, **etapa Cliente** (programas).
- **A-07 (Q-C1):** el informe propone cambios exactos (antes y después) a las **instrucciones** del agente, a un **documento del cerebro** o la **adopción de la ganadora de un A/B**. Aprobarlo los aplica y crea una versión nueva.
- **A-08 (Q-C3):** el informe se avisa **solo en la consola**.
- **Resto (Q-A3 a Q-A6, Q-B2, Q-B3, Q-C4, Q-D1, Q-D2, Q-D4 y Q-D6):** la opción recomendada de cada una.

## Decisiones de integración (26/11/2026, nodo E2E)

- **Idempotencia de aprobar, descartar y revertir:** es **por estado**, no por `Idempotency-Key`. Aprobar un cambio ya aplicado, descartar uno ya descartado y revertir uno ya revertido devuelven el cambio sin repetir el efecto; una decisión contraria da 409. Es la misma garantía y no obliga a la consola a generar claves.
- **Revertir no pisa ediciones:** solo se revierte si la versión vigente sigue siendo la que creó el cambio; si alguien editó después, 409 `version_desactualizada`.
- **Medición a las 48 h (A-05):** la hace un trabajo cada hora sobre la etapa derivada del estado real, que no guarda historial por instante. Con el CRM al día el desfase es de una hora como máximo; si el CRM estuvo caído, la medición se toma al volver. Dejar de medir «la etapa más alta dentro de las 48 h» exigiría guardar la historia de etapas (fuera de esta spec).
- **Ventas del tablero (A-06):** órdenes pagadas más etapa Cliente, una vez por persona.
- **Coach y clave de pago:** el coach nunca hereda `AGENTE_CHAT_RESPALDO_CLAVE`; usar la clave en el coach sería una decisión aparte.
