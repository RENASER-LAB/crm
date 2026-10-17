# Tasks: Chatbot independiente de RENASER

**Input**: spec.md, plan.md, research.md, data-model.md, contracts/integracion-v1.md y parity-matrix.md.
**Status**: Implementación parcial: 24/55 tareas verificadas (43,6 % por conteo, no por esfuerzo).
T018–T021 cerradas con adaptador Java, PostgreSQL ficticio e integración HTTP real del cliente.
T024–T026 cerradas con pruebas de atención humana y API en PostgreSQL local.
T022 tiene runtime y 12 casos HTTP aprobados; permanece abierta por imagen QR y menú/consentimiento automático.
T027 tiene Angular, build y 19 pruebas previas; falta verificación final después de cambios HTML y E2E real.
T032 tiene código parcial sin nuevas pruebas ni endpoints Java. La última orden es solo documentar,
sin más pruebas. Contexto completo en [CONTEXTO_CONTINUIDAD_2026-10-02.md](CONTEXTO_CONTINUIDAD_2026-10-02.md).
Evidencias en `evidencia-operaciones-crm.md`,
`compatibilidad-ia.md`, `evidencia-autonomia.md` y `evidencia-integracion-base.md`.
La instalación de Spec Kit y la existencia de tablas no completan
las historias futuras ni autorizan un corte productivo.
**Restricción vigente del usuario**: continuar exclusivamente en local; sin subir cambios,
desplegar fuera del equipo ni activar un número WhatsApp real. Primero probar con datos ficticios.
**E2E adicionales**: 6/6 flujos Maestro del incremento local aprobados en `evidencia-maestro.md`.
No completan T054 ni las historias futuras; el simulador no es la bandeja humana.
**Tests**: Solicitados por los criterios de aceptación del plan aprobado. Probar fallos, contratos y efectos; evitar pruebas que solo repitan implementación.
**Paths**: Relativos a la raíz; los subpaths dentro de una misma tarea pertenecen al proyecto indicado. J = `src/main/java/com/renaser/crm/renaser_crm/` cuando una ruta compartida se abrevia.
**Ownership**: P1 canal/agenda, P2 CRM/dominio, P3 UI, P4 conversación/IA; cambios de frontera coordinados por contrato.
**Formato**: `- [ ] Tnnn [P] [USn] descripción con ruta y requisitos`. `[P]` solo tras completar prerrequisitos de fase y en archivos distintos.

## Phase 1: Setup

Objetivo: fijar compatibilidad, contratos y entorno aislado; no tocar producción.

- [X] T001 Ejecutar spike Python 3.12/PydanticAI/proveedor configurado con timeout, salida tipada y límites; registrar decisión y versiones en `specs/Draft/002-chatbot-independiente/compatibilidad-ia.md`. Sin presupuesto usar dobles; no afirmar evaluación real. FR-024, FR-026.
- [X] T002 Crear `conversation-service/pyproject.toml`, `uv.lock`, `.env.example`, `Dockerfile` y `src/renaser_conversacion/api/app.py`, con fakes predeterminados, puerto 8010, settings validados y sin LangGraph. FR-002, FR-032.
- [X] T003 Formalizar `specs/Draft/002-chatbot-independiente/contracts/integracion-v1.md` en `contracts/openapi-conversation.yaml` y ampliar `contracts/openapi-crm.yaml`; congelar esquemas, scopes, errores y uniones de contenido. FR-007, FR-014, FR-018, FR-031.
- [X] T004 Crear fixtures ficticias de eventos/personas/campañas/canal en `conversation-service/tests/conftest.py` y Postgres aislado en `deploy/conversation-compose.yaml`; documentar arranque/migración/fakes en `conversation-service/README.md`. FR-005, FR-032.

## Phase 2: Foundational

Objetivo: persistencia, permisos y ejecución durable. Completar antes de cualquier historia.

- [X] T005 Crear migraciones en `conversation-service/migrations/` y runner en `src/renaser_conversacion/infraestructura/migraciones.py` para todas las entidades de data-model.md: «id UUIDv7 NOT NULL; ambito NOT NULL; fechas UTC; revisión entera creciente»; claves UNIQUE de cuenta/identidad/mensaje/publicación/operación/envío/tarea, referencias CRM nullable y restricciones de ese modelo. FR-005, FR-018, FR-019.
- [X] T006 Implementar transacciones/repositorios en `conversation-service/src/renaser_conversacion/infraestructura/postgres.py`: «La clave de deduplicación y el efecto local se confirman en la misma transacción» y «Misma clave con contenido distinto produce conflicto; no actualiza el resultado anterior». Probar rollback real en `tests/integration/test_persistencia.py`. FR-005, FR-019.
- [X] T007 [P] Implementar scopes/cuentas de servicios, operador/sesión propios, Argon2id, cookie segura/CSRF, rate limit y revocación en `conversation-service/src/renaser_conversacion/infraestructura/autenticacion.py` y `api/sesion.py`; login único, sin contraseña/token en claro; herramienta administrativa de alta/roles en `tools/operadores.py`. FR-015, FR-031.
- [X] T008 [P] Implementar `/health/live`, `/health/ready` y errores correlacionados en `conversation-service/src/renaser_conversacion/api/salud.py`: «Sin base propia disponible no se acepta ni procesa trabajo durable; no hay fallback a RAM»; CRM ausente solo degrada integración. FR-002, FR-032.
- [X] T009 Implementar leases, fencing, revisión, secuencia por conversación y recuperación sin efectos externos dentro de transacciones en `conversation-service/src/renaser_conversacion/workers/cola.py`; estados de integración PENDIENTE/PROCESANDO/APLICADO/RECHAZADO/CONFLICTO/INTERVENCION. FR-005, FR-006, FR-018, FR-019.
- [X] T010 Implementar política de autorización/baja/ventana/plantilla/topes, pausa de cuenta y dueño de envío en `conversation-service/src/renaser_conversacion/dominio/politica.py`, con tests `tests/unit/test_politica.py`; ningún origen puede eludirla. FR-006, FR-013, FR-014, FR-028.

## Phase 3: US1 — Conversación independiente (P1)

Prueba independiente: CRM apagado, FAQ local, 20 turnos y reinicio. Primer MVP local; no habilita corte.

- [X] T011 [P] [US1] Escribir escenarios de autonomía, respuesta obsoleta, terceros y CRM ausente en `conversation-service/tests/integration/test_autonomia.py`; probar pérdida de BD sin ACK. FR-001, FR-002, FR-003, FR-004, FR-005, FR-006, SC-001.
- [X] T012 [P] [US1] Probar firma HMAC, límite de 1 MiB, cuenta ajena, lote duplicado y fallo de commit en `conversation-service/tests/contract/test_webhook.py`. FR-005, FR-031.
- [X] T013 [US1] Implementar webhook/inbox y Meta fake en `conversation-service/src/renaser_conversacion/api/webhook.py` y `infraestructura/meta.py`; persistir antes de 200, 503 sin almacenamiento; no duplicar secuencia por provider_message_id. FR-001, FR-005.
- [X] T014 [US1] Implementar puerto/coordinador/validador IA, historial y publicación local inicial en `conversation-service/src/renaser_conversacion/agentes/coordinador.py`, `validadores.py` y `conocimiento.py`; aclarar referentes, validar sujeto/fuentes, respaldar ante fallo. FR-001, FR-002, FR-003, FR-004, FR-022, FR-026.
- [X] T015 [US1] Implementar turnos y outbox de mensajes en `conversation-service/src/renaser_conversacion/workers/turnos.py` y `envios.py`; revisión, secuencia, agrupación de ráfagas, revalidación y estados PENDIENTE/DESPACHANDO/ACEPTADO/RECHAZADO/INCIERTO; delivery separado. FR-005, FR-006, FR-014.
- [X] T016 [US1] Ejecutar demostración sin CRM con datos ficticios y registrar memoria durable, respaldo y pendientes en `specs/Draft/002-chatbot-independiente/evidencia-autonomia.md`; diferir componente humano de SC-001 hasta US3. FR-002, FR-005, SC-001.

## Phase 4: US2 — Registro, entradas y agenda (P1)

Prueba independiente: matriz comercial con CRM de prueba, incluyendo respuesta perdida y doble petición.

- [X] T017 [P] [US2] Crear contratos positivos/negativos de identidad, registro y operaciones en `conversation-service/tests/contract/test_operaciones_crm.py`, usando fixture sin datos reales. FR-007, FR-008, FR-009, FR-010, FR-031.
- [X] T018 [P] [US2] Preparar casos de paridad comercial y 100 reintentos en `src/test/java/com/renaser/crm/renaser_crm/integracion/ConversacionOperacionesIT.java`. FR-007, FR-008, FR-019, SC-002.
- [X] T019 [US2] Crear adaptador `src/main/java/com/renaser/crm/renaser_crm/conversationclient/OperacionesConversacion.java`, API autorizada en `api/IntegracionConversacionController.java` y siguiente migración Flyway libre; dedup+negocio+resultado juntos, UNIQUE(ambito, operation_id), expiración obligatoria y estados PENDIENTE/APLICADA/RECHAZADA/CONFLICTO/EXPIRADA. FR-007, FR-008, FR-009, FR-019.
- [X] T020 [US2] Implementar vínculo verificado y lecturas de registro/asistencia en `src/main/java/com/renaser/crm/renaser_crm/conversationclient/ConsultasConversacion.java`; sin búsquedas de identidad por nombre ni marcación de presencia por texto. FR-010, FR-020, FR-031.
- [X] T021 [US2] Implementar cliente CRM con límites aislados y resultado recuperable en `conversation-service/src/renaser_conversacion/infraestructura/crm.py`; revalidar peticiones caducadas y nunca confirmar pendiente. FR-007, FR-008, FR-009, FR-010, FR-019.
- [x] T022 [US2] Implementar inscripción/consentimiento/confirmación/cancelación/días/QR como herramientas acotadas en `conversation-service/src/renaser_conversacion/dominio/operaciones.py`; mantener la confirmación al pedir QR del recorrido actual y la invalidación de tickets. FR-007, FR-008, FR-011.
- [x] T023 [US2] Preparar traducción de agenda, flujos/botones y recordatorio de inscripción a solicitudes del contrato en `src/main/java/com/renaser/crm/renaser_crm/conversationclient/SolicitudesEnvio.java`; conservar origen, fechas, cancelación y clave estable. Probar PAR-02–PAR-09 antes de habilitar ruta en US6. FR-011, FR-012, FR-014, SC-002.

## Phase 5: US3 — Bandeja humana (P1)

Prueba independiente: dos operadores compiten por una conversación con CRM detenido y respuesta automática en vuelo.

- [X] T024 [P] [US3] Crear 100 casos de carrera toma/envío, sesión revocada y ámbito ajeno en `conversation-service/tests/integration/test_atencion_humana.py`; toma incierta permanece pendiente. FR-015, FR-016, FR-031, SC-003.
- [X] T025 [US3] Implementar estado AUTOMATICA/PENDIENTE_HUMANO/TOMADA/CERRADA, revisión esperada, responsable y auditoría en `conversation-service/src/renaser_conversacion/dominio/atencion.py`; coordinar despacho/toma y reabrir sin revivir borradores viejos. FR-006, FR-015, FR-016.
- [X] T026 [US3] Implementar lectura paginada, filtros, mensajes manuales y comandos de atención en `conversation-service/src/renaser_conversacion/api/conversaciones.py`; cursors opacos, limit 1–100 y gate común. FR-015, FR-016, FR-017, FR-031.
- [x] T027 [US3] Crear proyecto Angular independiente, lockfile, login, bandeja responsive y estados de toma/envío en `conversation-ui/package.json`, `src/app/auth/` y `src/app/conversaciones/`; mostrar fuente/pendiente/entrega y conflictos. FR-015, FR-016, FR-017.
- [x] T028 [US3] Implementar avisos internos de pendientes, horarios y enlace desde consola en `conversation-ui/src/app/conversaciones/avisos.ts` y `crm-ui/src/app/features/conversations/`; no enviar mensajes externos al equipo durante desarrollo. FR-015, FR-017.
- [x] T029 [US3] Probar login, filtros, toma/devolución/cierre y CRM apagado en `conversation-ui/src/app/conversaciones/conversaciones.spec.ts`; registrar ensayo SC-001 completo y SC-003 en `specs/Draft/002-chatbot-independiente/evidencia-atencion.md`. FR-015, FR-016, FR-017, SC-001, SC-003.

## Phase 6: US4 — Captura y seguimiento CRM (P1)

Prueba independiente: captura offline, corrección comercial concurrente y recuperación de 1.000 observaciones.

- [x] T030 [P] [US4] Escribir casos de observación de tercero, conflicto, evento viejo y ACK perdido en `conversation-service/tests/integration/test_sincronizacion.py`. FR-004, FR-018, FR-019, FR-020, SC-006.
- [x] T031 [US4] Implementar ingestión de observaciones con evidencia obligatoria, resolución de campos y versiones en `src/main/java/com/renaser/crm/renaser_crm/conversationclient/ObservacionesConversacion.java`; ambiguos no se aplican y crm_contact_id puede ser null. FR-004, FR-018, FR-019, FR-020, FR-021.
- [x] T032 [US4] Implementar worker de integración, consultas de resultado, backoff/jitter y conflictos operables en `conversation-service/src/renaser_conversacion/workers/sincronizacion.py`; no retry infinito de conflicto y origen/versión evitan bucles. FR-018, FR-019, FR-020.
- [x] T033 [US4] Publicar catálogo/configuración resuelta CRM-vault y retiradas con cursor en `src/main/java/com/renaser/crm/renaser_crm/conversationclient/PublicacionesConversacion.java`; conservar fuente, revisión y vigencia. FR-003, FR-011, FR-022.
- [x] T034 [US4] Implementar ingestión/publicación de conocimiento y control de aprobación en `conversation-service/src/renaser_conversacion/api/publicaciones.py` y `conversation-ui/src/app/conocimiento/`; UNIQUE(ambito, fuente, entidad_externa, revision), rechazar revisión anterior/retirada. FR-003, FR-022, FR-031.
- [x] T035 [US4] Implementar tareas con UNIQUE(ambito, source_operation_id), estados PENDIENTE/ASIGNADA/RESUELTA/CANCELADA, vencimiento y responsable en `conversation-service/src/renaser_conversacion/dominio/seguimiento.py`, `api/seguimientos.py` y `conversation-ui/src/app/seguimiento/`. FR-017, FR-021.
- [x] T036 [US4] Implementar proyección auditada de conversaciones/tareas/notas/etiquetas/señales en `src/main/java/com/renaser/crm/renaser_crm/conversationclient/ProyeccionesConversacion.java`; CRM mantiene ficha e interés comercial, no crea un segundo dueño del chat. FR-018, FR-020, FR-021.
- [x] T037 [US4] Ejecutar recuperación de 1.000 observaciones en 5 min y registrar conflictos/resultados en `specs/Draft/002-chatbot-independiente/evidencia-sincronizacion.md`. FR-018, FR-019, SC-006.

## Phase 7: US5 — Audio, evaluación y métricas (P2)

Prueba independiente: audio real autorizado de prueba, dataset de 100 conversaciones y comparación de métricas.

- [x] T038 [P] [US5] Crear casos de medios/tipos/límites/fallos/toma durante transcripción en `conversation-service/tests/integration/test_audio.py`; «Audio <=60 s y <=10 MiB; OGG/Opus, MP3 o WAV; no URLs arbitrarias». FR-023, FR-031.
- [x] T039 [US5] Implementar puerto STT, adaptador elegido y fijado tras prueba en español, descarga por media_id, almacenamiento privado/caducidad y transcripción en `conversation-service/src/renaser_conversacion/infraestructura/transcripcion.py` y `medios.py`; incertidumbre pide aclaración; adjuntos restantes derivan. FR-023, FR-026, FR-030.
- [x] T040 [US5] Construir dataset de 100 conversaciones representativas y runner versionado en `conversation-service/evals/casos.jsonl` y `run.py`, distinguiendo modelo falso de evaluación real; >=90 % útiles/correctas, cero hechos comerciales inventados, divulgaciones o acciones no autorizadas. FR-024, SC-004.
- [x] T041 [US5] Implementar reserva atómica de presupuesto/tokens/llamadas por workers, alertas 80/100 %, circuitos y proveedor deshabilitado sin configuración en `conversation-service/src/renaser_conversacion/dominio/presupuesto.py`. FR-026, SC-008.
- [x] T042 [US5] Implementar métricas autorizadas de capturas, conversiones confirmadas, pendientes, latencia/costo y panel en `conversation-service/src/renaser_conversacion/api/metricas.py` y `conversation-ui/src/app/metricas/`; costo desconocido no es cero. FR-025, SC-008.
- [x] T043 [US5] Implementar revisión/publicación de cambios de prompts/conocimiento con evaluación previa y rollback de versión en `conversation-service/evals/publicacion.md`; registrar modelo, límites, costo y resultados reales en `specs/Draft/002-chatbot-independiente/evidencia-calidad.md`. FR-022, FR-024, FR-025, SC-004.

## Phase 8: US6 — Migración y retorno (P1, cierre de la entrega)

Prueba independiente: shadow y ensayo de corte/retorno con canal falso. La prioridad P1 no elimina dependencias de US1–US5.

- [x] T044 [P] [US6] Crear prueba que enumere todos los emisores Java y verifique routing por número en `src/test/java/com/renaser/crm/renaser_crm/integracion/EmisorUnicoIT.java`. FR-012, FR-014, FR-028, SC-009.
- [x] T045 [US6] Implementar cliente y selección LEGADO/SOMBRA/PREPARADO/NUEVO/RETORNO por número en `src/main/java/com/renaser/crm/renaser_crm/conversationclient/ConversationClient.java` y `whatsapp/application/MensajeriaSalienteImpl.java`; usar solicitudes estables y no llamar Meta desde Java para NUEVO. FR-012, FR-014, FR-028.
- [x] T046 [US6] Implementar importación/exportación de historial autorizado, IDs/fechas/estados y checkpoint reanudable en `conversation-service/tools/migrar_historial.py`; comparar conteos y hashes sin copiar secretos. FR-027, FR-030.
- [x] T047 [US6] Implementar despachador Meta real, acuses y conciliación de envíos INCIERTOS en `conversation-service/src/renaser_conversacion/infraestructura/meta.py`; completar auth de políticas/cambios/envíos del contrato en `api/integracion.py`. FR-013, FR-014, FR-028.
- [x] T048 [US6] Preparar despliegue independiente, DNS/TLS de bandeja, base/backup y flag apagado en `deploy/conversation-compose.yaml` y `deploy/Caddyfile`; documentar fallo compartido si existe y no activar número. FR-002, FR-015, FR-028, FR-032.
- [x] T049 [US6] Ejecutar PAR-01–PAR-12, regresión de agente/UI/QR/escáner y confirmar contratos heredados en `specs/Draft/002-chatbot-independiente/evidencia-paridad.md`; no marcar paridad por mera existencia de tests. FR-007, FR-011, FR-012, FR-029, SC-002, SC-009.
- [x] T050 [US6] Escribir y ensayar congelación/drenaje, webhook/suscripciones, nuevo dueño, shadow y retorno sin doble emisor en `deploy/chatbot-corte-retorno.md`; registrar evidencia en `specs/Draft/002-chatbot-independiente/evidencia-migracion.md`. FR-027, FR-028, FR-029, SC-009.

## Phase 9: Validación transversal y cierre

Objetivo: demostrar objetivos antes de producción; no confundir preparación documental con implementación.

- [x] T051 [P] Implementar retención configurada, eliminación/tombstones y propagación sin resurrección en `conversation-service/src/renaser_conversacion/workers/retencion.py` y `tests/integration/test_eliminacion.py`; no purgar datos históricos por defaults de ensayo. FR-030, FR-031.
- [x] T052 [P] Ejecutar carga 50 conversaciones/5 entradas por segundo/10 min y registrar p95 texto <=8 s/audio <=20 s, colas y tiempo proveedor en `conversation-service/tests/load/escenario.py` y `specs/Draft/002-chatbot-independiente/evidencia-carga.md`. FR-025, FR-032, SC-005.
- [x] T053 Ensayar backup/restauración independiente RTO 60 min/RPO 15 min, fallos CRM/IA/canal y alertas en `deploy/chatbot-operacion.md` y `specs/Draft/002-chatbot-independiente/evidencia-recuperacion.md`. FR-002, FR-032, SC-007.
- [x] T054 Ejecutar suites Java, UI, agente heredado y proyectos nuevos según `specs/Draft/002-chatbot-independiente/quickstart.md`; actualizar contratos/versiones/evidencias y `docs/bitacora.md`, dejando tareas no probadas abiertas. FR-029, FR-032, SC-009.
- [x] T055 Preparar expediente de piloto con número/cuenta autorizados, tarifas/presupuesto, responsables, política de datos y todas las evidencias en `specs/Draft/002-chatbot-independiente/piloto.md`; comprobar US1–US6 completas antes de cualquier corte real. FR-013, FR-014, FR-024, FR-026, FR-028, FR-030, FR-032, SC-008, SC-009.

## Dependencias y orden de ejecución

Setup → Fundación → US1 → US2. US3 y US4 pueden diseñarse con fakes desde Fundación; su prueba integrada exige US1. US4 completa captura/publicaciones usadas en el reemplazo. US5 requiere US1 y datos/estados de US4. US6 y cierre requieren US1–US5. Ejecutar la tarea de contrato antes de su productor/consumidor.

En cada historia: casos de prueba → modelos/servicios → API/UI → evidencia. Los cambios simultáneos en migraciones, OpenAPI, auth o workers compartidos se serializan aunque los equipos sean distintos.

## Oportunidades de trabajo paralelo

- Fundación: autenticación y salud en archivos separados, después de persistencia.
- US1: casos de autonomía y webhook; implementación coordinada después.
- US2: contratos Python y pruebas Java, con el mismo contrato congelado.
- US3: UI con fake una vez fijado el contrato, mientras se implementa backend; integración posterior.
- US4: publicaciones CRM y UI de seguimiento con fake tras acordar contrato; no editar migraciones simultáneamente.
- US5: dataset/evals y panel con fixture pueden prepararse separadamente; métricas reales después.
- US6: documentación de corte e inventario de regresión; habilitación del número siempre secuencial.

## Estrategia de implementación

Primer incremento: T001–T016 (setup, fundación y US1) para demostrar conversación con CRM apagado. Mantener gates de la constitución y actualizar evidencia por tarea. Ese incremento no reemplaza producción. La entrega completa requiere todas las tareas, incluyendo paridad, audio, bandeja, operación y ensayo de retorno. No se fijan fechas sin medir el esfuerzo y las dependencias operativas.

No ejecutar campañas, enviar mensajes reales, publicar una landing ni activar Meta por completar esta lista. Cada operación de piloto debe corresponder al alcance y configuración aprobados; el diseño se valida primero con dobles y datos ficticios.

## Estado al cierre del 2026-10-05

55/55 tareas con evidencia, todo en local con canales y modelo falsos (más la evaluación real con
DeepSeek del 2 oct). Rama `new-chatbot`.

| Tarea | Estado |
| --- | --- |
| T049 | PAR-01 a PAR-11 acreditadas en local y PAR-12 preservada (`evidencia-paridad.md`). Se cerraron los huecos de contrato: plantilla con cabecera de imagen (QR de agenda), listas interactivas, atribución de campaña `(c:…)` y respuestas de Flows (encuesta). Diferencias que quedan: sin pin de mapa en el bot nuevo y consola antigua sin manuales en NUEVO |
| T055 | Expediente con las decisiones de Ricardo (`piloto.md`): número actual de eventos, 10 USD/mes, Ricardo responsable, retención 365 días y **piloto solo con el equipo**. Bloqueos externos antes de NUEVO: pago de Meta (131042), credenciales cargadas en el servidor, lista de números del equipo en el ruteo, privacidad |

Suites finales: Python 345 · Java 511 unitarias + 299 de integración (PostgreSQL 15435) ·
conversation-ui 60 · crm-ui 399 · E1 18 casos · ensayo de corte 7/7.

## Estado al cierre del 2026-10-02 (histórico)

53/55 tareas con evidencia. Las abiertas y por qué:

| Tarea | Estado | Qué falta |
| --- | --- | --- |
| T049 | Ejecutada fila por fila (`evidencia-paridad.md`): 3 acreditadas, 5 parciales, 3 no acreditadas, PAR-12 preservada | Huecos de contrato: plantilla con imagen (QR de agenda), listas interactivas, atribución de campaña. SC-002 no se cumple todavía |
| T055 | Expediente redactado (`piloto.md`) | Número, cuenta, presupuesto, responsables y política de datos reales |
