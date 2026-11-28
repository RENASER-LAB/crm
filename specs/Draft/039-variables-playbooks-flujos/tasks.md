# Tareas: C5 · C4 · R4 · variables, playbooks y flujos (spec 039)

Un commit por pieza terminada (qué hace, a qué afecta y por qué se decidió), sin atribución, en español de Perú, con el ID del
requisito en el título. Un cambio por requisito. Nada se prueba en el número real. Lo pesado va con
`~/.config/renaser-e2e/herramientas/pesado.sh` y de uno en uno; hasta 4 agentes de código en paralelo, uno por carril.

Los tres carriles (**CRM**, **Bot**, **Consola**) no comparten archivos: pueden ir a la vez una vez hecha la tarea T00. La
**E2E** va al final. Cada tarea dice su prueba; ninguna se da por terminada sin ella en verde.

## T00 · Contrato (bloquea a los tres carriles, un solo commit)

- [ ] **T00** `enlaceVirtual`, `playbooks`, `flujos`, rutas y códigos 409 del plan (sección 4). **Archivos:** `contracts/openapi-crm.yaml`,
  `contracts/openapi-conversation.yaml`, `contracts/openapi-chatbot-integration.yaml`, `contracts/events.md`,
  `specs/Draft/012-flujos-por-campana/contracts/recorrido-definicion.schema.json`. **Prueba:** los OpenAPI validan en
  `scripts/verificar.sh`; descripciones con coma o dos puntos entre comillas; el esquema acepta una definición sin `flujos` igual que hoy.

## Carril CRM (Java) — `src/main/java/com/renaser/crm/renaser_crm/`

- [ ] **C-01 (FR-01, FR-09) Migración V69.** **Archivo:** `src/main/resources/db/migration/V69__variables_playbooks.sql` (confirmar que
  V69 sigue libre). **Prueba:** `PruebaDeIntegracion` aplica en H2 y en 15435; campañas y días existentes quedan con nulos; un segundo
  modelo del mismo tipo es rechazado por `uq_campana_playbook`.
- [ ] **C-02 (FR-01, FR-02, FR-06) Enlace de la sesión en el día.** **Archivos:** `attendee/DiaEvento.java`, `shared/ports/Lugar.java`,
  `attendee/LugarDeDia.java`, `campanas/aplicacion/DiasDeCampana.java`, `AltaCampana.java` (`DatosCampana`), `GestionCampanas.java`,
  `ConsultasCampanas.java`, `campanas/web/CampanasAdminController.java`. **Prueba:** IT de campañas: https válido, `http://` y 501
  caracteres → 422 por campo, `PRESENCIAL` con enlace → 422, vacío lo borra, cambiarlo con inscritos es 200 y se audita, aviso del día
  compartido.
- [ ] **C-03 (FR-04, FR-08) Recordatorio con el enlace.** **Archivo:** `scheduling/application/ParametrosPlantilla.java` (+ su test).
  **Prueba:** `ParametrosPlantillaTest`: virtual, mixta, presencial y sin enlace (idéntico al de hoy, byte a byte); `limpio()` sin saltos;
  `EnvioEjecutorIT`: recordatorio programado antes del cambio sale con el enlace nuevo.
- [ ] **C-04 (FR-03, FR-05) Marcador `{{enlace}}` y feed.** **Archivos:** `recorridos/ValidadorRecorrido.java`, `recorridos/DatosDeCampana.java`,
  `RecorridosCampana.java` (donde arma `DatosDeCampana`), `conversationclient/PublicacionesConversacion.java`. **Prueba:** validador: usa
  `{{enlace}}` sin enlace → falta y no publica; con enlace pasa; feed trae `lugar.enlace_virtual` y sin enlace el hash no cambia (reloj fijo).
- [ ] **C-05 (FR-09 a FR-11, FR-15) Playbooks: modelo, catálogo y sembrado.** **Archivos:** `campanas/dominio/Campana.java`,
  `campanas/dominio/TipoDePlaybook.java`, `campanas/aplicacion/CatalogoDePlaybooks.java`, `SembradorDePlaybooks.java`,
  `campanas/web/PlaybooksController.java`, filtros `playbook is null` en `ConsultasCampanas`, listas de eventos y
  `PublicacionesConversacion`. **Prueba:** IT: el sembrado crea dos modelos y es idempotente (dos arranques); `GET /api/admin/playbooks`
  devuelve ocho tipos, dos `disponible`; los modelos no salen en listas, KPIs ni feed; `ModulithTest` en verde.
- [ ] **C-06 (FR-12, FR-13, FR-16, FR-17) Alta desde un playbook.** **Archivos:** `campanas/aplicacion/AltaCampana.java`,
  `recorridos/RecorridosCampana.java` (`copiarBorrador`), `campanas/aplicacion/PublicarCampana.java`. **Prueba:** `AltaCampanaIT`: desde
  modelo gratuito y de pago nace con borrador igual al del modelo, sin ruta activa ni versión publicada; tipo sin contenido → 409 y nada
  creado; publicar el modelo → 409 `campana_de_fabrica`; copiar de una campaña normal sigue copiando solo condiciones y saludo; la
  idempotencia (`Idempotency-Key`) no duplica el borrador.
- [ ] **C-07 (FR-14) Editar el modelo.** **Archivos:** guardas de `RecorridosCampana` si rechazaran eventos archivados. **Prueba:** IT: editar
  el borrador del modelo cambia las campañas **nuevas** y no las ya creadas.
- [ ] **C-08 (FR-18 a FR-22, FR-29) Validación y huella de flujos.** **Archivos:** `recorridos/ValidadorFlujos.java`, `ValidadorRecorrido.java`,
  `Huella.java`. **Prueba:** una prueba por regla de FR-22 (cada rechazo con su mensaje en llano); sin `flujos` la huella es idéntica a
  la de antes (AC-03); con flujos viaja en la versión publicada y vuelve en «volver a versión».
- [ ] **C-09 (FR-26, FR-27) Proxy de simulación, ejecuciones y ejecutar.** **Archivos:** `conversationclient/FlujosDelBot.java`,
  `recorridos/web/FlujosController.java`, doble de prueba `BotFalsoHttp`. **Prueba:** IT: simulación sin escribir nada, ejecuciones con
  teléfono enmascarado, `flujo_apagado` → 409, reintento por revisión del bot, el token nunca sale, auditoría de «ejecutar».
- [ ] **C-10 Contrato y espejo.** Pruebas de contrato del CRM contra `openapi-crm.yaml` y `README` de los módulos tocados. **Prueba:** en verde.
- [ ] **C-11 Suite del carril.** `./mvnw -B -ntp verify` con `pesado.sh`, sin `TEST_CRM_JDBC_URL` (H2, como el CI) y con él (15435). **Prueba:** verde.

## Carril Bot (Python) — `conversation-service/`

- [ ] **B-01 (FR-23) Migración 036.** **Archivo:** `migrations/036_flujos_recorrido.sql` (confirmar que 036 sigue libre; 035 es la de la 038).
  **Prueba:** `tests/integration/test_flujos_migracion.py`: filas de seguimiento previas intactas con `flujo='seguimiento'`, nueva UNIQUE,
  `EVALUADO` admitido, `ENVIADO` sin `envio_id` rechazado, paso 9 admitido y 10 no.
- [ ] **B-02 (FR-03) Marcador `enlace` y datos.** **Archivos:** `dominio/recorridos.py` (`MARCADORES`, `datos_de_campana`). **Prueba:** unit:
  con enlace llena, sin enlace el paso no se envía y se pasa a una persona; `{{enlace_pago}}` no se confunde.
- [ ] **B-03 (FR-18, FR-22) Contrato de flujos.** **Archivos:** `dominio/contrato_flujos.py`, `dominio/contratos.py` (una línea). **Prueba:** unit:
  una por regla de FR-22; una definición sin `flujos` valida y serializa igual que antes (golden de la huella).
- [ ] **B-04 (FR-23, FR-24) Generalizar la agenda sin cambiar la 036.** **Archivos:** `dominio/seguimiento_recorrido.py`, `dominio/politica.py`,
  `dominio/calendario.py`. **Prueba:** las pruebas de la 036 (`test_seguimiento_no_responde.py` y el escenario `seguimiento-recorrido`)
  pasan **sin editarlas**; origen `FLUJO` en política y calendario con su unit.
- [ ] **B-05 (FR-19, FR-23, FR-25) Disparar y ejecutar.** **Archivos:** `dominio/flujos_recorrido.py`, `dominio/recorridos.py`
  (`_abrir_o_retomar`), `workers/recorridos.py`, `workers/main.py`. **Prueba:** integración con Postgres de ensayo: cada disparador inserta
  sus filas una vez (dos veces el mismo hecho = una), espera suma tiempo, condición elige rama, la respuesta no cancela, baja/cierre/atención
  humana sí.
- [ ] **B-06 (FR-24) Reglas por envío.** **Archivo:** `dominio/flujos_recorrido.py`. **Prueba:** integración: texto fuera de 24 h
  `OMITIDO`, plantilla sale, horario → `retry_after`, tope, cuenta pausada, atraso > 2 h.
- [ ] **B-07 (FR-27) Simular y ejecutar.** **Archivos:** `dominio/flujos_recorrido.py` (`simular`), `api/recorridos.py`. **Prueba:** simulación
  no escribe filas ni envía y muestra las dos ramas; ejecutar exige flujo activo en la versión vigente y marca `prueba=true`; `GET ejecuciones`
  pagina y no devuelve teléfonos completos.
- [ ] **B-08 (FR-20) Acciones.** **Archivo:** `dominio/flujos_recorrido.py`. **Prueba:** `ENVIAR_TEXTO` (variante estable), `ENVIAR_PLANTILLA`,
  `ENVIAR_PASO` (botones y movimiento del recorrido), `MARCAR_ETAPA`; `ENVIAR_BIENVENIDA` si el envío es reutilizable, si no queda anotado.
- [ ] **B-09 Suite del carril.** `pesado.sh` con `ruff` y `pytest` (unit, contract, integration). **Prueba:** verde.

## Carril Consola (Angular) — `crm-ui/src/app/`

- [ ] **U-01 (FR-01, FR-02, FR-06) Enlace de la sesión.** **Archivos:** `features/campanas/campana-form.ts`, `core/campanas/campanas-api.ts`, modelos
  de `core/api/models/`. **Prueba:** Vitest: visible solo con Virtual o Mixta, valida https y 500, aviso del día compartido, solo viaja lo que cambió.
- [ ] **U-02 (FR-07) Resumen de variables.** **Archivo:** `features/campanas/variables-campana.ts`. **Prueba:** Vitest: estados lista/falta según
  modalidad y acceso, y que cada «falta» lleva a su lugar de edición.
- [ ] **U-03 (FR-03) Marcador `{{enlace}}`.** **Archivos:** `core/recorridos/recorridos-api.ts`, `core/api/models/recorrido-paso.ts`. **Prueba:**
  `recorridos-api.spec.ts`: vista previa con y sin enlace (`[enlace]`).
- [ ] **U-04 (FR-11, FR-12, FR-16) Empezar desde un playbook.** **Archivos:** `core/playbooks/playbooks-api.ts`,
  `features/eventos/empezar-desde-playbook.ts`, cambio mínimo en `features/eventos/alta-evento.ts`. **Prueba:** Vitest: lista los disponibles y
  los sin contenido en una línea (no clicables), elegir llena condiciones y manda `copiarDe`, el borrador local se conserva, «Faltan».
- [ ] **U-05 (FR-14) Pantalla Playbooks.** **Archivos:** `features/playbooks/playbooks-page.ts`, ruta en `app.routes.ts`. **Prueba:** Vitest: aviso
  de edición antes de abrir el editor del modelo; no hay botón de publicar.
- [ ] **U-06 (FR-27, FR-28) Automatizaciones.** **Archivos:** `features/campanas/conversacion-bot/automatizaciones.ts` (+ pestaña en
  `conversacion-bot.ts`, sin pasar de ~850 líneas), `core/recorridos/flujos-api.ts`. **Prueba:** Vitest: crear flujo, agregar espera, condición con
  dos ramas y acciones, errores del validador por paso, encender y apagar, «Simular» muestra el rastro, «Ejecutar» pide confirmación y está
  deshabilitado con el flujo apagado, ejecuciones sin teléfonos completos.
- [ ] **U-07 Suite del carril.** `npm test` y `ng build` con `pesado.sh`, y accesibilidad básica. **Prueba:** verde.

## E2E y cierre (después de los tres carriles)

- [ ] **E-01 (AC-01, AC-02, AC-04) Escenario `variables-playbooks-flujos`.** **Archivo:** `conversation-service/tools/probar_integracion_crm.py`
  (`probar_variables_playbooks_flujos` y la rama `["variables-playbooks-flujos"]`), casos V1 a V11 del plan, evento gratuito y de pago, bases
  15434/15435, canal falso. **Prueba:** `python conversation-service/tools/probar_integracion_crm.py variables-playbooks-flujos` termina en `APROBADO`.
- [ ] **E-02 (AC-01) Playwright de la consola.** **Archivo:** `e2e/playwright/tests/variables-playbooks-flujos.spec.ts` y `correr-grupos.sh`.
  **Prueba:** `e2e/playwright/correr-grupos.sh` en verde: alta desde playbook, cambio del enlace, flujo de prueba con «Probar».
- [ ] **E-03 (AC-09) No romper lo que ya funciona.** Inscripción desde landing, QR, check-in, recordatorios y seguimiento de la 036, en evento
  gratuito y de pago (escenarios existentes). **Prueba:** sin diferencias.
- [ ] **E-04 (AC-03, AC-05, AC-06, AC-07) Verificación independiente.** `pesado.sh scripts/verificar.sh` en 0; el agente `verificador` revisa que V69 y 036 solo
  agreguen, que no haya textos de playbook ni de marca en el código, que la huella no cambie sin `flujos` y que las campañas con «Valeria» no
  cambien. **Prueba:** informe sin hallazgos abiertos.
- [ ] **E-05 (AC-08) Videos.** Uno por requisito (C5, C4, R4), máximo 2 minutos, con la prueba pasando.
- [ ] **E-06 Registros y PR.** `.arnes/PROGRESO.md`, `.arnes/funcionalidades.json` y evidencia en el PR; Ricardo aprueba y fusiona. Las respuestas de Kelin
  (Q4, Q5 y las nuevas de `spec.md`) se registran como aclaración; cuando lleguen los textos de un playbook se siembra su modelo sin tocar código.

## Dependencias entre tareas

- T00 → todos los carriles.
- CRM: C-01 → C-02 → C-03 y C-04; C-01 → C-05 → C-06 → C-07; C-08 → C-09; C-10 y C-11 al final.
- Bot: B-01 → B-04 → B-05 → B-06 y B-08; B-02 y B-03 independientes (B-03 antes de B-05); B-05 → B-07; B-09 al final.
- Consola: U-01 → U-02; U-03, U-04 → U-05; U-06 después de C-08/C-09 en contrato; U-07 al final.
- E-01 a E-06 esperan a los tres carriles. Orden de despliegue: bot (036) → CRM (V69) → consola.
