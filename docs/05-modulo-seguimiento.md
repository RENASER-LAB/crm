# Módulo: Seguimiento de cliente (chatbot + QR)

> Solo este módulo. Campañas, flyers, generación de landings y multi-cliente quedan fuera — están en `04-backlog-proyecto.md`.

---

## 1. Alcance

| Dentro | Fuera |
|---|---|
| Captación con opt-in (landing simple) | Campañas en Meta / TikTok |
| Confirmación de asistencia | Generación de flyers |
| Selección de días (evento multi-día) | Generación automática de landings |
| Recordatorios configurables | Multi-cliente / multi-tenant |
| Envío de ubicación | Atribución publicitaria (CAPI) |
| QR personal y check-in en puerta | |
| Encuesta post-evento y análisis | |
| Opt-out en cualquier momento | |

---

## 2. El flujo, en una tabla

| Momento | Qué pasa | Quién lo construye |
|---|---|---|
| Registro | Landing → opt-in → guarda consentimiento | P3 + P2 |
| Inmediato | `confirmacion_registro` con botones *Confirmo* / *No podré* | P1 |
| Si multi-día | Flow `seleccion_dias` → arma el calendario personal | P1 + P4 |
| −2 h | `recordatorio_evento` **solo si no confirmó antes** | P4 |
| −1 h | `recordatorio_evento` + ubicación | P4 |
| −30 min | `qr_acceso` (imagen) | P4 |
| Puerta | Escaneo, validación offline, idempotente | P3 + P2 |
| Post-evento | `encuesta_post_evento` **solo a quienes escanearon** | P4 |
| Al recibir respuestas | Agente clasifica y resume en el vault | P4 |
| Cualquier momento | `BAJA` → cancela todo lo pendiente | P1 + P2 + P4 |

---

## 3. Máquina de estados (el corazón del módulo)

```
REGISTRADO ──"Confirmo"──> CONFIRMADO ──escaneo──> ASISTIO ──responde──> RESPONDIO
     │                          │                      │
     │"No podré"                │"No podré"            └─ sin escaneo al cierre ─> NO_SHOW
     ↓                          ↓
  CANCELADO                 CANCELADO

  Desde cualquier estado, "BAJA" ──> BAJA  (suprime todo envío futuro, para siempre)
```

Reglas invariables:

- De `BAJA` no se sale nunca. Ni con un registro nuevo.
- `ASISTIO` solo se alcanza por escaneo válido, nunca a mano.
- Cada transición queda en la auditoría: quién, cuándo, por qué.

---

## 4. Reparto — 4 personas

Mismas áreas de propiedad de `02-tareas-equipo.md`, acotadas a este módulo. Los puertos y los fakes de la Hora 0 aplican igual: **nadie espera a nadie**.

---

### P1 — Canal WhatsApp

**Bloque A — demo (16 sep)**
- [ ] App de Meta + Test Business Account; 5 números destinatarios confirmados
- [ ] Token de system user sin expiración
- [ ] **Las 5 plantillas a revisión hoy**: `confirmacion_registro`, `recordatorio_evento`, `ubicacion_evento`, `qr_acceso`, `encuesta_post_evento`
- [ ] Webhook con `X-Hub-Signature-256` + suscripción al campo `messages`
- [ ] Flows estáticos `seleccion_dias` y `feedback_evento`
- [ ] `CloudApiWhatsAppGateway`: texto, imagen (QR), ubicación
- [ ] Parseo del webhook → eventos de dominio: `AsistenteConfirmo`, `AsistenteCancelo`, `AsistenteSolicitoBaja`, `FlowRespondido`

**Bloque B — producción del módulo**
- [ ] Número verificado y plantillas migradas a la WABA real
- [ ] Reintentos con backoff; manejo de rate limits de la Cloud API
- [ ] Estados de entrega (`sent` / `delivered` / `read` / `failed`) persistidos
- [ ] Detección de `BAJA` tolerante: "baja", "BAJA", "no me escribas", "stop"
- [ ] Alerta ante caída del **quality rating** a amarillo
- [ ] Flow `seleccion_dias` **con endpoint**: días según aforo real disponible

---

### P2 — Dominio, datos y API

**Bloque A — demo**
- [ ] Esquema: `evento`, `dia_evento`, `asistente`, `consentimiento`, `escaneo`, `envio_programado`, `auditoria`
- [ ] `POST /registro`: valida teléfono, guarda asistente + **consentimiento (timestamp, IP, texto aceptado, versión de política)**
- [ ] Controllers con respuestas falsas mergeados **en la primera hora** (desbloquea a P3)
- [ ] Máquina de estados de §3 con transiciones validadas
- [ ] `@EventListener` de los eventos de P1
- [ ] `POST /scan`: verifica firma, marca `ASISTIO`, **idempotente** (segundo escaneo → 409 con el nombre y la hora del primero)

**Bloque B — producción**
- [ ] **Auditoría append-only**: todo mensaje enviado y toda transición de estado
- [ ] Lista de supresión global: un `BAJA` bloquea aunque se vuelva a registrar
- [ ] Multi-día: un asistente con días seleccionados y un QR por día (o uno con validez múltiple — **decidir y documentar**)
- [ ] Aforo por día y cierre de cupos
- [ ] Importación desde Sheets **que rechaza contactos sin opt-in probado**
- [ ] Marcado automático de `NO_SHOW` al cierre del evento
- [ ] Retención y borrado programado tras el evento (Ley 29733)
- [ ] `GET /metricas`: registrados, confirmados, escaneados, no-show, respondieron

---

### P3 — Frontend

**Bloque A — demo**
- [ ] Landing: nombre, teléfono, **checkbox de consentimiento NO premarcado**, política visible con el nombre del negocio
- [ ] Validación de teléfono internacional; pantalla de éxito
- [ ] Escáner con `html5-qrcode`: cámara, lectura, validación de firma, POST a `/scan`
- [ ] Estados legibles a 2 metros: ✅ válido + nombre / ⚠️ ya escaneado + hora / ❌ inválido
- [ ] Panel de métricas para proyectar en la demo

**Bloque B — producción**
- [ ] **Cola offline** en el escáner: persiste local y sincroniza al recuperar red
- [ ] Sincronización de "ya admitido" entre varios escáneres simultáneos
- [ ] Modo puerta: alto contraste, sin scroll, usable con una mano
- [ ] **Consola de operación**: buscar asistente, ver su estado, reenviar QR, check-in manual con motivo registrado
- [ ] Landing con marca real, responsive, accesible

---

### P4 — Timeline, QR y agente

**Bloque A — demo**
- [ ] `TicketSigner` con Ed25519 del JDK; **sin PII en el token**
- [ ] Generación del PNG con ZXing
- [ ] Scheduler (`@Scheduled` cada 30 s) sobre `envio_programado`
- [ ] Al confirmarse el registro, programar: −2 h, −1 h + ubicación, −30 min QR, post-evento
- [ ] **Regla de supresión**: confirmado → se salta el de −2 h
- [ ] Cancelación en cascada ante `CANCELADO` y `BAJA`
- [ ] `EventConfigSource`: offsets, copy y sede leídos del frontmatter del vault
- [ ] `FeedbackAnalyzer` con `claude-opus-5`: temas + sentimiento → nota en el vault

**Bloque B — producción**
- [ ] Migración a **Temporal**: un workflow por asistente y evento, con señales
- [ ] Versionado de workflows: un evento en curso no se rompe por un deploy
- [ ] **Tope de frecuencia** por persona y evento, configurable en el vault
- [ ] Reprogramación si el evento cambia de fecha u hora
- [ ] Reemisión de QR si el asistente lo pide (invalida el anterior)
- [ ] Validación del frontmatter contra JSON Schema en CI
- [ ] Resumen comparativo de feedback entre eventos

---

## 5. Decisiones tomadas

| Decisión | Consecuencia en el código |
|---|---|
| **Un QR por día** | El token firma `(asistenteId, diaEventoId, exp)`. Se envía un QR por cada día seleccionado, a −30 min **de ese día**. El escaneo es único por día: el QR del día 1 no abre el día 2 |
| **Check-in manual permitido** | `POST /scan/manual` exige **motivo y usuario del staff**, y queda marcado como `MANUAL` en la auditoría. Nunca es el camino por defecto: solo desde la consola de operación |
| **Registro cierra 15 min antes** | ⚠️ Choca con el QR de −30 min. **Regla: si al programar un envío su hora ya pasó, se envía de inmediato.** Quien se registre entre −30 y −15 min recibe el QR al confirmar. Sin esta regla, entra gente sin código |
| **Escaneo post-evento inválido** | `exp` del token = fin de **ese día** de evento. Vencido → ❌ rechazo, sin excepción. Si de verdad debe entrar, va por check-in manual con motivo |

---

## 6. División de módulos

Un paquete por persona. Nadie edita el paquete de otro: lo que necesite, lo pide por el puerto.

| | Módulo | Contiene | Puerto que expone |
|---|---|---|---|
| **P1** | `whatsapp/` | Gateway de la Cloud API, webhook, parseo de eventos, plantillas, Flows | `WhatsAppGateway` |
| **P2** | `attendee/` + `web/` | Entidades, consentimiento, máquina de estados, check-in idempotente, API, auditoría | El contrato HTTP |
| **P3** | `frontend/` | Landing, escáner, consola de operación | Consume el contrato de P2 |
| **P4** | `scheduling/` `ticketing/` `insights/` `config/` | Timeline y reglas de envío, firma Ed25519 y QR, agente de feedback, lector del vault | `TicketSigner`, `EventConfigSource`, `FeedbackAnalyzer` |

Dependencias reales: **ninguna en tiempo de trabajo.** P1 no espera a nadie; P2 mergea controllers falsos en la primera hora y desbloquea a P3; P4 corre contra `FakeWhatsAppGateway`.

---

## 7. Terminado cuando

1. Tiene prueba automatizada, o una razón escrita de por qué no
2. Lee su configuración del vault, **no de valores hardcodeados**
3. Es idempotente ante reintentos
4. Deja rastro en la auditoría si toca a un asistente
5. Lo revisó alguien de otra área
