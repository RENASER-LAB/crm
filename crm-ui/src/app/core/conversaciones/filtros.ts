import type { ConsultaBandeja } from './bandeja-api';

type Lector = { get(nombre: string): string | null };

/**
 * Los filtros de `/conversaciones`, puros: de la URL al filtro, del filtro a la URL y a la API.
 *
 * La pantalla tiene dos pestañas (spec 011): **«Bandeja»**, la del bot nuevo, y **«Historial»**, el
 * chat del bot antiguo, de solo lectura. Cada una tiene sus filtros; los dos viven en la URL para que
 * un enlace como `/conversaciones?vista=tomadas` o `/conversaciones?pestana=historial&evento=<id>`
 * abra la pantalla ya filtrada: se puede guardar en favoritos o pasar a quien está de turno.
 *
 * En «Historial» las «vistas» son los chips de arriba (el estado de atención y los sin leer); lo
 * demás (evento, quién escribió último, ventana, temperatura, etiqueta) va aparte y se combina con
 * cualquier vista.
 */

// ================================================================== pestañas

export type IdPestana = 'bandeja' | 'historial';

/** Parámetros que solo entiende «Historial»: si un enlace viejo los trae, se abre esa pestaña. */
const SOLO_HISTORIAL = ['evento', 'ultimo', 'ventana', 'temperatura', 'etiqueta'] as const;
const VISTAS_SOLO_HISTORIAL = ['responder', 'equipo', 'sin-leer'];

/**
 * Qué pestaña abre la URL. `?pestana=` manda; sin ella, un enlace con filtros del chat viejo abre
 * «Historial» y todo lo demás abre «Bandeja», que es donde se trabaja.
 */
export function pestanaDesdeQuery(params: Lector): IdPestana {
  const pedida = params.get('pestana');
  if (pedida === 'historial' || pedida === 'bandeja') return pedida;
  if (SOLO_HISTORIAL.some((k) => params.get(k)?.trim())) return 'historial';
  if (VISTAS_SOLO_HISTORIAL.includes(params.get('vista') ?? '')) return 'historial';
  return 'bandeja';
}

// ================================================================== Bandeja (bot nuevo)

export type IdVistaBandeja = 'esperan' | 'tomadas' | 'bot' | 'resueltas' | 'postulantes' | 'todas';

export interface VistaBandeja {
  id: IdVistaBandeja;
  etiqueta: string;
  /** Qué se pide al bot (por el CRM). */
  consulta: ConsultaBandeja;
  /** Qué se dice si no hay ninguna. */
  vacio: string;
}

/** Los chips de la Bandeja, en llano. La primera es la de siempre: las que esperan a alguien. */
export const VISTAS_BANDEJA: readonly VistaBandeja[] = [
  { id: 'esperan', etiqueta: 'Esperan a una persona', consulta: { pending: true }, vacio: 'Nadie espera a una persona ahora mismo.' },
  { id: 'tomadas', etiqueta: 'Tomadas', consulta: { state: 'TOMADA' }, vacio: 'Nadie del equipo tiene una conversación tomada.' },
  { id: 'bot', etiqueta: 'Las atiende el bot', consulta: { state: 'AUTOMATICA' }, vacio: 'El bot no está atendiendo ninguna conversación.' },
  { id: 'resueltas', etiqueta: 'Resueltas', consulta: { state: 'CERRADA' }, vacio: 'Todavía no hay conversaciones resueltas.' },
  { id: 'postulantes', etiqueta: 'Postulantes', consulta: { postulantes: 'solo' }, vacio: 'No hay conversaciones de postulantes.' },
  { id: 'todas', etiqueta: 'Todas', consulta: {}, vacio: 'Todavía no hay conversaciones con el bot nuevo.' },
];

export const VISTA_BANDEJA_INICIAL: IdVistaBandeja = 'esperan';

export interface FiltroBandeja {
  vista: IdVistaBandeja;
  /** Lo escrito en el buscador. El bot solo busca por teléfono. */
  q: string;
}

export const FILTRO_BANDEJA_VACIO: FiltroBandeja = { vista: VISTA_BANDEJA_INICIAL, q: '' };

/** Solo los dígitos de lo escrito: «+51 999-888» → «51999888», que es como guarda el bot el teléfono. */
export function soloDigitos(q: string): string {
  return q.replace(/\D/g, '');
}

/**
 * La URL → el filtro de la Bandeja. Lo que no se entiende se ignora. `?vista=pendientes` y
 * `?pendientes=true`, los enlaces de antes a «Por atender», abren «Esperan a una persona».
 */
export function filtroBandejaDesdeQuery(params: Lector): FiltroBandeja {
  const pedida = params.get('vista');
  const vista = VISTAS_BANDEJA.some((v) => v.id === pedida) ? (pedida as IdVistaBandeja) : VISTA_BANDEJA_INICIAL;
  return { vista, q: params.get('q') ?? '' };
}

/** El filtro de la Bandeja → la URL de la consola, solo lo que no es por defecto. */
export function queryDesdeFiltroBandeja(f: FiltroBandeja): Record<string, string> {
  const q: Record<string, string> = {};
  if (f.vista !== VISTA_BANDEJA_INICIAL) q['vista'] = f.vista;
  if (f.q.trim()) q['q'] = f.q.trim();
  return q;
}

/**
 * El filtro → lo que se pide al bot. Al buscar un teléfono se busca en TODAS (salvo en
 * «Postulantes», que sigue entre postulantes): quien busca a alguien no sabe en qué estado está.
 * Lo mismo vale para «Cargar más»: la página siguiente se pide con esta misma consulta.
 */
export function consultaBandeja(f: FiltroBandeja): ConsultaBandeja {
  const digitos = soloDigitos(f.q);
  if (digitos) return f.vista === 'postulantes' ? { postulantes: 'solo', search: digitos } : { search: digitos };
  return (VISTAS_BANDEJA.find((v) => v.id === f.vista) ?? VISTAS_BANDEJA[0]).consulta;
}

/** Qué decir con la lista vacía de la Bandeja. */
export function textoVacioBandeja(f: FiltroBandeja): string {
  if (f.q.trim() && !soloDigitos(f.q)) return 'En la bandeja se busca por teléfono: escribe solo los números.';
  if (soloDigitos(f.q)) return 'Ninguna conversación con ese teléfono.';
  return (VISTAS_BANDEJA.find((v) => v.id === f.vista) ?? VISTAS_BANDEJA[0]).vacio;
}

/** Lo que el dueño eligió en «Red» y «Cuenta»: `red` en minúsculas (`instagram`…), `usuario` sin @. */
export interface AlcanceRed {
  red: string;
  usuario: string | null;
}

const NOMBRE_RED: Record<string, string> = {
  whatsapp: 'WhatsApp',
  instagram: 'Instagram',
  facebook: 'Facebook',
  messenger: 'Facebook',
  tiktok: 'TikTok',
};

/** De qué se está hablando: «@escuela_renaser», «Instagram» o nada si se ven todas las redes. */
export function nombreDelAlcance(a: AlcanceRed): string | null {
  if (a.usuario) return `@${a.usuario}`;
  return a.red ? (NOMBRE_RED[a.red] ?? a.red) : null;
}

/**
 * Qué decir con la lista vacía cuando hay una red o cuenta elegida, y por qué: la vista (el estado) o la persona
 * que busca un teléfono pueden esconder lo que el dueño espera. Nulo si no hay red ni cuenta elegidas.
 */
export function textoVacioDeAlcance(f: FiltroBandeja, a: AlcanceRed): string | null {
  const nombre = nombreDelAlcance(a);
  if (!nombre) return null;
  if (soloDigitos(f.q)) return `Ninguna conversación de ${nombre} con ese teléfono.`;
  if (f.vista === 'todas') return `Todavía no hay conversaciones de ${nombre}.`;
  return `No hay conversaciones de ${nombre} en esta vista. Prueba con «Todas».`;
}

/** Cuántas conversaciones hay en esta vista y cuántas en «Todas», según el servidor. */
export interface TotalesBandeja {
  vista: number;
  todas: number;
}

/**
 * Aviso de que el filtro de estado esconde conversaciones que el dueño quizá espera ver (p. ej. las de Instagram
 * que atiende el bot, mientras la vista es «Esperan a una persona»). Nulo si no esconde nada.
 */
export function avisoDeEscondidas(f: FiltroBandeja, a: AlcanceRed, t: TotalesBandeja | null): string | null {
  if (!t || f.vista === 'todas' || f.vista === 'postulantes' || soloDigitos(f.q) || t.todas <= t.vista) return null;
  const nombre = nombreDelAlcance(a);
  const de = nombre ? ` de ${nombre}` : '';
  const hay = t.todas === 1 ? 'hay 1' : `hay ${t.todas}`;
  const faltan = t.todas - t.vista;
  const esconde = faltan === 1 ? 'no muestra 1 conversación' : `no muestra ${faltan} conversaciones`;
  return `Esta vista ${esconde}${de}: ${hay} en «Todas».`;
}

// ================================================================== Historial (chat del bot antiguo)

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
