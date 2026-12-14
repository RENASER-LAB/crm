import { describe, expect, it } from 'vitest';
import {
  NO_DISPONIBLE,
  ariaSort,
  cuantas,
  dias,
  diaLegible,
  entero,
  fraseVideoContraFlyer,
  haceDias,
  mesLegible,
  muestraLegible,
  multiplo,
  ordenar,
  porcentaje,
  referenciaSalida3s,
  segundos,
  tonoDias,
  unDecimal,
  veces,
} from './presentacion';

describe('presentación del análisis de contenido', () => {
  it('null siempre es «No disponible», nunca 0', () => {
    for (const f of [entero, unDecimal, veces, multiplo, porcentaje, segundos, dias, haceDias]) {
      expect(f(null)).toBe(NO_DISPONIBLE);
      expect(f(undefined)).toBe(NO_DISPONIBLE);
    }
    expect(entero(0)).toBe('0');
    expect(unDecimal(0)).toBe('0.0');
  });

  it('los números van en formato de Perú', () => {
    expect(entero(1248)).toBe('1,248');
    expect(entero(12400)).toBe('12,400');
    expect(unDecimal(3.1)).toBe('3.1');
    expect(unDecimal(5)).toBe('5.0');
    expect(porcentaje(45.04)).toBe('45 %');
    expect(segundos(5.25)).toMatch(/^5\.[23] s$/);
    expect(multiplo(2)).toBe('2.0×');
  });

  it('«veces» no inventa decimales y respeta el singular', () => {
    expect(veces(2.5)).toBe('2.5 veces');
    expect(veces(2)).toBe('2 veces');
    expect(veces(1)).toBe('1 vez');
    expect(veces(0.35)).toBe('0.35 veces');
  });

  it('días sin publicar: hoy, singular, plural y su color', () => {
    expect(dias(0)).toBe('hoy');
    expect(dias(1)).toBe('1 día');
    expect(dias(44)).toBe('44 días');
    expect(haceDias(2)).toBe('hace 2 días');
    expect(tonoDias(2)).toBe('ok');
    expect(tonoDias(12)).toBe('aviso');
    expect(tonoDias(44)).toBe('mal');
    expect(tonoDias(null)).toBe('neutro');
  });

  it('cuántas publicaciones, con el nombre del formato de cada red', () => {
    expect(cuantas(28, 'VIDEO', 'INSTAGRAM')).toBe('28 reels');
    expect(cuantas(1, 'VIDEO', 'INSTAGRAM')).toBe('1 reel');
    expect(cuantas(36, 'FLYER', 'INSTAGRAM')).toBe('36 publicaciones');
    expect(cuantas(4, 'VIDEO', 'FACEBOOK')).toBe('4 videos');
    expect(cuantas(3, 'FLYER', 'FACEBOOK')).toBe('3 fotos');
  });

  it('la frase de video contra flyer, al derecho y al revés', () => {
    expect(fraseVideoContraFlyer(6)).toEqual({ antes: 'Un video llega a ', fuerte: '6 veces', despues: ' más gente que un flyer.' });
    expect(fraseVideoContraFlyer(0.5)?.fuerte).toBe('2 veces');
    expect(fraseVideoContraFlyer(0.5)?.antes).toBe('Un flyer llega a ');
    expect(fraseVideoContraFlyer(1)?.fuerte).toBe('la misma cantidad de gente');
    expect(fraseVideoContraFlyer(null)).toBeNull();
  });

  it('referencia gruesa de la salida a 3 segundos', () => {
    expect(referenciaSalida3s(30)).toEqual({ texto: 'Bien', tono: 'ok' });
    expect(referenciaSalida3s(60)).toBeNull();
    expect(referenciaSalida3s(80)).toEqual({ texto: 'Mal', tono: 'mal' });
    expect(referenciaSalida3s(null)).toBeNull();
  });

  it('meses y días legibles', () => {
    expect(mesLegible('2026-05')).toBe('mayo de 2026');
    expect(mesLegible('raro')).toBe('raro');
    expect(diaLegible('2026-10-13')).toBe('13/10/2026');
    expect(diaLegible('martes')).toBe('martes');
    expect(diaLegible(null)).toBe(NO_DISPONIBLE);
  });

  it('ordena sin tocar la lista y deja lo que no tiene valor siempre al final', () => {
    const filas = [{ n: 'b', v: 2 }, { n: 'a', v: null }, { n: 'c', v: 9 }, { n: 'd', v: 5 }];
    const original = [...filas];
    expect(ordenar(filas, (f) => f.v, 'desc').map((f) => f.n)).toEqual(['c', 'd', 'b', 'a']);
    expect(ordenar(filas, (f) => f.v, 'asc').map((f) => f.n)).toEqual(['b', 'd', 'c', 'a']);
    expect(ordenar(filas, (f) => f.n, 'asc').map((f) => f.n)).toEqual(['a', 'b', 'c', 'd']);
    expect(filas).toEqual(original);
  });

  it('la muestra se lee con su plural (FR-013)', () => {
    expect(muestraLegible(1)).toBe('1 publicación');
    expect(muestraLegible(19)).toBe('19 publicaciones');
  });

  it('aria-sort solo marca la columna ordenada', () => {
    expect(ariaSort('a', 'a', 'asc')).toBe('ascending');
    expect(ariaSort('a', 'a', 'desc')).toBe('descending');
    expect(ariaSort('b', 'a', 'desc')).toBe('none');
  });
});
