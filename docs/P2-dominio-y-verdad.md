# Persona 2 — Dominio, consentimiento, filtro, tickets e integración

**Eres dueño de la verdad.** Quién es cada persona, qué permiso dio, en qué estado está, si entró, y si un mensaje puede salir. También eres el **integrador del día 2 y del ensayo del 16**.

**Carpetas:** `src/main/java/com/renaser/crm/renaser_crm/shared/` · `intake/` · `attendee/` · `consent/` · `policy/` · `ticketing/` · `api/` · `contracts/` · migraciones `V3__p2_*.sql` · estructura de `vault/`

## Contratos

| Provees | Consumes |
|---|---|
| `contracts/openapi-crm.yaml` (P3 y landing) | `WhatsAppGateway`, `ChannelPolicy` (P1) |
| `PolicyGate`, `TicketSigner`, `EventConfigSource` (puertos) | Eventos: `AsistenteConfirmo`, `AsistenteCancelo`, `AsistenteSolicitoBaja`, `FlowRespondido` (P1) |
| Eventos: `AsistenteRegistrado`, `AsistenteConfirmado`, `AsistenteEstadoCambiado`, `TicketEmitido` | |
| `contracts/ticket-format.md`, `contracts/vault-schema.md` | |

**Nunca envías WhatsApp.** Publicas evento o llamas al puerto.

## Hora 0 (con los cuatro) — tú tecleas
- [ ] Esqueleto del monorepo, `docker-compose.yml`, `.env.example`, `pom.xml` con **todas** las dependencias
- [ ] `contracts/*` (ya escritos: todos leen y aprueban)
- [ ] `V1__schema.sql` completo (tablas tuyas + las de P1). Claves únicas: `asistente(telefono_normalizado, evento_id)`, `escaneo.ticket_id`, `supresion_global.telefono_normalizado`, `envio_programado(asistente_id, dia_evento_id, plantilla)`, `whatsapp_inbox.provider_message_id`
- [ ] `shared/ports/*` y `shared/events/*` (interfaces y records)
- [ ] `AllowAllPolicyGate`, `StubTicketSigner`, `FakeEventConfigSource` (offsets en minutos), `application-dev.yml`

## Día 1 — 14 sep
- [ ] **Primera hora: controllers de `api/` con 3 asistentes sembrados en `main`.** Desbloquea a P3. Antes que cualquier lógica
- [ ] Entidades JPA: `evento`, `dia_evento`, `asistente`, `inscripcion_dia`, `consentimiento`, `supresion_global`, `ticket_checkin`, `escaneo`, `auditoria`
- [ ] `intake/`: `POST /api/intake` real. Normaliza a E.164, idempotente por teléfono+evento (200 si existe), asistente + consentimiento **en una transacción**, `422 SIN_CONSENTIMIENTO | SUPRIMIDO | REGISTRO_CERRADO`. Publica `AsistenteRegistrado`
- [ ] Máquina de estados `REGISTRADO → CONFIRMADO → ASISTIO → RESPONDIO`, `CANCELADO`, `NO_SHOW`, `BAJA` **terminal**. Toda transición → `auditoria`
- [ ] `PolicyGate` real, 6 pasos en orden: consentimiento → supresión → tope → ventana → plantilla aprobada → tier (4–6 vía `ChannelPolicy`). Todo rechazo auditado con motivo. **Único punto de salida: sin excepciones**
- [ ] `TicketSigner` Ed25519 (`Signature.getInstance("Ed25519")`), formato de `contracts/ticket-format.md`, `GET /api/checkin/clave-publica`
- [ ] Publica `AsistenteConfirmado`, `AsistenteEstadoCambiado`, `TicketEmitido` (al emitir ticket por cada día inscrito, al confirmar)

**CP1 18:00 — tú lo conduces:** intake real → eventos → P1 programa → 4 líneas `[FAKE WA]` → UI muestra al asistente.

## Día 2 — 15 sep
- [ ] Escucha eventos de P1: `AsistenteConfirmo` → `CONFIRMADO` + tickets; `AsistenteCancelo` → `CANCELADO`; `AsistenteSolicitoBaja` → `supresion_global` + `BAJA`; `FlowRespondido` → días o feedback (`RESPONDIO`)
- [ ] `POST /api/checkin/scan`: verifica firma + `exp` + `invalidado_en`, inserta `escaneo` (UNIQUE) → `VALIDO`; violación de unicidad → `YA_ESCANEADO` con `primerEscaneo`. **Siempre 200**
- [ ] `POST /api/checkin/scan/lote` (cola offline) · `POST /api/checkin/manual` (motivo + staff, `modo=MANUAL`)
- [ ] `POST /api/asistentes/{id}/reenviar-qr`: invalida el anterior, emite nuevo, publica `TicketEmitido`
- [ ] `EventConfigSource` real leyendo `vault/eventos/<slug>.md`
- [ ] Validar y ejecutar `acciones[]` que trae P1 del agente (nunca ejecutar sin validar contra el estado actual)
- [ ] `GET /api/eventos/{id}/metricas` real · `NO_SHOW` al cierre del día

**CP2 13:00 / CP3 19:00:** tú verificas el ciclo completo y cortas lo que no esté.

## Día 3 — 16 sep
Integrador: dos ensayos completos sin tocar código. Solo se arregla lo que falle en el ensayo.

## Trampas
Supresión por `asistente_id` en vez de teléfono · consentimiento en otra transacción · un segundo camino de salida · permitir editar el estado a mano · retrasar los controllers sembrados · nombre o teléfono dentro del token.

## Terminado cuando
1. Controllers sembrados en `main` en la primera hora · 2. Registro sin consentimiento es imposible por diseño · 3. `BAJA` sobrevive a un registro nuevo · 4. Segundo escaneo ⇒ `YA_ESCANEADO` con hora · 5. Todo envío pasa por el gate y todo rechazo queda auditado · 6. El token abierto en un decodificador no muestra nada de la persona.
