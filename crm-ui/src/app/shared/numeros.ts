/**
 * Números del panel (specs/004) en formato es-PE, como en las capturas de referencia: «1,248» y
 * «6.8%». Sin dato, «—», igual que shared/fechas.ts. Nunca se inventa un cero ni un porcentaje: si
 * no hay con qué comparar, la variación es nula y la pantalla no la muestra.
 */

const ZONA = 'America/Lima';
const SIN_DATO = '—';

const ENTERO = new Intl.NumberFormat('es-PE', { maximumFractionDigits: 0 });
const UN_DECIMAL = new Intl.NumberFormat('es-PE', { maximumFractionDigits: 1 });
const DIA_MES = new Intl.DateTimeFormat('es-PE', { timeZone: ZONA, day: 'numeric', month: 'short' });
const FECHA_LIMA = new Intl.DateTimeFormat('en-CA', { timeZone: ZONA, year: 'numeric', month: '2-digit', day: '2-digit' });

const esNumero = (v: number | null | undefined): v is number => v != null && Number.isFinite(v);

/** 1248 → «1,248». */
export function miles(valor: number | null | undefined): string {
  return esNumero(valor) ? ENTERO.format(valor) : SIN_DATO;
}

/** Un porcentaje ya calculado (6.8 quiere decir 6.8 %) → «6.8%»; 25 → «25%». */
export function porcentaje(valor: number | null | undefined): string {
  return esNumero(valor) ? `${UN_DECIMAL.format(valor)}%` : SIN_DATO;
}

/**
 * Cuánto cambió `actual` frente a `anterior`, en porcentaje con un decimal. Nula si no hay con qué
 * comparar (anterior nulo o 0): así nunca sale «∞» ni un 0 % falso.
 */
export function variacion(actual: number | null | undefined, anterior: number | null | undefined): number | null {
  if (!esNumero(actual) || !esNumero(anterior) || anterior === 0) return null;
  return Math.round(((actual - anterior) / anterior) * 1000) / 10;
}

export type Direccion = 'sube' | 'baja' | 'igual';

/**
 * Cómo se lee una variación: la dirección (para la flecha, que acompaña al color y no lo sustituye)
 * y el texto. Nula si la variación es nula: la tarjeta muestra el valor solo.
 */
export function describirVariacion(v: number | null | undefined): { direccion: Direccion; texto: string } | null {
  if (!esNumero(v)) return null;
  if (v === 0) return { direccion: 'igual', texto: 'Sin cambios' };
  return { direccion: v > 0 ? 'sube' : 'baja', texto: porcentaje(Math.abs(v)) };
}

/** Días de calendario de Lima entre dos instantes. */
function diasEnLima(desde: Date, hasta: Date): number {
  const dia = (d: Date) => Date.parse(`${FECHA_LIMA.format(d)}T00:00:00Z`);
  return Math.round((dia(hasta) - dia(desde)) / 86_400_000);
}

/**
 * «hace un momento», «hace 2 min», «hace 3 h», «ayer», «hace 4 días» o la fecha («26 set.»), en
 * hora de Lima. Una hora del futuro (relojes desfasados) se lee como «hace un momento».
 */
export function haceCuanto(instante: string | Date | null | undefined, ahora: Date = new Date()): string {
  if (instante == null) return SIN_DATO;
  const d = instante instanceof Date ? instante : new Date(instante);
  if (isNaN(d.getTime())) return SIN_DATO;
  const minutos = Math.floor((ahora.getTime() - d.getTime()) / 60_000);
  if (minutos < 1) return 'hace un momento';
  if (minutos < 60) return `hace ${minutos} min`;
  const dias = diasEnLima(d, ahora);
  if (dias === 0) return `hace ${Math.floor(minutos / 60)} h`;
  if (dias === 1) return 'ayer';
  if (dias < 7) return `hace ${dias} días`;
  return DIA_MES.format(d);
}
