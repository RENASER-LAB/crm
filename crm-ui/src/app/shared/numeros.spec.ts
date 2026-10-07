import { describe, expect, it } from 'vitest';
import { describirVariacion, haceCuanto, miles, porcentaje, variacion } from './numeros';

describe('miles', () => {
  it('escribe los números como en Perú y como en las capturas', () => {
    expect(miles(1248)).toBe('1,248');
    expect(miles(1234567)).toBe('1,234,567');
    expect(miles(12)).toBe('12');
    expect(miles(0)).toBe('0');
  });

  it('sin dato no inventa un cero', () => {
    expect(miles(null)).toBe('—');
    expect(miles(undefined)).toBe('—');
    expect(miles(Number.NaN)).toBe('—');
  });
});

describe('porcentaje', () => {
  it('con un decimal como mucho, y sin decimales si no hacen falta', () => {
    expect(porcentaje(6.8)).toBe('6.8%');
    expect(porcentaje(25)).toBe('25%');
    expect(porcentaje(41.666)).toBe('41.7%');
    expect(porcentaje(null)).toBe('—');
  });
});

describe('variacion', () => {
  it('es el cambio porcentual con un decimal', () => {
    expect(variacion(40, 32)).toBe(25);
    expect(variacion(32, 40)).toBe(-20);
    expect(variacion(10, 3)).toBe(233.3);
    expect(variacion(5, 5)).toBe(0);
  });

  it('es nula si no hay con qué comparar: nunca «∞» ni un 0 % falso', () => {
    expect(variacion(40, 0)).toBeNull();
    expect(variacion(0, 0)).toBeNull();
    expect(variacion(40, null)).toBeNull();
    expect(variacion(null, 32)).toBeNull();
  });
});

describe('describirVariacion', () => {
  it('da la dirección (para la flecha) y el texto, sin signo porque lo dice la flecha', () => {
    expect(describirVariacion(25)).toEqual({ direccion: 'sube', texto: '25%' });
    expect(describirVariacion(-12.5)).toEqual({ direccion: 'baja', texto: '12.5%' });
    expect(describirVariacion(0)).toEqual({ direccion: 'igual', texto: 'Sin cambios' });
    expect(describirVariacion(null)).toBeNull();
  });
});

describe('haceCuanto', () => {
  // 2 de octubre de 2026, 15:00 en Lima (20:00 UTC).
  const ahora = new Date('2026-10-02T20:00:00Z');

  it('de lo más reciente a lo más antiguo', () => {
    expect(haceCuanto('2026-10-02T19:59:40Z', ahora)).toBe('hace un momento');
    expect(haceCuanto('2026-10-02T19:58:00Z', ahora)).toBe('hace 2 min');
    expect(haceCuanto('2026-10-02T17:00:00Z', ahora)).toBe('hace 3 h');
    expect(haceCuanto('2026-10-01T20:00:00Z', ahora)).toBe('ayer');
    expect(haceCuanto('2026-09-28T20:00:00Z', ahora)).toBe('hace 4 días');
    // En Perú es «setiembre»: es-PE lo abrevia «set.».
    expect(haceCuanto('2026-09-20T20:00:00Z', ahora)).toBe('20 set.');
  });

  it('«ayer» es el ayer de Lima, aunque en UTC ya sea otro día', () => {
    // 1 de octubre, 23:30 en Lima = 2 de octubre, 04:30 UTC: para Lima fue ayer.
    expect(haceCuanto('2026-10-02T04:30:00Z', ahora)).toBe('ayer');
    // 2 de octubre, 00:30 en Lima: hoy, hace más de una hora.
    expect(haceCuanto('2026-10-02T05:30:00Z', ahora)).toBe('hace 14 h');
  });

  it('una hora del futuro o sin dato no rompe', () => {
    expect(haceCuanto('2026-10-02T20:05:00Z', ahora)).toBe('hace un momento');
    expect(haceCuanto(null, ahora)).toBe('—');
    expect(haceCuanto('no es una fecha', ahora)).toBe('—');
  });
});
