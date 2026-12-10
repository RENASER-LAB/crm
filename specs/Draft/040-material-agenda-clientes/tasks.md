# Tareas: C6 · C7 · C8 · material, agenda y clientes (spec 040)

Un commit por pieza terminada (qué hace, a qué afecta y por qué se decidió), sin atribución, en español de Perú, con el ID del
requisito en el título. Un cambio por requisito. Nada se prueba en el número real. Lo pesado va con
`~/.config/renaser-e2e/herramientas/pesado.sh` y de uno en uno; hasta 4 agentes de código en paralelo, uno por carril.

Los tres carriles (**CRM**, **Bot**, **Consola**) no comparten archivos: pueden ir a la vez una vez hecha la tarea T00. La **E2E** va al
final. Cada tarea dice su prueba; ninguna se da por terminada sin ella en verde. Todo lo que depende de Q7, Q8 o Q9 es dato del panel:
nada se decide por Kelin en el código.

## T00 · Contrato (bloquea a los tres carriles, un solo commit)

- [ ] **T00** Rutas, esquemas, códigos y scopes del plan (sección 4). **Archivos:** `contracts/openapi-crm.yaml`,
  `contracts/openapi-chatbot-integration.yaml`, `contracts/openapi-conversation.yaml`, `contracts/events.md`, `contracts/templates.md`.
  **Prueba:** los OpenAPI validan en `scripts/verificar.sh`; descripciones con coma o dos puntos entre comillas; `MedioEnlace.kind` con
  `audio`; una publicación `marca:<id>` sin los campos nuevos sigue siendo válida igual que hoy.

## Carril CRM (Java) — `src/main/java/com/renaser/crm/renaser_crm/`

- [ ] **C-01 (FR-01, FR-15, FR-34, FR-51) Migración V70.** **Archivo:** `src/main/resources/db/migration/V70__material_agenda_clientes.sql`
  (confirmar que V70 sigue libre). **Prueba:** `PruebaDeIntegracion` aplica en H2 y en 15435; lo existente queda intacto; `uq_cita_horario`
  rechaza el segundo `AGENDADA` y admite varios `NULL`; el CHECK de forma de `material` rechaza un `ENLACE` con archivo.
- [ ] **C-02 (FR-02, FR-14) Tipos, tamaños y audio.** **Archivos:** `shared/ArchivosPermitidos.java` (solo se agregan conjuntos),
  `shared/ports/MedioPorEnlace.java` (`AUDIO`), `conversationclient/SolicitudesEnvio.java`, `whatsapp/…` donde se traduce el tipo,
  `shared/ports/ConsultaDeMarcas.java` (nuevo, lo implementa `marcas`). **Prueba:** unit: cada tipo con su mime y techo; firma de PDF;
  logo y bienvenida **sin cambios** (sus pruebas pasan sin editarse); un `audio` por enlace se traduce sin pie ni nombre.
- [ ] **C-03 (FR-01 a FR-06) Biblioteca.** **Archivos:** módulo `material/` (`dominio/`, `aplicacion/GestionMaterial.java`,
  `AjustesDeBiblioteca.java`, `infraestructura/MaterialJdbc.java`, `web/MaterialController.java`, `AjustesBibliotecaController.java`,
  `package-info.java`). **Prueba:** IT: alta de cada tipo, formato o tamaño malo → `400 archivo_invalido` sin guardar nada, almacén caído
  (`502`, la base no se toca), reemplazar archivo conserva el anterior, desactivar/activar, filtros, marca archivada → 409, tope por marca
  por encima del techo → 422, auditoría.
- [ ] **C-04 (FR-07, FR-08) Feed y enlace a pedido.** **Archivos:** `material/aplicacion/EnlaceDeMaterial.java`,
  `conversationclient/web/IntegracionMaterialController.java`, `conversationclient/FactsDeMarca.java` (con `facts.material`),
  `PublicacionesConversacion.marcas()` (una llamada). **Prueba:** IT: la publicación trae solo piezas activas, sin claves ni enlaces; sin
  piezas el hash **no cambia**; el enlace dura 15 min y se sirve por la ruta pública firmada; pieza de otra marca o inactiva → 404;
  verificar que `GestionBienvenidas.leer` acepta claves `marcas/…` (si no, lector en `shared/`).
- [ ] **C-05 (FR-15 a FR-17, FR-32) Agendas, horarios y disponibilidad.** **Archivos:** módulo `citas/` (`dominio/GrillaDeHorarios.java`,
  `aplicacion/GestionAgendas.java`, `DisponibilidadDeAgenda.java`, `infraestructura/AgendasJdbc.java`, `web/AgendasController.java`,
  `package-info.java`). **Prueba:** unit de la grilla con reloj fijo: tramos, duración, bloqueos, anticipación, días hacia adelante, cambio de
  día y de zona; IT: alta, edición, número que no es de la marca → 422, archivar.
- [ ] **C-06 (FR-18 a FR-20, FR-27) Agendar.** **Archivos:** `citas/aplicacion/AgendarCita.java`, `EtapaDeCita.java`,
  `infraestructura/CitasJdbc.java`, `web/CitasController.java`, `shared/ports/EtapaDeOportunidad.java` (lo implementa `contactos` con
  `EtapasManuales.marcar`). **Prueba:** IT: agendar libre → 201; ocupado → `409 horario_ocupado`; **dos hilos a la vez: uno gana**; misma
  `Idempotency-Key` → misma cita; horario fuera de la grilla o pasado → 422; segunda cita futura de la persona → `409 ya_tiene_cita`; etapa
  `CITA` marcada, sin pisar `CLIENTE` ni un `PERDIDO` posterior; agenda sin evento no marca nada.
- [ ] **C-07 (FR-21 a FR-23, FR-30) Avisos.** **Archivos:** `citas/dominio/PlanDeAvisos.java`, `citas/aplicacion/AvisosDeCita.java`,
  `citas/infraestructura/EnvioDeAvisos.java`. **Prueba:** unit del plan (qué avisos nacen y cuáles `no_aplica` si la cita es en menos de 1 h);
  IT con reloj controlado y bot falso: 24 h y 1 h salen como plantilla con `{{1}}..{{4}}` y botón `CITA_REAGENDAR:<id>`, confirmación por chat
  como texto y por panel como plantilla, preparación una sola vez, cambiar el enlace antes de salir lo lleva, `retry_after` que pasa del
  inicio → `OMITIDO vencido`, rechazo del bot → `OMITIDO` con su motivo, reinicio no duplica.
- [ ] **C-08 (FR-25, FR-26, FR-28, FR-33) Reagendar, asistencia y cancelar.** **Archivos:** `citas/aplicacion/ReagendarCita.java`,
  `CancelarCita.java`, `MarcarAsistencia.java`. **Prueba:** IT: reagendar deja la vieja `REAGENDADA` con sus avisos `CANCELADO` y crea la
  nueva con los suyos; «No asistió» envía el aviso de reagendar una sola vez; cancelar con y sin aviso; lectura de citas por día.
- [ ] **C-09 (FR-29, FR-31) Plantillas de la agenda.** **Archivos:** `citas/aplicacion/PlantillasDeAgenda.java` (+ puerto hacia
  `conversationclient/PlantillasDeNumeros`). **Prueba:** IT: activar con alguna faltante o no aprobada → `409 agenda_incompleta` diciendo
  cuál; con las cinco aprobadas activa; el texto sugerido sale con las variables fijas.
- [ ] **C-10 (FR-24, FR-40, lado CRM) Feed de agendas y mensaje de cliente.** **Archivos:** `conversationclient/FactsDeMarca.java`
  (`facts.agendas`, `facts.mensaje_cliente`), `conversationclient/web/IntegracionAgendaController.java` (horarios, agendar, reagendar con
  identidad como `/operaciones`). **Prueba:** IT: la publicación trae solo agendas activas con número; sin nada nuevo el hash no cambia; las
  rutas del bot rechazan una agenda de otra marca (404) y respetan `Idempotency-Key`.
- [ ] **C-11 (FR-34 a FR-38) Clientes: alta a mano, lista e importación.** **Archivos:** módulo `clientes/` (`dominio/`,
  `aplicacion/GestionClientes.java`, `ImportarClientes.java`, `MensajeParaClientes.java`, `infraestructura/ClientesJdbc.java`,
  `web/ClientesController.java`, `package-info.java`). **Prueba:** IT: poner, repetir (actualiza), quitar, auditoría; importación CSV con
  `,` y `;`, simulación que **no escribe**, duplicadas, teléfono inválido, fecha mala, programa faltante, 5 001 filas → 422, informe sin
  teléfonos completos; nada crea contactos ni conversaciones; ningún pago marca «Cliente» (FR-38). `.xlsx` solo con OK de Ricardo para
  `fastexcel-reader`; sin OK, prueba de que un `.xlsx` responde 415 con la indicación de guardarlo como CSV.
- [ ] **C-12 (FR-39) Empuje de clientes al bot.** **Archivos:** `conversationclient/ClientesConversacion.java`, `ClienteCambiado` (evento).
  **Prueba:** IT con bot falso: cada alta o baja entra a `cliente_sync` en la misma transacción y sale idempotente; el bot caído deja
  pendiente y reintenta; asignar o quitar un número de la marca reconcilia ese número; el arranque reconcilia.
- [ ] **C-13 (FR-45, FR-47) Historial único y datos de la ficha.** **Archivos:** `conversationclient/HistorialDePersona.java`,
  `conversationclient/web/HistorialController.java`, rutas `GET /contactos/{id}/clientes|citas|historial`. **Prueba:** IT con bot falso:
  junta las cuentas de **esa** marca (no las de otra), rotula cada mensaje con su número, pagina por cursor; `ContactosService` y
  `IndiceContactos` sin cambios y sus pruebas en verde.
- [ ] **C-14 (FR-48, FR-49, FR-52) Compatibilidad y privacidad.** **Prueba:** `ModulithTest` en verde (tres módulos nuevos sin importar
  tripas); el feed de una marca sin nada nuevo es idéntico (reloj fijo); teléfonos enmascarados en las listas y ausentes de las URL.
- [ ] **C-15 Contrato y espejo.** Pruebas de contrato del CRM contra `openapi-crm.yaml` y `openapi-chatbot-integration.yaml`, y `README` de
  los módulos tocados. **Prueba:** en verde.
- [ ] **C-16 Suite del carril.** `./mvnw -B -ntp verify` con `pesado.sh`, sin `TEST_CRM_JDBC_URL` (H2, como el CI) y con él (15435). **Prueba:** verde.

## Carril Bot (Python) — `conversation-service/`

- [ ] **B-01 (FR-39) Migración 037.** **Archivo:** `migrations/037_clientes_por_numero.sql` (confirmar que 037 sigue libre; 035 es de la 038 y
  036 de la 039). **Prueba:** `tests/integration/test_clientes_migracion.py`: aplica sobre 036, llave foránea a `cuenta_canal`, la clave
  primaria admite varios programas por persona.
- [ ] **B-02 (FR-14) Audio por enlace.** **Archivos:** `dominio/contratos.py` (una línea en `MedioEnlace.kind`),
  `dominio/contrato_material.py` (nuevo: `audio` sin `filename` ni `caption`), `infraestructura/meta.py`, `infraestructura/ycloud.py`.
  **Prueba:** unit/contract: `audio` válido por enlace `https`, inválido con pie o nombre; el cuerpo hacia Meta y YCloud para imagen, video y
  documento es idéntico al de hoy (golden); `kind` desconocido sigue rechazado.
- [ ] **B-03 (FR-09 a FR-13) Material.** **Archivos:** `dominio/material.py`, `infraestructura/crm_material.py`. **Prueba:** unit:
  coincidencia por palabra completa sin tildes ni mayúsculas (los mismos casos que el espejo Java), 1 coincidencia envía, 2–10 lista, más de
  10 recorta, fila de lista envía, inactiva o de otra marca no sale, sin biblioteca `None`; integración con Postgres de ensayo y CRM falso:
  el envío sale `RESPUESTA` con el enlace pedido justo antes, rechazado por atención humana/baja/pausa queda anotado sin reintento.
- [ ] **B-04 (FR-24, FR-25) Pedir y reagendar cita por chat.** **Archivos:** `dominio/citas.py`, `infraestructura/crm_agenda.py`.
  **Prueba:** unit: lista de 9 horarios + «Ver más fechas», elegir agenda con `Idempotency-Key` estable (`cita:<mensaje>`), `409` muestra
  la lista nueva, sin horarios deriva, botón `CITA_REAGENDAR:<cita>` reagenda; integración con CRM falso.
- [ ] **B-05 (FR-30) Avisos de la cita en la cola del bot.** **Archivos:** pruebas en `tests/integration/test_avisos_cita.py`; cambios en
  `dominio/envios_crm.py` **solo si hace falta** la autorización de una persona que no es asistente. **Prueba:** una petición `AGENDA` con
  plantilla `cita_*` para una persona sin inscripción pasa la política; fuera de horario se difiere con `retry_after`; plantilla no aprobada →
  `plantilla_no_aprobada`; baja y atención humana frenan. Si hace falta, el bot anota la autorización `TRAMITE` al agendar por chat.
- [ ] **B-06 (FR-39) Recibir clientes.** **Archivos:** `api/clientes.py`. **Prueba:** contrato e integración: `aplicar` idempotente, `reconciliar`
  reemplaza solo ese número y conserva `saludado_en`, cuenta ajena → 404/403, lote grande (5 000).
- [ ] **B-07 (FR-40 a FR-44) Tratar al cliente como cliente.** **Archivos:** `dominio/clientes.py`. **Prueba:** unit: texto de la marca con
  `{nombre}`, `{programa}`, `{asistente}`; sin texto, el neutro (sin nombre de marca); una vez por ventana de 24 h; sin saludo pendiente
  `None`; cliente de otra marca = lead; integración: cliente que escribe «hola» no recibe menú ni captación ni bienvenida genérica; frase
  de campaña, material y cita funcionan igual (FR-42); baja y atención humana mandan (FR-43).
- [ ] **B-08 (FR-45, FR-46) Historial.** **Archivos:** `dominio/historial.py`, `api/historial.py`, `api/app.py` (registrar los routers
  nuevos). **Prueba:** unit del orden estable (hora, cuenta, secuencia); integración: dos números y un mensaje de otra marca; solo las
  `cuentas` pedidas, cada una con acceso; cursor; no se devuelven medios.
- [ ] **B-09 (FR-13, FR-49) Enganche en el turno.** **Archivo:** `workers/turnos.py` (único cambio, **al final del carril**). **Prueba:** las
  pruebas existentes de `turnos`, recorridos, pagos, captación, grupos, seguimiento y flujos pasan **sin editarse**; orden verificado por
  casos: frase de campaña > pago en curso > material/cita > captación/menú/IA; cliente reemplaza solo lo de lead nuevo.
- [ ] **B-10 Suite del carril.** `pesado.sh` con `ruff` y `pytest` (unit, contract, integration). **Prueba:** verde.

## Carril Consola (Angular) — `crm-ui/src/app/`

- [ ] **U-01 (FR-01 a FR-06) Material.** **Archivos:** `core/material/material-api.ts`, `features/marcas/material-marca.ts`, modelos.
  **Prueba:** Vitest: lista y filtros, subir cada tipo, error de formato o tamaño en llano, palabras clave (máx. 20), vista previa,
  desactivar/activar, topes por marca con el techo de WhatsApp visible, estado vacío.
- [ ] **U-02 (FR-15 a FR-17, FR-29, FR-31) Agendas.** **Archivos:** `core/agendas/agendas-api.ts`, `features/marcas/agendas-marca.ts`,
  `features/agendas/agenda-detalle.ts`, ruta `/agendas/:id` en `app.routes.ts`. **Prueba:** Vitest: crear agenda, tramos semanales,
  bloqueos, número de la marca, aviso de las cinco plantillas con su estado y texto sugerido, «Activar» deshabilitado con el motivo
  mientras falte alguna, avisos de zona horaria.
- [ ] **U-03 (FR-20, FR-26, FR-28, FR-33) Citas en el panel.** **Archivo:** `features/agendas/agenda-detalle.ts` (misma pantalla; mismo
  carril). **Prueba:** Vitest: citas por día con estado, origen y avisos con su motivo; agendar desde el panel; «Asistió / No asistió»;
  reagendar; cancelar con y sin aviso (confirmación antes de avisar a una persona).
- [ ] **U-04 (FR-34 a FR-38, FR-40) Clientes de la marca.** **Archivos:** `core/clientes/clientes-api.ts`, `features/marcas/clientes-marca.ts`,
  `marca-detalle.ts` (pestañas Material, Agendas y Clientes; cambio mínimo). **Prueba:** Vitest: lista enmascarada, importación con
  simulación primero, informe por fila, confirmar escribe lo válido, mensaje para clientes con sus variables, `.xlsx` no admitido dice cómo
  guardarlo como CSV si no hay OK de la dependencia.
- [ ] **U-05 (FR-35, FR-45, FR-47) Ficha: cliente, citas e historial único.** **Archivos:** `features/contactos/clientes-persona.ts`,
  `citas-persona.ts`, `historial-persona.ts`, enganche mínimo en `contacto-ficha.ts` (tres tags). **Prueba:** Vitest: insignia «Cliente ·
  programa» por marca, agregar y quitar con confirmación, citas de la persona, historial por marca con el número rotulado, carga por
  cursor, estados vacío y error con «Reintentar».
- [ ] **U-06 Suite del carril.** `npm test` y `ng build` con `pesado.sh`, y accesibilidad básica (etiquetas, foco, `role="status"`).
  **Prueba:** verde.

## E2E y cierre (después de los tres carriles)

- [ ] **E-01 (AC-01 a AC-07, AC-09) Escenario `material-agenda-clientes`.** **Archivo:** `conversation-service/tools/probar_integracion_crm.py`
  (`probar_material_agenda_clientes` y la rama `["material-agenda-clientes"]`), casos M1–M5, A1–A6, C1–C4 y K1 del plan, evento gratuito y de
  pago, bases 15434/15435, canal falso, reloj controlado. **Prueba:** `python conversation-service/tools/probar_integracion_crm.py
  material-agenda-clientes` termina en `APROBADO`.
- [ ] **E-02 Playwright de la consola.** **Archivo:** `e2e/playwright/tests/material-agenda-clientes.spec.ts` y `correr-grupos.sh`. **Prueba:**
  `e2e/playwright/correr-grupos.sh` en verde: subir material, armar agenda y ver el aviso de plantillas, agendar desde la ficha, importar clientes.
- [ ] **E-03 (AC-07, AC-09) No romper lo que ya funciona.** Inscripción desde landing, QR, check-in, recordatorios, seguimiento (036),
  flujos (039), bienvenidas y marcas/números (038), en evento gratuito y de pago (escenarios existentes). **Prueba:** sin diferencias.
- [ ] **E-04 (FR-48, FR-50, FR-51) Verificación independiente.** `pesado.sh scripts/verificar.sh` en 0; el agente `verificador` revisa que
  V70 y 037 solo agreguen, que no haya nombres de marca, plantillas, enlaces ni textos de marca en el código, que ninguna tabla nueva
  equivalga a una existente, que el hash del feed no cambie sin campos nuevos y que `ContactosService`/`IndiceContactos` no se hayan
  tocado. **Prueba:** informe sin hallazgos abiertos.
- [ ] **E-05 (AC-08) Videos.** Uno por requisito (C6, C7, C8), máximo 2 minutos, con la prueba pasando.
- [ ] **E-06 Registros y PR.** `.arnes/PROGRESO.md`, `.arnes/funcionalidades.json` y evidencia en el PR; Ricardo aprueba y fusiona. Las
  respuestas de Kelin (Q7, Q8, Q9 y las nuevas de `spec.md`) se registran como aclaración y se aplican **desde el panel**; solo una regla
  automática de «cliente» o Google Calendar piden código nuevo. Las cinco plantillas de citas se crean y aprueban después.

## Dependencias entre tareas

- T00 → todos los carriles.
- CRM: C-01 → C-02 → C-03 → C-04; C-01 → C-05 → C-06 → C-07 → C-08; C-05 → C-09 → C-10; C-01 → C-11 → C-12 → C-13; C-14 a C-16 al final.
- Bot: B-01 → B-06 → B-07; B-02 → B-03; B-04 y B-05 independientes; B-08 independiente; **B-09 después de B-03, B-04, B-07**; B-10 al final.
- Consola: U-01, U-02 → U-03, U-04 → U-05; U-06 al final. Los contratos de T00 bastan: no esperan al CRM.
- E-01 a E-06 esperan a los tres carriles. Orden de despliegue: bot (037) → CRM (V70) → consola.
