# Limpieza del bot antiguo (el «bot de Spring»)

Rama `limpieza/bot-antiguo`, 14 oct 2026. Desde el 13 oct producción contesta WhatsApp **solo** con el
chatbot de Python (`conversation-service/`, spec `specs/002-chatbot-independiente`, fase NUEVO). El bot
que vivía dentro del CRM (Spring) estaba en pausa por fase (`EstadoDelBot.enPausa()`, commit 9710b8b)
y su código solo servía para la vuelta atrás. Ricardo decidió quitarlo para que nadie lo confunda con
el chatbot vigente al hacer mejoras.

Regla de la limpieza: **se quita código, no datos**. Ninguna migración nueva, ninguna tabla ni columna
borrada; las migraciones existentes (Java `V*`, Python `migrations/`) no se tocan.

## 1. Qué era el bot antiguo

Un mensaje entrante a Spring (`POST /webhooks/whatsapp`) se guarda en el inbox, el worker lo pasa a
`InboundDespachador`, que publica `MensajeEntranteRecibido`. El bot antiguo era **el único oyente** de
ese evento:

```
MensajeEntranteRecibido
  -> PuenteAgente                    (agentclient, @TransactionalEventListener AFTER_COMMIT)
     -> PausaDelBot / EstadoDelBot   (interruptor de /bot o fase NUEVO: no contesta)
     -> InscripcionPorWhatsApp       (inscripción por chat con el (slug) del evento)
     -> EntradaPorCampana            (enlace (c:…) de una campaña, ruta del bot por campaña)
     -> MenuDelBot                   (menú, botones bot:…, respuestas configuradas, CaptacionRedes)
     -> POST /agent/invoke           (grafo `chatbot` de agent-service, 5 s)
     -> RescateDelBot                (POST /agent/responder-con-contexto, flujos del evento)
     -> texto de respaldo («Le pasamos tu mensaje a nuestro equipo…»)
RecordatorioInscripcion              (@Scheduled: «¿seguimos?» a quien quedó a medias)
```

Y su configuración desde la consola: la pantalla `/bot` (interruptor, menú de bienvenida, respuestas,
flujos por evento, rutas de campaña, «Redactar con IA»), servida por `/api/admin/bot/*` y
`/api/admin/campanas/{id}/ruta*`.

### Archivos del bot antiguo

**Spring — conversación** (`src/main/java/com/renaser/crm/renaser_crm/`)

| Archivo | Qué hacía |
|---|---|
| `agentclient/application/PuenteAgente.java` | El oyente: decide quién contesta cada entrante |
| `agentclient/application/MenuDelBot.java` | Menú, botones `bot:…`, respuestas configuradas, rutas de campaña |
| `agentclient/application/CaptacionRedes.java` | Captación «vengo de Instagram» → nombre → ciudad → grupo |
| `agentclient/application/EntradaPorCampana.java` | Enlace `(c:…)` de campaña |
| `agentclient/application/RescateDelBot.java` | IA con datos del evento antes del respaldo |
| `agentclient/application/OpcionBot.java`, `OpcionesDeFlujo.java`, `TextoBot.java`, `TextosBot.java` | Botones y textos del menú |
| `agentclient/application/ContextoAgente.java`, `RespuestaAgente.java` | Petición y validación de `/agent/invoke` |
| `agentclient/application/AccionesAgenteComoEventos.java` | Acciones propuestas por el modelo → eventos de dominio |
| `agentclient/application/RutasDeCampana.java`, `agentclient/config/RutasDeCampanaConfig.java` | Rutas de campaña del bot |
| `intake/InscripcionPorWhatsApp.java`, `InscripcionChat.java`, `InscripcionChatRepository.java` | Inscripción por chat (pasos nombre/consentimiento/días) |
| `intake/RecordatorioInscripcion.java` | «¿Seguimos?» a quien quedó a medias |
| `attendee/EstadoDelBot.java`, `shared/ports/PausaDelBot.java` | Interruptor del bot (`bot_estado`) y pausa por fase |
| `attendee/DominioProximosEventosSource.java`, `shared/ports/ProximosEventosSource.java` | «Próximos eventos» del menú |
| `shared/ports/InscripcionPorChat.java`, `AgentActionSink.java`, `AccionAgente.java`, `AgentRequest.java`, `AgentResult.java`, `RespuestaConContexto.java` | Puertos usados solo por el bot |
| `devsupport/LogAgentActionSink.java` | Stand-in de `AgentActionSink` |
| `whatsapp/HistorialSaliente.java`, `whatsapp/application/HistorialSalienteImpl.java` | Último saliente, para deducir el paso de la captación |

**Spring — configuración del bot desde la consola**

| Archivo | Qué hacía |
|---|---|
| `api/BotAdminController.java` | `/api/admin/bot/{estado,menu,respuestas,…}` y `/api/admin/campanas/{id}/ruta*` |
| `api/BotRedaccionController.java` | `POST /api/admin/bot/redactar` («Redactar con IA») |
| `api/FlujosSugeridosService.java`, `api/PlantillasDeFlujos.java` | Flujos sugeridos por evento |
| `attendee/RespuestasDelBot.java`, `ReglasDelBot.java`, `RespuestaDelBot.java`, `RespuestaDelBotRepository.java`, `MenuDelBot.java`, `MenuDelBotRepository.java`, `shared/ports/RespuestasBotSource.java` | Menú y respuestas (`bot_menu`, `bot_respuesta`) |
| `campanas/aplicacion/RutaDeCampana.java` | Encender/copiar la ruta del bot de una campaña |
| `api/dto/` `BorradoresActivadosDto`, `BotonBot`, `EstadoBotDto`, `EstadoBotGuardar`, `FlujosSugeridosDto`, `MenuBotDto`, `MenuBotGuardar`, `OrdenRespuestasBot`, `RedactarRespuestaBot`, `RespuestaBotActiva`, `RespuestaBotDto`, `RespuestaBotGuardar`, `RespuestaIaEvento`, `RutaCampanaDto` | DTO de esas rutas |

**crm-ui**: `features/bot/` (pantalla `/bot`: interruptor, menú, respuestas, flujos por evento,
redactar con IA, vista de WhatsApp), `core/bot/` (cliente de `/api/admin/bot`, análisis de flujos), la
ruta `/bot` y su entrada «Bot» en la navegación, el enlace «Ruta del bot» en las campañas del evento, y
la parte «redactar respuesta del bot» de `core/ia/asistente-ia.ts`.

**agent-service**: el grafo `chatbot` (`/agent/invoke`) y el de rescate `con_contexto`
(`/agent/responder-con-contexto`), que solo llamaba el bot de Spring. Ver §3 para `redaccion` y
`flujos`.

## 2. Qué se queda y por qué

| Pieza | Por qué se queda |
|---|---|
| `whatsapp/` entero salvo `HistorialSaliente*`: webhook, inbox, `InboundDespachador`, `MensajeriaSaliente`, `RutaDeSalida`, plantillas | Es el canal: envíos salientes (plantillas, campañas, entradas/QR, agenda, no-show) y su ruta por fase (LEGADO/SOMBRA/NUEVO/RETORNO) hacia el bot de Python |
| `InboundDespachador` sin cambios | Sigue guardando todo entrante (conversación, ventana de 24 h) y publicando `CONFIRMO`/`NO_PODRE`, Flows y la baja por palabra clave: no son el bot conversacional sino la respuesta a plantillas y la ley |
| `MensajeEntranteRecibido` (evento) | Contrato de `contracts/events.md`; queda sin oyente |
| `ClaveDeEnvio` | La usa `MensajeriaSalienteImpl` en cada envío; sin turnos abiertos es la identidad. Ver riesgos |
| `conversationclient/` entero | Integración con `conversation-service` (bandeja, entradas, flujos, atribuciones, observaciones, publicaciones) |
| `attendee/RecorridosDelBot.java` + `shared/ports/RecorridoBot.java` (solo `anotar`) | `AtribucionesConversacion` (bot de Python) anota `CAMPANA_ENTRADA` en `bot_recorrido`; el embudo de campañas y los KPIs lo leen. Se quitan `sinCoincidencia`/`coincidio` (solo el rescate) |
| `contactos/CaptacionEnContactos.java` + `shared/ports/CaptacionRedesSink.java` | La captación del bot de Python llega a la ficha por aquí (`ObservacionesConversacion`) |
| `shared/ports/OrigenDelContacto`, `InteresadosSink`, `EventoInfoSource`, `MessagingContextSource`, `MensajeInteractivo` | Los usan la agenda, campañas, contactos y `conversationclient` |
| `shared/ports/AgentClient` con `resumirConversacion` y `redactarMensaje`; `HttpAgentClient`, `FakeAgentClient`, `AgenteConfig`, `AgenteProperties`, `RespuestaAsistente` | Resumen IA de una conversación (consola) y recordatorios/encuestas como texto libre (`scheduling/MensajesLibres`) |
| `api/AsistenteIaService` (resumir), `ResumenIaController` | «Resumen con IA» en `/conversaciones` |
| Lectores `KpisLector`, `EmbudoCampanas`, `ConsultasCampanas`, `OrigenDelContactoDb`, `ConversacionConsultaService` | Leen `bot_recorrido`, `bot_respuesta`, `inscripcion_chat` por SQL: KPIs, embudo y la historia ya guardada |
| `renaser.agente.texto-fallback` | `ConversacionConsultaService` lo usa para marcar «Pasado al equipo» en mensajes ya enviados |
| `renaser.campanas.bot` | Lo leen `OrigenDelContactoDb` y `AtribucionesConversacion` (atribución `(c:…)` del bot de Python) |
| `RENASER_BOT_GRUPO_WHATSAPP` en `deploy/compose.yaml` y `chatbot.remoto.sh` | Se lo pasa al bot de Python (`CONVERSATION_GRUPO_WHATSAPP_URL`) |
| Eventos `AsistenteEligioDias`, `AsistentePidioReenvioQr` y sus oyentes | Contrato de dominio (`contracts/events.md`). Quedan sin publicador en el código de producción |
| Consentimiento de la inscripción por WhatsApp | Lo publica el feed al bot de Python; las constantes pasan a `intake/ConsentimientoWhatsApp.java` |
| Entidades `Evento` (`respuesta_ia`, `inscripcion_whatsapp`) y `Campana` (`ruta_activa`) | Mapean columnas que siguen existiendo. `inscripcion_whatsapp` la publica el feed al bot de Python |
| crm-ui `features/eventos/flujo-mensajes.ts` | No es el bot: es la secuencia de plantillas del evento (registro, confirmación, recordatorios, entrada, encuesta), viva |
| crm-ui «Lo que el bot sabe» del editor de eventos | Son las `info[]` del evento (cómo llegar, horario) que el feed publica al bot de Python |
| `agent-service`: `resumen`, `redactar_mensaje`, `redactar_flyer`, `corregir_flyer`, `revisar_landing`, `feedback` | Los llaman la consola, la agenda, flyers y campañas |

## 3. Tablas y columnas que quedan huérfanas

Ningún código las escribe después de la limpieza (se conservan los datos y los lectores):

| Tabla / columna | Migración | Quién la lee todavía |
|---|---|---|
| `crm.bot_menu` | V11 | nadie |
| `crm.bot_respuesta` | V11, V13, V17 | `KpisLector` (títulos), `ConsultasCampanas` (cuenta por campaña) |
| `crm.bot_estado` | V15 | nadie |
| `crm.bot_sin_coincidencia` | V13 | nadie |
| `crm.inscripcion_chat` | V10, V12, V17 | `KpisLector` (inscritos por chat, histórico) |
| `crm.evento.respuesta_ia` | V13 | nadie (la entidad la sigue mapeando) |
| `crm.campana.ruta_activa` | V17 | `OrigenDelContactoDb`, `ConsultasCampanas` (la consola ya no la cambia) |

`crm.bot_recorrido` **no** queda huérfana: la sigue escribiendo `AtribucionesConversacion`.

## 4. Efecto sobre `encender-chatbot.sh retorno`

`retorno` devuelve el webhook de Meta al CRM y deja el bot de Python en SOMBRA. Antes, el CRM
contestaba con el bot de Spring. **Ahora no hay bot automático en el CRM**:

- cada mensaje se guarda y se ve en `/conversaciones` (y abre la ventana de 24 h para responder a mano);
- siguen funcionando `CONFIRMO`/`NO_PODRE` de las plantillas, las respuestas de Flows y la baja por
  palabra clave;
- nadie recibe menú, respuestas del agente, inscripción por chat ni «¿seguimos?».

Es decir, `retorno` sirve ahora para «el bot de Python no debe hablar; el equipo atiende a mano desde el
CRM». Para volver a tener respuestas automáticas hay que corregir el bot de Python y volver a `nuevo`.
Si de verdad hiciera falta el bot de Spring, está en la historia de git (commit anterior a esta rama,
`dea3774`).

## 5. Riesgos y decisiones abiertas

Ver el informe de la rama (resultado de las pruebas y lo que debe decidir Ricardo).
