// Archivo .ics de una sesión (RFC 5545). Las horas van en UTC: Lima es UTC-5 todo el año.
import type { Evento, Sesion } from '@rn/contratos';

const utc = (fecha: string, hhmm: string) => new Date(`${fecha}T${hhmm}:00-05:00`).toISOString().replace(/[-:]/g, '').replace(/\.\d{3}/, '');
const escapar = (s: string) => s.replace(/\\/g, '\\\\').replace(/;/g, '\;').replace(/,/g, '\\,').replace(/\r?\n/g, '\\n');

/** Parte las líneas de más de 75 octetos, como pide el estándar. */
function plegar(linea: string): string {
  const bytes = new TextEncoder();
  if (bytes.encode(linea).length <= 75) return linea;
  const trozos: string[] = [];
  let actual = '';
  for (const ch of linea) {
    if (bytes.encode(actual + ch).length > (trozos.length ? 74 : 75)) { trozos.push(actual); actual = ch; } else actual += ch;
  }
  trozos.push(actual);
  return trozos.join('\r\n ');
}

export function generarIcs(evento: Evento, sesion: Sesion, ahora = new Date(), url = ''): string {
  const lugar = [sesion.lugar, sesion.direccion, sesion.ciudad].filter(Boolean).join(', ');
  const desc = [evento.campana, sesion.hora_registro ? `Registro desde las ${sesion.hora_registro}.` : '', url].filter(Boolean).join('\n');
  const lineas = [
    'BEGIN:VCALENDAR', 'VERSION:2.0', 'PRODID:-//Renaser//Eventos//ES', 'CALSCALE:GREGORIAN', 'METHOD:PUBLISH',
    'BEGIN:VEVENT',
    `UID:${evento.evento}-${sesion.id}@eventos.renaser`,
    `DTSTAMP:${ahora.toISOString().replace(/[-:]/g, '').replace(/\.\d{3}/, '')}`,
    `DTSTART:${utc(sesion.fecha, sesion.hora_inicio)}`,
    `DTEND:${utc(sesion.fecha, sesion.hora_fin)}`,
    `SUMMARY:${escapar(evento.campana)}`,
    `LOCATION:${escapar(lugar)}`,
    `DESCRIPTION:${escapar(desc)}`,
    ...(url ? [`URL:${url}`] : []),
    'END:VEVENT', 'END:VCALENDAR',
  ];
  return lineas.map(plegar).join('\r\n') + '\r\n';
}

export const icsDataUri = (ics: string) => `data:text/calendar;charset=utf-8,${encodeURIComponent(ics)}`;
