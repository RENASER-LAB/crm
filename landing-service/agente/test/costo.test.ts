import { describe, expect, it } from 'vitest';
import { costoUsd, tokensDeUso, sumarTokens } from '../src/costo.ts';

describe('costo', () => {
  it('usa los precios de Opus 5.5', () => {
    expect(costoUsd({ entrada: 1_000_000, salida: 0, cache_lectura: 0, cache_escritura: 0 })).toBe(4);
    expect(costoUsd({ entrada: 0, salida: 1_000_000, cache_lectura: 0, cache_escritura: 0 })).toBe(20);
    expect(costoUsd({ entrada: 0, salida: 0, cache_lectura: 1_000_000, cache_escritura: 0 })).toBe(0.2);
    expect(costoUsd({ entrada: 0, salida: 0, cache_lectura: 0, cache_escritura: 1_000_000 })).toBe(5);
  });
  it('lee el usage de la API y suma', () => {
    const a = tokensDeUso({ input_tokens: 100, output_tokens: 50, cache_read_input_tokens: 1000, cache_creation_input_tokens: null });
    expect(a).toEqual({ entrada: 100, salida: 50, cache_lectura: 1000, cache_escritura: 0 });
    expect(sumarTokens(a, a).salida).toBe(100);
    expect(costoUsd({ entrada: 200_000, salida: 40_000, cache_lectura: 1_500_000, cache_escritura: 100_000 })).toBe(2.4);
  });
});
