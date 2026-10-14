import { describe, expect, it } from 'vitest';
import { Evento } from '@rn/contratos';
import { generarIcs, icsDataUri } from './ics';

const evento = Evento.parse({
  evento: 'alquimia-aqp-nov-2026', campana: 'Alquimia para Crear Riqueza',
  seo: { titulo: 'Alquimia', descripcion: 'Evento' },
  sesiones: [{ id: 'aqp', ciudad: 'Arequipa', lugar: 'Teatro Fénix, sala 1', direccion: 'Calle Mercaderes 123', fecha: '2026-11-14', hora_registro: '17:30', hora_inicio: '18:00', hora_fin: '21:00' }],
  acceso: { tipo: 'gratuito' }, ponentes: ['kelin'], registro: { modo: 'corto' },
});

describe('.ics', () => {
  const ics = generarIcs(evento, evento.sesiones[0], new Date('2026-10-06T15:00:00Z'));
  it('convierte la hora de Lima a UTC', () => {
    expect(ics).toContain('DTSTART:20261114T230000Z');
    expect(ics).toContain('DTEND:20261115T020000Z');
  });
  it('escapa comas y usa CRLF', () => {
    expect(ics).toContain('LOCATION:Teatro Fénix\\, sala 1\\, Calle Mercaderes 123\\, Arequipa');
    expect(ics.split('\r\n')[0]).toBe('BEGIN:VCALENDAR');
    expect(ics.endsWith('END:VCALENDAR\r\n')).toBe(true);
  });
  it('tiene UID estable y DTSTAMP', () => {
    expect(ics).toContain('UID:alquimia-aqp-nov-2026-aqp@eventos.renaser');
    expect(ics).toContain('DTSTAMP:20261006T150000Z');
  });
  it('pliega líneas largas a 75 octetos', () => {
    const largo = Evento.parse({ ...evento, campana: 'Una campaña con un nombre larguísimo que pasa de setenta y cinco caracteres sin duda alguna' });
    const lineas = generarIcs(largo, largo.sesiones[0]).split('\r\n');
    for (const l of lineas) expect(new TextEncoder().encode(l).length).toBeLessThanOrEqual(75);
    expect(lineas.some(l => l.startsWith(' '))).toBe(true);
  });
  it('data URI', () => expect(icsDataUri('A,B')).toBe('data:text/calendar;charset=utf-8,A%2CB'));
});
