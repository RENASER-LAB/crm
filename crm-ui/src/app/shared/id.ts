/**
 * Identificadores UUIDv7 (RFC 9562) generados en el navegador.
 *
 * Sirven de `Idempotency-Key` en toda escritura que puede quedar en el aire (tomar una conversación,
 * enviar una respuesta, crear una campaña): si la respuesta se pierde, el reintento lleva la misma
 * clave y el servidor devuelve lo que ya hizo en vez de hacerlo dos veces.
 *
 * Los primeros 48 bits son los milisegundos UTC, así que ordenan por fecha; el resto es aleatorio
 * seguro (`crypto.getRandomValues`). Portado de la bandeja aparte (`conversation-ui/src/app/id.ts`),
 * que el bot ya acepta tal cual.
 */
export function nuevoId(ahora: number = Date.now()): string {
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  let ms = BigInt(Math.max(0, Math.floor(ahora)));
  for (let i = 5; i >= 0; i--) {
    bytes[i] = Number(ms & 255n);
    ms >>= 8n;
  }
  bytes[6] = (bytes[6] & 0x0f) | 0x70; // versión 7
  bytes[8] = (bytes[8] & 0x3f) | 0x80; // variante RFC 9562
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('');
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

/** El formato que acepta el bot (`IdNuevo`): UUID versión 7, variante RFC 9562. */
export const PATRON_UUID_V7 = /^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;

/** Los milisegundos UTC que lleva un UUIDv7. */
export function instanteDe(id: string): number {
  return Number.parseInt(id.replaceAll('-', '').slice(0, 12), 16);
}
