/**
 * Los filtros de `/conversaciones`, puros: de la URL al filtro, del filtro a la URL y a la API.
 *
 * Viven en la URL para que un enlace como `/conversaciones?vista=pendientes&evento=<id>` abra la
 * bandeja ya filtrada: se puede guardar en favoritos o pasar por WhatsApp a quien está de turno.
 *
 * Las «vistas» son los chips de arriba (el estado de atención y los sin leer); lo demás (evento,
 * quién escribió último, ventana, temperatura, etiqueta) va aparte y se combina con cualquier vista.
 */

export type Temperatura = 'FRIO' | 'TIBIO' | 'CALIENTE';
export type Ultimo = 'PERSONA' | 'BOT' | 'EQUIPO';
export type Ventana = 'ABIERTA' | 'CERRADA';
export type IdVista = 'todas' | 'pendientes' | 'responder' | 'equipo' | 'sin-leer';

export interface FiltroConversaciones {
  vista: IdVista;
  q: string;
  evento: string | null;
  ultimo: Ultimo | null;
  ventana: Ventana | null;
  temperatura: Temperatura | null;
  etiqueta: string | null;
}

export interface Vista {
  id: IdVista;
  etiqueta: string;
  /** Qué manda a la API. */
  params: Record<string, string>;
  /** La clave de `conteos` que dice cuántas hay. */
  conteo: string;
}

export const VISTAS: readonly Vista[] = [
  { id: 'todas', etiqueta: 'Todas', params: {}, conteo: 'todas' },
  { id: 'pendientes', etiqueta: 'Por atender', params: { atencion: 'CUALQUIERA' }, conteo: 'atencion.CUALQUIERA' },
  { id: 'responder', etiqueta: 'Responder', params: { atencion: 'RESPONDER' }, conteo: 'atencion.RESPONDER' },
  { id: 'equipo', etiqueta: 'Pasado al equipo', params: { atencion: 'PASADO_AL_EQUIPO' }, conteo: 'atencion.PASADO_AL_EQUIPO' },
  { id: 'sin-leer', etiqueta: 'Sin leer', params: { sinLeer: 'true' }, conteo: 'sinLeer' },
];

export const ULTIMOS: readonly { valor: Ultimo; etiqueta: string }[] = [
  { valor: 'PERSONA', etiqueta: 'La persona' },
  { valor: 'BOT', etiqueta: 'El bot' },
  { valor: 'EQUIPO', etiqueta: 'El equipo' },
];

export const VENTANAS: readonly { valor: Ventana; etiqueta: string }[] = [
  { valor: 'ABIERTA', etiqueta: 'Abierta (se le puede escribir)' },
  { valor: 'CERRADA', etiqueta: 'Cerrada (solo plantilla)' },
];

export const TEMPERATURAS_CONV: readonly { valor: Temperatura; etiqueta: string }[] = [
  { valor: 'CALIENTE', etiqueta: 'Caliente' },
  { valor: 'TIBIO', etiqueta: 'Tibio' },
  { valor: 'FRIO', etiqueta: 'Frío' },
];

export const FILTRO_VACIO: FiltroConversaciones = {
  vista: 'todas',
  q: '',
  evento: null,
  ultimo: null,
  ventana: null,
  temperatura: null,
  etiqueta: null,
};

type Lector = { get(nombre: string): string | null };

function de<T extends string>(valor: string | null, validos: readonly T[]): T | null {
  const v = valor?.trim().toUpperCase() ?? '';
  return (validos as readonly string[]).includes(v) ? (v as T) : null;
}

/**
 * La URL de la consola → el filtro. Lo que no se entiende se ignora (un enlace viejo o mal copiado
 * abre la bandeja entera, no una pantalla de error). `?pendientes=true`, el filtro de antes, sigue
 * valiendo como la vista «Por atender».
 */
export function filtroDesdeQuery(params: Lector): FiltroConversaciones {
  const vistaPedida = params.get('vista');
  let vista: IdVista = VISTAS.some((v) => v.id === vistaPedida) ? (vistaPedida as IdVista) : 'todas';
  if (vista === 'todas' && params.get('pendientes') === 'true') vista = 'pendientes';
  const etiqueta = params.get('etiqueta')?.trim() || null;
  return {
    vista,
    q: params.get('q') ?? '',
    evento: params.get('evento')?.trim() || null,
    ultimo: de(params.get('ultimo'), ['PERSONA', 'BOT', 'EQUIPO'] as const),
    ventana: de(params.get('ventana'), ['ABIERTA', 'CERRADA'] as const),
    temperatura: de(params.get('temperatura'), ['FRIO', 'TIBIO', 'CALIENTE'] as const),
    etiqueta,
  };
}

/**
 * El filtro → los parámetros de la URL de la consola. Solo lo que no es el valor por defecto, para
 * que los enlaces queden cortos. `id` (la conversación abierta) lo añade quien llama.
 */
export function queryDesdeFiltro(f: FiltroConversaciones): Record<string, string> {
  const q: Record<string, string> = {};
  if (f.vista !== 'todas') q['vista'] = f.vista;
  if (f.q.trim()) q['q'] = f.q.trim();
  if (f.evento) q['evento'] = f.evento;
  if (f.ultimo) q['ultimo'] = f.ultimo;
  if (f.ventana) q['ventana'] = f.ventana;
  if (f.temperatura) q['temperatura'] = f.temperatura;
  if (f.etiqueta) q['etiqueta'] = f.etiqueta;
  return q;
}

/** El filtro → la llamada a la API (`/api/conversaciones?...`). */
export function urlConversaciones(f: FiltroConversaciones): string {
  const params = new URLSearchParams();
  if (f.q.trim()) params.set('q', f.q.trim());
  const vista = VISTAS.find((v) => v.id === f.vista) ?? VISTAS[0];
  for (const [k, v] of Object.entries(vista.params)) params.set(k, v);
  if (f.evento) params.set('eventoId', f.evento);
  if (f.ultimo) params.set('ultimo', f.ultimo);
  if (f.ventana) params.set('ventana', f.ventana);
  if (f.temperatura) params.set('temperatura', f.temperatura);
  if (f.etiqueta) params.set('etiqueta', f.etiqueta);
  const query = params.toString();
  return `/api/conversaciones${query ? `?${query}` : ''}`;
}

/** Cuántos filtros de «Más filtros» hay puestos: el número que va en el botón. */
export function filtrosExtra(f: FiltroConversaciones): number {
  return [f.evento, f.ultimo, f.ventana, f.temperatura, f.etiqueta].filter((v) => v !== null).length;
}

/** El conteo de una clave, o `null` si el backend no lo mandó (un backend viejo no manda conteos). */
export function conteo(conteos: Record<string, number> | undefined, clave: string): number | null {
  const n = conteos?.[clave];
  return typeof n === 'number' ? n : null;
}

/** Qué decir en la lista vacía, según lo que se está mirando. */
export function textoVacio(f: FiltroConversaciones): string {
  if (filtrosExtra(f) > 0 || f.q.trim()) return 'Ninguna conversación coincide con estos filtros.';
  switch (f.vista) {
    case 'pendientes':
    case 'responder':
      return 'Nadie espera respuesta ahora mismo.';
    case 'equipo':
      return 'No hay nada pasado al equipo pendiente.';
    case 'sin-leer':
      return 'No hay mensajes sin leer.';
    default:
      return 'No hay conversaciones todavía.';
  }
}

export function etiquetaUltimo(u: Ultimo | null | undefined): string | null {
  switch (u) {
    case 'PERSONA':
      return 'Escribió la persona';
    case 'BOT':
      return 'Respondió el bot';
    case 'EQUIPO':
      return 'Respondió el equipo';
    default:
      return null;
  }
}
