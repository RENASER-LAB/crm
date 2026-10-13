import { diaLima, variacionEnPuntos, variacionRelativa } from '../../core/redes/formato';
import { ResumenCuenta, Totales } from '../../core/redes/redes-api';
import { diaMes } from '../../shared/graficos/escala';
import { Columna } from '../../shared/graficos/columnas';
import { FilaBarra } from '../../shared/graficos/barras-embudo';
import { ParteDonut } from '../../shared/graficos/donut';
import { PuntoLinea } from '../../shared/graficos/linea';
import { NombreIcono } from '../../shared/icono';
import { miles, porcentaje } from '../../shared/numeros';
import { TonoIndicador, VariacionIndicador } from '../../shared/ui/indicador';

/**
 * Los cálculos de la pestaña Resumen (specs/006, FR-009 y FR-010), con las mismas cuentas que el tablero
 * de partida (`render` de su index.html). Funciones puras: se prueban sin pantalla. Nada se inventa:
 * sin el dato, la cifra es «—» o «No disponible» y no hay variación (FR-012).
 */

export interface TarjetaIndicador {
  clave: string;
  etiqueta: string;
  valor: string;
  detalle: string;
  variacion: VariacionIndicador | null;
  icono: NombreIcono;
  tono: TonoIndicador;
  noDisponible: boolean;
}

const esNumero = (v: number | null | undefined): v is number => v != null && Number.isFinite(v);

/** a ÷ b, o nulo si falta alguno o b es cero. */
function cociente(a: number | undefined, b: number | undefined): number | null {
  return esNumero(a) && esNumero(b) && b !== 0 ? a / b : null;
}

/** La suma de dos cifras, o nula si faltan las dos (con una sola, la que hay). */
function suma(a: number | undefined, b: number | undefined): number | null {
  if (!esNumero(a) && !esNumero(b)) return null;
  return (a ?? 0) + (b ?? 0);
}

function proporcion(v: number | null): string {
  return v == null ? '—' : porcentaje(Math.round(v * 1000) / 10);
}

/** Los diez indicadores del Resumen, en el orden del tablero de partida. */
export function tarjetasDelResumen(r: ResumenCuenta): TarjetaIndicador[] {
  const t: Totales = r.totales;
  const p: Totales | undefined = r.anterior;
  const interaccion = cociente(t.cuentasQueInteractuaron, t.alcance);
  const interaccionAnterior = p ? cociente(p.cuentasQueInteractuaron, p.alcance) : null;
  const ctr = cociente(t.clicsSitio, t.visitasPerfil);
  const ctrAnterior = p ? cociente(p.clicsSitio, p.visitasPerfil) : null;
  const guardadosCompartidos = suma(t.guardados, t.compartidos);
  const guardadosCompartidosAntes = p ? suma(p.guardados, p.compartidos) : null;
  const crecimiento = r.crecimientoSeguidores;
  const dm = r.conversaciones.cantidad;

  const tarjeta = (
    clave: string,
    etiqueta: string,
    valor: number | null | undefined,
    detalle: string,
    variacion: VariacionIndicador | null,
    icono: NombreIcono,
    tono: TonoIndicador,
  ): TarjetaIndicador => ({
    clave,
    etiqueta,
    valor: miles(valor),
    detalle,
    variacion,
    icono,
    tono,
    noDisponible: false,
  });

  return [
    tarjeta(
      'alcance',
      'Alcance',
      t.alcance,
      'Cuentas alcanzadas',
      variacionRelativa(t.alcance, p?.alcance),
      'metricas',
      1,
    ),
    tarjeta(
      'visualizaciones',
      'Visualizaciones',
      t.visualizaciones,
      'Veces que se vio tu contenido',
      variacionRelativa(t.visualizaciones, p?.visualizaciones),
      'kpis',
      2,
    ),
    {
      clave: 'interaccion',
      etiqueta: 'Interacción',
      valor: proporcion(interaccion),
      detalle: `${miles(t.cuentasQueInteractuaron)} cuentas interactuaron`,
      variacion: variacionEnPuntos(interaccion, interaccionAnterior),
      icono: 'interesados',
      tono: 3,
      noDisponible: false,
    },
    tarjeta(
      'interacciones',
      'Interacciones',
      t.interacciones,
      'Me gusta, comentarios, guardados…',
      variacionRelativa(t.interacciones, p?.interacciones),
      'conversaciones',
      4,
    ),
    crecimiento
      ? {
          clave: 'seguidores',
          etiqueta: 'Seguidores',
          valor: (crecimiento.neto > 0 ? '+' : '') + miles(crecimiento.neto),
          detalle: `+${miles(crecimiento.nuevos)} nuevos · −${miles(crecimiento.seFueron)} se fueron`,
          variacion: null,
          icono: 'contactos',
          tono: crecimiento.neto >= 0 ? 2 : 5,
          noDisponible: false,
        }
      : tarjeta(
          'seguidores',
          'Seguidores',
          r.cuenta.seguidores,
          'Crecimiento disponible desde 100 seguidores',
          null,
          'contactos',
          2,
        ),
    tarjeta(
      'visitas',
      'Visitas al perfil',
      t.visitasPerfil,
      'Personas que abrieron tu perfil',
      variacionRelativa(t.visitasPerfil, p?.visitasPerfil),
      'asistentes',
      6,
    ),
    tarjeta(
      'clics',
      'Clics al enlace',
      t.clicsSitio,
      'Toques en el enlace de la bio',
      variacionRelativa(t.clicsSitio, p?.clicsSitio),
      'enlace',
      1,
    ),
    {
      clave: 'ctr',
      etiqueta: 'CTR de la bio',
      valor: proporcion(ctr),
      detalle: 'Clics al enlace ÷ visitas al perfil',
      variacion: variacionEnPuntos(ctr, ctrAnterior),
      icono: 'enlace',
      tono: 2,
      noDisponible: false,
    },
    esNumero(dm)
      ? tarjeta(
          'dm',
          'Conversaciones por DM',
          dm,
          'Conversaciones con actividad',
          null,
          'conversaciones',
          3,
        )
      : {
          clave: 'dm',
          etiqueta: 'Conversaciones por DM',
          valor: '—',
          detalle: r.conversaciones.motivo ?? 'Meta no respondió para esta bandeja',
          variacion: null,
          icono: 'conversaciones',
          tono: 3,
          noDisponible: true,
        },
    {
      clave: 'guardados',
      etiqueta: 'Guardados y compartidos',
      valor: miles(guardadosCompartidos),
      detalle: `${miles(t.guardados)} guardados · ${miles(t.compartidos)} compartidos`,
      variacion: variacionRelativa(guardadosCompartidos, guardadosCompartidosAntes),
      icono: 'descargar',
      tono: 5,
      noDisponible: guardadosCompartidos == null,
    },
  ];
}

/** La serie diaria: los seguidores nuevos si Meta los da; si no, el alcance (`renderLine`). */
export function serieDelResumen(r: ResumenCuenta): {
  titulo: string;
  subtitulo: string;
  cifra: string;
  pie: string;
  puntos: PuntoLinea[];
} {
  const nuevos = r.crecimientoSeguidores?.nuevosPorDia ?? [];
  if (nuevos.length) {
    const total = nuevos.reduce((s, p) => s + p.valor, 0);
    return {
      titulo: 'Seguidores nuevos por día',
      subtitulo: 'Cuentas que empezaron a seguirte cada día',
      cifra: `+${miles(total)}`,
      pie: 'nuevos en el periodo',
      puntos: nuevos,
    };
  }
  const puntos = r.serieAlcance;
  return {
    titulo: 'Alcance diario',
    subtitulo: 'Cuentas alcanzadas por día',
    cifra: puntos.length ? miles(Math.max(...puntos.map((p) => p.valor))) : '—',
    pie: 'pico diario',
    puntos,
  };
}

/** Del alcance a las conversaciones; lo que aún no mide el CRM va pendiente (`renderFunnel`). */
export function embudoDelResumen(r: ResumenCuenta): FilaBarra[] {
  return [
    { etiqueta: 'Alcance', valor: r.totales.alcance },
    { etiqueta: 'Visitas al perfil', valor: r.totales.visitasPerfil },
    { etiqueta: 'Clics al enlace', valor: r.totales.clicsSitio },
    { etiqueta: 'Conversaciones por DM', valor: r.conversaciones.cantidad },
    { etiqueta: 'Agendas', valor: null, pendiente: true },
    { etiqueta: 'Ventas', valor: null, pendiente: true },
  ];
}

/** El reparto de las interacciones (`renderDonut`). */
export function interaccionesDelResumen(t: Totales): ParteDonut[] {
  return [
    { etiqueta: 'Me gusta', valor: t.meGusta },
    { etiqueta: 'Comentarios', valor: t.comentarios },
    { etiqueta: 'Guardados', valor: t.guardados },
    { etiqueta: 'Compartidos', valor: t.compartidos },
    { etiqueta: 'Respuestas', valor: t.respuestas },
    { etiqueta: 'Reposts', valor: t.reposts },
  ];
}

const FORMATOS: Record<string, string> = {
  REEL: 'Reels',
  POST: 'Posts',
  CAROUSEL_CONTAINER: 'Carruseles',
  STORY: 'Historias',
  AD: 'Anuncios',
  IGTV: 'Video largo',
};

/** El alcance por formato y, si más del 60 % vino de anuncios, el aviso con el orgánico (`renderFormats`). */
export function formatosDelResumen(r: ResumenCuenta): { filas: FilaBarra[]; aviso: string | null } {
  const filas = r.alcancePorFormato.map((f) => ({
    etiqueta: FORMATOS[f.tipo] ?? f.tipo,
    valor: f.valor,
  }));
  const total = r.alcancePorFormato.reduce((s, f) => s + f.valor, 0);
  const anuncios = r.alcancePorFormato.find((f) => f.tipo === 'AD')?.valor ?? 0;
  const aviso =
    total && anuncios / total > 0.6
      ? `El ${porcentaje(Math.round((anuncios / total) * 100))} del alcance vino de anuncios. El alcance orgánico del periodo fue de ${miles(total - anuncios)} cuentas.`
      : null;
  return { filas, aviso };
}

/** Los últimos 8 reels con tiempo medio, del más viejo al más nuevo (`renderWatch`). */
export function reelsDelResumen(r: ResumenCuenta): Columna[] {
  return r.publicaciones
    .filter((p) => p.segundosMedios != null && p.publicadaEn)
    .sort((a, b) => a.publicadaEn!.localeCompare(b.publicadaEn!))
    .slice(-8)
    .map((p) => ({
      etiqueta: diaMes(diaLima(p.publicadaEn) ?? p.publicadaEn!),
      valor: p.segundosMedios!,
      titulo: p.texto || '(sin texto)',
      enlace: p.enlace,
    }));
}
