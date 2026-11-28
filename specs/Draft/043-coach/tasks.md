# Tareas: R24 a R28 · coach (spec 043)

Un commit por pieza terminada (por qué, qué cambia y cómo se probó), **sin atribución** (nada de Co-Authored-By ni «Generated with»), en español
de Perú, con el ID del requisito en el título. **Método (skill `ub-mode`, plan §12): cada tarea empieza por su prueba que falla**, se ve fallar
por la razón esperada, y solo entonces se escribe el cambio mínimo; después se limpia (causa raíz, sin duplicar, funciones puras, validar donde
entra, idempotencia). Se abre PR; fusiona Ricardo. Nada se prueba en el número real ni con la clave de pago. Lo pesado con
`~/.config/renaser-e2e/herramientas/pesado.sh`, de uno en uno; hasta 4 agentes de código en paralelo, uno por carril. Nada de landing ni
postulantes. Puertos 5433/5434/8080/4200 prohibidos. Todo **apagado por defecto**.

Carriles **Bot**, **CRM**, **Consola** y **Agent-service**: **no comparten archivos** y van a la vez tras T00. E2E y Playwright al final.
Lo que depende de Kelin o Ricardo (`spec.md`, «Preguntas para aclarar») es dato o configuración; nada se decide por ellos. Las tareas marcadas
**[Q-…]** cambian de forma según la respuesta; se implementa la recomendada y se anota.

## T00 · Contrato y esqueleto (bloquea a los carriles, un solo commit)

- [ ] **T00** **Prueba que falla primero:** validación de OpenAPI en `scripts/verificar.sh` con las rutas y esquemas nuevos referenciados por una prueba de contrato
  (`conversation-service/tests/contract`) y un test que pide `040` y `V74` y no los encuentra. Luego: rutas, esquemas y scopes de plan §5.1 y §10, migraciones
  `040_coach.sql` y `V74__coach_aprendizaje.sql` (plan §2), esqueletos vacíos de módulos (`crm/experimentos`, `crm/coach`, `crm/tablero` con su `package-info.java`).
  **Archivos:** `contracts/openapi-conversation.yaml`, `openapi-crm.yaml`, `openapi-chatbot-integration.yaml`, `openapi-agent.yaml`,
  `conversation-service/migrations/040_coach.sql`, `src/main/resources/db/migration/V74__coach_aprendizaje.sql`. **Prueba verde:** OpenAPI validan (descripciones con coma o dos
  puntos entre comillas); las migraciones aplican sobre 039/V73 en Postgres y H2 y son solo aditivas; un flujo sin `ab` y una publicación `marca:<id>` sin lo nuevo siguen válidos;
  confirmar con `git fetch -q origin && git ls-tree --name-only origin/main conversation-service/migrations/ src/main/resources/db/migration/` que 040 y V74 siguen libres.

## Carril Bot (Python) — `conversation-service/src/renaser_conversacion/`

- [ ] **B-01 (D-01) Mover la rúbrica al paquete.** **Prueba que falla:** `tests/unit/test_rubrica.py` importa de `renaser_conversacion.dominio.rubrica` y `evals/run.py` también. **Archivos:**
  `dominio/rubrica.py` (movido desde `evals/rubrica.py`), `evals/run.py` (solo el import), `tests/unit/test_rubrica.py`. **Después:** los evals siguen idénticos (mismo informe con el juez falso).
- [ ] **B-02 (FR-05) Texto limpio.** **Prueba que falla:** `tests/unit/test_conversacion_limpia.py`, **de propiedad**: para cualquier entrada (teléfonos, DNI, correos, tema delicado, textos largos) la salida no contiene
  esos datos, respeta el tope de turnos y de caracteres, y avisa `delicado=True` cuando corresponde. **Archivos:** `dominio/conversacion_limpia.py`, `dominio/pase_resumen.py` (solo el import; sus pruebas siguen verdes).
- [ ] **B-03 (FR-02 a FR-04) Puntaje.** **Prueba que falla:** `tests/unit/test_scorecard.py`: 10 criterios completos suman ≤ 100; parcial normaliza sobre lo evaluado; veto topa en 59 y `ganadora=False`;
  ≥ 90 sin veto → `ganadora=True`; 0 evaluados → sin total; cambiar `PESOS` no toca nada más. **Archivo:** `dominio/scorecard.py` (pura). **[Q-A1, Q-A5]** Independiente.
- [ ] **B-04 (FR-01) Cierre de ciclo.** **Prueba que falla:** `tests/unit/test_coach_cierre.py` con reloj sintético: 1 h 59 no cierra; 2 h sí; sin respuesta del bot no cierra; vuelve a escribir → otra clave de ciclo; la del equipo no entra.
  **Archivo:** `dominio/coach_cierre.py`. **[Q-A3, Q-A4]** Independiente.
- [ ] **B-05 (FR-01, FR-06) Repositorio y worker.** **Prueba que falla:** `tests/integration/test_coach_pg.py` con reloj controlado y modelo falso: una fila por ciclo aun con dos workers; modo `apagado` no lee ni escribe;
  tema delicado → solo reglas y no se guarda el texto; sin modelo → `proveedor=REGLAS`, `evaluados<10`; al tope diario → `OMITIDA(tope_diario)`. **Archivos:** `infraestructura/scorecards.py`,
  `infraestructura/coach_modelo.py` (+ falso), `workers/coach.py`, `settings.py` (`CONVERSATION_COACH_MODO`), `workers/main.py` (una línea). Después de B-01 a B-04.
- [ ] **B-06 (FR-08, FR-18) API.** **Prueba que falla:** `tests/integration/test_api_scorecards.py`: `GET /v1/scorecards` (filtros por marca, número y semana, promedios), `/v1/conversaciones/{id}/scorecard`, `404` sin calificar;
  `/v1/coach/resumen-semana` **sin teléfono ni texto de mensajes**; sin el scope `crm:coach` → 403. **Archivo:** `api/scorecards.py`. Después de B-05.
- [ ] **B-07 (FR-07) Conversación ganadora.** **Prueba que falla:** `tests/unit/test_ganadora.py`: ≥ 90 y sin veto genera un borrador sin datos personales; con veto, no; repetir no duplica. **Archivo:** `dominio/ganadora.py`; el borrador sale por
  `resumen-semana`. **[Q-A6]** Después de B-03.
- [ ] **B-08 (FR-11) Reparto 50/50.** **Prueba que falla:** `tests/unit/test_experimento.py`, **de propiedad**: 10 000 semillas → cada variante entre 48 % y 52 %; la misma persona siempre la misma; `clave_experimento` cambia si cambia un texto.
  **Archivo:** `dominio/experimento.py` (envuelve `elegir_variante`; no la reescribe). Independiente.
- [ ] **B-09 (FR-10, FR-12) Paso A/B.** **Prueba que falla:** `tests/integration/test_flujo_ab.py`: un paso con `ab` y 2 variantes guarda `experimento_envio` en la misma transacción que el envío; un paso con 3 variantes y `ab` es inválido; un paso sin `ab` se envía
  **exactamente como hoy** (compatibilidad); repetir el envío no duplica. **Archivos:** `dominio/contrato_flujos.py` (campo `ab`), `dominio/flujos_recorrido.py` (≈439), `dominio/seguimiento_recorrido.py` (≈322), `infraestructura/experimentos.py`. Después de B-08, T00.
- [ ] **B-10 (FR-12) Entrega al CRM.** **Prueba que falla:** `tests/integration/test_experimentos_worker.py`: entrega cada envío una vez; el reintento tras caída no duplica; un rechazo terminal no se reintenta; el teléfono viaja solo al CRM. **Archivos:** `workers/experimentos.py`,
  `infraestructura/crm.py` (una llamada), `workers/main.py` (una línea). Después de B-09.
- [ ] **B-11 Cierre del carril.** Compuertas de calidad (plan §12.7), `scripts/verificar.sh --rapido`, cobertura de lo nuevo, código muerto fuera, `evals/run.py` con el juez falso sin diferencias. Después de B-01 a B-10.

## Carril CRM (Java) — `src/main/java/com/renaser/crm/renaser_crm/`

- [ ] **C-01 (FR-13, FR-14) Reglas del A/B.** **Prueba que falla:** `experimentos/AvanceTest` y `GanadoraTest` (puras): avanzar solo si la etapa de 48 h es posterior en el orden de las etapas; «Perdido» nunca avanza; ganadora solo con ≥ 100 por variante, z ≥ 1,96 y ≥ 5 puntos
  (valores límite: 99/100 envíos, 4,9/5,0 puntos, empate). **Archivos:** `experimentos/dominio/Avance.java`, `Ganadora.java`. **[Q-B1, Q-B2]** Después de T00.
- [ ] **C-02 (FR-12, FR-13) Registrar y medir.** **Prueba que falla:** `experimentos/ExperimentosIT`: el envío del bot guarda la etapa **de ese momento**; repetirlo no duplica; a las 48 h (reloj controlado) se guarda `etapa_a_48h` y `avanzo`; una persona en dos experimentos cuenta en cada uno; cambiar el texto de una
  variante crea otro experimento. **Archivos:** `experimentos/aplicacion/RegistrarEnvio.java`, `MedirExperimentos.java`, `experimentos/infraestructura/ExperimentosJdbc.java`, `TareaDeMedicionAB.java`, `shared/ports/EtapaDeLaPersona.java` + adaptador sobre `EtapaOportunidad.derivar`
  (extraído de `IndiceContactos`, sin duplicar). Después de C-01.
- [ ] **C-03 (FR-15) Rutas del A/B.** **Prueba que falla:** `ExperimentosControllerTest`: `POST /api/integration/experimentos/envios` (scope, `Idempotency-Key`), `GET /api/admin/experimentos` con envíos, medidos, avanzaron y tasa; sin permiso → 403; con todo apagado, vacío. **Archivo:** `experimentos/web/ExperimentosController.java`. Después de C-02.
- [ ] **C-04 (FR-24) Historial de documentos.** **Prueba que falla:** `agente/DocumentosHistorialIT`: cada guardado conserva el anterior con quién y cuándo; `restaurarDocumento` crea una versión nueva copia; lo existente (alta, edición, borrado) se comporta igual. **Archivos:** `agente/aplicacion/GestionDocumentos.java`,
  `agente/infraestructura/DocumentosJdbc.java`, `agente/web/DocumentosController.java` (solo lo agregado). Después de T00.
- [ ] **C-05 (FR-19, FR-20) Reglas del cambio.** **Prueba que falla:** `coach/ValidadorDeCambiosTest` (pura): tipo cerrado; tipo inventado → `BLOQUEADO`; cifra citada inexistente; largo de instrucciones > 12 000; dato personal; precio, cupo o fecha distinto del publicado; ≤ 3 cambios. **Archivos:** `coach/dominio/CambioPropuesto.java`,
  `ValidadorDeCambios.java`. **[Q-C1]** Después de T00.
- [ ] **C-06 (FR-21, FR-25, FR-26) Aplicar y revertir.** **Prueba que falla:** `coach/AplicarCambioIT`: aprobar instrucciones crea la versión N+1; con la versión base vencida → 409 sin efecto; revertir crea la N+2 copia de la previa (`restaurada_de`) y el feed del bot trae la huella anterior; revertir dos veces no hace nada; documento y variante
  igual. **Archivos:** `coach/aplicacion/AplicarCambio.java`, `RevertirCambio.java`, `AplicadorDeCambio.java` y sus tres implementaciones, `coach/infraestructura/CoachJdbc.java`. Después de C-04, C-05.
- [ ] **C-07 (FR-17, FR-18, FR-22, FR-35) Informe.** **Prueba que falla:** `coach/GenerarInformeIT` con reloj en lunes 7:00 y redactor falso: una tarea por marca con el informe encendido; idempotente por marca, semana y huella; el contexto **no trae teléfonos ni texto de mensajes**; sin modelo → `SIN_MODELO` con cifras;
  **el proveedor de clave no se llama con la bandera en `false`**; al tope diario → `PAUSADO_POR_TOPE`. **Archivos:** `coach/aplicacion/ArmarContextoDelCoach.java`, `GenerarInforme.java`, `ProgramarInformes.java`, `ProcesarInformes.java`, `coach/infraestructura/RedactorDelInformeHttp.java` (+ falso),
  `TrabajoDeInformeDelCoach.java` (`renaser.coach.cron-informe`, `renaser.coach.habilitado`), `shared/ports/ResumenDelCoach.java` + `conversationclient/ResumenDelCoachConversacion.java`. **[Q-C4]** Después de C-05.
- [ ] **C-08 (FR-23, FR-37) Rutas del informe.** **Prueba que falla:** `coach/CoachControllerTest`: lista y detalle (viven en el permiso de KPIs); aprobar, descartar, revertir y regenerar piden administrar la marca; auditoría con quién y cuándo y **sin el texto de las instrucciones**; interruptores `GET|PUT /marcas/{id}/coach`.
  **Archivo:** `coach/web/CoachController.java`. **[Q-C2]** Después de C-06, C-07.
- [ ] **C-09 (FR-29, FR-30) Cifras del tablero.** **Prueba que falla:** `tablero/CifrasDelTableroTest` (pura): una persona cuenta una vez; atribuida a dos anuncios cuenta en cada uno y una vez en la campaña; costo por venta = gasto ÷ ventas, «sin gasto» y «sin ventas» (nunca 0). **Archivos:** `tablero/dominio/Cifras.java`, `CostoPorVenta.java`.
  **[Q-D1, Q-D2, Q-D3]** Después de T00.
- [ ] **C-10 (FR-28, FR-32, FR-33) Consulta del tablero.** **Prueba que falla:** `tablero/TableroIT` con la campaña sembrada del plan §9 (20 leads, 14/6/3/5/4/2/2): las 9 cifras son **exactamente las del conteo manual**, por campaña y por anuncio; las filas por anuncio suman el total; en gratuito VIP y ventas = 0; coincide con el KPI y el embudo en el mismo rango; solo lee.
  **Archivos:** `tablero/aplicacion/ConsultarTablero.java`, `tablero/infraestructura/TableroJdbc.java`, extracción de las consultas de `campanas/aplicacion/EmbudoCampanas.java` (sin cambiar su comportamiento: `EmbudoCampanasIT` sigue verde). **[Q-D4]** Después de C-09.
- [ ] **C-11 (FR-31) Gasto.** **Prueba que falla:** `tablero/GastoIT`: la carga manual guarda por día y es idempotente por `(campaña, anuncio, día, origen)`; monto negativo → 422; la lectura de Meta con el falso trae gasto y **no pisa lo manual**; apagada por defecto (`lectura-cron = -`); fallo de Meta → motivo cerrado, sin excepción.
  **Archivos:** `tablero/aplicacion/CargarGasto.java`, `tablero/infraestructura/GastoJdbc.java`, `GastoMetaGraph.java`, `GastoMetaFalso.java`, `TareaGastoMeta.java`, `tablero/web/TableroController.java`. **[Q-D5, Q-D6]** Después de C-09.
- [ ] **C-12 Cierre del carril.** Compuertas de calidad (plan §12.7), `./mvnw -B -ntp verify` en H2 y con `TEST_CRM_JDBC_URL` en 15435, `EstructuraModulithTest` en verde (los módulos nuevos no importan tripas ajenas), código muerto fuera. Después de C-01 a C-11.

## Carril Consola (Angular) — `crm-ui/src/app/`

- [ ] **U-01 Clientes y modelos.** **Prueba que falla:** `scorecard-api.spec.ts`, `experimentos-api.spec.ts`, `coach-api.spec.ts`, `tablero-api.spec.ts` (URLs, cuerpos, `Idempotency-Key`, errores legibles; sin teléfono). **Archivos:** `core/conversaciones/scorecard-api.ts`,
  `core/experimentos/experimentos-api.ts`, `core/coach/coach-api.ts`, `core/tablero/tablero-api.ts`. Después de T00.
- [ ] **U-02 (FR-08) Puntaje en Conversaciones.** **Prueba que falla:** `scorecard-chip.spec.ts` (número, color por tramo con texto —no solo color—, «sin calificar», «coach apagado», criterios, momento clave y mejoras). **Archivos:** `features/conversations/scorecard-chip.ts`;
  una línea en la lista y el detalle (sin crecer `atencion.ts`). Después de U-01.
- [ ] **U-03 (FR-15) Panel A/B.** **Prueba que falla:** `experimentos-page.spec.ts` (envíos, medidos, avanzaron, tasa por variante; «faltan N envíos»; ganadora; vacío). **Archivos:** `features/experimentos/experimentos-page.ts`, ruta `/experimentos`. Después de U-01.
- [ ] **U-04 (FR-21, FR-25) Informe y cambios.** **Prueba que falla:** `informes-page.spec.ts` y `cambio-card.spec.ts` (3 cambios con antes/después y cifra; Aprobar con confirmación; 409 «desactualizado» legible; **Revertir este cambio** con la misma confirmación de 041; un `BLOQUEADO` solo se descarta; estados).
  **Archivos:** `features/coach/informes-page.ts`, `cambio-card.ts`, ruta `/coach`. Después de U-01.
- [ ] **U-05 (FR-06, FR-22) Interruptores.** **Prueba que falla:** `coach-marca.spec.ts` (nacen apagados; el aviso «usa el modelo solo si Ricardo lo enciende»; guardar). **Archivo:** `features/marcas/coach-marca.ts` y una línea en `marcas-page.ts`. Después de U-01.
- [ ] **U-06 (FR-28, FR-30, FR-31) Tablero.** **Prueba que falla:** `tablero-page.spec.ts` (fila por campaña y por anuncio con las 9 cifras; definiciones visibles; «sin gasto» y «sin ventas»; rango de fechas; cargar gasto; 375 px sin scroll horizontal). **Archivos:**
  `features/tablero/tablero-page.ts`, ruta `/tablero`. Después de U-01.
- [ ] **U-07 Menú y rutas.** **Prueba que falla:** `navegacion.spec.ts` espera `/tablero`, `/experimentos` y `/coach` en la sección «Resultados». **Archivos:** `core/navegacion/navegacion.ts`, `app.routes.ts` (una línea cada uno). Después de U-03, U-04, U-06.
- [ ] **U-08 Cierre del carril.** `npm test`, lint y build limpios; ningún archivo nuevo pasa de ~800 líneas; accesibilidad (foco, `aria`). Después de U-01 a U-07.

## Carril Agent-service (Python) — `agent-service/src/event_agent/`

- [ ] **A-01 (FR-02, FR-05, FR-06) Grafo `calificar`.** **Prueba que falla:** `tests/test_coach_calificar.py` con el proveedor falso: devuelve los 8 criterios de juicio (0 a 2), el momento clave y hasta 3 mejoras; salida inválida o criterio fuera de rango → `disponible=false`/`salida_invalida`; la entrada con teléfono o DNI se rechaza antes del modelo; **sin texto de
  mensajes en los registros**. **Archivos:** `agents/coach/calificar.py`, `prompts.py`, `guards.py`, `api/routes.py` (`POST /agent/coach/calificar`), `agents/registry.py` (una entrada), `schemas.py`. Después de T00.
- [ ] **A-02 (FR-19, FR-22, FR-35) Grafo `informe`.** **Prueba que falla:** `tests/test_coach_informe.py`: devuelve ≤ 3 cambios con antes, después y cifra del contexto; ninguna cifra inventada (se descarta); un tipo fuera de la lista cerrada pasa tal cual para que el CRM lo bloquee; sin sesión → `disponible=false` con motivo y **con
  `AGENTE_CHAT_RESPALDO_CLAVE=false` el proveedor de clave nunca se llama** (propiedad). **Archivos:** `agents/coach/informe.py`, `api/routes.py` (`POST /agent/coach/informe`), `agents/registry.py`, `langgraph.json`. Después de A-01.
- [ ] **A-03 Cierre del carril.** `evals` del agente sin cambios, `ruff`, pruebas de contrato contra `contracts/openapi-agent.yaml`, `/health` sin claves. Después de A-01, A-02.

## E2E · escenario `coach` (al final, tras los cuatro carriles)

- [ ] **E-01 (AC-01) Escenario `coach`.** **Prueba que falla primero:** el escenario con sus 6 casos de plan §9 escrito **antes** de integrar los carriles, en **rojo** (cada caso falla por lo que falta). **Archivo:** `conversation-service/tools/probar_integracion_crm.py` (rama `["coach"]`) y su
  siembra. **Prueba verde:** `APROBADO` con el modelo falso, en **evento gratuito y de pago**, bases 15434/15435, **sin clave de pago ni número real**; los escenarios `agente-ia` y `cierre` siguen en `APROBADO` (compatibilidad). Con
  `~/.config/renaser-e2e/herramientas/pesado.sh`, de uno en uno.
- [ ] **E-02 (AC-03, I-002) Prueba de pantalla.** **Archivos:** `e2e/playwright/tests/coach.spec.ts` y su entrada en `correr-grupos.sh`. **Prueba:** escrita antes que las pantallas y roja hasta U-02 a U-06; verde con los 7 pasos del plan §9, capturas en `E2E_CAPTURAS`, en gratuito y de pago;
  `.arnes/chequear-playwright.sh specs/Draft/043-coach <registro>` en OK. Después de E-01.

## Cierre

- [ ] **Z-01 (AC-02, AC-04, AC-05) Verificación y registros.** `scripts/verificar.sh` en 0 (backend, consola, bot y agente) con `~/.config/renaser-e2e/herramientas/pesado.sh`; prueba de compatibilidad con todo apagado (sin filas nuevas, sin llamadas al modelo); revisión de que **ninguna** línea nueva lee `AGENTE_CHAT_RESPALDO_CLAVE` ni
  `AGENTES_AUTH` para encenderlos; `.arnes/PROGRESO.md` y `.arnes/funcionalidades.json` con R24 a R28 y su estado; registrar en Renaser OS cada entrega con su horario y estado; `arnes iniciar` y los pasos del grafo. Abrir el PR con la evidencia (suites, E2E, capturas); **solo Ricardo aprueba, fusiona y despliega**.

## Orden de despliegue
bot (040) → CRM (V74) → agent-service → consola. Todo apagado hasta que Ricardo encienda, en este orden: el interruptor de la marca, `renaser.coach.habilitado`, `CONVERSATION_COACH_MODO=falso` (se mira en el panel), y recién después `real` con la sesión de suscripción del agent-service. La clave de pago **no se enciende** sin su OK expreso.

## Rastreo de requisitos

| FR | Tareas |
|---|---|
| FR-01 a FR-09 (R24) | B-01 a B-07, A-01, C-07 (resumen), U-02, U-05, E-01 caso 1, E-02 pasos 1-2 |
| FR-10 a FR-16 (R25) | B-08 a B-10, C-01 a C-03, U-03, E-01 caso 2, E-02 paso 3 |
| FR-17 a FR-23 (R26) | C-05 a C-08, A-02, U-04, U-05, E-01 caso 3, E-02 paso 4 |
| FR-24 a FR-27 (R27) | C-04, C-06, U-04, E-01 caso 4, E-02 paso 5 |
| FR-28 a FR-33 (R28) | C-09 a C-11, U-06, E-01 caso 5, E-02 pasos 6-7 |
| FR-34 a FR-39 | T00, C-12, B-11, U-08, A-03, Z-01, E-01 caso 6, E-02 |
