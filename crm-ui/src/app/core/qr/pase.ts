/**
 * El pase es lo que viaja en la URL de la entrada del asistente.
 *
 * Va en el **fragmento** (`/entrada#…`), no en la query, por dos motivos:
 * el navegador nunca lo manda al servidor, así que no aparece en los logs de
 * acceso ni en la cabecera `Referer` cuando la página carga una fuente o un
 * icono; y el token es una credencial al portador —quien tenga el enlace entra—
 * de modo que cuanto menos lo vea la red, mejor.
 *
 * Lleva también el nombre y la sesión para que la página se dibuje entera sin
 * pedir nada a la API: en la puerta de un local no hay cobertura y la entrada
 * tiene que verse igual. Es el mismo nombre que la persona acaba de escribir en
 * el formulario, en su propia URL.
 */

import { desdeBase64Url } from '../checkin/ticket';

export interface Pase {
  /** Token firmado. Es lo único que se codifica en el QR. */
  readonly token: string;
  readonly nombre?: string;
  /** Nombre de la sesión, tal y como lo eligió en la landing. */
  readonly sesion?: string;
  /** Fecha del día del evento, `YYYY-MM-DD`. */
  readonly fecha?: string;
}

/** Forma corta en la que se serializa: la URL de un correo no debe ser enorme. */
interface PaseCompacto {
  t: string;
  n?: string;
  s?: string;
  f?: string;
}

export function codificarPase(pase: Pase): string {
  const compacto: PaseCompacto = {
    t: pase.token,
    ...(pase.nombre ? { n: pase.nombre } : {}),
    ...(pase.sesion ? { s: pase.sesion } : {}),
    ...(pase.fecha ? { f: pase.fecha } : {}),
  };
  return aBase64Url(JSON.stringify(compacto));
}

/**
 * Devuelve `null` en vez de lanzar: a esta función llega lo que haya en la
 * barra de direcciones, y un enlace cortado por el cliente de correo es el caso
 * normal, no una excepción. La página enseña un mensaje, no una pantalla rota.
 */
export function decodificarPase(fragmento: string): Pase | null {
  const limpio = fragmento.replace(/^#/, '').trim();
  if (!limpio) return null;

  try {
    const crudo: unknown = JSON.parse(deBase64Url(limpio));
    if (typeof crudo !== 'object' || crudo === null) return null;

    const { t, n, s, f } = crudo as PaseCompacto;
    if (typeof t !== 'string' || !t) return null;

    return {
      token: t,
      ...(typeof n === 'string' ? { nombre: n } : {}),
      ...(typeof s === 'string' ? { sesion: s } : {}),
      ...(typeof f === 'string' ? { fecha: f } : {}),
    };
  } catch {
    return null;
  }
}

/** Enlace absoluto a la entrada. Es el que se pega en el correo. */
export function urlDelPase(pase: Pase, base: string): string {
  return `${base.replace(/\/+$/, '')}/entrada#${codificarPase(pase)}`;
}

function aBase64Url(texto: string): string {
  // TextEncoder para que las tildes y las eñes de un nombre peruano sobrevivan:
  // btoa() solo acepta latin-1 y rompería con "Ñuñez" o "María José".
  const bytes = new TextEncoder().encode(texto);
  let binario = '';
  for (const b of bytes) binario += String.fromCharCode(b);
  return btoa(binario).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function deBase64Url(texto: string): string {
  return new TextDecoder().decode(desdeBase64Url(texto));
}
