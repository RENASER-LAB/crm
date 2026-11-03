import type { EtapaContada, MetaCampana, MetaVariante, OpcionDisparador } from './campanas-api';

/*
 * Medición en Meta y en el CRM (specs/025): las reglas de las etapas, iguales a las del CRM y a las del kit del
 * generador (landing-service/contratos/src/embudo.ts, contracts/etapas-meta.json), y los textos de la franja de Meta.
 */

export const MAX_ETAPAS = 7;
/** Meta corta los nombres de eventos personalizados en 50 caracteres. */
export const MAX_NOMBRE_EVENTO = 50;
export const MAX_NOMBRE = 40;
const PREFIJO = /^[A-Za-z0-9_]{1,24}$/;
const PIXEL = /^\d{10,20}$/;

/** «Vio los precios» → `Vio_Los_Precios` (sin tildes). Idéntica a `claveEtapa` del kit. */
export const claveEtapa = (nombre: string): string =>
  nombre
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .replace(/[^A-Za-z0-9]+/g, ' ')
    .trim()
    .split(' ')
    .filter(Boolean)
    .map((p) => p[0]!.toUpperCase() + p.slice(1))
    .join('_');

/** `Etapa_<prefijo>_<Nombre>`; sin prefijo, `Etapa_<Nombre>`. */
export const eventoDeEtapa = (prefijo: string | null | undefined, nombre: string): string =>
  ['Etapa', prefijo, claveEtapa(nombre)].filter(Boolean).join('_');

export function errorDePrefijo(prefijo: string): string {
  return PREFIJO.test(prefijo) ? '' : 'Usa de 1 a 24 letras sin tilde, números o _.';
}

export function errorDePixel(pixel: string): string {
  return PIXEL.test(pixel.trim()) ? '' : 'Escribe el número del Pixel: de 10 a 20 dígitos, sin letras.';
}

/** Una fila del editor de etapas. `antes`: el nombre en Meta que tenía al cargar y si ya tenía datos. */
export interface FilaEtapa {
  id: number;
  nombre: string;
  disparador: string;
  antes?: { evento: string; conDatos: boolean } | null;
}

export interface FilaRevisada extends FilaEtapa {
  evento: string;
  largo: number;
  error: string;
  aviso: string;
}

export const AVISO_NOMBRE_NUEVO = 'Esta etapa ya tiene datos. Con el nombre nuevo, Meta la contará como una etapa nueva; '
  + 'lo anterior queda con el nombre viejo.';

/**
 * Las mismas reglas que el CRM al guardar: un nombre con letras o números, de hasta 50 letras en Meta, sin repetir
 * nombre ni momento, y un momento que la página pueda cumplir. Avisa (sin bloquear) si una etapa con datos cambia de
 * nombre en Meta.
 */
export function revisarEtapas(prefijo: string, filas: readonly FilaEtapa[], opciones: readonly OpcionDisparador[]): FilaRevisada[] {
  const claves = filas.map((f) => claveEtapa(f.nombre));
  const momentos = filas.map((f) => f.disparador);
  return filas.map((f, i) => {
    const clave = claves[i];
    const evento = eventoDeEtapa(prefijo, f.nombre);
    const opcion = opciones.find((o) => o.valor === f.disparador);
    let error = '';
    if (!clave) error = 'Ponle un nombre con letras o números.';
    else if (f.nombre.trim().length > MAX_NOMBRE) error = `Usa hasta ${MAX_NOMBRE} letras.`;
    else if (evento.length > MAX_NOMBRE_EVENTO) error = 'El nombre en Meta pasa de 50 letras: acórtalo o usa un prefijo más corto.';
    else if (claves.indexOf(clave) !== i) error = 'Ya hay una etapa con este nombre.';
    else if (!opcion) error = 'Elige cuándo cuenta esta etapa.';
    else if (!opcion.disponible) error = opcion.motivo || 'Esta página no puede medir ese momento: elige otro.';
    else if (momentos.indexOf(f.disparador) !== i) error = 'Otra etapa ya cuenta en este momento: elige otro.';
    const aviso = !error && f.antes?.conDatos && f.antes.evento !== evento ? AVISO_NOMBRE_NUEVO : '';
    return { ...f, evento, largo: evento.length, error, aviso };
  });
}

/** El primer momento disponible que ninguna etapa usa: lo que propone «+ Agregar etapa». */
export function momentoLibre(filas: readonly FilaEtapa[], opciones: readonly OpcionDisparador[]): string {
  const usados = new Set(filas.map((f) => f.disparador));
  return opciones.find((o) => o.disponible && !usados.has(o.valor))?.valor ?? opciones.find((o) => o.disponible)?.valor ?? 'entro';
}

// ------------------------------------------------------------------ fechas y horas en Lima

const ZONA = 'America/Lima';

/** «13/10». */
export function fechaCorta(iso: string): string {
  return new Date(iso).toLocaleDateString('es-PE', { day: '2-digit', month: '2-digit', timeZone: ZONA });
}

/** «14:30». */
export function horaCorta(iso: string): string {
  return new Date(iso).toLocaleTimeString('es-PE', { hour: '2-digit', minute: '2-digit', hour12: false, timeZone: ZONA });
}

/** «hace un momento», «hace 12 min», «hace 3 h» o «el 13/10». */
export function haceCuanto(iso: string, ahora: Date): string {
  const min = Math.floor((ahora.getTime() - new Date(iso).getTime()) / 60_000);
  if (min < 1) return 'hace un momento';
  if (min < 60) return `hace ${min} min`;
  if (min < 24 * 60) return `hace ${Math.floor(min / 60)} h`;
  return `el ${fechaCorta(iso)}`;
}

// ------------------------------------------------------------------ la franja de Meta

export interface FranjaMeta {
  /** «Meta actualizado hace 12 min», «Meta: sin datos», «Leyendo los datos de Meta…». */
  titulo: string;
  /** «Se lee sola cada 30 minutos · Meta: desde el 13/10 · Pixel de Alto Rendimiento». */
  detalle: string;
  /** Qué pasó y qué hacer, en llano; vacío si todo va bien. */
  motivo: string;
  /** «Actualizar ahora» sirve de algo (sin conexión con Meta, no). */
  sePuedeActualizar: boolean;
}

/** «Pixel de Alto Rendimiento» (o «Pixel 778…» sin nombre), siempre con la palabra Pixel delante. */
export const conPalabraPixel = (nombre: string | null | undefined, id?: string | null): string | null =>
  nombre ? (/^p[ií]xel\b/i.test(nombre) ? nombre : `Pixel ${nombre}`) : id ? `Pixel ${id}` : null;

/** «al Pixel de Alto Rendimiento», «al Pixel 778…» o «a este Pixel». */
const alPixel = (m: Pick<MetaCampana, 'pixelNombre'>, id?: string | null) => {
  const n = conPalabraPixel(m.pixelNombre, id);
  return n ? `al ${n}` : 'a este Pixel';
};

/** Lo que dice la franja de Meta según el estado de lectura de los Pixel de la campaña. */
export function franjaMeta(meta: MetaCampana, ahora: Date, actualizando: boolean): FranjaMeta {
  const cada = `Se lee sola cada ${meta.cadaMinutos || 30} minutos`;
  const desde = meta.desde ? ` · Meta: desde el ${fechaCorta(meta.desde)}` : '';
  const pixel = meta.pixelNombre ? ` · ${meta.pixelNombre}` : meta.pixeles.length === 1 ? ` · Pixel ${meta.pixeles[0].id}` : '';
  const detalle = cada + desde + pixel;
  const proxima = meta.proximaLectura ? `, a las ${horaCorta(meta.proximaLectura)}` : '';
  const conDatos = !!meta.actualizadoEn;
  const tituloConDatos = conDatos ? `Meta actualizado a las ${horaCorta(meta.actualizadoEn!)}` : '';
  if (actualizando) return { titulo: 'Leyendo los datos de Meta…', detalle, motivo: '', sePuedeActualizar: false };
  switch (meta.estado) {
    case 'SIN_PIXEL':
      return {
        titulo: 'Meta: todavía nada que comparar',
        detalle: 'Configura la medición de una landing con su Pixel para ver lo que registró Meta',
        motivo: '',
        sePuedeActualizar: true,
      };
    case 'OK':
      return { titulo: `Meta actualizado ${haceCuanto(meta.actualizadoEn ?? new Date().toISOString(), ahora)}`, detalle, motivo: '', sePuedeActualizar: true };
    case 'SIN_TOKEN':
      return {
        titulo: tituloConDatos || 'Meta: sin datos',
        detalle,
        motivo: 'Falta conectar la cuenta de Meta del CRM. Pide al equipo técnico que agregue la clave de Meta. '
          + 'Mientras tanto, las etapas se siguen midiendo en el CRM.',
        sePuedeActualizar: false,
      };
    case 'SIN_ACCESO':
      return {
        titulo: tituloConDatos || 'Meta: sin datos de este Pixel',
        detalle,
        motivo: `La cuenta de Meta del CRM no tiene acceso ${alPixel(meta, meta.pixeles.find((p) => p.estado === 'SIN_ACCESO')?.id)}. `
          + 'En Meta, asígnalo a «Renaser Lab Backend»: Configuración del negocio › Orígenes de datos › Píxeles.',
        sePuedeActualizar: true,
      };
    case 'NO_RESPONDE':
      return {
        titulo: tituloConDatos || 'Meta: sin datos',
        detalle,
        motivo: conDatos
          ? `Meta no respondió. Se reintenta en la próxima lectura${proxima}. Mientras tanto ves los datos de las ${horaCorta(meta.actualizadoEn!)}.`
          : `Meta no respondió; se reintenta en la próxima lectura${proxima}.`,
        sePuedeActualizar: true,
      };
    default:
      return { titulo: 'Meta: todavía sin leer', detalle, motivo: 'Pulsa «Actualizar ahora» para leer lo que registró Meta.', sePuedeActualizar: true };
  }
}

/** Por qué una landing no se compara con Meta; vacío si se compara. */
export function notaDeLanding(nombre: string, m: MetaVariante | null | undefined): string {
  switch (m?.estado) {
    case 'PRUEBA':
      return `${nombre}: esta landing no envía datos a Meta: se publicó en modo de prueba. Vuelve a publicarla desde el generador con el Pixel real.`;
    case 'ANTES':
      return `${nombre}: esta versión se publicó antes de que el CRM guardara su Pixel. Vuelve a publicarla desde el generador para compararla con Meta.`;
    case 'SIN_MEDICION':
      return `${nombre}: configura su medición para compararla con Meta.`;
    case 'SIN_PIXEL':
      return `${nombre}: no tiene Pixel. Elige uno en su medición para compararla con Meta.`;
    default:
      return '';
  }
}

/** «Meta recibió 87 %» o «Meta no la informó». */
export function loQueRecibioMeta(e: Pick<EtapaContada, 'meta' | 'personas' | 'personasComparables'>): string {
  if (e.meta == null) return 'Meta no la informó';
  // En el total, solo las visitas de las landings que se comparan con Meta (QA F-06); en una landing, las suyas.
  const base = e.personasComparables ?? e.personas;
  return base > 0 ? `Meta recibió ${Math.round((e.meta / base) * 100)} %` : `Meta recibió ${e.meta}`;
}
