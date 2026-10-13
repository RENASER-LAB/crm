import { Direccion } from '../../shared/numeros';

/**
 * Fechas y variaciones de Redes sociales (specs/006, research R8), siempre en la hora de Lima: el
 * servidor manda instantes y la consola puede estar en otra zona. Sin dato, «—»: nunca se inventa una
 * fecha ni una variación.
 */

const ZONA = 'America/Lima';
const SIN_DATO = '—';

const FECHA = new Intl.DateTimeFormat('es-PE', {
  timeZone: ZONA,
  day: '2-digit',
  month: '2-digit',
  year: 'numeric',
});
const FECHA_HORA = new Intl.DateTimeFormat('es-PE', {
  timeZone: ZONA,
  day: '2-digit',
  month: '2-digit',
  year: 'numeric',
  hour: 'numeric',
  minute: '2-digit',
});
// en-CA da justo AAAA-MM-DD.
const DIA = new Intl.DateTimeFormat('en-CA', {
  timeZone: ZONA,
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
});

function aFecha(instante: string | Date | null | undefined): Date | null {
  if (instante == null) return null;
  const d = instante instanceof Date ? instante : new Date(instante);
  return isNaN(d.getTime()) ? null : d;
}

/** «10/10/2026», en Lima. */
export function fechaLima(instante: string | Date | null | undefined): string {
  const d = aFecha(instante);
  return d ? FECHA.format(d) : SIN_DATO;
}

/** «10/10/2026, 9:45 a. m.», en Lima. */
export function fechaHoraLima(instante: string | Date | null | undefined): string {
  const d = aFecha(instante);
  return d ? FECHA_HORA.format(d) : SIN_DATO;
}

/**
 * Un día sin hora ('AAAA-MM-DD', como los periodos y las fotos de TikTok) → «13/10/2026». No pasa por
 * `Date`: medianoche UTC en Lima es la noche del día anterior. Sin un día válido, «—».
 */
export function fechaDeDia(dia: string | null | undefined): string {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(dia ?? '');
  return m ? `${m[3]}/${m[2]}/${m[1]}` : SIN_DATO;
}

/** El día de Lima de un instante, como 'AAAA-MM-DD': el que usa el calendario. Nulo sin fecha. */
export function diaLima(instante: string | Date | null | undefined): string | null {
  const d = aFecha(instante);
  return d ? DIA.format(d) : null;
}

/** Lo que pinta la tarjeta de un indicador: la dirección (para la flecha) y el texto. */
export interface Variacion {
  direccion: Direccion;
  texto: string;
}

const esNumero = (v: number | null | undefined): v is number => v != null && Number.isFinite(v);
const IGUAL: Variacion = { direccion: 'igual', texto: '= periodo ant.' };

/**
 * Cuánto cambió una cifra frente al periodo anterior, con las reglas del tablero de partida
 * (`delta` de su index.html): «12%» redondeado; «nuevo» si antes era cero; «= periodo ant.» si
 * cambió menos de medio punto. Nula sin uno de los dos valores. El signo lo da la flecha.
 */
export function variacionRelativa(
  actual: number | null | undefined,
  anterior: number | null | undefined,
): Variacion | null {
  if (!esNumero(actual) || !esNumero(anterior)) return null;
  if (anterior === 0) return actual === 0 ? IGUAL : { direccion: 'sube', texto: 'nuevo' };
  const cambio = (actual - anterior) / anterior;
  if (Math.abs(cambio) < 0.005) return IGUAL;
  return {
    direccion: cambio > 0 ? 'sube' : 'baja',
    texto: `${Math.round(Math.abs(cambio) * 100)}%`,
  };
}

/**
 * Lo mismo para una proporción (0.068 es 6.8 %), en puntos: «1.2 pp». Es la de la interacción y la del
 * CTR de la bio, donde un porcentaje de un porcentaje confunde.
 */
export function variacionEnPuntos(
  actual: number | null | undefined,
  anterior: number | null | undefined,
): Variacion | null {
  if (!esNumero(actual) || !esNumero(anterior)) return null;
  const puntos = (actual - anterior) * 100;
  if (Math.abs(puntos) < 0.05) return IGUAL;
  return { direccion: puntos > 0 ? 'sube' : 'baja', texto: `${Math.abs(puntos).toFixed(1)} pp` };
}
