# ticketing — P2

QR por día, firma Ed25519 y check-in.

- `Ed25519TicketSigner`: `Signature.getInstance("Ed25519")` del JDK, formato exacto de
  `contracts/ticket-format.md`. **Sin nombre ni teléfono** en el token. Claves por
  `TICKET_PRIVATE_KEY`/`TICKET_PUBLIC_KEY`; en `dev`/`test` se genera un par y se persiste en
  `.keys/dev-ed25519.json` para que la clave pública no cambie entre reinicios.
- `TicketService`: un ticket vigente por (asistente, día); `exp` = fin de ese día. Publica
  `TicketEmitido`. `reemitir` invalida el anterior (`reenviar-qr`).
- `TicketEmisionListener`: escucha `AsistenteConfirmado` y emite un ticket por día inscrito.
- `CheckinService`: firma → `exp` → `invalidado_en` → insert en `escaneo`. La UNIQUE de
  `escaneo.ticket_id` es la que decide el duplicado (`EscaneoRegistrar` la aísla en transacción
  propia), y el resultado va **siempre en un 200**.
- `NoShowJob`: al cierre del día, quien seguía `CONFIRMADO` y no escaneó pasa a `NO_SHOW`.
- `web/` (spec 027, antes en `api/`): `CheckinController` (`/api/checkin/*`) con sus DTO de escaneo, y `EventoController` +
  `MetricasService` (`GET /api/eventos`, `/api/eventos/{id}/metricas`), que cuentan la asistencia con los escaneos.
