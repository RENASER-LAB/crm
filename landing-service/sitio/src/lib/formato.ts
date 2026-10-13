// Formatos en español de Perú, siempre en hora de Lima. Lógica pura: se prueba con vitest.
const ZONA = 'America/Lima';
const ESPACIO_DURO = '\u00a0';

/** Mediodía de Lima de esa fecha: evita que la zona del servidor cambie el día. */
const mediodia = (fecha: string) => new Date(`${fecha}T12:00:00-05:00`);
const partes = (fecha: string, op: Intl.DateTimeFormatOptions) =>
  Object.fromEntries(new Intl.DateTimeFormat('es-PE', { timeZone: ZONA, ...op }).formatToParts(mediodia(fecha)).map(p => [p.type, p.value]));

/** "2026-11-14" -> "sábado 14 de noviembre" */
export function fechaLarga(fecha: string): string {
  const p = partes(fecha, { weekday: 'long', day: 'numeric', month: 'long' });
  return `${p.weekday} ${p.day} de ${p.month}`;
}

/** "2026-11-14" -> "sáb 14 nov" */
export function fechaCorta(fecha: string): string {
  const p = partes(fecha, { weekday: 'short', day: 'numeric', month: 'short' });
  return `${p.weekday.replace('.', '')} ${p.day} ${p.month.replace('.', '')}`;
}

/** "18:00" -> "6:00 p. m." (con espacio duro antes de "p. m." para que no se parta). */
export function hora12(hhmm: string): string {
  const [h, m] = hhmm.split(':').map(Number);
  const sufijo = h < 12 ? 'a.\u00a0m.' : 'p.\u00a0m.';
  const h12 = h % 12 === 0 ? 12 : h % 12;
  return `${h12}:${String(m).padStart(2, '0')}${ESPACIO_DURO}${sufijo}`;
}

/** 150 PEN -> "S/ 150"; 99.5 USD -> "US$ 99.50"; 0 -> "Gratis". */
export function precioTexto(precio: number, moneda: 'PEN' | 'USD' = 'PEN'): string {
  if (precio === 0) return 'Gratis';
  const simbolo = moneda === 'USD' ? 'US$' : 'S/';
  const decimales = Number.isInteger(precio) ? 0 : 2;
  const n = precio.toLocaleString('es-PE', { minimumFractionDigits: decimales, maximumFractionDigits: 2 });
  return `${simbolo}${ESPACIO_DURO}${n}`;
}

/** "987 654 321" o "+51 987-654-321" -> "51987654321". Vacío si no parece un número. */
export function digitosWhatsApp(numero: string): string {
  const d = (numero || '').replace(/\D/g, '');
  if (d.length === 9) return `51${d}`;
  if (d.length >= 10 && d.length <= 15) return d;
  return '';
}

/** Link de wa.me con el mensaje ya escrito; vacío si no hay número válido. */
export function urlWhatsApp(numero: string, mensaje = ''): string {
  const d = digitosWhatsApp(numero);
  if (!d) return '';
  return mensaje ? `https://wa.me/${d}?text=${encodeURIComponent(mensaje)}` : `https://wa.me/${d}`;
}

/**
 * El WhatsApp de consultas de un evento. Si la landing es de una campaña del CRM, va al número del bot con el
 * saludo de la campaña y su código `(c:<código>)` (el bot lo usa para saber de dónde viene); si no, al de la marca.
 */
export function urlConsultas(
  evento: { campana: string; seguimiento: { crm_campana?: { codigo: string; whatsapp: string | null; saludo: string | null } | null } },
  marca: { whatsapp: { consultas: string; mensaje: string } },
  mensaje?: string,
): string {
  const c = evento.seguimiento.crm_campana ?? null;
  const numero = c?.whatsapp || marca.whatsapp.consultas;
  const texto = mensaje ?? (c?.saludo || `${marca.whatsapp.mensaje || 'Hola, quiero información'} (${evento.campana})`);
  return urlWhatsApp(numero, c ? `${texto} (c:${c.codigo})` : texto);
}

/** ¿Es un link de grupo de WhatsApp? */
export const esGrupoWhatsApp = (url: string) => /^https:\/\/chat\.whatsapp\.com\/[A-Za-z0-9]+/.test(url || '');

/** URL de inserción para Vimeo o YouTube (sin cookies), o null si el link no se reconoce. */
export function urlInsercion(url: string): { proveedor: 'vimeo' | 'youtube'; embed: string } | null {
  const vimeo = url.match(/vimeo\.com\/(?:video\/)?(\d+)/);
  if (vimeo) return { proveedor: 'vimeo', embed: `https://player.vimeo.com/video/${vimeo[1]}?autoplay=1&title=0&byline=0&portrait=0` };
  const yt = url.match(/(?:youtu\.be\/|youtube\.com\/(?:watch\?(?:.*&)?v=|shorts\/|embed\/))([A-Za-z0-9_-]{11})/);
  if (yt) return { proveedor: 'youtube', embed: `https://www.youtube-nocookie.com/embed/${yt[1]}?autoplay=1&rel=0` };
  return null;
}
