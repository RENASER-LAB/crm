# Feature Specification: Chatbot independiente de RENASER

Estado: borrador

**Feature**: `002-chatbot-independiente`
**Created**: 2026-10-02
**Status**: Especificado para diseño; producto aún no implementado.
**Input**: Plan externo del 2026-10-01 y autorización del 2026-10-02 para proceder con Spec Kit,
completando las brechas de alcance detectadas al contrastarlo con el CRM.
**Fuente preservada**: [Plan original](sources/plan-original-2026-10-01.md).

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Conversar aunque el CRM esté desconectado (Priority: P1)

Como interesado, quiero preguntar por RENASER, conservar el contexto y dejar mis datos aunque
el CRM no responda, sin recibir información comercial inventada.

**Why this priority**: Es la independencia solicitada y permite una primera demostración útil.
**Independent Test**: Iniciar sin CRM, cargar información aprobada, conversar, reiniciar y retomar.
**Acceptance Scenarios**:

1. **Given** una persona nueva y conocimiento vigente, **When** pregunta con errores de escritura
   y dos preguntas juntas, **Then** recibe respuesta a ambas y no necesita estar inscrita.
2. **Given** CRM desconectado, **When** proporciona nombre e interés y el bot reinicia,
   **Then** conserva conversación y capturas, visibles como pendientes de sincronizar.
3. **Given** una fecha vencida o un evento desconocido, **When** pide confirmación actual,
   **Then** el bot explica que debe verificarla y permite continuar o pasar al equipo.
4. **Given** ausencia de IA, **When** entra un mensaje, **Then** se conserva y se ofrece
   respaldo aprobado o atención humana, sin ejecutar una acción inferida.
5. **Given** preguntas sobre dos eventos, **When** dice «el otro», **Then** aclara el referente
   si no existe evidencia suficiente y no cambia silenciosamente su inscripción.

### User Story 2 - Conservar inscripción y gestión de entradas (Priority: P1)

Como participante, quiero inscribirme, confirmar o cancelar mi participación, elegir días y
recuperar mi entrada desde WhatsApp con las mismas reglas comerciales que tiene RENASER.

**Why this priority**: Sustituir el bot no debe quitar funciones que ya existen en código.
**Independent Test**: Recorrer cada caso de la matriz de paridad con eventos y personas ficticios.
**Acceptance Scenarios**:

1. **Given** un evento habilitado, **When** envío su enlace, doy los datos y acepto el
   consentimiento requerido, **Then** quedo inscrito solo tras confirmación y recibo mi QR.
2. **Given** una inscripción existente, **When** pido confirmar, cancelar, elegir días o reenviar
   QR, **Then** se aplican las reglas del CRM y cada solicitud se procesa una sola vez.
3. **Given** una repetición o respuesta perdida, **When** reintento la misma operación,
   **Then** se recupera su resultado sin crear otra inscripción ni emitir otro ticket por error.
4. **Given** CRM desconectado, **When** pido una operación, **Then** conozco su estado pendiente;
   al recuperar conexión se revalidan vigencia, consentimiento y autorización antes de ejecutarla.
5. **Given** otra persona o un evento sin autorización, **When** pido ver su registro,
   **Then** no recibo datos ajenos. Decir «ya asistí» no marca presencia en la puerta.

### User Story 3 - Atención humana operable sin CRM (Priority: P1)

Como operador, quiero ver pendientes, asumir una conversación y responder sin competir con
el bot, incluso cuando no pueda abrir el CRM.

**Why this priority**: La derivación solo funciona si una persona puede realmente atenderla.
**Independent Test**: Dos operadores intentan tomar la misma conversación mientras se prepara
una respuesta automática; uno gana y la respuesta pendiente se invalida antes de enviarse.
**Acceptance Scenarios**:

1. **Given** atención automática, **When** un operador toma el chat, **Then** ve la aceptación
   y el bot deja de despachar respuestas automáticas para esa revisión.
2. **Given** CRM caído, **When** el operador abre la bandeja independiente, **Then** puede
   autenticarse, leer y responder según las reglas vigentes de WhatsApp.
3. **Given** nadie disponible, **When** se pide una persona, **Then** aparece como pendiente,
   recibe aviso el equipo disponible y el cliente conoce el estado sin una espera prometida falsa.
4. **Given** una conversación tomada, **When** se devuelve al bot o se cierra,
   **Then** queda registrado quién hizo la transición y el contexto se conserva.

### User Story 4 - Captación y seguimiento unidos al CRM (Priority: P1)

Como equipo comercial, quiero recibir datos con su procedencia, reconocer la campaña cuando sea
verificable y continuar el seguimiento desde la ficha, el interés y la oportunidad existentes.

**Why this priority**: Una conversación útil debe convertirse en información comercial confiable.
**Independent Test**: Captar durante una caída, corregir una ficha en CRM, reconectar y revisar
el conflicto sin perder ninguna observación ni sobrescribir la corrección.
**Acceptance Scenarios**:

1. **Given** «mi hermana vive en Cusco», **When** se extraen datos, **Then** no se registra Cusco
   como ciudad del interlocutor; ambigüedades quedan pendientes o se aclaran.
2. **Given** una referencia válida de campaña, **When** se sincroniza la captura,
   **Then** se conserva su origen, separado del evento consultado. Sin evidencia queda desconocido.
3. **Given** una corrección comercial más reciente, **When** llega un dato antiguo,
   **Then** se registra conflicto o rechazo y no se pisa la corrección.
4. **Given** un interesado necesita seguimiento, **When** se deriva, **Then** existe un pendiente
   con responsable, vencimiento y estado; notas, etiquetas e interés se reflejan en su contexto CRM.
5. **Given** una publicación aprobada cambia o caduca, **When** se atiende otra consulta,
   **Then** se usa la revisión aplicable o se deja de confirmar la condición vencida.

### User Story 5 - Audios, calidad y visibilidad para el equipo (Priority: P2)

Como usuario, quiero poder mandar una nota de voz; como responsable quiero saber si el bot
resuelve consultas y cuánto cuesta, sin confundir conversaciones con conversiones reales.

**Why this priority**: Completa la experiencia de WhatsApp y permite evaluar mejoras con evidencia.
**Independent Test**: Casos representativos en español, audio soportado y no soportado, y reporte
contrastado con resultados confirmados del CRM y entregas del canal.
**Acceptance Scenarios**:

1. **Given** audio compatible dentro de límites, **When** se procesa, **Then** se conserva la
   transcripción y se pide aclaración si un dato decisivo no es claro.
2. **Given** imagen, documento, sticker o audio no procesable, **When** llega,
   **Then** se reconoce el contenido y se ofrece alternativa o derivación; no se ignora.
3. **Given** un error revisado, **When** el equipo propone una corrección,
   **Then** se evalúa antes de publicar; un mensaje del cliente no cambia conocimiento oficial.
4. **Given** un período, **When** se revisan métricas, **Then** se distinguen consultas,
   capturas, inscripciones confirmadas, derivaciones pendientes, latencia, fallos y costos.

### User Story 6 - Migrar y recuperar sin perder atención (Priority: P1)

Como responsable operativo, quiero migrar un número de WhatsApp con historial y posibilidad de
retorno, conservando la agenda y las otras funciones IA que utiliza el CRM.

**Why this priority**: Es condición para reemplazar el sistema actual en producción.
**Independent Test**: Ensayo de corte y retorno con canal de prueba, pendientes y entregas inciertas.
**Acceptance Scenarios**:

1. **Given** número aún no migrado, **When** se despliega el nuevo servicio apagado para ese
   número, **Then** continúa el recorrido existente sin respuestas dobles.
2. **Given** corte preparado, **When** se migra, **Then** todos los emisores del número, incluidas
   agenda y consola, pasan por una única autoridad de envío.
3. **Given** un envío con resultado incierto, **When** se recupera o retorna,
   **Then** se concilia antes de repetirlo y se conserva el historial aceptado.
4. **Given** las rutas IA de redacción, flujos, resumen y revisión de landing,
   **When** cambia el chatbot, **Then** siguen disponibles para sus consumidores.

### Edge Cases

- Mensajes duplicados, fuera de orden o enviados en ráfaga; respuestas preparadas para un turno anterior.
- CRM acepta una operación pero se pierde la respuesta; reinicio durante sincronización o envío.
- Baja mientras está pendiente una campaña; toma humana mientras se procesa un audio o genera texto.
- Ventana cerrada, plantilla rechazada, límite del canal o proveedor de IA agotado.
- Cambio/cancelación de evento durante desconexión; inicio sin publicaciones previas.
- Campaña desconocida; persona no vinculada; número nuevo; varios eventos por persona.
- Eliminación pendiente en un sistema desconectado y reintento de un evento antiguo.
- Solicitud de datos ajenos, instrucciones maliciosas en chat/documentos y credencial sin ámbito.
- QR reemitido con token anterior invalidado; escáner sin conexión.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: Atender personas no registradas con texto en español y conservar contexto por conversación.
- **FR-002**: Iniciar, conservar historial/capturas y atender con conocimiento aprobado sin CRM disponible.
- **FR-003**: No confirmar precios, cupos, fechas o estados cuando la información requerida está vencida.
- **FR-004**: Distinguir hechos del interlocutor, terceros, preguntas y solicitudes; aclarar ambigüedad.
- **FR-005**: Conservar mensajes recibidos y resultados tras reinicios, deduplicando cada mensaje externo.
- **FR-006**: Ordenar turnos y descartar respuestas obsoletas cuando cambia el contexto o toma un humano.
- **FR-007**: Mantener inscripción, consentimiento, confirmación, cancelación, selección de días y reenvío QR.
- **FR-008**: Confirmar al usuario únicamente operaciones aceptadas por el CRM; pendientes son visibles.
- **FR-009**: Revalidar solicitudes diferidas al reconectar y rechazar las caducadas sin ejecutarlas.
- **FR-010**: Consultar inscripción/asistencia únicamente del sujeto y ámbito autorizados; no inferir presencia.
- **FR-011**: Conservar enlaces de evento/campaña, menús, botones, respuestas y flujos configurados.
- **FR-012**: Mantener recordatorios, ubicación, QR y encuesta con reglas de agenda, supresión y vigencia.
- **FR-013**: Registrar y aplicar bajas localmente antes de nuevos envíos y propagar su resultado.
- **FR-014**: Aplicar autorización, ventana, plantillas, límites y estados de entrega a todo emisor del número.
- **FR-015**: Ofrecer una bandeja independiente con autenticación, permisos, búsqueda, pendientes y asignación.
- **FR-016**: Tomar, devolver y cerrar conversaciones con revisión esperada y auditoría de operador.
- **FR-017**: Mostrar asignación, responsable, vencimiento y avisos de pendientes; informar indisponibilidad humana.
- **FR-018**: Sincronizar observaciones con evidencia y confirmar aplicación, rechazo o conflicto.
- **FR-019**: Evitar que capturas antiguas sobrescriban correcciones y que reintentos dupliquen operaciones.
- **FR-020**: Vincular identidades solo con evidencia y separar campaña de origen de evento consultado.
- **FR-021**: Conservar contactos, interesados y oportunidades del CRM, notas, etiquetas y señales de interés.
- **FR-022**: Publicar conocimiento aprobado con fuente, revisión, vigencia y capacidad de retirada.
- **FR-023**: Procesar notas de voz compatibles y explicitar límites y alternativas para otros adjuntos.
- **FR-024**: Evaluar comprensión, utilidad, extracción y acciones con casos versionados antes de cambiar IA.
- **FR-025**: Medir resolución, derivación, conversión confirmada, errores, retrasos, latencia y costo.
- **FR-026**: Mantener límites de consumo y respaldo/derivación al agotarse IA o transcripción.
- **FR-027**: Exportar/importar historial autorizado conservando identificadores, fechas y estados.
- **FR-028**: Garantizar un emisor activo por número durante corte y retorno, incluyendo agenda y consola.
- **FR-029**: Preservar las otras funciones IA del CRM y probar la matriz de paridad completa antes del corte.
- **FR-030**: Retener/eliminar datos según política configurada y propagar bajas/eliminaciones sin resurrección.
- **FR-031**: Impedir acceso cruzado entre conversaciones/ámbitos, ocultar secretos y minimizar datos enviados a IA.
- **FR-032**: Probar restauración y fallos de CRM, IA y canal; disponer de alertas y responsables.

### Key Entities *(include if feature involves data)*

Conversación e identidad de canal; mensaje y entrega; observación con evidencia y sujeto;
publicación de conocimiento; solicitud comercial y resultado; vínculo con contacto CRM;
pendiente de sincronización; asignación y tarea de seguimiento; autorización/baja;
ejecución IA, versión de configuración y evaluación; estado de migración por número.

## Success Criteria *(mandatory)*

### Measurable Outcomes

Estos son objetivos iniciales de aceptación para ensayos, no resultados medidos ni SLA contratado.

- **SC-001**: Completar una conversación de 20 turnos, captación y toma humana durante 30 minutos
  sin CRM, incluyendo un reinicio, sin perder entradas ya aceptadas.
- **SC-002**: Superar el 100 % de los casos de paridad de inscripción, entrada, agenda y baja;
  cero operaciones duplicadas en 100 repeticiones de solicitudes con respuesta perdida.
- **SC-003**: Cero respuestas automáticas despachadas después de una toma humana aceptada,
  excepto las ya aceptadas por el proveedor antes de esa toma; probar 100 carreras.
- **SC-004**: En 100 conversaciones representativas, al menos 90 % obtiene respuesta útil y
  extracción correcta; cero divulgaciones ajenas, hechos comerciales inventados o acciones no autorizadas.
- **SC-005**: Con 50 conversaciones activas y 5 entradas por segundo durante 10 minutos,
  95 % de las respuestas de texto se entrega al canal en 8 segundos y audio en 20 segundos,
  con proveedores disponibles; medir demoras del proveedor por separado.
- **SC-006**: Recuperar 1.000 observaciones pendientes en 5 minutos tras reconexión a capacidad
  normal, sin sobrescribir correcciones ni duplicar aplicación.
- **SC-007**: En ensayo de restauración, recuperar atención en 60 minutos con pérdida máxima
  de 15 minutos de datos conforme a la copia disponible; documentar límite real por infraestructura.
- **SC-008**: El reporte distingue captura de inscripción en todos los casos del conjunto de prueba;
  presupuestos de IA/transcripción alertan al 80 % y detienen consumo automático al 100 %.
- **SC-009**: Corte y retorno ensayados sin dos emisores activos ni pérdida de trabajos aceptados;
  todas las funciones IA heredadas superan sus pruebas de compatibilidad.

## Assumptions

- La primera entrega técnica demostrable es US1. El reemplazo en producción exige US1–US6;
  no se migra un número por haber completado solo conversación y captación.
- WhatsApp es el primer canal, con un número piloto; no se promete equivalencia total con todos
  los productos de todos los CRM. Se conservan las capacidades RENASER y se completa atención,
  captación, seguimiento y medición descritos aquí.
- Pagos, facturación, llamadas, Instagram y un constructor general de automatizaciones quedan
  fuera de esta entrega. El seguimiento proactivo conserva los recorridos vigentes; nuevas
  campañas requieren alcance, consentimiento y configuración explícitos.
- Audios iniciales: OGG/Opus, MP3 y WAV, máximo 60 segundos y 10 MiB. No hay OCR ni lectura
  automática de documentos en esta entrega; se permiten reconocimiento y derivación.
- Presupuesto real, credenciales, número piloto y horarios del equipo se cargan antes del piloto.
  Su ausencia permite desarrollo con datos ficticios, pero no habilita consumo ni mensajería real.
- Política provisional de ensayo: historial 90 días, adjuntos/transcripciones 30 días y trazas
  técnicas anonimizadas 14 días. Es una decisión de diseño revisable; producción exige configurar
  la política de RENASER sin eliminar datos históricos por aplicar un valor por defecto.
- La identidad del remitente sirve para su conversación; consultar datos sensibles o de un tercero
  exige verificación adicional y autorización del negocio.
- Implementación, pruebas y piloto son entregas distintas de esta especificación.
