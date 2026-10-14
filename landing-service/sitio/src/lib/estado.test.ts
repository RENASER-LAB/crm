import { describe, expect, it } from 'vitest';
import { Evento } from '@rn/contratos';
import { estadoEvento, finDelEvento, scriptEstado, sesionPorDefecto } from './estado';

const evento = Evento.parse({
  evento: 'tour', campana: 'Tour', seo: { titulo: 'Tour', descripcion: 'Tour' },
  sesiones: [
    { id: 'cusco', ciudad: 'Cusco', lugar: 'Hotel', fecha: '2026-11-21', hora_inicio: '18:00', hora_fin: '21:00' },
    { id: 'aqp', ciudad: 'Arequipa', lugar: 'Teatro', fecha: '2026-11-14', hora_inicio: '18:00', hora_fin: '21:00' },
  ],
  acceso: { tipo: 'gratuito' }, ponentes: ['kelin'], registro: { modo: 'corto' },
});
const lima = (s: string) => Date.parse(`${s}-05:00`);

describe('estado del evento', () => {
  it('termina con la última sesión, en hora de Lima', () => expect(finDelEvento(evento)).toBe(lima('2026-11-21T21:00:00')));
  it('activo antes del fin y pasado después', () => {
    expect(estadoEvento(evento, lima('2026-11-21T20:59:00'))).toBe('activo');
    expect(estadoEvento(evento, lima('2026-11-21T21:01:00'))).toBe('pasado');
  });
  it('la sesión por defecto es la próxima, o la última si ya pasaron', () => {
    expect(sesionPorDefecto(evento, lima('2026-10-01T00:00:00')).id).toBe('aqp');
    expect(sesionPorDefecto(evento, lima('2026-11-15T00:00:00')).id).toBe('cusco');
    expect(sesionPorDefecto(evento, lima('2026-12-01T00:00:00')).id).toBe('cusco');
  });
  it('el script inline pone el estado y el aviso de no calificado', () => {
    const doc = { documentElement: { dataset: {} as Record<string, string> } };
    const ejecutar = (ahora: number, search: string) => {
      doc.documentElement.dataset = {};
      new Function('document', 'location', 'Date', scriptEstado(finDelEvento(evento)))(doc, { search }, { now: () => ahora });
      return doc.documentElement.dataset;
    };
    expect(ejecutar(lima('2026-11-01T00:00:00'), '')).toEqual({ rnEstado: 'activo' });
    expect(ejecutar(lima('2026-12-01T00:00:00'), '?r=nc')).toEqual({ rnEstado: 'pasado', rnGracias: 'nc' });
  });
});
