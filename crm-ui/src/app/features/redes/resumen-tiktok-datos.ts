import { fechaDeDia } from '../../core/redes/formato';
import { Cifras, NoDisponibleTiktok, ResumenTiktok } from '../../core/redes/tiktok-api';
import { PuntoLinea } from '../../shared/graficos/linea';
import { NombreIcono } from '../../shared/icono';
import { miles } from '../../shared/numeros';
import { TonoIndicador, VariacionIndicador } from '../../shared/ui/indicador';

/**
 * Los cálculos del Resumen de TikTok (specs/007, historia 2; FR-008 y FR-015), como
 * `resumen-pagina-datos.ts` para Facebook. Funciones puras: se prueban sin pantalla.
 *
 * Las cuentas las hace el servidor (research R8): aquí solo se formatea. Nada se inventa: una cifra
 * que TikTok no dio es «—», sin el cambio del periodo no hay variación, y lo que TikTok no da para
 * esta cuenta sale «No disponible» con su razón, nunca 0.
 */

const esNumero = (v: number | null | undefined): v is number => v != null && Number.isFinite(v);

/** 'AAAA-MM-DD' → 'dd/mm', para la línea corta de la tarjeta. */
function diaCorto(dia: string): string {
  return fechaDeDia(dia).slice(0, 5);
}

/**
 * El cambio de una cifra en el periodo, en unidades (no en porcentaje: 20 seguidores sobre 67 500
 * serían un «0 %»), con la fecha de la primera foto contra la que se mide. Nulo sin uno de los dos.
 */
export function cambioDeCifra(
  ahora: number | null | undefined,
  cambio: number | null | undefined,
  desdeFecha: string | undefined,
): VariacionIndicador | null {
  if (!esNumero(ahora) || !esNumero(cambio) || !desdeFecha) return null;
  const desde = `desde el ${diaCorto(desdeFecha)}`;
  if (cambio === 0) return { direccion: 'igual', texto: `Sin cambios ${desde}` };
  return { direccion: cambio > 0 ? 'sube' : 'baja', texto: `${miles(Math.abs(cambio))} ${desde}` };
}

// ------------------------------------------------------------------ las cuatro cifras

export interface TarjetaTiktok {
  clave: keyof Cifras;
  etiqueta: string;
  valor: string;
  detalle: string;
  variacion: VariacionIndicador | null;
  icono: NombreIcono;
  tono: TonoIndicador;
}

const CIFRAS: readonly Omit<TarjetaTiktok, 'valor' | 'variacion'>[] = [
  {
    clave: 'seguidores',
    etiqueta: 'Seguidores',
    detalle: 'Personas que siguen la cuenta ahora',
    icono: 'interesados',
    tono: 1,
  },
  {
    clave: 'seguidos',
    etiqueta: 'Seguidos',
    detalle: 'Cuentas que sigue la cuenta del centro',
    icono: 'equipo',
    tono: 6,
  },
  {
    clave: 'meGusta',
    etiqueta: '«Me gusta» totales',
    detalle: 'Los de todos sus vídeos, desde siempre',
    icono: 'kpis',
    tono: 3,
  },
  {
    clave: 'videos',
    etiqueta: 'Vídeos',
    detalle: 'Vídeos publicados en la cuenta',
    icono: 'tiktok',
    tono: 2,
  },
];

/** Las cuatro cifras de ahora, con su cambio en el periodo si lo hay. Una que falta, «—». */
export function tarjetasTiktok(r: ResumenTiktok): TarjetaTiktok[] {
  return CIFRAS.map((c) => {
    const ahora = r.ahora?.[c.clave];
    return {
      ...c,
      valor: miles(ahora),
      variacion: cambioDeCifra(ahora, r.cambio?.cifras?.[c.clave], r.cambio?.desdeFecha),
    };
  });
}

// ------------------------------------------------------------------ lo que TikTok no da

/** La razón de FR-015, la misma para las cuatro (spec, historia 2, escenario 4). */
export const RAZON_NO_DISPONIBLE = 'TikTok no da este dato para cuentas que no son de Empresa.';

export const NO_DISPONIBLES: Record<NoDisponibleTiktok, { etiqueta: string; icono: NombreIcono }> =
  {
    ALCANCE: { etiqueta: 'Alcance', icono: 'metricas' },
    TIEMPO_DE_VISIONADO: { etiqueta: 'Tiempo de visionado', icono: 'reloj' },
    FUENTES_DE_TRAFICO: { etiqueta: 'Fuentes de tráfico', icono: 'enlace' },
    AUDIENCIA: { etiqueta: 'Audiencia', icono: 'asistentes' },
  };

/** Las tarjetas «No disponible», en el orden del contrato. Uno desconocido sale con su clave. */
export function noDisponiblesTiktok(
  r: ResumenTiktok,
): { clave: string; etiqueta: string; icono: NombreIcono }[] {
  return (r.noDisponibles ?? []).map((clave) => ({
    clave,
    etiqueta: NO_DISPONIBLES[clave]?.etiqueta ?? clave,
    icono: NO_DISPONIBLES[clave]?.icono ?? 'metricas',
  }));
}

// ------------------------------------------------------------------ evolución

export interface SerieTiktok {
  puntos: PuntoLinea[];
  /** Con menos de dos fotos en el periodo, qué se dice en vez de la gráfica. */
  nota: string | null;
}

/**
 * La serie de seguidores: solo los días con foto, sin rellenar los demás. Con menos de dos, la nota
 * de la spec: «La evolución se verá a partir de mañana», o desde qué día hay fotos.
 */
export function serieTiktok(r: ResumenTiktok): SerieTiktok {
  const puntos = (r.serieSeguidores ?? []).filter((p) => esNumero(p.valor));
  if (puntos.length >= 2) return { puntos, nota: null };
  return { puntos, nota: notaDeEvolucion(r) };
}

/** Qué se dice cuando todavía no hay con qué comparar. */
export function notaDeEvolucion(r: ResumenTiktok): string {
  const desde = r.datosDesde;
  if (desde && desde < r.periodo.hasta)
    return `Hay fotos diarias desde el ${fechaDeDia(desde)}, pero en este periodo todavía no hay dos días con foto para comparar.`;
  return 'La evolución se verá a partir de mañana: TikTok solo da las cifras de hoy, y el CRM guarda una foto cada día desde que se conectó.';
}

/** La línea bajo las cifras: contra qué día se mide el cambio, o la nota si no lo hay. */
export function lineaDelCambio(r: ResumenTiktok): string {
  if (r.cambio?.desdeFecha)
    return `El cambio se mide contra la primera foto del periodo, del ${fechaDeDia(r.cambio.desdeFecha)}.`;
  return notaDeEvolucion(r);
}
