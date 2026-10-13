import { describe, expect, it } from 'vitest';
import {
  diaLima,
  fechaDeDia,
  fechaHoraLima,
  fechaLima,
  variacionEnPuntos,
  variacionRelativa,
} from './formato';

/** Fechas en Lima y variaciones de Redes sociales (specs/006, T005). */
describe('formato de Redes sociales', () => {
  describe('fechas en la hora de Lima', () => {
    // 04:30 UTC del 11 son las 23:30 del 10 en Lima (UTC−5, sin horario de verano).
    const tardeEnLima = '2026-10-11T04:30:00Z';

    it('el día es el de Lima, no el de UTC ni el del navegador', () => {
      expect(diaLima(tardeEnLima)).toBe('2026-10-10');
      expect(diaLima('2026-10-11T05:00:00Z')).toBe('2026-10-11');
      expect(fechaLima(tardeEnLima)).toBe('10/10/2026');
    });

    it('la fecha con hora va en es-PE', () => {
      expect(fechaHoraLima(tardeEnLima)).toMatch(/^10\/10\/2026,? 11:30\s?p\.\s?m\.$/);
    });

    it('sin fecha, o con una que no lo es, «—» y día nulo', () => {
      expect(fechaLima(null)).toBe('—');
      expect(fechaHoraLima(undefined)).toBe('—');
      expect(fechaLima('no es una fecha')).toBe('—');
      expect(diaLima(null)).toBeNull();
    });

    it('un día sin hora (los de TikTok) se escribe tal cual, sin moverlo a la víspera (specs/007)', () => {
      expect(fechaDeDia('2026-10-13')).toBe('13/10/2026');
      expect(fechaDeDia('2026-10-13T00:00:00Z')).toBe('—');
      expect(fechaDeDia(undefined)).toBe('—');
    });
  });

  describe('variación relativa (las reglas del tablero de partida)', () => {
    it('sube o baja en porcentaje redondeado; el signo lo da la dirección', () => {
      expect(variacionRelativa(1120, 1000)).toEqual({ direccion: 'sube', texto: '12%' });
      expect(variacionRelativa(750, 1000)).toEqual({ direccion: 'baja', texto: '25%' });
    });

    it('menos de medio punto es «= periodo ant.»', () => {
      expect(variacionRelativa(1004, 1000)).toEqual({
        direccion: 'igual',
        texto: '= periodo ant.',
      });
    });

    it('de cero a algo es «nuevo»; de cero a cero, igual', () => {
      expect(variacionRelativa(5, 0)).toEqual({ direccion: 'sube', texto: 'nuevo' });
      expect(variacionRelativa(0, 0)).toEqual({ direccion: 'igual', texto: '= periodo ant.' });
    });

    it('sin uno de los dos valores no hay variación: nunca un 0 % inventado', () => {
      expect(variacionRelativa(null, 1000)).toBeNull();
      expect(variacionRelativa(1000, undefined)).toBeNull();
      expect(variacionRelativa(Number.NaN, 1)).toBeNull();
    });
  });

  describe('variación en puntos (interacción y CTR)', () => {
    it('la diferencia de dos proporciones, en puntos con un decimal', () => {
      expect(variacionEnPuntos(0.068, 0.056)).toEqual({ direccion: 'sube', texto: '1.2 pp' });
      expect(variacionEnPuntos(0.04, 0.065)).toEqual({ direccion: 'baja', texto: '2.5 pp' });
    });

    it('menos de 0.05 puntos es igual, y sin datos no hay variación', () => {
      expect(variacionEnPuntos(0.0681, 0.068)).toEqual({
        direccion: 'igual',
        texto: '= periodo ant.',
      });
      expect(variacionEnPuntos(null, 0.05)).toBeNull();
    });
  });
});
