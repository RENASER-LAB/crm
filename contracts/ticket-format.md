# Formato del token QR

Firma P2 (`ticketing/`). Verifica P3 (escáner, Web Crypto) y P2 (`/api/checkin/scan`).

```
token = base64url(payload) + "." + base64url(firma)
payload (JSON, UTF-8, sin espacios):
  { "v": 1, "t": "<ticketId>", "a": "<asistenteId>", "d": "<diaEventoId>", "e": <expEpochSeconds> }
firma = Ed25519( bytes(payload) )  con la clave privada del servidor
```

- **Sin nombre ni teléfono.** El nombre lo resuelve el servidor al validar.
- `e` = fin de **ese** día de evento. Vencido → `VENCIDO`.
- **Un ticket por día.** Al reemitir, el anterior queda `invalidado_en` y responde `INVALIDO`.
- Clave pública: `GET /api/checkin/clave-publica` → `{ alg: "Ed25519", publicKey: base64 }`.

## Verificación en el escáner (offline)
1. Separar por `.`; decodificar ambas partes.
2. Verificar firma con la clave pública (Web Crypto `Ed25519`, o fallback `@noble/ed25519`).
3. Comprobar `e > now`.
4. Consultar la lista local de tokens ya escaneados en este dispositivo.
5. Mostrar resultado provisional; encolar `POST /api/checkin/scan`; el servidor tiene la última palabra (`YA_ESCANEADO` entre dispositivos).
