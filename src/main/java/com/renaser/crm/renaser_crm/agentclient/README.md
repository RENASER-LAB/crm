# agentclient/ — P1

El cliente del Agent Service (`agent-service/`, LangGraph) para las ayudas de IA que el CRM pide hoy:

| Quién llama | Ruta del agente | Para qué |
|---|---|---|
| `api.AsistenteIaService` («Resumen con IA» en `/conversaciones`) | `POST /agent/conversacion/resumen` | Resumen, intención, siguiente paso y borrador para el equipo. No envía nada |
| `scheduling.MensajesLibres` (agenda) | `POST /agent/redactar-mensaje` | Recordatorio o encuesta como texto libre con la ventana de 24 h abierta; sin respuesta, sale el texto de respaldo |

Los flyers y la revisión de landings tienen sus propios clientes en `campanas/`.

**Este módulo ya no contesta WhatsApp.** El bot de Spring (menú, captación de redes, inscripción por
chat, `POST /agent/invoke`, rescate con IA) se quitó: las conversaciones las atiende el bot de
`conversation-service/` y el CRM se integra con él por `conversationclient/`. Ver
`docs/limpieza-bot-antiguo.md`.

## El agente apagado no tumba nada

`HttpAgentClient` traduce timeout, conexión rechazada, 4xx/5xx, JSON inválido y respuestas que no
cumplen el contrato (`RespuestaAsistente`) a `Optional.empty()`. Nunca lanza: la consola responde
«la IA no está disponible» y la agenda usa su texto de respaldo.

`renaser.agente.modo=fake` (`FakeAgentClient`) devuelve textos fijos que dicen que son de prueba, y
vacío para los recordatorios libres.
