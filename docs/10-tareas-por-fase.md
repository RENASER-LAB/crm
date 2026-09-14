# Tareas por fase — 4 personas

> Sobre `09-arquitectura-corregida.md`. Reemplaza los repartos de `02` §C y `05` §4.
> 🟢 = entra en la demo del 16 · ⚪ = posterior

---

## 0. Dueños

Los mismos de siempre — sobrevivieron al cambio de arquitectura, que es buena señal.

| | Dueño de | Paquetes |
|---|---|---|
| **P1** | **Canal**: WhatsApp, plantillas, ventanas, tier | `whatsapp/` `channel/` |
| **P2** | **Dominio + Consent + Policy Gate** | `attendee/` `consent/` `policy/` `web/` |
| **P3** | **Experiencia** | `frontend/` |
| **P4** | **Scheduling + Ticketing + Agente + Knowledge** | `scheduling/` `ticketing/` `agent/` `knowledge/` |

### La frontera nueva: el Policy Gate

Es la única superficie que toca a dos personas. **Lo escribe P2**, porque es autoridad de dominio. P1 no lo toca: le entrega los datos del canal por un puerto.

```java
// P1 implementa, P2 consume
public interface ChannelPolicy {
    boolean ventanaAbierta(UUID conversacionId);
    EstadoPlantilla estadoDe(String plantilla);
    boolean tierPermite(int destinatariosHoy);
}
```

Así P2 compone consentimiento + supresión + tope + canal sin saber nada de Meta.

---

## FASE 1 — Dominio + Consent Plane

### P2 🟢
- [ ] `asistente`, `evento`, `dia_evento`, `inscripcion_dia`
- [ ] `consentimiento`: timestamp, IP, texto aceptado, versión de política, `canal_origen`
- [ ] `supresion_global` **por teléfono normalizado E.164**, no por `asistente_id`
- [ ] Máquina de estados con **`BAJA` terminal** — no se sale nunca, ni con registro nuevo
- [ ] `POST /registro`: valida, guarda asistente + consentimiento en una transacción
- [ ] **Controllers con datos falsos mergeados en la primera hora** (desbloquea a P3)
- [ ] Auditoría append-only de toda transición
- [ ] ⚪ Importación desde Sheets que **rechaza** contactos sin opt-in probado

### P1 🟢
- [ ] Normalización de teléfonos a E.164 (la usa P2 para supresión)

---

## FASE 2 — Canal + Policy Gate

### P1 🟢
- [ ] App de Meta + Test Business Account; **5 números confirmados**
- [ ] Token de system user sin expiración
- [ ] **Las 5 plantillas a revisión — hoy.** Tarda de 30 min a 24 h y ~la mitad rebota
- [ ] `POST /webhook` con `X-Hub-Signature-256` + **suscripción al campo `messages`**
- [ ] **ACK 200 inmediato**: persistir en `inbox` y responder; nunca esperar al agente
- [ ] `inbox` con `provider_message_id UNIQUE` (idempotencia)
- [ ] `WhatsAppGateway`: texto, imagen, ubicación
- [ ] Publicar eventos de dominio: `AsistenteConfirmo`, `AsistenteCancelo`, `AsistenteSolicitoBaja`, `FlowRespondido`
- [ ] Detección tolerante de baja: "baja", "BAJA", "stop", "no me escribas"
- [ ] Flows estáticos `seleccion_dias` y `feedback_evento`
- [ ] Implementar `ChannelPolicy`: tabla `plantilla`, `ventana_servicio`, `numero_whatsapp`
- [ ] ⚪ `envio_registro` con costo y estado de entrega
- [ ] ⚪ Alerta de **quality rating** en amarillo

### P2 🟢
- [ ] **Policy Gate**, los 6 pasos en orden: consentimiento → supresión → tope → ventana → plantilla aprobada → tier
- [ ] **Punto único de salida**: todo envío pasa por aquí, venga del scheduler, del agente o de la consola
- [ ] Todo rechazo queda auditado con motivo
- [ ] `outbox` + worker de reintentos

---

## FASE 3 — Scheduling Plane

### P4 🟢
- [ ] `envio_programado` con `idempotency_key UNIQUE (asistente, dia_evento, plantilla)`
- [ ] Worker cada 30 s con `FOR UPDATE SKIP LOCKED`
- [ ] Al confirmar, programar la línea de tiempo del día: −2 h, −1 h + ubicación, −30 min QR, post-evento
- [ ] **Regla de envío tardío**: si `send_at` ya pasó al programar → `now()`. Sin esto entra gente sin QR
- [ ] **Supresión**: si ya confirmó → el de −2 h se marca `SUPRIMIDO`, no se envía
- [ ] **Cancelación en cascada** ante `BAJA` y `CANCELADO`
- [ ] `EventConfigSource`: offsets y textos leídos del frontmatter del vault
- [ ] ⚪ Tope de frecuencia por persona y evento, configurable en el vault
- [ ] ⚪ Reprogramación si el evento cambia de fecha
- [ ] ⚪ Migración a Temporal con versionado de workflows

---

## FASE 4 — Check-in

### P4 🟢
- [ ] `TicketSigner` **Ed25519** del JDK; token firma `(asistenteId, diaEventoId, exp)`
- [ ] **Sin PII dentro del token**
- [ ] `exp` = fin de **ese** día → vencido no sirve
- [ ] **Un ticket por día**; al reemitir, el anterior se invalida
- [ ] Generación del PNG con ZXing

### P2 🟢
- [ ] `escaneo` con `ticket_id UNIQUE` — la unicidad es lo que impide el segundo escaneo
- [ ] `POST /scan`: verifica firma y `exp`, marca `ASISTIO`; segundo escaneo → 409 con nombre y hora del primero
- [ ] `POST /scan/manual`: exige **motivo y usuario**, se marca `modo = MANUAL`
- [ ] ⚪ `NO_SHOW` automático al cierre del día

### P3 🟢
- [ ] Escáner con `html5-qrcode`, **verifica la firma con la clave pública en el dispositivo**
- [ ] Tres estados legibles a 2 metros: verde + nombre / amarillo + hora / rojo
- [ ] ⚪ Cola offline y sincronización entre varios escáneres

---

## FASE 5 — Agente acotado

### P4 🟢 (parcial)
- [ ] 🟢 `FeedbackAnalyzer` con `claude-opus-5`: temas + sentimiento → nota en el vault
  > Aquí el modelo sí es libre: el resultado va a una nota, no a WhatsApp
- [ ] ⚪ Clasificador con **lista cerrada de 8 intenciones**; todo lo demás → `FUERA_DE_ALCANCE`
- [ ] ⚪ Input Guard (longitud, idioma, inyección de prompt)
- [ ] ⚪ Output Guard: si no mapea a intención permitida + plantilla aprobada, no sale
- [ ] ⚪ Knowledge Layer: ubicación, horarios y FAQ desde notas curadas, nunca del modelo

### P2 ⚪
- [ ] `HUMAN_HANDOFF`: `conversacion.estado = ESPERANDO_HUMANO`
- [ ] Validación de las acciones propuestas por el agente antes de ejecutarlas

---

## FASE 6 — Producción

| | Tareas |
|---|---|
| **P1** | Verificación de negocio completada · número real · plantillas migradas · **plan de warm-up de tier** (250 → 2.000 → 10.000) · reintentos y rate limits |
| **P2** | Retención y borrado tras el evento (Ley 29733) · reportes · aforo por día |
| **P3** | Consola de operación: buscar, ver estado, reenviar QR, check-in manual · landing con marca real |
| **P4** | Temporal · validación del frontmatter contra JSON Schema en CI · observabilidad |

---

## Para el 16: qué tiene cada uno

| | Lo urgente hoy | Lo de mañana |
|---|---|---|
| **P1** | 5 números + token permanente + **plantillas a revisión** + webhook | Gateway real · `ChannelPolicy` · eventos de dominio |
| **P2** | Esquema + consentimiento + **controllers falsos en la primera hora** | Policy Gate · `/scan` idempotente · estados |
| **P3** | Landing con casilla no premarcada | Escáner offline con los tres estados |
| **P4** | Firma Ed25519 + QR + worker | Línea de tiempo · envío tardío · supresión · vault · feedback |

---

## Las cuatro reglas que mantienen el paralelismo

1. **Nadie espera a P1** — todos corren con `FakeWhatsAppGateway` bajo perfil `dev`
2. **P2 mergea controllers falsos en la primera hora** — es su tarea más importante del día
3. **Nadie edita el paquete de otro** — se pide por el puerto
4. **Merge a `main` dos veces al día** — una rama de 20 h es un conflicto asegurado
