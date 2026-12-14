import { fechaDeDia } from '../../core/redes/formato';
import { Formato, Publicacion, Red } from '../../core/analisis-contenido/modelos';

/**
 * Cómo se escribe cada cifra del análisis de contenido (spec 050). Un `null` es que Meta no dio el dato: se dice
 * «No disponible», nunca 0 (FR-012). Números en formato de Perú (es-PE): «1,248» y «3.1».
 */
export const NO_DISPONIBLE = 'No disponible';

const ENTERO = new Intl.NumberFormat('es-PE', { maximumFractionDigits: 0 });
const UN_DECIMAL = new Intl.NumberFormat('es-PE', { minimumFractionDigits: 1, maximumFractionDigits: 1 });
const HASTA_DOS = new Intl.NumberFormat('es-PE', { maximumFractionDigits: 2 });
const MES = new Intl.DateTimeFormat('es-PE', { month: 'long', year: 'numeric', timeZone: 'UTC' });

const hay = (v: number | null | undefined): v is number => v != null && Number.isFinite(v);

/** 1248 → «1,248». */
export function entero(v: number | null | undefined): string {
  return hay(v) ? ENTERO.format(v) : NO_DISPONIBLE;
}

/** 3.1 → «3.1»; 5 → «5.0». Para el interés. */
export function unDecimal(v: number | null | undefined): string {
  return hay(v) ? UN_DECIMAL.format(v) : NO_DISPONIBLE;
}

/** 2.5 → «2.5 veces»; 2 → «2 veces»; 1 → «1 vez»; 0.35 → «0.35 veces». */
export function veces(v: number | null | undefined): string {
  if (!hay(v)) return NO_DISPONIBLE;
  return `${HASTA_DOS.format(v)} ${v === 1 ? 'vez' : 'veces'}`;
}

/** Un múltiplo de vistas: 2 → «2.0×». */
export function multiplo(v: number | null | undefined): string {
  return hay(v) ? `${UN_DECIMAL.format(v)}×` : NO_DISPONIBLE;
}

/** Un porcentaje ya calculado (45 quiere decir 45 %). */
export function porcentaje(v: number | null | undefined): string {
  return hay(v) ? `${HASTA_DOS.format(Math.round(v * 10) / 10)} %` : NO_DISPONIBLE;
}

/** 5.2 → «5.2 s». */
export function segundos(v: number | null | undefined): string {
  return hay(v) ? `${UN_DECIMAL.format(v)} s` : NO_DISPONIBLE;
}

/** Días sin publicar: «hoy», «1 día», «44 días». */
export function dias(v: number | null | undefined): string {
  if (!hay(v)) return NO_DISPONIBLE;
  if (v === 0) return 'hoy';
  return `${ENTERO.format(v)} ${v === 1 ? 'día' : 'días'}`;
}

/** El color de «días sin publicar»: hasta 7 bien, hasta 30 atención, más de 30 mal. */
export function tonoDias(v: number | null | undefined): 'neutro' | 'ok' | 'aviso' | 'mal' {
  if (!hay(v)) return 'neutro';
  return v <= 7 ? 'ok' : v <= 30 ? 'aviso' : 'mal';
}

/** «hace 2 días» para la última publicación. */
export function haceDias(v: number | null | undefined): string {
  if (!hay(v)) return NO_DISPONIBLE;
  if (v === 0) return 'hoy';
  return `hace ${ENTERO.format(v)} ${v === 1 ? 'día' : 'días'}`;
}

/** Cuántas publicaciones, con el nombre del formato: «28 reels», «1 reel», «36 flyers». */
export function cuantas(n: number, formato: Formato, red: Red): string {
  const [uno, varios] =
    formato === 'VIDEO'
      ? red === 'INSTAGRAM'
        ? ['reel', 'reels']
        : ['video', 'videos']
      : red === 'INSTAGRAM'
        ? ['publicación', 'publicaciones']
        : ['foto', 'fotos'];
  return `${ENTERO.format(n)} ${n === 1 ? uno : varios}`;
}

export function nombreFormato(f: Formato, plural = false): string {
  return f === 'VIDEO' ? (plural ? 'videos' : 'video') : plural ? 'flyers' : 'flyer';
}

const TIPOS: Record<Publicacion['tipo'], string> = {
  REEL: 'Reel',
  VIDEO: 'Video',
  IMAGEN: 'Imagen',
  CARRUSEL: 'Carrusel',
};
export function nombreTipo(t: Publicacion['tipo']): string {
  return TIPOS[t] ?? 'Publicación';
}

/**
 * La frase de «Video contra flyer». `veces` es el alcance mediano del video ÷ el del flyer (null si falta uno). Si el flyer
 * llega más lejos, se dice al revés: nunca «0.3 veces más».
 */
export function fraseVideoContraFlyer(
  v: number | null,
): { antes: string; fuerte: string; despues: string } | null {
  if (!hay(v) || v <= 0) return null;
  if (Math.abs(v - 1) < 0.05) return { antes: 'Un video y un flyer llegan a ', fuerte: 'la misma cantidad de gente', despues: '.' };
  if (v > 1) return { antes: 'Un video llega a ', fuerte: veces(Math.round(v * 10) / 10), despues: ' más gente que un flyer.' };
  return { antes: 'Un flyer llega a ', fuerte: veces(Math.round((1 / v) * 10) / 10), despues: ' más gente que un video.' };
}

/**
 * Referencia gruesa de la salida a 3 segundos (FR-028, D-05): menos de 50 % está bien y más de 70 % está mal. Entre los dos
 * no se opina.
 */
export function referenciaSalida3s(v: number | null | undefined): { texto: string; tono: 'ok' | 'mal' } | null {
  if (!hay(v)) return null;
  if (v < 50) return { texto: 'Bien', tono: 'ok' };
  if (v > 70) return { texto: 'Mal', tono: 'mal' };
  return null;
}

/** «2026-05» → «mayo de 2026». Si no tiene esa forma, se deja como llegó. */
export function mesLegible(mes: string): string {
  const m = /^(\d{4})-(\d{2})/.exec(mes);
  if (!m) return mes;
  const d = new Date(Date.UTC(Number(m[1]), Number(m[2]) - 1, 1));
  return isNaN(d.getTime()) ? mes : MES.format(d);
}

/** El día con más publicaciones: una fecha «AAAA-MM-DD» sale como «13/10/2026»; un nombre de día, tal cual. */
export function diaLegible(dia: string | null | undefined): string {
  if (!dia) return NO_DISPONIBLE;
  return /^\d{4}-\d{2}-\d{2}$/.test(dia) ? fechaDeDia(dia) : dia;
}

export type Sentido = 'asc' | 'desc';

/**
 * Ordena sin tocar la lista original. Lo que no tiene valor (`null`) va siempre al final, sea cual sea el sentido: un dato
 * que falta no es ni el mejor ni el peor. Los textos se comparan en español.
 */
export function ordenar<T>(
  filas: readonly T[],
  valor: (fila: T) => string | number | null | undefined,
  sentido: Sentido,
): T[] {
  const signo = sentido === 'asc' ? 1 : -1;
  return [...filas].sort((a, b) => {
    const x = valor(a);
    const y = valor(b);
    const sinX = x == null || (typeof x === 'number' && !Number.isFinite(x));
    const sinY = y == null || (typeof y === 'number' && !Number.isFinite(y));
    if (sinX || sinY) return sinX === sinY ? 0 : sinX ? 1 : -1;
    if (typeof x === 'string' && typeof y === 'string') return signo * x.localeCompare(y, 'es');
    return signo * (Number(x) - Number(y));
  });
}

/** El valor de aria-sort de una columna. */
export function ariaSort(clave: string, ordenada: string, sentido: Sentido): 'ascending' | 'descending' | 'none' {
  return clave !== ordenada ? 'none' : sentido === 'asc' ? 'ascending' : 'descending';
}

/** Con cuántas publicaciones se calculó una cifra (FR-013). */
export const muestraLegible = (n: number): string => `${entero(n)} ${n === 1 ? 'publicación' : 'publicaciones'}`;
