/** Precios de Claude Opus 5.5 en USD por millón de tokens (lista, 06/10/2026). */
export const PRECIOS = { entrada: 4, salida: 20, cache_lectura: 0.2, cache_escritura: 5 } as const;

export interface Tokens { entrada: number; salida: number; cache_lectura: number; cache_escritura: number }
export const tokensVacios = (): Tokens => ({ entrada: 0, salida: 0, cache_lectura: 0, cache_escritura: 0 });

/** `usage` de la API (input_tokens, output_tokens, cache_read_input_tokens, cache_creation_input_tokens). */
export interface UsoApi { input_tokens?: number | null; output_tokens?: number | null; cache_read_input_tokens?: number | null; cache_creation_input_tokens?: number | null }

export const tokensDeUso = (u: UsoApi | undefined | null): Tokens => ({
  entrada: u?.input_tokens ?? 0,
  salida: u?.output_tokens ?? 0,
  cache_lectura: u?.cache_read_input_tokens ?? 0,
  cache_escritura: u?.cache_creation_input_tokens ?? 0,
});
export const sumarTokens = (a: Tokens, b: Tokens): Tokens => ({
  entrada: a.entrada + b.entrada, salida: a.salida + b.salida,
  cache_lectura: a.cache_lectura + b.cache_lectura, cache_escritura: a.cache_escritura + b.cache_escritura,
});
export const costoUsd = (t: Tokens) =>
  Math.round(((t.entrada * PRECIOS.entrada + t.salida * PRECIOS.salida + t.cache_lectura * PRECIOS.cache_lectura + t.cache_escritura * PRECIOS.cache_escritura) / 1e6) * 10_000) / 10_000;
