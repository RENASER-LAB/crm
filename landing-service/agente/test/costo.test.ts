import { describe, expect, it } from 'vitest';
import { costoUsd, precios, tokensDeUso, sumarTokens } from '../src/costo.ts';

describe('costo', () => {
  it('usa los precios de GPT-6.1 Sol', () => {
    expect(costoUsd({ entrada: 1_000_000, salida: 0, cache_lectura: 0, cache_escritura: 0 })).toBe(2);
    expect(costoUsd({ entrada: 0, salida: 1_000_000, cache_lectura: 0, cache_escritura: 0 })).toBe(10);
    expect(costoUsd({ entrada: 0, salida: 0, cache_lectura: 1_000_000, cache_escritura: 0 })).toBe(0.1);
    expect(costoUsd({ entrada: 0, salida: 0, cache_lectura: 0, cache_escritura: 1_000_000 })).toBe(2.5);
  });
  it('los precios se cambian con RN_PRECIOS', () => {
    expect(precios('1,5,0.05,1.25')).toEqual({ entrada: 1, salida: 5, cache_lectura: 0.05, cache_escritura: 1.25 });
    expect(precios('1,5')).toEqual(precios(undefined));
    expect(precios('a,b,c,d')).toEqual(precios(undefined));
  });
  it('lee el usage de Codex (la caché va dentro de input_tokens) y suma', () => {
    const a = tokensDeUso({ input_tokens: 1100, cached_input_tokens: 1000, cache_write_input_tokens: null, output_tokens: 50, reasoning_output_tokens: 30 });
    expect(a).toEqual({ entrada: 100, salida: 50, cache_lectura: 1000, cache_escritura: 0 });
    expect(sumarTokens(a, a).salida).toBe(100);
    expect(costoUsd({ entrada: 200_000, salida: 40_000, cache_lectura: 1_500_000, cache_escritura: 100_000 })).toBe(1.2);
  });
});
