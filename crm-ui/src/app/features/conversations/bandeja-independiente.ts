/**
 * Enlace a la bandeja del servicio de conversaciones independiente (spec 002).
 *
 * La URL sale de `<meta name="renaser-bandeja-url">` en `index.html`, que se rellena al
 * desplegar. Vacía o ausente (como hoy en producción) no hay enlace: la consola sigue igual
 * mientras el número no se migre. Solo se aceptan https, o http en loopback para el ensayo local.
 */
export function urlBandejaIndependiente(doc: Document = document): string | null {
  const valor = doc.querySelector('meta[name="renaser-bandeja-url"]')?.getAttribute('content')?.trim();
  if (!valor) return null;
  try {
    const url = new URL(valor);
    const loopback = url.hostname === '127.0.0.1' || url.hostname === 'localhost';
    if (url.protocol === 'https:' || (url.protocol === 'http:' && loopback)) return url.toString();
  } catch {
    /* URL mal escrita: sin enlace antes que un enlace roto. */
  }
  return null;
}
