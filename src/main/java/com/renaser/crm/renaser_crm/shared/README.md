# shared — P2

Contratos entre módulos. Cambiarlos obliga a avisar al consumidor.

- `ports/` — las 6 interfaces de §2.4 del plan y sus tipos de apoyo.
  Implementa P1: `WhatsAppGateway`, `ChannelPolicy`, `AgentClient`.
  Implementa P2: `PolicyGate` (`policy/`), `TicketSigner` (`ticketing/`),
  `EventConfigSource` (`attendee/VaultEventConfigSource`).
- `events/` — los 10 records de `contracts/events.md`. Inmutables. Se publican con
  `ApplicationEventPublisher` y se escuchan con `@TransactionalEventListener`
  (`fallbackExecution = true`, para que también lleguen los publicados fuera de transacción).
- `dto/` — `Estado` (con la máquina de transiciones), `CanalOrigen`, `TipoMensaje`,
  `ModoCheckin`, `ResultadoScan`, `CodigoError`.
- `audit/` — tabla `auditoria` y su servicio. **Todos** escriben aquí a través de
  `AuditoriaService`; `registrarSiempre*` usa transacción propia para que un rechazo
  quede auditado aunque el llamador haga rollback.
- Sueltos: `EntidadBase` (UUID generado en Java + `Persistable`), `TelefonoNormalizador`
  (E.164, Perú por defecto), `Telefonos.enmascarar`, `RenaserProperties`, `RenaserConfig`
  (reloj, zona y `@EnableScheduling`).
