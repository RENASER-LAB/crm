/**
 * Ayudas comunes de los gráficos (specs/006, research R6; los de specs/004, T023–T025).
 */

/**
 * El paso «bonito» de una rejilla (1, 2, 5 o 10 por una potencia de 10): `niceStep` del tablero de
 * partida. 340 → 500; 0.3 → 0.5.
 */
export function pasoBonito(bruto: number): number {
  if (!(bruto > 0)) return 1;
  const magnitud = Math.pow(10, Math.floor(Math.log10(bruto)));
  const r = bruto / magnitud;
  return (r <= 1 ? 1 : r <= 2 ? 2 : r <= 5 ? 5 : 10) * magnitud;
}

/** El máximo de la rejilla y su paso, para `lineas` líneas por encima de cero. */
export function rejilla(maximo: number, lineas: number): { paso: number; tope: number } {
  const paso = pasoBonito(Math.max(maximo, 1) / lineas);
  return { paso, tope: Math.ceil(Math.max(maximo, 1) / paso) * paso };
}

/** 'AAAA-MM-DD' (o un instante ISO) → 'dd/mm'. */
export function diaMes(fecha: string): string {
  const [, mes, dia] = fecha.slice(0, 10).split('-');
  return `${dia}/${mes}`;
}
