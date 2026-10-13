/**
 * Textos del cuestionario. Las plantillas pueden usar marcadores que se llenan con los datos
 * del evento al compilar, así la fecha y el lugar nunca se escriben a mano:
 * {campana} {ciudad} {lugar} {direccion} {fecha} {fecha_corta} {hora_inicio} {hora_registro} {hora_fin}
 */
import type { Evento, Sesion } from '@rn/contratos';

const DIAS = ['domingo', 'lunes', 'martes', 'miércoles', 'jueves', 'viernes', 'sábado'];
const MESES = ['enero', 'febrero', 'marzo', 'abril', 'mayo', 'junio', 'julio', 'agosto', 'septiembre', 'octubre', 'noviembre', 'diciembre'];

/** "2026-11-14" -> "sábado 14 de noviembre" (sin depender de la zona horaria de quien compila). */
export function fechaLarga(f: string): string {
  const [a, m, d] = f.split('-').map(Number);
  const dia = new Date(Date.UTC(a, m - 1, d)).getUTCDay();
  return `${DIAS[dia]} ${d} de ${MESES[m - 1]}`;
}
/** "2026-11-14" -> "sáb 14 nov" */
export function fechaCorta(f: string): string {
  const [a, m, d] = f.split('-').map(Number);
  const dia = new Date(Date.UTC(a, m - 1, d)).getUTCDay();
  return `${DIAS[dia].slice(0, 3)} ${d} ${MESES[m - 1].slice(0, 3)}`;
}
/** "18:00" -> "6:00 p. m." */
export function hora12(h: string | null | undefined): string {
  if (!h) return '';
  const [hh, mm] = h.split(':').map(Number);
  // Espacios que no se cortan: "6:00 p. m." nunca queda partido en dos líneas.
  const sufijo = hh < 12 ? 'a.\u00a0m.' : 'p.\u00a0m.';
  return `${((hh + 11) % 12) + 1}:${String(mm).padStart(2, '0')}\u00a0${sufijo}`;
}

/** Texto de una sesión para el selector: "Cusco · viernes 2 de octubre · 6:00 p. m." */
export const etiquetaSesion = (s: Sesion) => `${s.ciudad} · ${fechaLarga(s.fecha)} · ${hora12(s.hora_inicio)}`;

/** Llena los marcadores con la sesión dada. Si un dato falta, quita el tramo " · …" que lo usaba. */
export function rellenar(texto: string, evento: Evento, s: Sesion): string {
  const v: Record<string, string> = {
    campana: evento.campana, ciudad: s.ciudad, lugar: s.lugar, direccion: s.direccion,
    fecha: fechaLarga(s.fecha), fecha_corta: fechaCorta(s.fecha),
    hora_inicio: hora12(s.hora_inicio), hora_registro: hora12(s.hora_registro), hora_fin: hora12(s.hora_fin),
  };
  return texto
    .split(' · ')
    .map(tramo => tramo.replace(/\{(\w+)\}/g, (_, k) => (k in v ? v[k] : `{${k}}`)))
    .filter(tramo => !/\{\w+\}/.test(tramo) && !/(desde las|a las|registro)\s*$/i.test(tramo.trim()))
    .join(' · ')
    .replace(/\{(\w+)\}/g, '');
}

/**
 * La casilla de consentimiento del registro, en tres partes (la del medio es el enlace a la política).
 * El texto completo es lo que el CRM guarda como consentimiento aceptado: si cambia, cambia su versión.
 */
export const CONSENTIMIENTO = {
  antes: 'Acepto la ',
  enlace: 'política de privacidad',
  despues: ' y que me contacten por WhatsApp sobre este evento.',
} as const;
export const TEXTO_CONSENTIMIENTO = `${CONSENTIMIENTO.antes}${CONSENTIMIENTO.enlace}${CONSENTIMIENTO.despues}`;
