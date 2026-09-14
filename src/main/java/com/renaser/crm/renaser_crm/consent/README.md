# consent — P2

Consentimiento y supresión.

- `Consentimiento` es append-only: una aceptación nueva es una fila nueva; revocar escribe
  `revocado_en`.
- `supresion_global` va **por teléfono normalizado**, no por asistente: por eso una baja sobrevive
  a un registro nuevo, en este evento y en cualquier otro.
- `SupresionListener` escucha `AsistenteSolicitoBaja` (de P1): inserta la supresión, revoca los
  consentimientos y pasa a `BAJA` a todos los asistentes con ese número.
