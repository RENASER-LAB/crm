/**
 * El generador de landings (specs/010, landing-service/panel): vive en el puerto 8444 del mismo dominio y la
 * consola lo abre dentro de «Landings».
 *
 * La clave: el generador está detrás del mismo `basic_auth` de Caddy que /api/admin. Dentro de un iframe la
 * consola no puede mandar la cabecera, así que al abrir la sesión deja la clave en la cookie
 * `rn_generador` (lo mismo que ya guarda la sesión: la clave en base64, codificada y no cifrada) y Caddy, en
 * el 8444, la pasa a `Authorization` (deploy/crm.caddy, snippet `landings`). Las cookies no distinguen
 * puertos: la del dominio de la consola llega al 8444. Al salir se borra.
 */
export const COOKIE_GENERADOR = 'rn_generador';

/** `https://crm…:8444/`; en local, `http://localhost:8444/`. */
export function urlGenerador(ubicacion: Pick<Location, 'protocol' | 'hostname'> = location): string {
  return `${ubicacion.protocol}//${ubicacion.hostname}:8444/`;
}

/** Deja (o borra, con null) la cookie con la clave para el generador. */
export function cookieGenerador(cabecera: string | null, doc: Pick<Document, 'cookie'> = document,
                                segura = location.protocol === 'https:'): void {
  const valor = cabecera?.startsWith('Basic ') ? cabecera.slice(6) : '';
  const fin = `; Path=/; SameSite=Strict${segura ? '; Secure' : ''}`;
  doc.cookie = valor ? `${COOKIE_GENERADOR}=${valor}${fin}` : `${COOKIE_GENERADOR}=${fin}; Max-Age=0`;
}

/** Los mensajes entre la consola y el generador (landing-service/panel/public/js/consola.js). */
export type MensajeGenerador =
  | { rn: 'generador'; tipo: 'ruta'; hash: string }
  | { rn: 'generador'; tipo: 'navegar'; ruta: string }
  | { rn: 'generador'; tipo: 'cambios'; id: number; hay: boolean };

/** Lo que manda el generador, o null si no es un mensaje suyo bien formado. */
export function mensajeGenerador(datos: unknown): MensajeGenerador | null {
  const m = datos as Partial<Record<string, unknown>> | null;
  if (!m || m['rn'] !== 'generador') return null;
  if (m['tipo'] === 'ruta' && typeof m['hash'] === 'string') return m as MensajeGenerador;
  if (m['tipo'] === 'navegar' && typeof m['ruta'] === 'string') return m as MensajeGenerador;
  if (m['tipo'] === 'cambios' && typeof m['id'] === 'number') return { ...(m as MensajeGenerador & { tipo: 'cambios' }), hay: m['hay'] === true };
  return null;
}

/** Una ruta del panel que vale guardar en la URL de la consola: «#/datos/<evento>», «#/editar/<evento>». */
export const hashValido = (h: unknown): h is string => typeof h === 'string' && /^#\/(datos|editar)\/[a-z0-9]+(?:-[a-z0-9]+)*$/.test(h);

/** Una pantalla de la consola a la que el generador puede mandar: ruta propia, sin otro dominio. */
export const rutaInterna = (r: string) => /^\/(?!\/)[A-Za-z0-9/_.-]*$/.test(r);
