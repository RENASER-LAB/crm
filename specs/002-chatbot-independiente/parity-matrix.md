# Matriz de paridad y mejoras obligatorias

Revisada contra código local el 2026-10-02. No acredita ejecución ni habilitación en producción.
J = `src/main/java/com/renaser/crm/renaser_crm/`.
T = `src/test/java/com/renaser/crm/renaser_crm/`.
Todas las filas están **pendientes de prueba contra el nuevo servicio**.

| ID | Capacidad / requisitos | Evidencia actual | Prueba existente / aceptación nueva |
| --- | --- | --- | --- |
| PAR-01 | Webhook, firma y dedup; FR-005 | J/whatsapp/web/WhatsAppWebhookController.java; InboundDespachador | T/integracion/IdempotenciaInboxIT.java; commit antes de 2xx y ningún efecto repetido |
| PAR-02 | Registro/nombre/consentimiento/cierre; FR-007 | J/intake/InscripcionPorWhatsApp.java: atender, recibirConsentimiento, inscribir | T/InscripcionPorWhatsAppIT.java; alta válida, baja/cierre/rechazo y reinicio a mitad |
| PAR-03 | QR e invalidación; FR-007/FR-008 | J/ticketing/TicketEmisionListener.java; EventosDeP1Listener.alPedirEntrada | T/InscripcionPorWhatsAppIT.java; reenvío conserva confirmación de REGISTRADO sin duplicar ticket por retry |
| PAR-04 | Confirmar/cancelar/días/feedback; FR-007/FR-012 | J/agentclient/application/AccionesAgenteComoEventos.java; J/attendee/EventosDeP1Listener.java | T/agentclient/AccionesAgenteComoEventosTest.java; T/EventosDeP1IT.java; negocio confirma transición |
| PAR-05 | Menú/ubicación/horario/respuestas; FR-011 | J/agentclient/application/MenuDelBot.java | T/MenuDelBotIT.java; T/MensajesInteractivosIT.java; IDs/botones y ubicación sobreviven al cambio |
| PAR-06 | Campaña/variante/evento/día; FR-020 | MenuDelBot.entrarPorCampana/enviarRuta; InscripcionPorWhatsApp.Origen | T/agentclient/RutaDeCampanaIT.java; slugGana y atribución sin contaminar otro evento |
| PAR-07 | Agenda/QR/encuesta/reprogramación; FR-012 | J/scheduling/application/AgendaService.java; EnvioEjecutor | T/scheduling/application/AgendaServiceTest.java; T/integracion/AgendaConcurrenciaIT.java; sin doble emisor |
| PAR-08 | Inscripción abandonada; FR-012/FR-014 | J/intake/RecordatorioInscripcion.java | T/RecordatorioInscripcionIT.java; conserva envío único, ventana, baja y nuevo despachador |
| PAR-09 | Baja/consentimiento/ventana/plantillas/topes; FR-013/FR-014 | J/policy/PolicyGateImpl.java; J/consent/SupresionListener.java; TextoBaja | T/PolicyGateIT.java; T/whatsapp/domain/TextoBajaTest.java; baja gana para todos los orígenes |
| PAR-10 | Responder desde consola/historial/pendientes; FR-015/FR-016 | J/api/ConversacionesController.java; RespuestaConsola; ConversacionConsultaService | T/RespuestaConsolaIT.java; T/ConversacionesPendientesIT.java; estado real de entrega y rechazo |
| PAR-11 | Pausa y separación persona/evento; FR-006/FR-031 | J/attendee/EstadoDelBot.java; PuenteAgente; InboundDespachador.resolverAsistente | T/integracion/PausaDelBotWebhookIT.java; T/InscritoEnVariosEventosIT.java; guardar en pausa sin responder |
| PAR-12 | Otros consumidores IA; FR-029 | agent-service/src/event_agent/api/routes.py | agent-service/tests/test_api.py, test_asistente_equipo.py, test_flujos_y_contexto.py, test_redactar_mensaje.py, test_revisar_landing.py, test_feedback.py, test_schemas.py |

## Emisores que pasan al despachador único

Frontera actual: `J/whatsapp/application/MensajeriaSalienteImpl.java`, método `enviar`.
Productores: `PuenteAgente`, `MenuDelBot`, `scheduling/application/EnvioEjecutor`,
`api/RespuestaConsola` e `intake/RecordatorioInscripcion`. Migrar solo PuenteAgente es insuficiente.
No emitir de nuevo un mensaje que ya fue aceptado por el proveedor antes del corte.

## Rutas IA preservadas

`GET /health`; `POST /agent/invoke`, `/agent/responder-con-contexto`, `/agent/redactar-mensaje`,
`/agent/revisar-landing`, `/agent/conversacion/resumen`, `/agent/bot/redactar`, `/agent/bot/flujos`
y `/agent/feedback/resumen`. Preservar formas de respuesta y fallbacks propios de cada ruta;
no asumir que todas usan el mismo tratamiento de errores.

## Mejoras obligatorias, no conductas defectuosas a copiar

- Webhook actual captura error de ingesta y puede devolver 200 sin persistencia: nuevo contrato
  exige commit durable antes de ACK y 503 ante fallo recuperable de almacenamiento.
- Checkpointer heredado puede caer a RAM: nuevo bot exige BD propia en readiness y no simula
  memoria durable con RAM. Esto no obliga a reescribir las rutas IA heredadas en esta entrega.
- Handoff actual se infiere por mensajes; la nueva toma humana requiere estado propio,
  revisión y asignación persistentes. Pausa global existente no demuestra exclusión por chat.
- Basic auth de Caddy no equivale a identidad individual: operadores del bot tienen sesión/rol.
- Pruebas con dos destinatarios no demuestran soporte para varias cuentas WhatsApp empresariales.

## Evidencia de salida

Por cada PAR registrar caso, fixture, versión, resultado y enlace a ejecución; distinguir legado
contra fake de nuevo recorrido contra fake y piloto. Ninguna fila se marca superada sin ejecución.
También conservar pruebas de QR/escáner (`crm-ui/src/app/core/checkin/`, `crm-ui/src/app/core/qr/`).
