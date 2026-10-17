# Limpieza del bot antiguo (el «bot de Spring»)

Rama `limpieza/bot-antiguo`, 14 oct 2026. Desde el 13 oct producción contesta WhatsApp **solo** con el
chatbot de Python (`conversation-service/`, spec `specs/Draft/002-chatbot-independiente`, fase NUEVO). El bot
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
(`/agent/responder-con-contexto`), que solo llamaba el bot de Spring, con su memoria por hilo
(`checkpointer.py`, esquema `langgraph`), sus esquemas y su parte de `contracts/openapi-agent.yaml`, los
evals de intenciones y `scripts/demo.sh`. `redaccion` y `flujos` se quedan (ver §5).

**Otros**: el puerto `HistorialSaliente` de `whatsapp/` (solo lo leía la captación), las métricas
`agente.invocacion*`, el stand-in `LogAgentActionSink`, las propiedades `renaser.bot.*` y
`renaser.inscripcion-chat.*`, las rutas `/api/admin/campanas/{id}/ruta*` de `contracts/openapi-crm.yaml`
y sus dos operaciones generadas en `crm-ui/src/app/core/api`.

## 2. Qué se queda y por qué

| Pieza | Por qué se queda |
|---|---|
| `whatsapp/` entero salvo `HistorialSaliente*`: webhook, inbox, `InboundDespachador`, `MensajeriaSaliente`, `RutaDeSalida`, plantillas | Es el canal: envíos salientes (plantillas, campañas, entradas/QR, agenda, no-show) y su ruta por fase (LEGADO/SOMBRA/NUEVO/RETORNO) hacia el bot de Python |
| `InboundDespachador` (solo cambia cómo vincula la conversación, §6) | Sigue guardando todo entrante (conversación, ventana de 24 h) y publicando `CONFIRMO`/`NO_PODRE`, Flows y la baja por palabra clave: no son el bot conversacional sino la respuesta a plantillas y la ley |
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

## 5. Lo que se dejó a propósito

| Pieza | Por qué |
|---|---|
| `agent-service`: grafos `redaccion` y `flujos` (`/agent/bot/redactar`, `/agent/bot/flujos`) | Ya nadie los llama (eran de `/bot`), pero comparten paquete con `resumen`, que sí se usa, y la tarea los citaba como posibles ayudas de consola. **Decide Ricardo** si se quitan |
| `whatsapp/ClaveDeEnvio` (turnos de respuesta) | `MensajeriaSalienteImpl` la llama en cada envío y `SolicitudesEnvioIT`/`EmisorUnicoIT` prueban la traducción de claves; sin turnos abiertos es la identidad |
| `OrigenEnvio` `MENU`, `AGENTE`, `FALLBACK`, `INSCRIPCION` y sus reglas en el `PolicyGate` | Están en filas ya guardadas del outbox y en `PolicyGateIT`; tocar el gate no era necesario |
| Eventos `AsistenteEligioDias` y `AsistentePidioReenvioQr` con sus oyentes | Contrato de `contracts/events.md`; quedan sin publicador |
| `InteresadosSink.descartar` | Puerto vivo (lo prueba `InteresadosIT`); su único llamador era la inscripción por chat |
| `Evento.respuestaIa` / `permitirRespuestaIa` | Mapea `evento.respuesta_ia`, que sigue existiendo; ya nadie la cambia |
| `campana.rutaActiva` y `rutaRespuestas` en el detalle de la campaña (API y contrato) | Lectura de columnas que siguen; quitarlo cambiaba el contrato de una ruta viva |
| `renaser.agente.texto-fallback` | `/conversaciones` marca con él «Pasado al equipo» los mensajes que ya salieron |
| `vault/faq/` | Datos de marketing; lo leía el grafo `chatbot` |
| `conversation-service/tools/ensayo_corte.py` | Ensayo de la spec 002: espera respuestas del bot de Java en LEGADO/SOMBRA/RETORNO y **ya no pasa tal cual** |

## 6. Una corrección que hizo falta

Al quitar el bot, `InboundDosNumerosIT` e `HistorialConversacionIT` (vivas) se pusieron en rojo: la
conversación de un entrante no quedaba vinculada a su asistente. `InboundDespachador` lo vinculaba con
`ConversacionService.vincularAsistente`, que es `REQUIRES_NEW`: una transacción aparte que no ve la
conversación recién creada en la transacción del inbox (y, si ya existía, el UPDATE de la conversación al
confirmar pisaba el vínculo con `null`). Nunca funcionó; no se notaba porque la respuesta del bot salía
por `MensajeriaSalienteImpl`, que sí vinculaba. Ahora el entrante vincula con
`vincularAsistenteAlRecibir`, en la misma transacción. Sin esto, en LEGADO/RETORNO `/conversaciones`
mostraría conversaciones sin la persona.

## 7. Riesgos y lo que debe decidir Ricardo

- **`retorno` ya no es un plan B con bot** (§4). Si el bot de Python falla, la gente queda sin respuesta
  automática hasta que alguien conteste desde la consola.
- **Desplegar juntos CRM y agent-service.** Un CRM viejo con un agente nuevo recibiría 404 en
  `/agent/invoke` (el cliente lo trata como «sin agente» y manda el respaldo: no se cae). En fase NUEVO
  el CRM viejo tampoco lo llama.
- **Quitar o no `redaccion` y `flujos`** del agente (§5).
- **`ensayo_corte.py`**: actualizarlo a «el CRM guarda y no contesta» o retirarlo.
- Las tablas huérfanas (§3) se pueden borrar más adelante con una migración propia, si se decide que
  la historia ya no hace falta (los KPIs leen `bot_respuesta` e `inscripcion_chat`).

## 8. Verificación (14 oct 2026)

Mismas suites antes (en `dea3774`) y después, con las bases de ensayo de
`deploy/conversation-compose.yaml` (PostgreSQL de los IT en 15435 con `TEST_CRM_JDBC_URL`; el de
`conversation-service` en 15434). Nunca 5433 ni 5434.

| Suite | Antes | Después | Diferencia |
|---|---|---|---|
| Java unitarias (`./mvnw verify`, surefire) | 918, 0 fallos | 805, 0 fallos | −113: clases del bot borradas (MenuDelBot 30, PuenteAgente 16, CaptacionRedes 10, HttpAgentClient 10, ContratoTextoBot 8, ReglasDelBot 8, RescateDelBot 7, OpcionBot 6, MenuDelBotCampanas 6, RecordatorioInscripcion 3, AccionesAgente 2, RespuestaAgente 2, EstadoDelBotFase 2) y −2/−1 de redactar en AsistenteEquipoCliente y AsistenteIaCaido |
| Java integración (failsafe) | 613, 0 fallos, 0 omitidas | 556, 0 fallos, 0 omitidas | −59 en ITs del bot (InscripcionPorWhatsApp 11, FlujosDelBot 9, RecordatorioInscripcion 7, RutaDeCampana 6, MenuDelBot 4, BotAdmin 4, RespuestasDeCampana 4, PausaDelBot 3, RutaDeCampanaApagada 3, CaptacionRedes 2+1, RespuestaBotDosNumeros 1, PausaDelBotWebhook 1), −2 de redactar en AsistenteIaIT, −1 en HistorialConversacionIT; +2 de EntranteSinBotIT |
| crm-ui (`npm test`) | 115 archivos, 1470 | 109 archivos, 1430 | −40: los 6 specs de `features/bot` y `core/bot` (37) y 3 de redactar en `asistente-ia.spec` |
| crm-ui (`npm run build`) | OK, 4 avisos de presupuesto | OK, los mismos 4 avisos | — |
| agent-service (`uv run pytest`) | 243 | 159 | −84: chatbot_graph 21, seguimiento 19, responses 12, guards 6, classifier_llm 2, con_contexto 18 y esquemas del chatbot 6 |
| conversation-service (`uv run pytest`, con 15434) | 530 pasan, 1 falla | 530 pasan, 1 falla | La misma falla, preexistente: `openapi-crm.yaml` no valida en `/l/{codigo}/` 404 y `/sitios` 415 (de la 010); el contrato tiene los mismos 2 errores antes y después |
| Escenarios WhatsApp (`tools/escenarios_whatsapp.py`, DeepSeek real) | — | 112/112 sin evento · 112/112 con evento | — |
| Arranque real (perfil `dev`, puerto 18180, base 15435) | — | `/actuator/health` 200 UP; Flyway valida 35 migraciones y no aplica ninguna | Con el indicador de correo encendido da 503 solo porque en local no hay contraseña SMTP (`mail` DOWN; BD, liveness y readiness UP) |

Ninguna prueba que sobrevive pasó de verde a rojo. Las que cambiaron lo hicieron porque usaban el bot
(InteresadosIT anota por el puerto y convierte por el intake; EmisorUnicoIT, el inventario de emisores;
GestionEventosApagadaIT ya no pide `/api/admin/bot/menu`), y las dos que se pusieron en rojo por el
vínculo de §6 volvieron a verde con la corrección.

