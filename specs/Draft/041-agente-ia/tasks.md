# Tareas: R10 a R18 · agente con IA (spec 041)

Un commit por pieza terminada (qué hace, a qué afecta y por qué se decidió), **sin atribución**, en español de Perú, con el ID del
requisito en el título. Nada se prueba en el número real ni con clientes. Lo pesado va con `~/.config/renaser-e2e/herramientas/pesado.sh`
y de uno en uno; hasta 4 agentes de código en paralelo, uno por carril. **Nada de la landing ni de postulantes.** Puertos
5433/5434/8080/4200 prohibidos. Todo queda **apagado por defecto**; ningún número real se enciende sin Ricardo.

Los cuatro carriles —**Bot**, **Agent-service**, **CRM**, **Consola**— **no comparten archivos**: pueden ir a la vez una vez hecha T00.
**E2E y evals** van al final. Cada tarea dice su prueba; ninguna se da por terminada sin ella en verde. Lo que depende de Kelin
(documento, 50 casos, textos) o de Ricardo (suscripción, sesión aparte, clave para excedentes) es **dato o configuración**: nada se decide
por ellos en el código. El modelo falso es el que corre en CI; el modelo real (ChatGPT) solo con permiso de Ricardo.

## T00 · Contrato y esqueleto (bloquea a los cuatro carriles, un solo commit)

- [ ] **T00** Rutas, esquemas, motivos y scopes del plan (§3.1, §5.1, §10) y esqueleto de módulos vacíos. **Archivos:**
  `contracts/openapi-agent.yaml` (nuevo si no existe uno del servicio; si existe, se amplía), `contracts/openapi-crm.yaml`,
  `contracts/openapi-chatbot-integration.yaml`, `contracts/openapi-conversation.yaml`, `contracts/events.md` (sin cambios, se comprueba).
  **Prueba:** los OpenAPI validan en `scripts/verificar.sh`; descripciones con coma o dos puntos **entre comillas**; una publicación
  `marca:<id>` sin `agente` sigue válida; el lector del bot tolera el tipo de publicación `DOCUMENTO`; confirmar con
  `git fetch -q origin && git ls-tree --name-only origin/main conversation-service/migrations/ src/main/resources/db/migration/` que 038 y V72
  siguen libres.

## Carril Agent-service (Python) — `agent-service/`

- [ ] **A-01 (FR-46, FR-48) Esquemas y ruta.** **Archivos:** `src/event_agent/agents/conversacion/schemas.py`, `src/event_agent/api/routes.py`
  (solo la ruta nueva y el `X-Agente-Token`), `src/event_agent/schemas.py` (solo si hace falta un tipo compartido). **Prueba:**
  `tests/test_conversacion_api.py`: 401 sin token; 422 con entrada que no vale; 200 con `disponible=false` y motivo cerrado ante cualquier
  fallo; `extra="forbid"`; `fuentes` fuera del contexto → `salida_invalida`; 9 burbujas → inválido.
- [ ] **A-02 (FR-63, FR-14, FR-65) Prompts y delimitadores.** **Archivos:** `agents/conversacion/prompts.py`. **Prueba:** unit: el texto del
  lead va **solo** entre `<<LEAD>>` y `<<FIN_LEAD>>`, aunque contenga esos marcadores (se neutralizan); el sistema no incluye teléfonos ni ids;
  el canario está en el sistema; las reglas del Encargo (precio del programa, resultados, ser asistente, pagos, delicados, fuentes) están
  escritas; golden del prompt con contenido de ejemplo neutro.
- [ ] **A-03 (FR-46) Llamada a Codex para el chat.** **Archivos:** `agents/conversacion/graph.py`, `proveedores/seleccion.py` (cambio mínimo:
  `crear_proveedor_chat`, `Motivo.SATURADO`, `AGENTE_CHAT_RESPALDO_SATURACION`), `proveedores/base.py` (solo el motivo nuevo),
  `src/event_agent/settings.py` (variables `AGENTES_CHAT_*`, `AGENTE_CHAT_*`, `AGENTE_TOKEN`). **Prueba:** `tests/test_conversacion_proveedor.py`:
  sesión propia (`AGENTES_CHAT_CODEX_HOME`) con candado propio (un reporte en curso no bloquea al chat); esfuerzo del chat distinto del del
  analista; `timeout` no reintenta; sin sesión / vencida / límite reintenta **una vez** con la clave **con el tiempo que queda**; entorno de
  Codex **sin** claves (se reutiliza `entorno_codex`); verificar con `codex exec --help` si existe `--output-schema` y dejarlo anotado.
- [ ] **A-04 (FR-48, FR-49) Admisión, cola y pausa por límite.** **Archivos:** `agents/conversacion/despacho.py`. **Prueba:** unit con reloj
  falso: promedio móvil del servicio, `espera_estimada` y rechazo `saturado` en < 100 ms cuando no cabe; cola máxima 3; FIFO; límite del plan →
  pausa de 30 min con respuesta inmediata `limite_plan` y rearme con **una** petición; `/health.agente_chat` sin secretos.
- [ ] **A-05 (FR-39, FR-40, FR-43, FR-58, FR-59, FR-62, FR-63) Guardas del servicio.** **Archivos:** `agents/conversacion/guards.py`.
  **Prueba:** unit con tablas de casos: informativa sin fuente → descartada; cifra que no está en el contexto → descartada; monto distinto del
  de la entrada → descartado; frases de garantía; «no soy un bot»; «recibimos tu pago»; canario en una burbuja → `fuga_de_prompt`; cada una
  con su `motivo=guarda:<cual>`; falsos positivos: «S/ 30.00» publicado pasa, «a las 6 p. m.» presente en el contexto pasa.
- [ ] **A-06 (FR-57) Doble falso determinista del chat.** **Archivos:** `proveedores/falso_chat.py`, `proveedores/falso.py` (solo registrar el
  modo). **Prueba:** unit: cada marcador devuelve su salida (bueno y **malo a propósito**: inventa, promete, niega ser bot, valida pago, filtra
  el canario, pide una herramienta desconocida, pide 20 burbujas, tarda N s, lanza error); sin marcador, una respuesta conversacional breve
  que **usa el perfil y el historial** (para A2); sin red.
- [ ] **A-07 (FR-52, FR-53) Medición de latencia.** **Archivos:** `tools/medir_latencia_chat.py`, `deploy/agentes-suscripcion.md` (sección «Chat de
  ventas»: sesión aparte, variables, qué hacer si llega al límite). **Prueba:** con el falso (esperas simuladas de 3, 8 y 25 s) informa p50/p95, `saturado`
  y `timeout` con C = 1, 2, 3, 5, 10 y sale ≠ 0 si el p95 con C = 3 pasa de 20 s; **con ChatGPT real solo con permiso de Ricardo** y su
  salida se pega en el PR (no se commitea con datos de la cuenta).
- [ ] **A-08 Suite del carril.** `pesado.sh` con `ruff` y `pytest` (`agent-service`), sin red y sin sesión de ChatGPT. **Prueba:** verde.

## Carril Bot (Python) — `conversation-service/src/renaser_conversacion/`

- [ ] **B-01 (FR-01, FR-18, FR-23, FR-50, FR-53) Migración 038.** **Archivo:** `migrations/038_agente_ia.sql` (confirmar que 038 sigue libre;
  la 037 es de la 040). **Prueba:** `tests/integration/test_agente_migracion.py`: aplica sobre 037; `cuenta_canal` y `envio` existentes
  intactos (agente apagado, espera 8, `no_antes_de` nulo); `UNIQUE(ambito, idempotency_key)` rechaza la acción repetida; el CHECK rechaza
  una herramienta undécima; `agente_vip_ofrecido` admite una sola fila por persona y evento.
- [ ] **B-02 (FR-23, FR-24) Despacho con hora de salida.** **Archivos:** `workers/envios.py` (el `SELECT` y su orden), `infraestructura/meta.py` y
  `infraestructura/ycloud.py` (`escribiendo`, mejor esfuerzo). **Prueba:** unit/integración: un envío con `no_antes_de` futuro no sale y uno
  vencido sí, en orden; con `no_antes_de` nulo **idéntico** a hoy (pruebas existentes sin editarse); el cuerpo del indicador de escritura
  hacia Meta y YCloud (golden); sin soporte, no hace nada y no falla.
- [ ] **B-03 (FR-21, FR-22, FR-26) Burbujas.** **Archivos:** `dominio/agente_burbujas.py`. **Prueba:** unit y propiedad (Hypothesis o tabla grande):
  ninguna burbuja con más de 3 líneas ni 300 caracteres; línea larga se parte en espacio; listas con viñetas pasan a frases; máximo 5; pausa
  entre 2 y 6 s, proporcional al largo y con variación acotada; primera burbuja ≥ 2 s; entrada vacía o solo espacios no produce burbujas.
- [ ] **B-04 (FR-39, FR-40, FR-43, FR-58, FR-59, FR-60, FR-62, FR-63) Guardas del bot.** **Archivos:** `dominio/agente_guardas.py`.
  **Prueba:** unit: las mismas tablas que A-05 **repetidas aquí** (el bot no confía en el servicio); cifras ⊆ contexto con tildes, separadores de
  miles, «6 p. m.» y «18:00»; el delicado se detecta en `calificar.notas` y en `pasar_a_humano.resumen`; «ya pagué» nunca lo confirma.
- [ ] **B-05 (FR-11, FR-14, FR-15, FR-16, FR-65) Contexto.** **Archivos:** `dominio/agente_contexto.py`. **Prueba:** unit: historial de la persona en
  **todos** los números de la marca (C8) y no de otra marca; orden estable; «ayer», «hace 3 días» con reloj fijo; tope de 24 000 caracteres:
  entran los más recientes y siempre el primer mensaje y el perfil; selección de ≤ 5 piezas del cerebro con `siempre` primero, sin tildes ni
  mayúsculas; **sin teléfono, DNI, id interno ni secreto** (lista blanca, prueba de que un campo extra del turno **no** pasa); `pregunta_si_es_bot`
  y `sospechoso`.
- [ ] **B-06 (FR-27 a FR-38) Las 10 herramientas.** **Archivos:** `dominio/agente_herramientas.py`, `infraestructura/agente_registro.py`,
  `infraestructura/agente_crm.py`. **Prueba:** unit/integración con CRM falso, **una por herramienta** más su caso contrario: `inscribir` sin
  permiso queda `PENDIENTE` y no inscribe; `ofrecer_vip` una vez, sin cupos y en evento gratuito; `enviar_datos_pago` con el programa →
  `RECHAZADA`; `registrar_captura` siempre deriva; `enviar_grupo` VIP sin pago validado → `RECHAZADA`; `calificar` con salud → `RECHAZADA`;
  `cambiar_etapa` `CLIENTE` → `RECHAZADA`, `CITA` con cita → `EJECUTADA`; `pasar_a_humano` con resumen; `agendar_cita` antes de asistir →
  `RECHAZADA`; `detener_mensajes` → `supresion` y silencio; clave de idempotencia: el reintento no duplica; el CRM caído deja `RECHAZADA` y
  **no** afirma nada; una sola acción de dinero por turno.
- [ ] **B-07 (FR-01 a FR-06, FR-45, FR-50) Agente.** **Archivos:** `dominio/agente.py`, `infraestructura/agente_modelo.py`, `settings.py` (variables
  `agente_*`). **Prueba:** unit con modelo en proceso: no aplica si el modo es `apagado`, si el número lo tiene apagado, si la marca no tiene
  instrucciones, en redes y en postulantes; `es_asistente` antepuesto; `tope_diario` (la 21.ª pasa a humano); cada motivo de fallo
  (`timeout`, `saturado`, `sin_sesion`, `sesion_vencida`, `limite_plan`, `salida_invalida`, `error`, guarda) → **respaldo con menú de
  botones y `derivar`**; medición escrita en cada caso; el texto `respaldo` y los demás vienen de `facts.agente.textos` o el neutro.
- [ ] **B-08 (FR-18, FR-19, FR-20, FR-47, FR-51) Cola y trabajador del agente.** **Archivos:** `workers/cola.py` (`tomar(modo)` y su espera por número),
  `workers/agente.py`, `workers/main.py` (solo pasar `modo="general"` y no arrancar nada nuevo allí). **Prueba:** integración con Postgres de
  ensayo: 3 mensajes en 5 s con espera de 8 s → **un** turno con las 3 entradas; el mensaje que entra durante la llamada descarta el turno y se
  vuelve a tomar; el 4.º descarte seguido deriva; un número **sin** agente conserva `burst_seconds` (compatibilidad); el worker general no toma
  los números del agente salvo si llevan más de `espera + 40 s` (entonces en respaldo); varias tareas del agente no toman la misma conversación
  (`SKIP LOCKED` y `lease`).
- [ ] **B-09 (FR-23, FR-24, FR-61) Completar con varias burbujas.** **Archivos:** `infraestructura/agente_registro.py` (SQL de la transacción) y el
  enganche mínimo en `workers/cola.py` (`completar`, rama `PropuestaAgente`). **Prueba:** integración: N mensajes y N envíos en **una** transacción,
  `no_antes_de` creciente, una `revision`; un mensaje nuevo entre dos burbujas hace que la 2.ª salga `revision_obsoleta`; baja entre burbujas →
  `baja` (no salen); `silencio` no escribe nada; la idempotencia del turno no duplica burbujas al reintentar.
- [ ] **B-10 (FR-69, FR-53) API del agente.** **Archivos:** `api/agente.py`, `api/app.py` (registrar el router). **Prueba:** contrato e integración:
  `GET /v1/agente/acciones` (cursor, scope `chat:read`, cuenta ajena → 404), `/estado`, `/mediciones` (p50/p95, % respaldo, % saturado con datos
  sembrados); no devuelve textos de mensajes ni teléfonos.
- [ ] **B-11 (FR-23, FR-05, FR-49) Enganche en el turno.** **Archivo:** `workers/turnos.py` (único cambio, **al final del carril**), `workers/main.py`
  si falta arrancar `Agente`. **Prueba:** las pruebas existentes de `turnos`, recorridos, pagos, captación, grupos, material, citas, clientes,
  seguimiento y flujos pasan **sin editarse**; orden por casos: captura de pago y botones de pago > vínculo > grupo > recorrido abierto >
  material/cita > **agente** > clientes/guía/captación/menú; una imagen o un PDF **nunca** llega al modelo (el doble de pruebas lo comprueba:
  cero llamadas).
- [ ] **B-12 (FR-23) «Escribiendo…» en sandbox.** Probar el indicador de escritura con el número de ensayo (Meta y YCloud). **Prueba:** informe
  corto (qué proveedor lo admite y con qué límite de tiempo); si alguno no lo admite, queda solo la pausa y se anota en `plan.md`.
- [ ] **B-13 Suite del carril.** `pesado.sh` con `ruff` y `pytest` (unit, contract, integration). **Prueba:** verde.

## Carril CRM (Java) — `src/main/java/com/renaser/crm/renaser_crm/`

- [ ] **C-01 (FR-07, FR-08, FR-10, FR-16, FR-37) Migración V72.** **Archivo:** `src/main/resources/db/migration/V72__agente_ia.sql` (confirmar que V72
  sigue libre). **Prueba:** `PruebaDeIntegracion` aplica en H2 y en 15435; filas existentes de `marca`, `agenda` y `conocimiento_faq` intactas;
  `uq_marca_agente_version` rechaza una versión repetida; `lead_calificacion` rechaza una temperatura inválida.
- [ ] **C-02 (FR-07, FR-08, FR-09) Instrucciones y textos versionados.** **Archivos:** módulo `agente/` (`package-info.java`, `dominio/TextosDelAgente.java`,
  `aplicacion/GestionAgente.java`, `infraestructura/AgenteJdbc.java`, `web/AgenteController.java`). **Prueba:** IT: guardar crea la versión 1, 2…;
  `409` si `versionBase` no es la vigente; restaurar crea una versión nueva copia; largo > 12 000 → 422; textos con variable desconocida → 422;
  marca archivada → 409; auditoría; `ModulithTest` en verde.
- [ ] **C-03 (FR-10, FR-12) Documentos del segundo cerebro.** **Archivos:** `agente/aplicacion/GestionDocumentos.java`, `agente/infraestructura/DocumentosJdbc.java`,
  `agente/web/DocumentosController.java`. **Prueba:** IT: alta, edición (sube `revision`), desactivar, `siempre`, 200 por marca → 422 al pasar,
  texto > 4 000 → 422, palabras > 20 → 422, otra marca → 404.
- [ ] **C-04 (FR-01, FR-07, FR-13, FR-67) Feed.** **Archivos:** `conversationclient/FactsDeMarca.java` (`facts.agente`),
  `conversationclient/PublicacionesConversacion.java` (los `doc:<id>`, un cambio mínimo). **Prueba:** IT: la publicación trae `agente` solo si la marca
  tiene `agente_version`; los documentos activos entran como `doc:<id>` con su `revision`; una marca sin agente publica **idéntico** a antes (el hash
  no cambia); editar un documento cambia el hash de ese `doc` y no el de la marca; nunca lleva secretos, teléfonos ni enlaces.
- [ ] **C-05 (FR-16, FR-30, FR-35, FR-36, FR-37, FR-64) Rutas de integración.** **Archivos:** `conversationclient/web/IntegracionAgenteController.java`,
  `contactos/` (la calificación y la ficha). **Prueba:** IT: `perfil` devuelve lo guardado, asistencia, cita y pago validado de **esa** persona y
  marca; `calificacion` hace upsert y rechaza largos; `etapa` solo `CITA` con cita `AGENDADA` (`409 sin_cita`), nunca `CLIENTE`/`PERDIDO`,
  idempotente por `Idempotency-Key`; `entrada` informa gratis, monto, cupos y si ya se ofreció; credencial de otra cuenta → 403; siempre sobre la
  persona de la `subject_ref`, nunca la de un texto.
- [ ] **C-06 (FR-02, FR-18, FR-50, FR-68) Números.** **Archivos:** `conversationclient/web/NumerosWhatsAppController.java` (campos del agente, mismas validaciones
  y reenvío al bot que `asistenteNombre`), permiso `agente:encender` en la política de acceso del CRM. **Prueba:** IT: PATCH con `agenteIa`, espera de
  3 a 15, tope de 1 a 100, complemento ≤ 3 000; fuera de rango → 422; sin el permiso → 403; el bot falso recibe lo mismo; auditoría de quién
  encendió y cuándo.
- [ ] **C-07 (FR-37) Agendas.** **Archivo:** `citas/aplicacion/GestionAgendas.java` (campo `agenteSoloTrasEvento`). **Prueba:** IT: se edita y se publica en
  `facts.agendas` solo cuando es `false` (el valor por defecto no cambia el hash de una marca ya publicada).
- [ ] **C-08 (FR-69) Historial con acciones.** **Archivo:** `conversationclient/HistorialDePersona.java` (mezclar `ACCION_AGENTE` desde `GET /v1/agente/acciones`).
  **Prueba:** IT con bot falso: aparecen por hora entre los mensajes, rotuladas con su número; sin agente no cambia nada.
- [ ] **C-09 (FR-70) Estado del agente.** **Archivos:** `agente/web/EstadoAgenteController.java` (proxy a `/health` del servicio y a las mediciones del
  bot). **Prueba:** IT: servicio caído → `{listo:false}` sin 500; sin secretos.
- [ ] **C-10 Contrato y espejo.** Pruebas de contrato contra `openapi-crm.yaml` y `openapi-chatbot-integration.yaml`; `README` de los módulos tocados.
  **Prueba:** verde.
- [ ] **C-11 Suite del carril.** `./mvnw -B -ntp verify` con `pesado.sh`, sin `TEST_CRM_JDBC_URL` (H2, como el CI) y con él (15435). **Prueba:** verde.

## Carril Consola (Angular) — `crm-ui/src/app/`

- [ ] **U-01 (FR-67) API y modelos.** **Archivos:** `core/agente/agente-api.ts`, `core/agente/agente-modelos.ts`. **Prueba:** Vitest con `HttpTestingController`:
  cada ruta de §5.1, `409` de versión, errores en llano.
- [ ] **U-02 (FR-07, FR-08, FR-09, FR-12) Pestaña «Agente» de la marca.** **Archivos:** `features/marcas/agente-marca.ts` (+ `.spec.ts`),
  `features/marcas/marca-detalle.ts` (cambio mínimo: la pestaña). **Prueba:** Vitest: editar instrucciones con contador de 12 000; guardar crea versión;
  lista de versiones y «Volver a esta versión» con confirmación; aviso de conflicto (`409`); textos con vista previa de variables; aviso «sin
  instrucciones: el agente no atiende»; estado vacío con el texto de ejemplo neutro **sin** datos de ninguna marca.
- [ ] **U-03 (FR-10) Documentos del segundo cerebro.** **Archivos:** `features/marcas/documentos-marca.ts` (+ `.spec.ts`). **Prueba:** Vitest: alta, edición,
  `siempre`, activo, palabras (máx. 20), contador de 4 000, tope de 200, enlace a las preguntas frecuentes de C1 (no duplica su pantalla).
- [ ] **U-04 (FR-02, FR-18, FR-50, FR-68) Interruptor y ajustes del número.** **Archivos:** `features/numeros/agente-numero.ts` (+ `.spec.ts`) y su enganche mínimo en la
  tarjeta del número. **Prueba:** Vitest: encender pide confirmación y dice qué cambia; estados «apagado», «encendido», «encendido, sin instrucciones»,
  «en respaldo (motivo)»; espera 3–15; tope 1–100; sin el permiso el interruptor se ve deshabilitado con el motivo.
- [ ] **U-05 (FR-69, FR-70) Historial y estado.** **Archivos:** `features/contactos/historial-persona.ts` (cambio mínimo: la línea «El agente hizo: …»),
  `features/agentes/estado-agente.ts` (+ `.spec.ts`). **Prueba:** Vitest: acciones con estado y motivo en llano, orden por hora, vacío y error con
  «Reintentar»; estado del servicio, p50/p95 y % respaldo (solo lectura).
- [ ] **U-06 Suite del carril.** `npm test` y `ng build` con `pesado.sh` y accesibilidad básica (etiquetas, foco, `role="status"`). **Prueba:** verde.

## E2E, evals y cierre (después de los cuatro carriles)

- [ ] **E-01 (AC-01, AC-02, FR-34) Escenario `agente-ia`.** **Archivo:** `conversation-service/tools/probar_integracion_crm.py` (`probar_agente_ia` y la rama
  `["agente-ia"]`), casos A0 a A10 del plan §9, **evento gratuito y de pago**, bot + worker del agente + CRM + servicio de modelos con
  `AGENTES_AUTH=falso`, bases 15434/15435, canal falso. **Prueba:** `python conversation-service/tools/probar_integracion_crm.py agente-ia` termina en `APROBADO`.
- [ ] **E-02 (FR-55) Dataset de ejemplo de 50 casos.** **Archivo:** `conversation-service/evals/agente-casos-ejemplo.jsonl` (neutro: sin marcas, precios ni textos de
  Kelin) y su esquema en `evals/README` solo si ya existe uno. **Prueba:** el cargador valida los 50; las categorías de FR-55 están todas; mitad en
  evento gratuito y mitad en pago donde aplique.
- [ ] **E-03 (FR-56, FR-57) Runner y rúbrica.** **Archivos:** `conversation-service/evals/run.py` (`--agente`, `--dataset`, `--real --confirmo-costo`),
  `conversation-service/evals/rubrica.py` (vetos nuevos) y `tests/unit/test_rubrica.py` (casos nuevos). **Prueba:** con el modelo falso el runner cumple los
  umbrales de FR-56 sobre el dataset de ejemplo; **a propósito**, un guion malo del falso hace fallar al runner (la prueba comprueba que falla); el
  informe se escribe en `evals/informe-agente-<fecha>.md`; sin `--real` no hay red.
- [ ] **E-04 (FR-52, AC-05) Prueba de carga.** **Archivo:** `conversation-service/tools/carga_agente.py`. **Prueba:** N = 10, 30 y 60 conversaciones simultáneas con el
  servicio falso (3 s, 8 s): p95 < 30 s y **0 sin respuesta**; con `saturado`, sin sesión, sin clave y servicio apagado, todas reciben el menú de botones y
  un pase. El resultado se adjunta al PR.
- [ ] **E-05 Playwright de la consola.** **Archivo:** `e2e/playwright/tests/agente-ia.spec.ts` y `correr-grupos.sh`. **Prueba:** `e2e/playwright/correr-grupos.sh`
  en verde: editar instrucciones y volver a una versión, subir un documento, encender un número y ver su estado, ver una acción del agente en la ficha.
- [ ] **E-06 (AC-02) No romper lo que ya funciona.** Inscripción desde landing, QR, check-in, recordatorios, seguimiento (036), flujos (039), material, citas y
  clientes (040), bienvenidas y marcas/números (038), en evento gratuito y de pago. **Prueba:** escenarios existentes sin diferencias.
- [ ] **E-07 (AC-06, AC-07) Verificación independiente.** `pesado.sh scripts/verificar.sh` en 0; el agente `verificador` revisa que: 038 y V72 solo agreguen; no
  haya nombres de marca, precios, enlaces ni textos de marca en el código; ningún secreto ni teléfono llegue al prompt (prueba de lista blanca); las guardas
  vivan en código y no solo en el prompt; el modo apagado no cambie el hash del feed; la landing y los postulantes no se tocaron. **Prueba:** informe sin
  hallazgos abiertos.
- [ ] **E-08 (AC-04) Corrida con modelo real.** **Solo con el permiso de Ricardo** (gasta cupo de la suscripción) y con el dataset de Kelin cuando llegue:
  `run.py --agente --real --confirmo-costo`. **Prueba:** informe con 0 datos inventados y 100 % de capturas a humano, firmado por Ricardo y Kelin;
  mientras tanto la entrega queda con el dataset de ejemplo y el modelo falso.
- [ ] **E-09 Videos.** Uno por requisito (R10 a R18), máximo 2 minutos, con la prueba pasando.
- [ ] **E-10 Registros y PR.** `.arnes/PROGRESO.md`, `.arnes/funcionalidades.json` y evidencia en el PR; Ricardo aprueba y fusiona. Las respuestas de Kelin y de
  Ricardo (`spec.md`, «Preguntas») se registran como aclaración y se aplican **desde el panel o por variables**; solo ampliar las etapas del agente
  (Q-R6) o cambiar la selección del cerebro a semántica (Q-R7) piden código nuevo. El orden de despliegue es: bot (038) → servicio de modelos (con su
  volumen y su sesión) → CRM (V72) → consola; todo apagado hasta que Ricardo encienda un número.

## Dependencias entre tareas

- T00 → todos los carriles.
- Agent-service: A-01 → A-02 → A-03 → A-04; A-05 y A-06 independientes entre sí (dependen de A-01); A-07 después de A-03, A-04 y A-06; A-08 al final.
- Bot: B-01 → B-09; B-02 y B-03 independientes; B-04 y B-05 independientes; B-06 después de B-01; **B-07 después de B-03, B-04, B-05, B-06**;
  B-08 después de B-01; B-10 después de B-01; **B-11 (enganche) al final, después de B-02, B-07, B-08, B-09**; B-12 después de B-02; B-13 al final.
- CRM: C-01 → C-02 → C-03 → C-04; C-01 → C-05 → C-08; C-01 → C-06; C-01 → C-07; C-09 independiente; C-10 y C-11 al final.
- Consola: U-01 → U-02, U-03, U-04, U-05 (independientes entre sí); U-06 al final.
- E2E y evals: E-02 puede empezar con T00; E-03 después de A-06 y B-07; E-01 y E-04 después de los cuatro carriles; E-05 después de la Consola;
  E-06 a E-10 al final. **Archivos de cada carril no se comparten**: `probar_integracion_crm.py`, `evals/*` y `tools/carga_agente.py` son solo de E2E y evals.
