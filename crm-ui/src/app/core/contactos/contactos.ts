import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import type { CalificacionLead } from '../agente/agente-modelos';

/**
 * Contactos, su ficha 360 y el pipeline de oportunidades: `/api/admin/contactos` y
 * `/api/admin/oportunidades`.
 *
 * Una persona es un teléfono. Su id (`/contactos/:id`) es un UUID que el servidor calcula del
 * teléfono: estable y sin el número a la vista. La ficha acepta también el id de un asistente, de un
 * interesado o de una conversación, así que cualquier lista enlaza con lo que ya tiene.
 */

export type Etapa = 'NUEVO' | 'INTERESADO' | 'INSCRITO' | 'CONFIRMADO' | 'ASISTIO' | 'CITA' | 'CLIENTE' | 'PERDIDO';
/** Las dos etapas que una persona marca a mano (R1); el resto se calcula. */
export type EtapaManual = 'CITA' | 'CLIENTE';
export type TemperaturaContacto = 'FRIO' | 'TIBIO' | 'CALIENTE';
export type MotivoPerdida = 'BAJA' | 'CANCELADO' | 'NO_SHOW' | 'A_MANO';

/** En el orden del embudo. */
export const ETAPAS: readonly { valor: Etapa; etiqueta: string }[] = [
  { valor: 'NUEVO', etiqueta: 'Nuevo' },
  { valor: 'INTERESADO', etiqueta: 'Interesado' },
  { valor: 'INSCRITO', etiqueta: 'Inscrito' },
  { valor: 'CONFIRMADO', etiqueta: 'Confirmado' },
  { valor: 'ASISTIO', etiqueta: 'Asistió' },
  { valor: 'CITA', etiqueta: 'Cita' },
  { valor: 'CLIENTE', etiqueta: 'Cliente' },
  { valor: 'PERDIDO', etiqueta: 'Perdido' },
];

export interface EventoEtapa {
  eventoId: string;
  evento: string | null;
  etapa: Etapa;
  motivo: MotivoPerdida | null;
}

export interface ContactoResumen {
  id: string;
  /** Enmascarado. */
  telefono: string;
  nombre: string | null;
  etapa: Etapa | null;
  temperatura: TemperaturaContacto | null;
  eventos: EventoEtapa[];
  etiquetas: string[];
  ultimaActividad: string | null;
  conversacionId: string | null;
  baja: boolean;
}

export interface PaginaContactos {
  items: ContactoResumen[];
  total: number;
  /** Por etapa (y `todas`), con los demás filtros puestos. */
  conteos: Record<string, number>;
}

export interface FiltroContactos {
  q: string;
  eventoId: string | null;
  etapa: Etapa | null;
  campanaId: string | null;
  etiqueta: string | null;
  temperatura: TemperaturaContacto | null;
  page: number;
}

export interface Ticket {
  id: string;
  dia: string | null;
  estado: 'VIGENTE' | 'USADO' | 'INVALIDADO' | 'VENCIDO';
  emitidoEn: string;
  escaneadoEn: string | null;
}

export interface Inscripcion {
  asistenteId: string;
  eventoId: string;
  evento: string | null;
  estado: string;
  etapa: Etapa | null;
  motivo: MotivoPerdida | null;
  manual: boolean;
  inscritoEn: string;
  dias: string[];
  tickets: Ticket[];
}

export interface Interes {
  eventoId: string | null;
  evento: string | null;
  temperatura: TemperaturaContacto;
  origen: string;
  etapa: Etapa | null;
  motivo: MotivoPerdida | null;
  manual: boolean;
  primerContacto: string;
  ultimoContacto: string;
  convertidoEn: string | null;
}

export interface Nota {
  id: string;
  texto: string;
  autor: string;
  creadoEn: string;
}

export interface HitoLinea {
  tipo:
    | 'INSCRIPCION'
    | 'INTERES'
    | 'MENSAJE_ENTRANTE'
    | 'MENSAJE_SALIENTE'
    | 'ESCANEO'
    | 'CAMBIO_ESTADO'
    | 'NOTA'
    | 'BAJA';
  cuando: string;
  titulo: string;
  detalle: string | null;
}

/**
 * De qué campaña, variante y versión llegó la persona (y con qué UTM). Una fila por campaña y
 * variante; `primera` marca la que trajo el registro. Opcional: el CRM la manda desde campañas.
 */
export interface AtribucionContacto {
  evento?: string | null;
  campanaId: string;
  campana: string | null;
  varianteId: string | null;
  variante: string | null;
  version: number | null;
  canal: 'LANDING' | 'WHATSAPP' | string;
  utm: Record<string, string | null>;
  primera: boolean;
  desdeArchivada: boolean;
  creadoEn: string;
}

/** Una ficha de red (Instagram, Facebook) vinculada a este teléfono con el código de un solo uso (spec 014). */
export interface ContactoRedFicha {
  id: string;
  red: 'INSTAGRAM' | 'FACEBOOK' | 'TIKTOK' | string;
  usuario?: string | null;
  cuenta?: string | null;
  campana?: string | null;
  publicacionExterna?: string | null;
  vinculadoEn?: string | null;
  /** Si esta ficha se unió a otra del mismo teléfono (se puede deshacer); sin valor, es la principal. */
  unidaA?: string | null;
  unidaEn?: string | null;
}

export interface ContactoFicha {
  id: string;
  /** Completo: la ficha es para llamar o escribir. */
  telefono: string;
  telefonoEnmascarado: string;
  nombre: string | null;
  nombres: string[];
  email: string | null;
  canalOrigen: string | null;
  baja: boolean;
  bajaDesde: string | null;
  consentimientos: {
    evento: string | null;
    aceptado: boolean;
    textoVersion: string;
    canalOrigen: string;
    otorgadoEn: string;
    revocadoEn: string | null;
  }[];
  inscripciones: Inscripcion[];
  interes: Interes[];
  conversacion: { id: string; ventanaAbierta: boolean; ultimoEntranteEn: string | null; ultimaActividad: string | null } | null;
  ultimosMensajes: { id: string; direccion: string; texto: string | null; estado: string | null; creadoEn: string }[];
  etiquetas: string[];
  notas: Nota[];
  linea: HitoLinea[];
  /** Pagó una entrada de pago (orden PAGADA): el CRM lo calcula; la persona sigue en «Confirmado» (spec 042, A-01). */
  vip?: boolean;
  /** Origen por campaña (campaña, variante, versión, UTM y canal). */
  atribuciones?: AtribucionContacto[];
  /** De qué redes vino, vinculado por el código de WhatsApp; vacío si nunca llegó por una red. */
  contactosRed?: ContactoRedFicha[];
  /** Lo que el agente con IA calificó de la persona, por marca (spec 041); vacío o ausente si nunca calificó. */
  calificaciones?: CalificacionLead[];
}

export interface EtiquetaUso {
  etiqueta: string;
  personas: number;
}

export interface Tarjeta {
  contactoId: string;
  nombre: string | null;
  telefono: string;
  temperatura: TemperaturaContacto | null;
  estadoAsistente: string | null;
  motivo: MotivoPerdida | null;
  motivoTexto: string | null;
  /** La puso alguien del equipo (Perdido, Cita o Cliente): en la columna Cita/Cliente, es la marca a mano. */
  manual: boolean;
  desde: string | null;
  conversacionId: string | null;
  etiquetas: string[];
}

export interface ColumnaPipeline {
  etapa: Etapa;
  etiqueta: string;
  total: number;
  tarjetas: Tarjeta[];
}

export interface TableroOportunidades {
  eventoId: string;
  evento: string;
  total: number;
  columnas: ColumnaPipeline[];
}

// ------------------------------------------------------------------ utilidades puras

export function etiquetaEtapa(e: Etapa | null | undefined): string {
  return ETAPAS.find((x) => x.valor === e)?.etiqueta ?? 'Sin evento';
}

export function etiquetaMotivo(m: MotivoPerdida | null | undefined): string | null {
  switch (m) {
    case 'BAJA':
      return 'Pidió la baja';
    case 'CANCELADO':
      return 'Canceló';
    case 'NO_SHOW':
      return 'No vino';
    case 'A_MANO':
      return 'Marcado a mano';
    default:
      return null;
  }
}

/** Qué se puede hacer a mano con una tarjeta: darla por perdida, o volver si la perdió alguien del equipo. */
export function accionManual(t: Pick<Tarjeta, 'manual' | 'motivo'>): 'perder' | 'volver' | null {
  if (t.manual) return 'volver';
  // Una baja, una cancelación o un no-show los decidió la persona o el sistema: no se deshacen desde aquí.
  if (t.motivo) return null;
  return 'perder';
}

export function paramsContactos(f: FiltroContactos): Record<string, string> {
  const p: Record<string, string> = {};
  if (f.q.trim()) p['q'] = f.q.trim();
  if (f.eventoId) p['eventoId'] = f.eventoId;
  if (f.etapa) p['etapa'] = f.etapa;
  if (f.campanaId) p['campanaId'] = f.campanaId;
  if (f.etiqueta) p['etiqueta'] = f.etiqueta;
  if (f.temperatura) p['temperatura'] = f.temperatura;
  if (f.page > 0) p['page'] = String(f.page);
  return p;
}

/** Lo que va en la URL de `/contactos` para que un filtro se pueda compartir. */
export function filtroContactosDesdeQuery(params: { get(nombre: string): string | null }): FiltroContactos {
  const etapa = params.get('etapa')?.toUpperCase() ?? '';
  const temperatura = params.get('temperatura')?.toUpperCase() ?? '';
  return {
    q: params.get('q') ?? '',
    eventoId: params.get('evento') || null,
    etapa: ETAPAS.some((e) => e.valor === etapa) ? (etapa as Etapa) : null,
    campanaId: params.get('campana') || null,
    etiqueta: params.get('etiqueta')?.trim().toLowerCase() || null,
    temperatura: ['FRIO', 'TIBIO', 'CALIENTE'].includes(temperatura) ? (temperatura as TemperaturaContacto) : null,
    page: 0,
  };
}

export function queryContactos(f: FiltroContactos): Record<string, string> {
  const q: Record<string, string> = {};
  if (f.q.trim()) q['q'] = f.q.trim();
  if (f.eventoId) q['evento'] = f.eventoId;
  if (f.etapa) q['etapa'] = f.etapa;
  if (f.campanaId) q['campana'] = f.campanaId;
  if (f.etiqueta) q['etiqueta'] = f.etiqueta;
  if (f.temperatura) q['temperatura'] = f.temperatura;
  return q;
}

/** « Pregunta  por BECA » → «pregunta por beca»: la misma forma en que la guarda el servidor. */
export function limpiarEtiqueta(texto: string): string {
  return texto.trim().replace(/\s+/g, ' ').toLowerCase();
}

// ------------------------------------------------------------------ API

const BASE = '/api/admin/contactos';
const RUTA_OPORTUNIDADES = '/api/admin/oportunidades';

@Injectable({ providedIn: 'root' })
export class ContactosApi {
  private readonly http = inject(HttpClient);

  listar(f: FiltroContactos): Promise<PaginaContactos> {
    return firstValueFrom(this.http.get<PaginaContactos>(BASE, { params: paramsContactos(f) }));
  }

  ficha(clave: string): Promise<ContactoFicha> {
    return firstValueFrom(this.http.get<ContactoFicha>(`${BASE}/${clave}`));
  }

  etiquetasEnUso(): Promise<EtiquetaUso[]> {
    return firstValueFrom(this.http.get<EtiquetaUso[]>(`${BASE}/etiquetas`));
  }

  etiquetar(clave: string, etiqueta: string): Promise<{ etiquetas: string[] }> {
    return firstValueFrom(this.http.post<{ etiquetas: string[] }>(`${BASE}/${clave}/etiquetas`, { etiqueta }));
  }

  desetiquetar(clave: string, etiqueta: string): Promise<{ etiquetas: string[] }> {
    return firstValueFrom(
      this.http.delete<{ etiquetas: string[] }>(`${BASE}/${clave}/etiquetas/${encodeURIComponent(etiqueta)}`),
    );
  }

  anotar(clave: string, texto: string, autor: string | null): Promise<Nota> {
    return firstValueFrom(this.http.post<Nota>(`${BASE}/${clave}/notas`, { texto, autor }));
  }

  borrarNota(clave: string, notaId: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(`${BASE}/${clave}/notas/${notaId}`));
  }

  /** Filtros del pipeline: `etapa` y `campanaId` son query params del listado (R1). */
  tablero(eventoId: string, filtro: { etapa?: Etapa | null; campanaId?: string | null } = {}): Promise<TableroOportunidades> {
    const params: Record<string, string> = { eventoId };
    if (filtro.etapa) params['etapa'] = filtro.etapa;
    if (filtro.campanaId) params['campanaId'] = filtro.campanaId;
    return firstValueFrom(this.http.get<TableroOportunidades>(RUTA_OPORTUNIDADES, { params }));
  }

  /**
   * Marca «Cita» o «Cliente» a mano: `PUT /api/admin/oportunidades/{clave}/eventos/{eventoId}/etapa` con
   * `{"etapa":"CITA"|"CLIENTE","nota"?}` (204). `{clave}` es el `contactoId` de la tarjeta.
   */
  marcarEtapa(contactoId: string, eventoId: string, etapa: EtapaManual, nota?: string | null): Promise<void> {
    const cuerpo: { etapa: EtapaManual; nota?: string } = { etapa };
    if (nota) cuerpo.nota = nota;
    return firstValueFrom(
      this.http.put<void>(`${RUTA_OPORTUNIDADES}/${contactoId}/eventos/${eventoId}/etapa`, cuerpo),
    );
  }

  /** «Calculada»: `DELETE .../etapa` quita la marca a mano (Cita, Cliente o Perdido) y manda la etapa calculada (204). */
  volverEtapa(contactoId: string, eventoId: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(`${RUTA_OPORTUNIDADES}/${contactoId}/eventos/${eventoId}/etapa`));
  }

  marcarPerdida(contactoId: string, eventoId: string, motivo: string | null, autor: string | null): Promise<void> {
    return firstValueFrom(
      this.http.put<void>(`${RUTA_OPORTUNIDADES}/${contactoId}/eventos/${eventoId}/perdido`, { motivo, autor }),
    );
  }

  volver(contactoId: string, eventoId: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(`${RUTA_OPORTUNIDADES}/${contactoId}/eventos/${eventoId}/perdido`));
  }
}
