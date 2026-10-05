# Modelo de datos propuesto

Estado: tablas de base propia creadas por las migraciones de `conversation-service/migrations/`.
Las entidades de historias posteriores tienen estructura preparada, sin sus APIs/workers todavía.
`sesion`, `intento_login` y `schema_migrations` son detalles con claves hash/natural documentadas
en el README; auditoría es inmutable, con revisión fija de creación. CRM no concede credenciales SQL.
Los IDs CRM existentes se referencian sin cambiar su versión. Tablas CRM se amplían solo cuando
el adaptador necesite idempotencia/publicación, con migraciones nuevas y sin editar Flyway previo.

## Restricciones comunes

- G1: «id UUIDv7 NOT NULL; ambito NOT NULL; fechas UTC; revisión entera creciente» en entidades
  nuevas con identidad. En tablas de detalle usar clave compuesta documentada.
- G2: «La clave de deduplicación y el efecto local se confirman en la misma transacción».
- G3: «Misma clave con contenido distinto produce conflicto; no actualiza el resultado anterior».
- G4: «Sin base propia disponible no se acepta ni procesa trabajo durable; no hay fallback a RAM».

## Entidades

| Entidad | Datos y relaciones | Restricciones/propiedad |
| --- | --- | --- |
| cuenta_canal | cuenta del proveedor, número lógico, fase migración, revisión, credencial referenciada | UNIQUE(ambito, proveedor, cuenta_externa); un dueño de envío vigente |
| identidad_canal | cuenta, interlocutor externo, vínculo CRM opcional, evidencia de vínculo | UNIQUE(ambito, cuenta_id, interlocutor); crm_contact_id nullable |
| conversacion | identidad, revisión, secuencia, atención, operador opcional, último mensaje entrante | UNIQUE(ambito, cuenta_id, identidad_id); cierre conserva historial |
| mensaje | conversación, secuencia, direction, provider_message_id, tipo, texto/referencia privada | UNIQUE(cuenta_id, provider_message_id) para entrantes con ID; UNIQUE(conversacion_id, secuencia) |
| observacion | mensaje fuente, sujeto, campo, valor, confianza, versión base CRM opcional | No se consolida por nombre; evidencia obligatoria; valor ambiguo no se aplica |
| publicacion | fuente, entidad externa, revisión, contenido, published_at, valid_until, retirada | UNIQUE(ambito, fuente, entidad_externa, revision); rechazar revisión anterior |
| solicitud_negocio | operation_id, conversación, actor/sujeto, tipo, datos, autorización, expires_at | UNIQUE(ambito, operation_id); petición y resultado recuperables; expiración obligatoria |
| trabajo_integracion | evento, origen, entidad, secuencia, payload_hash, intentos, lease, resultado | UNIQUE(ambito, event_id); G2/G3; orden por entidad y recuperación de lease |
| envio | origen, solicitud, contenido/plantilla, revisión de conversación, vigencia, provider_id | UNIQUE(ambito, idempotency_key); G3; autorización y vigencia revalidadas al despachar |
| autorizacion_envio | cuenta/sujeto, finalidad, evidencia, estado, vigencia y revisión | Referencia ID/revisión; no concede permiso un booleano del cuerpo; revocación bloquea pendientes |
| plantilla_autorizada | cuenta, nombre/idioma, finalidad, variables, procedencia, aprobación y vigencia | UNIQUE(ambito, cuenta_id, nombre, idioma); estado APROBADA y variables exactas al despachar |
| supresion | ámbito/sujeto, fecha, motivo, procedencia, versión | Gana en todas las cuentas del ámbito; UPDATE/DELETE prohibidos; cancela pendientes |
| tarea_seguimiento | conversación/contacto, responsable, vencimiento, estado, evidencia | UNIQUE(ambito, source_operation_id); no duplica una tarea por reintento |
| operador/sesion | login, hash contraseña, roles, cuentas; hash token sesión, expiración/revocación | login único; nunca guardar contraseña/token en claro; ámbito derivado de sesión |
| ejecucion_ia | turno, modelo/configuración, conocimiento usado, tokens, costos, revisión | Costos desconocidos no equivalen a cero; registros sin secretos ni datos ajenos |
| medio | mensaje, media_id, tipo, bytes, duración, clave privada, expiración, transcripción | Audio <=60 s y <=10 MiB; OGG/Opus, MP3 o WAV; no URLs arbitrarias |
| tombstone | sujeto/ámbito, versión, fecha, sistemas pendientes | Eventos previos no restauran datos eliminados; retener lo mínimo según política |

## Estados y transiciones

- **Atención**: AUTOMATICA → PENDIENTE_HUMANO → TOMADA → AUTOMATICA o CERRADA;
  AUTOMATICA puede solicitar TOMADA. Cada transición exige revisión esperada; conflicto devuelve 409.
  PENDIENTE_HUMANO bloquea respuestas automáticas salvo acuse de derivación explícitamente permitido.
  Toma con envío en vuelo permanece pendiente hasta conciliación. Mensaje nuevo en CERRADA reabre
  según asignación vigente y registra la transición; no revive respuestas preparadas anteriores.
- **Operación comercial**: PENDIENTE → APLICADA | RECHAZADA | CONFLICTO | EXPIRADA.
  APLICADA contiene IDs y versión del negocio. Estados terminales se repiten ante reintento idéntico.
- **Integración**: PENDIENTE → PROCESANDO → APLICADO | RECHAZADO | CONFLICTO | INTERVENCION.
  Fallo recuperable o lease vencido vuelve a PENDIENTE con mismo ID; conflicto no hace retry infinito.
- **Envío**: PENDIENTE → DESPACHANDO → ACEPTADO | RECHAZADO | INCIERTO.
  Proveedor reporta ENVIADO, ENTREGADO, LEIDO o FALLIDO mediante eventos separados de ejecución.
  Acuses se deduplican y no rebajan una entrega ya probada por llegar fuera de orden.
- **Seguimiento**: PENDIENTE → ASIGNADA → RESUELTA | CANCELADA; vencida se deriva de fecha/estado.
- **Migración**: LEGADO → SOMBRA → PREPARADO → NUEVO → RETORNO → LEGADO.
  SOMBRA jamás envía; PREPARADO congela/drena; NUEVO requiere evidencia y único dueño.

## Transacciones y concurrencia

Entrada: inbox + mensaje + secuencia. Resultado del turno: respuesta + observaciones + envíos +
outbox. Aplicación CRM: registro dedup + validación + cambio + resultado en una transacción CRM.
No mantener una transacción SQL abierta mientras se espera IA o proveedor. Fencing token y
revisión impiden que un worker antiguo escriba tras expirar su lease. No se inicia otro envío
mientras el resultado anterior sea incierto. Índices por pendientes/fecha y paginación por cursor.

## Datos replicados, conflictos y eliminación

Campo comercial lo resuelve CRM: aceptar observación nueva compatible, rechazar inválida o dejar
conflicto con valor propuesto, evidencia y versión esperada. Un dato de tercero no modifica al
interlocutor. Bots publican hechos de conversación; no reemplazan la ficha consolidada.
Conocimiento conserva fuente y vigencia; historial mantiene ID original al proyectarse/importarse.
Borrado debe abarcar mensajes, adjuntos, observaciones, proyecciones y evaluación, con tombstone
mínimo hasta completar propagación. No se purga historial previo del CRM por defaults de prueba.
