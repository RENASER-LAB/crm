/**
 * Lectura del token del QR. Formato en contracts/ticket-format.md:
 *
 *   token   = base64url(payload) + "." + base64url(firma)
 *   payload = {"v":1,"t":ticketId,"a":asistenteId,"d":diaEventoId,"e":expEpochSeconds}
 *   firma   = Ed25519(bytes del payload)
 *
 * El payload NO lleva nombre ni teléfono: un QR es texto que cualquiera lee
 * con un celular. El nombre lo resuelve el servidor al validar.
 */

export interface TicketClaims {
  /** Versión del formato. Hoy siempre 1. */
  v: number;
  /** ticketId. Es la identidad del ticket y la clave de unicidad del escaneo. */
  t: string;
  /** asistenteId. */
  a: string;
  /** diaEventoId. */
  d: string;
  /** Vencimiento en segundos epoch. Fin de ESE día de evento. */
  e: number;
}

/**
 * TypeScript 6 distingue `ArrayBuffer` de `SharedArrayBuffer` en los arreglos
 * tipados, y la API de Web Crypto solo acepta el primero.
 */
export type Bytes = Uint8Array<ArrayBuffer>;

export interface TicketLeido {
  claims: TicketClaims;
  /** Bytes exactos del payload: es lo que se firmó, no el JSON reserializado. */
  payload: Bytes;
  firma: Bytes;
}

/**
 * base64url → bytes. Acepta con y sin relleno porque el contrato no lo fija
 * y `btoa` del lado servidor puede emitir cualquiera de las dos formas.
 */
export function desdeBase64Url(texto: string): Bytes {
  const base64 = texto.replace(/-/g, '+').replace(/_/g, '/');
  const conRelleno = base64.padEnd(Math.ceil(base64.length / 4) * 4, '=');
  const binario = atob(conRelleno);
  const bytes = new Uint8Array(new ArrayBuffer(binario.length));
  for (let i = 0; i < binario.length; i++) bytes[i] = binario.charCodeAt(i);
  return bytes;
}

/** Devuelve `null` ante cualquier cosa que no sea un token nuestro. */
export function leerToken(token: string): TicketLeido | null {
  const partes = token.split('.');
  if (partes.length !== 2 || !partes[0] || !partes[1]) return null;

  try {
    const payload = desdeBase64Url(partes[0]);
    const firma = desdeBase64Url(partes[1]);

    // Ed25519 firma siempre 64 bytes. Descartarlo aquí evita pasarle basura
    // al verificador.
    if (firma.length !== 64) return null;

    const claims = JSON.parse(new TextDecoder().decode(payload)) as TicketClaims;
    if (typeof claims?.t !== 'string' || typeof claims?.e !== 'number') return null;

    return { claims, payload, firma };
  } catch {
    return null;
  }
}

/** `e` está en segundos, `Date.now()` en milisegundos. */
export function estaVencido(claims: TicketClaims, ahora = Date.now()): boolean {
  return claims.e * 1000 <= ahora;
}
