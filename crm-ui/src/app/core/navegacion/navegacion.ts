import type { NombreIcono } from '../../shared/icono';

/**
 * El mapa de la consola, agrupado como lo hacen los CRM de agencias (GoHighLevel y parecidos):
 * lo de todos los días arriba, luego contactos, eventos, automatización y reportes, y los
 * ajustes al final. Las URLs son las de siempre: solo cambia cómo se agrupan en la barra.
 *
 * Es data pura para que la barra lateral, la barra del celular y la hoja «Más» salgan del
 * mismo sitio y no se desincronicen.
 */

export interface ItemNav {
  ruta: string;
  etiqueta: string;
  icono: NombreIcono;
  /** Muestra el globo de conversaciones que esperan a una persona. */
  aviso?: 'atencion';
  /** Se marca distinto: sale de la consola al modo puerta. */
  puerta?: boolean;
}

export interface SeccionNav {
  id: string;
  /** `null`: el grupo principal, sin título. */
  titulo: string | null;
  items: ItemNav[];
}

export const SECCIONES: readonly SeccionNav[] = [
  {
    id: 'principal',
    titulo: null,
    items: [
      { ruta: '/inicio', etiqueta: 'Inicio', icono: 'inicio' },
      { ruta: '/conversaciones', etiqueta: 'Conversaciones', icono: 'conversaciones', aviso: 'atencion' },
    ],
  },
  {
    id: 'contactos',
    titulo: 'Contactos',
    items: [
      { ruta: '/contactos', etiqueta: 'Contactos', icono: 'contactos' },
      { ruta: '/asistentes', etiqueta: 'Asistentes', icono: 'asistentes' },
      { ruta: '/interesados', etiqueta: 'Interesados', icono: 'interesados' },
    ],
  },
  {
    // El pipeline de oportunidades por evento. Aquí entrarán pagos cuando existan.
    id: 'ventas',
    titulo: 'Ventas',
    items: [{ ruta: '/oportunidades', etiqueta: 'Oportunidades', icono: 'oportunidades' }],
  },
  {
    id: 'eventos',
    titulo: 'Eventos',
    items: [
      { ruta: '/eventos', etiqueta: 'Eventos', icono: 'eventos' },
      { ruta: '/escaner', etiqueta: 'Escáner', icono: 'escaner', puerta: true },
    ],
  },
  {
    // Aquí entrarán los «Flujos» cuando existan.
    id: 'automatizacion',
    titulo: 'Automatización',
    items: [
      { ruta: '/bot', etiqueta: 'Bot', icono: 'bot' },
      { ruta: '/plantillas', etiqueta: 'Plantillas', icono: 'plantillas' },
    ],
  },
  {
    id: 'reportes',
    titulo: 'Reportes',
    items: [
      { ruta: '/kpis', etiqueta: 'KPIs', icono: 'kpis' },
      { ruta: '/metricas', etiqueta: 'Métricas', icono: 'metricas' },
    ],
  },
];

/** Va aparte, pegado al pie de la barra lateral. */
export const AJUSTES: ItemNav = { ruta: '/ajustes', etiqueta: 'Ajustes', icono: 'ajustes' };

/** Las pestañas fijas del celular. Lo demás va en «Más». */
export const RUTAS_TABBAR: readonly string[] = ['/inicio', '/conversaciones', '/eventos', '/escaner'];

export const TODOS: readonly ItemNav[] = [...SECCIONES.flatMap((s) => s.items), AJUSTES];

/** `/eventos/12/tablero?x=1#y` → `/eventos/12/tablero`. */
export function rutaDe(url: string): string {
  const sinExtra = url.split(/[?#]/)[0] || '/';
  return sinExtra.length > 1 ? sinExtra.replace(/\/+$/, '') : sinExtra;
}

/** La ruta del item o cualquiera debajo: `/eventos/nuevo` activa «Eventos». */
export function esActiva(url: string, ruta: string): boolean {
  const r = rutaDe(url);
  return r === ruta || r.startsWith(ruta + '/');
}

export function itemActivo(url: string): ItemNav | null {
  return TODOS.find((i) => esActiva(url, i.ruta)) ?? null;
}

export function seccionActiva(url: string): SeccionNav | null {
  return SECCIONES.find((s) => s.items.some((i) => esActiva(url, i.ruta))) ?? null;
}

export function itemsTabbar(): ItemNav[] {
  return RUTAS_TABBAR.map((r) => TODOS.find((i) => i.ruta === r)!);
}

/** «Más» se marca cuando la pantalla abierta no tiene pestaña propia en el celular. */
export function masActivo(url: string): boolean {
  const item = itemActivo(url);
  return item !== null && !RUTAS_TABBAR.includes(item.ruta);
}

/** Migas para la barra superior: «Contactos · Asistentes», o solo «Inicio». */
export function migasDe(url: string): string[] {
  const item = itemActivo(url);
  if (!item) return [];
  const seccion = seccionActiva(url);
  return seccion?.titulo && seccion.titulo !== item.etiqueta ? [seccion.titulo, item.etiqueta] : [item.etiqueta];
}
