import { describe, expect, it } from 'vitest';
import { PATRON_UUID_V7, instanteDe, nuevoId } from './id';

describe('nuevoId · UUIDv7 para las claves de idempotencia', () => {
  const ahora = Date.parse('2026-10-14T12:00:00Z');

  it('tiene el formato que acepta el bot: versión 7 y variante RFC 9562', () => {
    for (let i = 0; i < 50; i++) expect(nuevoId(ahora)).toMatch(PATRON_UUID_V7);
  });

  it('lleva dentro el instante en que se creó', () => {
    expect(instanteDe(nuevoId(ahora))).toBe(ahora);
    expect(instanteDe(nuevoId(0))).toBe(0);
  });

  it('cien claves del mismo milisegundo no se repiten', () => {
    expect(new Set(Array.from({ length: 100 }, () => nuevoId(ahora))).size).toBe(100);
  });

  it('ordena por fecha: una clave posterior va después, también como texto', () => {
    const antes = nuevoId(ahora);
    const despues = nuevoId(ahora + 1);
    const mucho = nuevoId(ahora + 86_400_000);
    expect([mucho, despues, antes].sort()).toEqual([antes, despues, mucho]);
  });

  it('sin argumento usa la hora del reloj', () => {
    const t0 = Date.now();
    const id = nuevoId();
    expect(instanteDe(id)).toBeGreaterThanOrEqual(t0);
    expect(instanteDe(id)).toBeLessThanOrEqual(Date.now());
  });
});
