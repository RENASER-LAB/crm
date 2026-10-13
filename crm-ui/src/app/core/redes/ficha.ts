import { miles, porcentaje } from '../../shared/numeros';
import { AvisoFicha, Cifra, Motivo } from './redes-api';

/**
 * El formato de la ficha de una publicación (specs/008, research R10): el texto de «No disponible»
 * por motivo, los tiempos de Meta (en milisegundos) en segundos o minutos, el aviso de menos de 48
 * horas y la fecha de publicación, siempre en la hora de Lima y en es-PE.
 *
 * Funciones puras: la regla es FR-005, lo que Meta no dio nunca se enseña como 0.
 */

const ZONA = 'America/Lima';
const SIN_DATO = '—';
const HORAS_48 = 48 * 60 * 60 * 1000;

export type Red = 'INSTAGRAM' | 'FACEBOOK';

/** Dónde se enseña la cifra: cambia el texto de `SIN_DATO`. */
export type Ambito = 'publicacion' | 'pagina';

export interface ContextoMotivo {
  red?: Red;
  ambito?: Ambito;
  /** El detalle del servidor (el mensaje de Meta sin la clave, o qué falta); va entre paréntesis. */
  detalle?: string;
}

/**
 * El texto de «No disponible» de un motivo (data-model «Motivo»). Con `detalle`, se añade entre
 * paréntesis: «Meta no la dio (límite de uso)».
 */
export function textoNoDisponible(motivo: Motivo, contexto: ContextoMotivo = {}): string {
  const base = TEXTOS[motivo](contexto);
  const detalle = contexto.detalle?.trim();
  return detalle ? `${base} (${detalle})` : base;
}

const TEXTOS: Record<Motivo, (c: ContextoMotivo) => string> = {
  TIPO: () => 'No disponible para este tipo',
  RED: (c) => (c.red === 'INSTAGRAM' ? 'No disponible en Instagram' : 'No disponible en Facebook'),
  ANTIGUEDAD: () => 'Meta ya no guarda sus estadísticas',
  PERMISO: () => 'Falta un permiso',
  MINIMO_PERSONAS: () => 'Meta solo lo da desde 100 personas',
  FALLO_META: () => 'Meta no la dio',
  COMPARTIDA: () => 'Meta no da cifras de publicaciones compartidas',
  PERIODO: () => 'No disponible para este periodo',
  SIN_DATO: (c) =>
    c.ambito === 'pagina'
      ? 'Meta no da este dato para esta página'
      : 'Meta no da este dato para esta publicación',
  SIN_CONFIRMAR: () => 'No disponible por ahora',
};

export type Unidad = 'numero' | 'tiempo' | 'porcentaje';

/**
 * Lo que pinta una cifra: su valor con su unidad, o el texto de su motivo. Una cifra que falta del
 * todo es «—», nunca un 0.
 */
export function textoDeCifra(
  cifra: Cifra | null | undefined,
  unidad: Unidad = 'numero',
  contexto: ContextoMotivo = {},
): string {
  if (cifra == null) return SIN_DATO;
  if (esNumero(cifra.valor)) {
    if (unidad === 'tiempo') return tiempoLegible(cifra.valor);
    if (unidad === 'porcentaje') return porcentaje(cifra.valor);
    return miles(cifra.valor);
  }
  if (cifra.motivo) return textoNoDisponible(cifra.motivo, { ...contexto, detalle: cifra.detalle });
  return SIN_DATO;
}

const esNumero = (v: number | null | undefined): v is number => v != null && Number.isFinite(v);

const UN_DECIMAL = new Intl.NumberFormat('es-PE', { maximumFractionDigits: 1 });

/**
 * Un tiempo de Meta, en milisegundos, como se lee: «7.4 s» (con un decimal por debajo de 10 s),
 * «12 s», «3 min 20 s», «3 min» o «2 h 5 min». Sin tiempo, «—».
 */
export function tiempoLegible(ms: number | null | undefined): string {
  if (!esNumero(ms) || ms < 0) return SIN_DATO;
  const segundos = ms / 1000;
  if (segundos < 10) {
    const redondeado = Math.round(segundos * 10) / 10;
    if (redondeado < 10) return `${UN_DECIMAL.format(redondeado)} s`;
  }
  const total = Math.round(segundos);
  if (total < 60) return `${total} s`;
  const minutos = Math.floor(total / 60);
  const restoSegundos = total % 60;
  if (minutos < 60) return restoSegundos ? `${minutos} min ${restoSegundos} s` : `${minutos} min`;
  const horas = Math.floor(minutos / 60);
  const restoMinutos = minutos % 60;
  return restoMinutos ? `${miles(horas)} h ${restoMinutos} min` : `${miles(horas)} h`;
}

function aFecha(instante: string | Date | null | undefined): Date | null {
  if (instante == null) return null;
  const d = instante instanceof Date ? instante : new Date(instante);
  return isNaN(d.getTime()) ? null : d;
}

/**
 * Si la publicación tiene menos de 48 horas (FR-008). Lo calcula la consola con la hora actual, así
 * vale también para una copia guardada. Una fecha del futuro (relojes desfasados) cuenta como reciente.
 */
export function menosDe48Horas(
  publicadaEn: string | Date | null | undefined,
  ahora: Date = new Date(),
): boolean {
  const d = aFecha(publicadaEn);
  return d != null && ahora.getTime() - d.getTime() < HORAS_48;
}

/** El aviso de FR-008, o nulo si la publicación ya tiene 48 horas. */
export function avisoMenosDe48Horas(
  publicadaEn: string | Date | null | undefined,
  ahora: Date = new Date(),
): string | null {
  return menosDe48Horas(publicadaEn, ahora)
    ? 'Se publicó hace menos de 48 horas: Meta puede tardar hasta 48 horas en completar las cifras.'
    : null;
}

const FECHA_PUBLICACION = new Intl.DateTimeFormat('es-PE', {
  timeZone: ZONA,
  day: 'numeric',
  month: 'long',
  year: 'numeric',
  hour: 'numeric',
  minute: '2-digit',
});

/** «1 de octubre de 2026 a las 7:30 a. m.», en la hora de Lima. Sin fecha, «—». */
export function fechaDePublicacion(instante: string | Date | null | undefined): string {
  const d = aFecha(instante);
  return d ? FECHA_PUBLICACION.format(d) : SIN_DATO;
}

const AVISOS: Record<AvisoFicha, string> = {
  ANTIGUA_SIN_ESTADISTICAS:
    'Meta ya no guarda las estadísticas de esta publicación: tiene más de dos años o es de antes de que la cuenta fuera profesional. Se ven la vista previa y los contadores que Meta todavía da.',
  COMPARTIDA: 'Es una publicación compartida de otra página: Meta no da sus cifras.',
  SIN_PERMISO_ESTADISTICAS:
    'Falta el permiso de estadísticas de esta página: Meta no da sus cifras.',
  ME_GUSTA_OCULTOS:
    'La cuenta ocultó los me gusta de esta publicación en Instagram; la cifra de me gusta viene de las estadísticas de Meta.',
  IMAGEN_NO_DISPONIBLE:
    'Meta no da la imagen de esta publicación (por ejemplo, por derechos de autor). Se ve su texto.',
  REEL_SIN_PERMISO_DE_GESTION:
    'Meta solo da algunas cifras de los reels de Facebook con un permiso de gestión que la clave no tiene, porque es de solo lectura.',
};

/** La línea que explica un aviso de la ficha (data-model «Aviso de ficha»). Uno desconocido no se pinta. */
export function textoAvisoFicha(aviso: AvisoFicha): string | null {
  return AVISOS[aviso] ?? null;
}
