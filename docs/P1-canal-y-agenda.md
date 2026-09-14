# Persona 1 — Canal WhatsApp, agenda y puente al agente

**Eres dueño de todo lo que sale y entra.** Si llega al celular de una persona, pasó por ti.

**Carpetas:** `src/main/java/com/renaser/crm/renaser_crm/whatsapp/` · `scheduling/` · `agentclient/` · migraciones `V2__p1_*.sql`

## Contratos

| Provees | Consumes |
|---|---|
| `WhatsAppGateway`, `ChannelPolicy` (puertos) | `PolicyGate`, `EventConfigSource` (P2) |
| Eventos: `MensajeEntranteRecibido`, `AsistenteConfirmo`, `AsistenteCancelo`, `AsistenteSolicitoBaja`, `FlowRespondido`, `EstadoEntregaActualizado` | Eventos: `AsistenteRegistrado`, `AsistenteConfirmado`, `AsistenteEstadoCambiado`, `TicketEmitido` (P2) |
| `contracts/templates.md` | `contracts/openapi-agent.yaml` (P4) |

**Nunca escribes en tablas de P2.** Publicas evento y él decide.

## Hora 0 (con los cuatro)
- [ ] `FakeWhatsAppGateway` (loguea `[FAKE WA] → to | plantilla | params`), `FakeChannelPolicy`, `FakeAgentClient` (devuelve `FUERA_DE_ALCANCE`, handoff)
- [ ] Tablas tuyas en `V1`: `whatsapp_inbox`, `whatsapp_outbox`, `conversacion`, `mensaje`, `plantilla`, `ventana_servicio`, `numero_whatsapp`, `envio_programado`

## Día 1 — 14 sep
**Meta (bloquea a todos, empieza ya)**
- [ ] App Business + Test Business Account → `PHONE_NUMBER_ID`, `WABA_ID`, `APP_SECRET`
- [ ] **5 números destinatarios confirmados** (cada uno valida su código hoy)
- [ ] Token de system user **sin expiración** (el del portal muere a las 24 h)
- [ ] **5 plantillas a revisión** según `contracts/templates.md`. Utility, con línea de BAJA, sin tono promocional. ~50 % rebota: hazlo primero
- [ ] Webhook: `cloudflared`, `GET` con `hub.challenge`, `POST` valida `X-Hub-Signature-256` sobre el **cuerpo crudo**, guarda en `whatsapp_inbox`, **responde 200 antes de procesar**
- [ ] **Suscribir el campo `messages` en la WABA** ← si falta, no llega nada y no hay error
- [ ] Prueba: `hello_world` a un número, su respuesta aparece en tu inbox

**Agenda (contra `FakeWhatsAppGateway`)**
- [ ] Worker cada 30 s: `SELECT … WHERE estado='PENDIENTE' AND send_at<=now() FOR UPDATE SKIP LOCKED` → `PolicyGate.evaluar` → gateway → `ENVIADO` / `SUPRIMIDO(motivo)`
- [ ] Escucha `AsistenteRegistrado` → programa `confirmacion_registro` inmediata
- [ ] Escucha `AsistenteConfirmado` → programa por cada día: `recordatorio` (−`recordatorios_min[]`), `ubicacion` (con el último recordatorio), `encuesta` (+`encuesta_post_min`). Offsets desde `EventConfigSource`
- [ ] Escucha `TicketEmitido` → programa `qr_acceso` a −`qr_min`
- [ ] **Regla de envío tardío:** si `send_at` ya pasó al programar → `send_at = now()`
- [ ] **Supresión:** si estado es `CONFIRMADO` al despertar, el recordatorio de −2 h → `SUPRIMIDO`
- [ ] Escucha `AsistenteEstadoCambiado` a `CANCELADO`/`BAJA` → todo `PENDIENTE` de esa persona → `CANCELADO`

**CP1 18:00:** `POST /api/intake` produce en el log 4 líneas `[FAKE WA]` en orden confirmación → recordatorio → ubicación → qr.

## Día 2 — 15 sep
- [ ] `CloudApiWhatsAppGateway` real (texto, plantilla, imagen, ubicación) con `RestClient`. Cambiar perfil, no código ajeno
- [ ] Parseo del webhook → `button_reply` `CONFIRMO`/`NO_PODRE`, `nfm_reply` → `FlowRespondido`, texto de baja tolerante → `AsistenteSolicitoBaja`, estados → `EstadoEntregaActualizado`
- [ ] `ChannelPolicy` real: `plantilla.estado_aprobacion`, `ventana_servicio` (+24 h desde último entrante), `numero_whatsapp.tier`
- [ ] `agentclient/`: escucha `MensajeEntranteRecibido` → arma contexto (pide asistente/evento/días a P2 por servicio) → `POST /agent/invoke` timeout **5 s** → si falla o `handoff` → **fallback plantilla fija** → `PolicyGate` → gateway. Si trae `acciones[]`, se las pasa a P2 para validar y ejecutar
- [ ] Flows `seleccion_dias` y `feedback_evento` publicados
- [ ] Script `demo-minutos`: crea evento `demo` que empieza en 6 min (offsets del vault en minutos)

**CP2 13:00:** registro real → WhatsApp real en un celular; *Confirmo* cambia el estado en la UI.
**CP3 19:00:** ciclo completo con `demo-minutos`; agente apagado ⇒ fallback en < 5 s.

## Trampas que cuestan horas
No suscribir `messages` · firma sobre JSON parseado · token del portal · procesar antes del 200 · plantilla con tono promocional · evaluador sin confirmar su número · olvidar el envío tardío (entra gente sin QR).

## Terminado cuando
1. Mensaje real llega y su respuesta vuelve al inbox · 2. El mismo entrante dos veces = un efecto · 3. Las 5 plantillas **aprobadas** · 4. Quien se registra a 20 min del inicio recibe su QR · 5. `BAJA` deja `envio_programado` vacío · 6. Agente caído ⇒ el sistema responde igual.
