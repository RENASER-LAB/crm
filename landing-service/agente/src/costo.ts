/**
 * Costo estimado del diseño. Codex (OpenAI) informa los tokens al terminar el turno, pero no el costo:
 * se calcula con estos precios en USD por millón de tokens. Por defecto, los de GPT-6.1 Sol (lista pública de
 * 09/2026, hasta 272K de contexto: entrada 2, entrada en caché 0,10, escritura de caché 2,50, salida 10).
 * Si cambia el modelo o la lista: RN_PRECIOS="entrada,salida,cache_lectura,cache_escritura".
 */
const PRECIOS_GPT_6_1_SOL = { entrada: 2, salida: 10, cache_lectura: 0.1, cache_escritura: 2.5 };

export interface Precios { entrada: number; salida: number; cache_lectura: number; cache_escritura: number }
export function precios(valor = process.env.RN_PRECIOS): Precios {
  const n = (valor ?? '').split(',').map(x => (x.trim() === '' ? NaN : Number(x)));
  if (n.length === 4 && n.every(x => Number.isFinite(x) && x >= 0)) return { entrada: n[0], salida: n[1], cache_lectura: n[2], cache_escritura: n[3] };
  return { ...PRECIOS_GPT_6_1_SOL };
}
export const PRECIOS: Precios = precios();

export interface Tokens { entrada: number; salida: number; cache_lectura: number; cache_escritura: number }
export const tokensVacios = (): Tokens => ({ entrada: 0, salida: 0, cache_lectura: 0, cache_escritura: 0 });

/**
 * `usage` de Codex (evento turn.completed). En la API de OpenAI input_tokens incluye los leídos de la caché
 * (y, se asume, los que se escriben en ella); output_tokens incluye el razonamiento.
 */
export interface UsoApi {
  input_tokens?: number | null; cached_input_tokens?: number | null; cache_write_input_tokens?: number | null;
  output_tokens?: number | null; reasoning_output_tokens?: number | null;
}

export const tokensDeUso = (u: UsoApi | undefined | null): Tokens => {
  const cache_lectura = u?.cached_input_tokens ?? 0, cache_escritura = u?.cache_write_input_tokens ?? 0;
  return {
    entrada: Math.max(0, (u?.input_tokens ?? 0) - cache_lectura - cache_escritura),
    salida: u?.output_tokens ?? 0,
    cache_lectura,
    cache_escritura,
  };
};
export const sumarTokens = (a: Tokens, b: Tokens): Tokens => ({
  entrada: a.entrada + b.entrada, salida: a.salida + b.salida,
  cache_lectura: a.cache_lectura + b.cache_lectura, cache_escritura: a.cache_escritura + b.cache_escritura,
});
export const costoUsd = (t: Tokens, p: Precios = PRECIOS) =>
  Math.round(((t.entrada * p.entrada + t.salida * p.salida + t.cache_lectura * p.cache_lectura + t.cache_escritura * p.cache_escritura) / 1e6) * 10_000) / 10_000;
