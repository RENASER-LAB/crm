import { ContextoMotivo, textoNoDisponible, tiempoLegible } from '../../core/redes/ficha';
import { variacionRelativa } from '../../core/redes/formato';
import {
  Cifra,
  DiaSeguidores,
  Desglose,
  ParIndicador,
  ResumenPagina,
} from '../../core/redes/redes-api';
import { FilaBarra } from '../../shared/graficos/barras-embudo';
import { ParteDonut } from '../../shared/graficos/donut';
import { diaMes, rejilla } from '../../shared/graficos/escala';
import { PuntoLinea } from '../../shared/graficos/linea';
import { NombreIcono } from '../../shared/icono';
import { miles, porcentaje } from '../../shared/numeros';
import { TonoIndicador, VariacionIndicador } from '../../shared/ui/indicador';
import { nombreDePais, nombreDeReaccion } from './ficha-facebook';

/**
 * Los cálculos del Resumen de una página de Facebook (specs/008, historia 4; FR-027 a FR-033), como
 * `resumen-redes-datos.ts` para Instagram. Funciones puras: se prueban sin pantalla.
 *
 * Las sumas las hace el servidor (research R12); aquí solo se formatea y se compara. Nada se inventa:
 * una cifra sin valor dice «No disponible» con su motivo, nunca 0, y sin la cifra del periodo
 * anterior no hay variación (FR-027).
 */

const PAGINA: ContextoMotivo = { red: 'FACEBOOK', ambito: 'pagina' };
const SIN_DATO = '—';

const esNumero = (v: number | null | undefined): v is number => v != null && Number.isFinite(v);

/** El texto de una cifra sin valor: su motivo, o «Meta no la dio» si ni siquiera llegó. */
function motivoDe(cifra: Cifra | null | undefined): string {
  if (cifra?.motivo) return textoNoDisponible(cifra.motivo, { ...PAGINA, detalle: cifra.detalle });
  return textoNoDisponible('FALLO_META', PAGINA);
}

/** Por qué un desglose no tiene partes. Sin motivo, lo que se dice si Meta dio la lista vacía. */
function notaDeDesglose(d: Desglose | null | undefined, vacio: string): string {
  if (d?.motivo) return textoNoDisponible(d.motivo, { ...PAGINA, detalle: d.detalle });
  return d ? vacio : textoNoDisponible('FALLO_META', PAGINA);
}

/** +12, −3 o 0: el neto de seguidores, con su signo (el menos tipográfico, como en Instagram). */
export function conSigno(v: number | null | undefined): string {
  if (!esNumero(v)) return SIN_DATO;
  if (v > 0) return '+' + miles(v);
  if (v < 0) return '−' + miles(-v);
  return '0';
}

/**
 * La variación del neto, en seguidores y no en porcentaje: el neto puede ser negativo o cero, y un
 * porcentaje de eso engaña («de −5 a +10» no es «baja 300 %»). Nula sin uno de los dos valores.
 */
export function variacionAbsoluta(
  actual: number | null | undefined,
  anterior: number | null | undefined,
): VariacionIndicador | null {
  if (!esNumero(actual) || !esNumero(anterior)) return null;
  const diferencia = actual - anterior;
  if (diferencia === 0) return { direccion: 'igual', texto: '= periodo ant.' };
  return {
    direccion: diferencia > 0 ? 'sube' : 'baja',
    texto: `${miles(Math.abs(diferencia))} frente al periodo ant.`,
  };
}

// ------------------------------------------------------------------ indicadores

export interface TarjetaPagina {
  clave: string;
  etiqueta: string;
  valor: string;
  detalle: string;
  variacion: VariacionIndicador | null;
  icono: NombreIcono;
  tono: TonoIndicador;
  noDisponible: boolean;
  /** Seguidores perdidos: que suba es malo, así que la flecha hacia arriba va en rojo. */
  mejorSiBaja: boolean;
}

type ClaveIndicador = keyof ResumenPagina['indicadores'];

interface Definicion {
  clave: ClaveIndicador;
  etiqueta: string;
  detalle: string;
  icono: NombreIcono;
  tono: TonoIndicador;
  unidad?: 'numero' | 'tiempo' | 'neto';
  mejorSiBaja?: boolean;
}

/** El orden de FR-028: lo que se vio y se hizo, el video y los seguidores. Diez, dos filas de cinco. */
const INDICADORES: readonly Definicion[] = [
  {
    clave: 'visualizaciones',
    etiqueta: 'Visualizaciones',
    detalle: 'Veces que se vio el contenido de la página',
    icono: 'kpis',
    tono: 1,
  },
  {
    clave: 'espectadores',
    etiqueta: 'Espectadores',
    detalle: 'Personas distintas que lo vieron en la semana',
    icono: 'interesados',
    tono: 2,
  },
  {
    clave: 'interacciones',
    etiqueta: 'Interacciones',
    detalle: 'Reacciones, comentarios, compartidos y más en las publicaciones',
    icono: 'conversaciones',
    tono: 3,
  },
  {
    clave: 'visitas',
    etiqueta: 'Visitas a la página',
    detalle: 'Veces que se abrió la página',
    icono: 'asistentes',
    tono: 6,
  },
  {
    clave: 'clicsAcciones',
    etiqueta: 'Clics en botones y contacto',
    detalle: 'Toques en los botones de la página y en su información de contacto',
    icono: 'enlace',
    tono: 4,
  },
  {
    clave: 'reproducciones3s',
    etiqueta: 'Reproducciones de 3 s',
    detalle: 'Veces que un video se vio 3 segundos o más',
    icono: 'metricas',
    tono: 5,
  },
  {
    clave: 'tiempoVideo',
    etiqueta: 'Tiempo de video visto',
    detalle: 'Todo el tiempo que se vieron los videos',
    icono: 'reloj',
    tono: 5,
    unidad: 'tiempo',
  },
  {
    clave: 'seguidoresGanados',
    etiqueta: 'Seguidores ganados',
    detalle: 'Empezaron a seguir la página (estimado de Meta)',
    icono: 'contactos',
    tono: 2,
  },
  {
    clave: 'seguidoresPerdidos',
    etiqueta: 'Seguidores perdidos',
    detalle: 'Dejaron de seguirla (estimado de Meta)',
    icono: 'contactos',
    tono: 5,
    mejorSiBaja: true,
  },
  {
    clave: 'seguidoresNeto',
    etiqueta: 'Neto de seguidores',
    detalle: 'Ganados menos perdidos',
    icono: 'contactos',
    tono: 2,
    unidad: 'neto',
  },
];

/**
 * Lo que dice la tarjeta de espectadores con 14 o 30 días (FR-029, escenario 2): son personas
 * distintas y Meta no da esos periodos; sumar días contaría dos veces a la misma persona.
 */
export const ESPECTADORES_SOLO_7_DIAS =
  'No disponible para este periodo: Meta solo da las personas distintas por día, por semana o por 28 días, y no se suman días. Se ven con 7 días.';

function formatear(v: number, unidad: Definicion['unidad']): string {
  if (unidad === 'tiempo') return tiempoLegible(v);
  if (unidad === 'neto') return conSigno(v);
  return miles(v);
}

function tarjeta(def: Definicion, par: ParIndicador | undefined): TarjetaPagina {
  const base = {
    clave: def.clave,
    etiqueta: def.etiqueta,
    icono: def.icono,
    tono: def.tono,
    mejorSiBaja: !!def.mejorSiBaja,
  };
  const actual = par?.actual;
  if (!esNumero(actual?.valor)) {
    const detalle =
      def.clave === 'espectadores' && actual?.motivo === 'PERIODO'
        ? ESPECTADORES_SOLO_7_DIAS
        : motivoDe(actual);
    return { ...base, valor: SIN_DATO, detalle, variacion: null, noDisponible: true };
  }
  const valor = actual.valor;
  const anterior = par?.anterior?.valor;
  const variacion =
    def.unidad === 'neto' ? variacionAbsoluta(valor, anterior) : variacionRelativa(valor, anterior);
  let detalle = def.detalle;
  if (!esNumero(anterior)) detalle += ' · sin el periodo anterior para comparar';
  else if (def.unidad === 'neto') detalle += ` · periodo anterior: ${conSigno(anterior)}`;
  return {
    ...base,
    tono: def.unidad === 'neto' && valor < 0 ? 5 : def.tono,
    valor: formatear(valor, def.unidad),
    detalle,
    variacion,
    noDisponible: false,
  };
}

/** Los diez indicadores de FR-028, cada uno con su variación frente al periodo anterior. */
export function tarjetasDePagina(r: ResumenPagina): TarjetaPagina[] {
  const indicadores = r.indicadores ?? {};
  return INDICADORES.map((def) => tarjeta(def, indicadores[def.clave]));
}

/** Sin la tarea «Estadísticas» no hay cifras (FR-034). */
export function sinEstadisticas(r: ResumenPagina): boolean {
  return (r.avisos ?? []).includes('SIN_PERMISO_ESTADISTICAS');
}

/** El total de hoy (`followers_count`), sin variación: «23 seguidores hoy», o nulo. */
export function seguidoresHoy(r: ResumenPagina): string | null {
  const n = r.pagina?.seguidores;
  if (!esNumero(n)) return null;
  return `${miles(n)} ${n === 1 ? 'seguidor' : 'seguidores'} hoy`;
}

// ------------------------------------------------------------------ serie de visualizaciones

/** La serie diaria de visualizaciones, con su pico; sin días, el motivo del indicador. */
export function serieDeVisualizaciones(r: ResumenPagina): {
  puntos: PuntoLinea[];
  cifra: string;
  vacio: string;
} {
  const puntos = [...(r.serieVisualizaciones ?? [])]
    .filter((p) => esNumero(p.valor))
    .sort((a, b) => a.fecha.localeCompare(b.fecha));
  const actual = r.indicadores?.visualizaciones?.actual;
  return {
    puntos,
    cifra: puntos.length ? miles(Math.max(...puntos.map((p) => p.valor))) : SIN_DATO,
    vacio: actual?.motivo ? motivoDe(actual) : 'Meta no dio los días de este periodo.',
  };
}

// ------------------------------------------------------------------ serie de seguidores

const S_ANCHO = 640;
const S_ALTO = 240;
const S_IZQ = 48;
const S_DER = 14;
const S_ARRIBA = 14;
const S_ABAJO = 34;

export const DIMENSIONES_SEGUIDORES = {
  ancho: S_ANCHO,
  alto: S_ALTO,
  izq: S_IZQ,
  der: S_DER,
} as const;

export interface ColumnaSeguidores {
  fecha: string;
  x: number;
  ancho: number;
  /** Hacia arriba del eje; nula si no hubo (0) o Meta no lo dio. */
  ganados: { y: number; alto: number } | null;
  /** Hacia abajo del eje. */
  perdidos: { y: number; alto: number } | null;
}

export interface GeometriaSeguidores {
  /** La línea del cero: arriba los ganados, abajo los perdidos. */
  eje: number;
  lineas: { y: number; texto: string }[];
  marcas: { x: number; texto: string; ancla: 'start' | 'middle' | 'end' }[];
  columnas: ColumnaSeguidores[];
}

/**
 * Las columnas de seguidores por día: los ganados hacia arriba y los perdidos hacia abajo de la misma
 * línea del cero, con la misma escala. La posición dice cuál es cuál; el color solo acompaña. Nula si
 * ningún día trae cifras.
 */
export function geometriaSeguidores(dias: readonly DiaSeguidores[]): GeometriaSeguidores | null {
  const n = dias.length;
  const valores = dias.flatMap((d) => [d.ganados, d.perdidos]).filter(esNumero);
  if (!n || !valores.length) return null;
  // Los seguidores son personas: el paso de la rejilla es entero. Con cifras pequeñas, rejilla() daba
  // 0,5 y el eje repetía «1, 1» (0,5 redondeado y 1).
  const base = rejilla(Math.max(...valores), 2);
  const paso = Math.max(1, Math.round(base.paso));
  const tope = Math.max(paso, Math.ceil(base.tope / paso) * paso);
  const mitad = (S_ALTO - S_ARRIBA - S_ABAJO) / 2;
  const eje = S_ARRIBA + mitad;
  const alto = (v: number) => (mitad * v) / tope;
  const hueco = (S_ANCHO - S_IZQ - S_DER) / n;
  const ancho = Math.max(Math.min(hueco * 0.7, 28), 2);
  const centro = (i: number) => S_IZQ + hueco * (i + 0.5);

  const lineas: { y: number; texto: string }[] = [{ y: eje, texto: '0' }];
  for (let v = paso; v <= tope; v += paso) {
    lineas.push({ y: eje - alto(v), texto: miles(v) });
    lineas.push({ y: eje + alto(v), texto: miles(v) });
  }
  const marcas = [...new Set([0, Math.floor((n - 1) / 2), n - 1])].map((i) => ({
    x: centro(i),
    texto: diaMes(dias[i].fecha),
    ancla: (n === 1 ? 'middle' : i === 0 ? 'start' : i === n - 1 ? 'end' : 'middle') as
      'start' | 'middle' | 'end',
  }));
  const columnas = dias.map((d, i) => ({
    fecha: d.fecha,
    x: centro(i) - ancho / 2,
    ancho,
    ganados:
      esNumero(d.ganados) && d.ganados > 0
        ? { y: eje - alto(d.ganados), alto: alto(d.ganados) }
        : null,
    perdidos: esNumero(d.perdidos) && d.perdidos > 0 ? { y: eje, alto: alto(d.perdidos) } : null,
  }));
  return { eje, lineas, marcas, columnas };
}

export interface SerieSeguidores {
  geometria: GeometriaSeguidores | null;
  /** La tabla para el lector de pantalla: un día que Meta no dio es «—», nunca 0. */
  filas: { fecha: string; dia: string; ganados: string; perdidos: string }[];
  /** Para el `aria-label` de la imagen. */
  resumen: string;
  /** Los días sin cifra: no tienen columna y no son un 0 (se dice debajo). */
  diasSinDato: number;
  vacio: string;
}

/** La serie de seguidores ganados y perdidos por día (FR-030). */
export function serieDeSeguidores(r: ResumenPagina): SerieSeguidores {
  const dias = [...(r.serieSeguidores ?? [])].sort((a, b) => a.fecha.localeCompare(b.fecha));
  const geometria = geometriaSeguidores(dias);
  const ganados = r.indicadores?.seguidoresGanados?.actual;
  const perdidos = r.indicadores?.seguidoresPerdidos?.actual;
  const total = (c: Cifra | undefined, signo: '+' | '−') =>
    esNumero(c?.valor) ? `${signo}${miles(c.valor)}` : 'sin dato';
  return {
    geometria,
    filas: dias.map((d) => ({
      fecha: d.fecha,
      dia: diaMes(d.fecha),
      ganados: esNumero(d.ganados) ? miles(d.ganados) : SIN_DATO,
      perdidos: esNumero(d.perdidos) ? miles(d.perdidos) : SIN_DATO,
    })),
    resumen: `Seguidores por día, ${dias.length} días: ${total(ganados, '+')} ganados y ${total(perdidos, '−')} perdidos. Los ganados van hacia arriba de la línea del cero y los perdidos hacia abajo.`,
    diasSinDato: geometria
      ? dias.filter((d) => !esNumero(d.ganados) || !esNumero(d.perdidos)).length
      : 0,
    vacio: ganados?.motivo ? motivoDe(ganados) : 'Meta no dio los días de este periodo.',
  };
}

// ------------------------------------------------------------------ reacciones

/**
 * Las reacciones a las publicaciones del periodo por tipo (FR-031). Con motivo, la nota y ningún
 * donut; sin partes y sin motivo, Meta dijo que no hubo reacciones y el donut dice «Sin reacciones».
 */
export function reaccionesDePagina(r: ResumenPagina): {
  partes: ParteDonut[];
  nota: string | null;
} {
  const d = r.reacciones;
  if (!d || d.motivo) return { partes: [], nota: notaDeDesglose(d, '') };
  const partes = [...(d.partes ?? [])]
    .sort((a, b) => b.valor - a.valor)
    .map((p) => ({ etiqueta: nombreDeReaccion(p.clave), valor: p.valor }));
  return { partes, nota: null };
}

// ------------------------------------------------------------------ público

export interface GrupoPublico {
  clave: string;
  titulo: string;
  filas: FilaBarra[];
  /** Sin partes, el motivo; con una parte que falta, lo que falta. */
  nota: string | null;
}

const SEGUIDORES_U_OTROS = [
  { clave: 'seguidores', etiqueta: 'Seguidores' },
  { clave: 'otros', etiqueta: 'Otras personas' },
];
const ORGANICO_O_ANUNCIOS = [
  { clave: 'organico', etiqueta: 'Orgánicas' },
  { clave: 'anuncios', etiqueta: 'Anuncios' },
];

/**
 * Un desglose del público en sus dos partes, siempre en el mismo orden, con su porcentaje en la
 * etiqueta. Una parte que Meta no dio no sale como 0: no tiene barra, no hay porcentajes y se dice.
 */
function grupoPublico(
  clave: string,
  titulo: string,
  d: Desglose | null | undefined,
  esperadas: readonly { clave: string; etiqueta: string }[],
): GrupoPublico {
  const partes = d?.partes ?? [];
  if (!partes.length)
    return {
      clave,
      titulo,
      filas: [],
      nota: notaDeDesglose(d, 'Meta no registró visualizaciones en el periodo.'),
    };
  const valor = new Map(partes.map((p) => [p.clave.toLowerCase(), p.valor]));
  const faltan = esperadas.filter((e) => !valor.has(e.clave));
  const total = partes.reduce((s, p) => s + p.valor, 0);
  const conPorcentaje = !faltan.length && total > 0;
  const filas = esperadas
    .filter((e) => valor.has(e.clave))
    .map((e, i) => {
      const v = valor.get(e.clave)!;
      // Entero: la etiqueta cabe en su columna y se lee de un vistazo.
      const parte = porcentaje(Math.round((v / total) * 100));
      return {
        etiqueta: conPorcentaje ? `${e.etiqueta} · ${parte}` : e.etiqueta,
        valor: v,
        tono: i + 1,
      };
    });
  const nota = faltan.length
    ? `Meta no dio ${faltan.map((e) => `«${e.etiqueta}»`).join(' ni ')}: no se calcula el reparto.`
    : null;
  return { clave, titulo, filas, nota };
}

/** De dónde vinieron las visualizaciones: seguidores u otras personas, orgánicas o de anuncios. */
export function publicoDePagina(r: ResumenPagina): GrupoPublico[] {
  const p = r.publico ?? {};
  return [
    grupoPublico(
      'seguidores',
      'Seguidores y otras personas',
      p.seguidoresFrenteAOtros,
      SEGUIDORES_U_OTROS,
    ),
    grupoPublico(
      'anuncios',
      'Orgánicas y de anuncios',
      p.organicoFrenteAAnuncios,
      ORGANICO_O_ANUNCIOS,
    ),
  ];
}

// ------------------------------------------------------------------ países

const PAISES_A_LA_VISTA = 10;

/**
 * Los seguidores por país, los 10 primeros (FR-032). Si Meta responde vacío (pasa con menos de 100
 * seguidores), «Meta no da este dato para esta página»: nunca un país inventado.
 */
export function paisesDePagina(r: ResumenPagina): { filas: FilaBarra[]; nota: string | null } {
  const d = r.seguidoresPorPais;
  const partes = [...(d?.partes ?? [])]
    .sort((a, b) => b.valor - a.valor)
    .slice(0, PAISES_A_LA_VISTA);
  if (!partes.length) {
    const vacio = !d || !d.motivo || d.motivo === 'SIN_DATO';
    const texto = d?.motivo
      ? textoNoDisponible(d.motivo, { ...PAGINA, detalle: d.detalle })
      : textoNoDisponible('SIN_DATO', PAGINA);
    return {
      filas: [],
      nota: vacio ? `${texto}. Meta lo da a partir de 100 seguidores.` : texto,
    };
  }
  return {
    filas: partes.map((p) => ({ etiqueta: nombreDePais(p.clave), valor: p.valor, tono: 1 })),
    nota: null,
  };
}

// ------------------------------------------------------------------ textos

/** FR-033: una vez y en una línea, lo que Business Suite enseña y Meta no da por su API. */
export const LO_QUE_META_NO_DA =
  'Business Suite enseña además el alcance, los seguidores por edad, sexo y ciudad, y la comparación con otras páginas o con las publicaciones típicas: Meta no los da por su API, así que aquí no salen.';

/** Sin la tarea «Estadísticas» (FR-034), con lo que hace el dueño, como en Contenido. */
export const SIN_ESTADISTICAS =
  'Meta no da las estadísticas de esta página: la clave la ve, pero no tiene la tarea «Estadísticas» (ANALYZE) en ella. Para verlas, el dueño asigna esa tarea al usuario del sistema en la configuración del negocio de Meta, en «Asignar activos».';
