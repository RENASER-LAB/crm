import type { NombreIcono } from '../../shared/icono';

/**
 * El mapa de la consola en el orden del trabajo de una campaña (specs/004, FR-003): lo de todos
 * los días arriba; luego el evento con sus piezas, las personas, la puerta y los resultados; los
 * módulos que el CRM todavía no tiene, como «Próximamente»; y los ajustes al pie. Las URLs son
 * las de siempre: solo cambia cómo se agrupan en la barra.
 *
 * Es data pura para que la barra lateral, la barra del celular y la hoja «Más» salgan del
 * mismo sitio y no se desincronicen.
 */

export interface ItemNav {
  ruta: string;
  etiqueta: string;
  icono: NombreIcono;
  /** Muestra el globo de conversaciones que esperan a una persona. */
  aviso?: 'atencion' | 'pagos' | 'coach';
  /** Se marca distinto: sale de la consola al modo puerta. */
  puerta?: boolean;
  /** Otras rutas que también dejan marcado este item (las de siempre de los eventos viven bajo «Marcas»). */
  alternas?: readonly string[];
  /** Solo se ve si el servidor tiene encendido ese módulo (spec 050): apagado, la entrada no aparece. */
  interruptor?: 'analisis-contenido';
}

export interface SeccionNav {
  id: string;
  /** `null`: el grupo principal, sin título. */
  titulo: string | null;
  items: ItemNav[];
}

/** Un módulo de la referencia que el CRM no tiene: se ve, pero no navega ni muestra números (FR-004). */
export interface ItemProximo {
  etiqueta: string;
  icono: NombreIcono;
}

export const SECCIONES: readonly SeccionNav[] = [
  {
    id: 'principal',
    titulo: null,
    items: [
      { ruta: '/inicio', etiqueta: 'Inicio', icono: 'inicio' },
      { ruta: '/conversaciones', etiqueta: 'Conversaciones', icono: 'conversaciones', aviso: 'atencion' },
      // Capturas de pago que una persona valida con un botón (spec 042).
      { ruta: '/pagos', etiqueta: 'Pagos por validar', icono: 'pagos', aviso: 'pagos' },
    ],
  },
  {
    // Marca → Evento → Campaña (specs/029, fase 2): se entra por la marca y dentro de cada evento viven sus campañas,
    // landings y flyer. Las URLs de /eventos siguen funcionando (enlaces ya repartidos) y marcan «Marcas».
    id: 'campana',
    titulo: 'Campaña',
    items: [
      { ruta: '/marcas', etiqueta: 'Marcas', icono: 'eventos', alternas: ['/eventos', '/variantes', '/campanas'] },
      { ruta: '/cuentas-meta', etiqueta: 'Cuentas de Meta', icono: 'enlace' },
      { ruta: '/landings', etiqueta: 'Landings', icono: 'landings' },
      { ruta: '/plantillas', etiqueta: 'Plantillas', icono: 'plantillas' },
      // Una plantilla aprobada a las personas de una lista que aceptaron recibirla (spec 046).
      { ruta: '/difusiones', etiqueta: 'Difusiones', icono: 'conversaciones' },
      // Los modelos de fábrica con que se empieza una campaña (spec 039).
      { ruta: '/playbooks', etiqueta: 'Playbooks', icono: 'plantillas' },
    ],
  },
  {
    id: 'personas',
    titulo: 'Personas',
    items: [
      { ruta: '/contactos', etiqueta: 'Contactos', icono: 'contactos' },
      { ruta: '/interesados', etiqueta: 'Interesados', icono: 'interesados' },
      // Quién no terminó, con puntaje y un mensaje propuesto por la IA para aprobar (specs/031).
      { ruta: '/seguimiento', etiqueta: 'Seguimiento', icono: 'interesados' },
      { ruta: '/asistentes', etiqueta: 'Asistentes', icono: 'asistentes' },
      { ruta: '/oportunidades', etiqueta: 'Oportunidades', icono: 'oportunidades' },
      // Lo que cuentan quienes pasaron por los eventos, con su permiso (spec 044).
      { ruta: '/testimonios', etiqueta: 'Testimonios', icono: 'contactos' },
    ],
  },
  {
    id: 'puerta',
    titulo: 'Puerta',
    items: [{ ruta: '/escaner', etiqueta: 'Escáner', icono: 'escaner', puerta: true }],
  },
  {
    id: 'resultados',
    titulo: 'Resultados',
    items: [
      { ruta: '/kpis', etiqueta: 'KPIs', icono: 'kpis' },
      // Por campaña y por anuncio: leads, ventas y costo por venta (specs/043).
      { ruta: '/tablero', etiqueta: 'Tablero', icono: 'metricas' },
      // Pruebas A/B de los pasos de texto, con su ganadora (specs/043).
      { ruta: '/experimentos', etiqueta: 'Pruebas A/B', icono: 'chispas' },
      // El informe del lunes con tres cambios para aprobar; la insignia cuenta los nuevos (specs/043).
      { ruta: '/coach', etiqueta: 'Informe semanal', icono: 'chispas', aviso: 'coach' },
      // Reporte semanal de un evento redactado por IA con las cifras del CRM (specs/028).
      { ruta: '/reportes-ia', etiqueta: 'Reportes con IA', icono: 'chispas' },
      // Propuestas para atraer más gente, por marca, con el dato que las respalda (specs/032).
      { ruta: '/propuestas-ia', etiqueta: 'Propuestas con IA', icono: 'chispas' },
      { ruta: '/metricas', etiqueta: 'Métricas', icono: 'metricas' },
      // Instagram del equipo (specs/006): salió de «Próximamente» al traer el Command Center al CRM.
      { ruta: '/redes', etiqueta: 'Redes sociales', icono: 'redes' },
      // Video contra flyer en cada cuenta, con las mejores y peores publicaciones (spec 050). Solo con el módulo encendido.
      { ruta: '/analisis-contenido', etiqueta: 'Análisis de contenido', icono: 'metricas', interruptor: 'analisis-contenido' },
    ],
  },
];

/** Qué módulos con interruptor están encendidos en el servidor. */
export interface Interruptores {
  analisisContenido: boolean;
}

/** Las secciones sin las entradas de los módulos apagados. Las URLs siguen existiendo: solo se esconde la entrada. */
export function seccionesVisibles(i: Interruptores): readonly SeccionNav[] {
  const visible = (item: ItemNav) => item.interruptor !== 'analisis-contenido' || i.analisisContenido;
  return SECCIONES.map((s) => ({ ...s, items: s.items.filter(visible) }));
}

/**
 * Va después de los grupos y antes de Ajustes. No tiene rutas: nada aquí abre una pantalla.
 * «Base de conocimiento» salió de aquí con la spec 011: lo que el bot sabe en general se edita en
 * Ajustes, y lo de cada evento, en el evento.
 */
export const PROXIMAMENTE: readonly ItemProximo[] = [
  { etiqueta: 'Llamadas', icono: 'llamadas' },
  { etiqueta: 'Tickets', icono: 'tickets' },
  { etiqueta: 'Gestión de equipo', icono: 'equipo' },
];

/** Va aparte, pegado al pie de la barra lateral. */
export const AJUSTES: ItemNav = { ruta: '/ajustes', etiqueta: 'Ajustes', icono: 'ajustes' };

/** Las pestañas fijas del celular. Lo demás va en «Más». */
export const RUTAS_TABBAR: readonly string[] = ['/inicio', '/conversaciones', '/marcas', '/escaner'];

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

/** La ruta del item, o alguna de sus alternas, o cualquiera debajo. */
export function esItemActivo(url: string, i: ItemNav): boolean {
  return esActiva(url, i.ruta) || (i.alternas ?? []).some((r) => esActiva(url, r));
}

export function itemActivo(url: string): ItemNav | null {
  return TODOS.find((i) => esItemActivo(url, i)) ?? null;
}

export function seccionActiva(url: string): SeccionNav | null {
  return SECCIONES.find((s) => s.items.some((i) => esItemActivo(url, i))) ?? null;
}

export function itemsTabbar(): ItemNav[] {
  return RUTAS_TABBAR.map((r) => TODOS.find((i) => i.ruta === r)!);
}

/** «Más» se marca cuando la pantalla abierta no tiene pestaña propia en el celular. */
export function masActivo(url: string): boolean {
  const item = itemActivo(url);
  return item !== null && !RUTAS_TABBAR.includes(item.ruta);
}

/** Migas para la barra superior: «Personas · Asistentes», o solo «Inicio». */
export function migasDe(url: string): string[] {
  const item = itemActivo(url);
  if (!item) return [];
  const seccion = seccionActiva(url);
  return seccion?.titulo && seccion.titulo !== item.etiqueta ? [seccion.titulo, item.etiqueta] : [item.etiqueta];
}
