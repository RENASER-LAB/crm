import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

/**
 * Gestión de eventos desde la consola: `/api/admin/eventos`.
 *
 * Hasta ahora un evento nacía a mano en la base y su configuración vivía en un `.md` del vault.
 * Dos fuentes que se desincronizaban —un evento sin nota no programaba ningún WhatsApp— y horas
 * cargadas por SQL que salían corridas. Desde aquí el evento se crea y se edita en un solo sitio.
 *
 * Todas las horas viajan como `"HH:mm"` y las fechas como `"YYYY-MM-DD"`: hora de pared del
 * evento, sin zona. Nunca se pasan por `new Date()`.
 */

export type EstadoAsistente =
  | 'REGISTRADO'
  | 'CONFIRMADO'
  | 'ASISTIO'
  | 'RESPONDIO'
  | 'CANCELADO'
  | 'NO_SHOW'
  | 'BAJA';

export type TipoInfo = 'UBICACION' | 'HORARIO';

/** De dónde sale la configuración de mensajes que se está viendo. */
export type OrigenMensajeria = 'CRM' | 'VAULT' | 'DEFECTO';

export interface EventoAdminResumen {
  id: string;
  slug: string;
  nombre: string;
  sede: string | null;
  publicado: boolean;
  primerDia: string | null;
  ultimoDia: string | null;
  dias: number;
  registrados: number;
  confirmados: number;
  /** Archivado (spec 030): no se ofrece ni admite inscripciones; solo se ve con el filtro «Archivados». */
  archivado?: boolean;
  /** La marca organizadora (spec 029, fase 2). */
  marcaId?: string;
  marcaNombre?: string | null;
}

export interface Lugar {
  sede: string | null;
  direccion: string | null;
  mapsUrl: string | null;
  lat: number | null;
  lng: number | null;
}

/**
 * El lugar propio de un día (lo pone su campaña). Vacío = vale el lugar por defecto del evento.
 * Opcional porque los eventos de antes no lo traen.
 */
export interface LugarDeDia {
  sede?: string | null;
  direccion?: string | null;
  mapsUrl?: string | null;
  lat?: number | null;
  lng?: number | null;
}

export interface DiaDetalle extends LugarDeDia {
  id: string;
  fecha: string;
  inicio: string;
  fin: string;
  inscritos: number;
}

export interface DiaGuardar extends LugarDeDia {
  fecha: string;
  inicio: string;
  fin: string;
}

export interface Mensajeria {
  recordatoriosMin: number[];
  qrMin: number;
  encuestaPostMin: number;
  topeMensajesDia: number;
  cierreRegistroMin: number;
  /** Recordatorios, ubicación y encuesta también para quien tiene entrada y no confirmó (V44). */
  recordarSinConfirmar?: boolean;
}

export interface MensajeriaDetalle extends Mensajeria {
  origen: OrigenMensajeria;
}

export interface InfoBot {
  tipo: TipoInfo;
  texto: string;
}

export interface Plantillas {
  confirmacion: string;
  recordatorio: string;
  ubicacion: string;
  qr: string;
  encuesta: string;
}

export interface EventoDetalle {
  id: string;
  slug: string;
  nombre: string;
  descripcion: string | null;
  publicado: boolean;
  /** Archivado (spec 030): no se edita hasta restaurarlo. Ausente en un CRM sin la spec. */
  archivado?: boolean;
  marcaId?: string;
  marcaNombre?: string | null;
  lugar: Lugar;
  dias: DiaDetalle[];
  mensajeria: MensajeriaDetalle;
  info: InfoBot[];
  plantillas: Plantillas;
  /** Ruta relativa, p. ej. `/pase?evento=slug`. */
  enlaceRegistro: string;
  /** Atiende su enlace de WhatsApp (la persona se inscribe en el chat). Apagado por defecto. */
  inscripcionWhatsapp: boolean;
  /** Quién dirige (V37). `null` en los eventos antiguos: se pide al crear una campaña nueva. */
  quienDirige?: string | null;
  /** Su rol. `null` = se muestra «Facilitador». */
  quienDirigeRol?: string | null;
  /** Los números de WhatsApp que lo atienden, en orden (spec 025). Ausente en un CRM sin la spec. */
  numeros?: NumeroDeEvento[];
}

/** Un número que atiende un evento (`EventoDetalle.numeros`). */
export interface NumeroDeEvento {
  cuentaId: string;
  nombre: string | null;
  numeroVisible: string | null;
}

/** El rol que se muestra cuando no se dijo otro. */
export const ROL_POR_DEFECTO = 'Facilitador';

/** Cuerpo de `PUT`: lo editable de un evento que ya existe. */
export interface EventoActualizar {
  nombre: string;
  descripcion: string | null;
  publicado: boolean;
  lugar: Lugar;
  mensajeria: Mensajeria;
  info: InfoBot[];
  inscripcionWhatsapp: boolean;
  /**
   * Opcional: la plantilla de cada paso. Solo se manda si cambió; el backend responde 422 si una
   * no está APROBADA o no tiene las variables que ese paso rellena.
   */
  plantillas?: Plantillas;
  /** Ausente: como estaba. */
  quienDirige?: string | null;
  /** Ausente: como estaba; `null` = «Facilitador». */
  quienDirigeRol?: string | null;
  /**
   * Los `cuentaId` de los números que lo atienden, en orden. Ausente: sin cambios; vacío: el CRM lo rechaza
   * (`evento_sin_numeros`).
   */
  numeros?: string[];
}

/**
 * Cuerpo de `POST`: al crear van también el slug y los días. Un evento es «solo un nombre»: los
 * días (con su horario y su sede) los crea cada campaña, así que `dias` suele ir vacío.
 */
export interface EventoCrear extends EventoActualizar {
  slug: string;
  dias: DiaGuardar[];
}

export interface UltimoMensaje {
  texto: string | null;
  direccion: 'ENTRANTE' | 'SALIENTE';
  estado: string | null;
  cuando: string;
}

export interface PersonaTablero {
  id: string;
  nombre: string;
  telefono: string;
  ultimoMensaje: UltimoMensaje | null;
  proximoEnvio: { etiqueta: string; cuando: string } | null;
}

export interface ColumnaTablero {
  estado: EstadoAsistente;
  etiqueta: string;
  personas: PersonaTablero[];
}

export interface PasoSecuencia {
  plantilla: string;
  etiqueta: string;
  offsetMin: number;
  pendientes: number;
  enviados: number;
  fallidos: number;
  suprimidos: number;
  cancelados: number;
}

export interface Tablero {
  columnas: ColumnaTablero[];
  secuencia: PasoSecuencia[];
}

const BASE = '/api/admin/eventos';

@Injectable({ providedIn: 'root' })
export class GestionEventos {
  private readonly http = inject(HttpClient);

  /** Los eventos activos; con `archivados`, solo los archivados (spec 030). */
  listar(archivados = false, marcaId?: string | null): Promise<EventoAdminResumen[]> {
    const q = new URLSearchParams();
    if (archivados) q.set('archivados', 'true');
    if (marcaId) q.set('marcaId', marcaId);
    const texto = q.toString();
    return firstValueFrom(this.http.get<EventoAdminResumen[]>(texto ? `${BASE}?${texto}` : BASE));
  }

  /** Los números de WhatsApp que se proponen al crear un evento de esa marca; vacío = el principal. */
  numerosPropuestos(marcaId: string): Promise<{ cuentaId: string; nombre: string; numeroVisible: string }[]> {
    return firstValueFrom(this.http.get<{ cuentaId: string; nombre: string; numeroVisible: string }[]>(`${BASE}/numeros-propuestos?marcaId=${marcaId}`));
  }

  /** Siempre se puede y se deshace con `restaurar`: no pierde ningún dato. */
  archivar(id: string): Promise<EventoDetalle> {
    return firstValueFrom(this.http.post<EventoDetalle>(`${BASE}/${id}/archivar`, {}));
  }

  restaurar(id: string): Promise<EventoDetalle> {
    return firstValueFrom(this.http.post<EventoDetalle>(`${BASE}/${id}/restaurar`, {}));
  }

  /** Definitivo, solo si está limpio; si no, 409 `evento_con_datos` (ver `eventoConDatos`). */
  eliminar(id: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(`${BASE}/${id}`));
  }

  detalle(id: string): Promise<EventoDetalle> {
    return firstValueFrom(this.http.get<EventoDetalle>(`${BASE}/${id}`));
  }

  crear(evento: EventoCrear): Promise<EventoDetalle> {
    return firstValueFrom(this.http.post<EventoDetalle>(BASE, evento));
  }

  actualizar(id: string, evento: EventoActualizar): Promise<EventoDetalle> {
    return firstValueFrom(this.http.put<EventoDetalle>(`${BASE}/${id}`, evento));
  }

  agregarDia(id: string, dia: DiaGuardar): Promise<EventoDetalle> {
    return firstValueFrom(this.http.post<EventoDetalle>(`${BASE}/${id}/dias`, dia));
  }

  editarDia(id: string, diaId: string, dia: DiaGuardar): Promise<EventoDetalle> {
    return firstValueFrom(this.http.put<EventoDetalle>(`${BASE}/${id}/dias/${diaId}`, dia));
  }

  quitarDia(id: string, diaId: string): Promise<EventoDetalle> {
    return firstValueFrom(this.http.delete<EventoDetalle>(`${BASE}/${id}/dias/${diaId}`));
  }

  tablero(id: string): Promise<Tablero> {
    return firstValueFrom(this.http.get<Tablero>(`${BASE}/${id}/tablero`));
  }
}

// ------------------------------------------------------------------ utilidades puras

/**
 * «Sistema de Alto Rendimiento · Sáb 26» → `sistema-de-alto-rendimiento-sab-26`.
 *
 * Sin tildes ni eñes: el slug viaja en URLs, en la landing y en los nombres de nota del vault.
 */
export function slugDesde(nombre: string): string {
  return nombre
    .normalize('NFD')
    .replace(/\p{M}/gu, '')
    .toLowerCase()
    .replace(/ñ/g, 'n')
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 60)
    .replace(/-+$/g, '');
}

/** El backend exige esta forma: minúsculas, números y guiones, entre 3 y 60. */
export function slugValido(slug: string): boolean {
  return /^[a-z0-9]+(?:-[a-z0-9]+)*$/.test(slug) && slug.length >= 3 && slug.length <= 60;
}

/** 1440 → «24 h», 90 → «1 h 30 min», 30 → «30 min», 0 → «0 min». Siempre en positivo. */
export function duracionLegible(minutos: number): string {
  const m = Math.abs(Math.round(minutos));
  const h = Math.floor(m / 60);
  const resto = m % 60;
  if (h === 0) return `${resto} min`;
  return resto === 0 ? `${h} h` : `${h} h ${resto} min`;
}

/**
 * El `detail` del ProblemDetail que devuelve el backend, o un texto claro si no hay.
 * Nunca se enseña el volcado técnico del error.
 */
export function errorLegible(e: unknown, respaldo = 'Algo salió mal. Inténtalo de nuevo.'): string {
  if (e instanceof HttpErrorResponse) {
    const detalle = (e.error as { detail?: unknown } | null)?.detail;
    if (typeof detalle === 'string' && detalle.trim()) return detalle;
    if (e.status === 0) return 'No hay conexión con el servidor.';
    // 502/503/504: la app se está reiniciando (cada despliegue lo hace durante ~20 s). Nada se
    // perdió: basta volver a intentarlo, y decirlo evita que alguien crea que el dato es malo.
    if (e.status === 502 || e.status === 503 || e.status === 504) {
      return 'El CRM se está actualizando. Tus cambios siguen aquí: vuelve a pulsar Guardar en un minuto.';
    }
    if (e.status === 404) return 'No encontramos ese evento.';
    if (e.status === 409) return 'Ese cambio choca con datos que ya existen.';
    if (e.status) return `${respaldo} (error ${e.status})`;
  }
  return respaldo;
}

/**
 * El 409 `evento_con_datos` de eliminar un evento con personas o pagos: su motivo en llano y los conteos.
 * `null` si el error es otro.
 */
export function eventoConDatos(e: unknown): { mensaje: string; detalle: Record<string, number> } | null {
  if (!(e instanceof HttpErrorResponse) || e.status !== 409) return null;
  const cuerpo = e.error as { code?: unknown; message?: unknown; detalle?: unknown } | null;
  if (cuerpo?.code !== 'evento_con_datos' || typeof cuerpo.message !== 'string') return null;
  return { mensaje: cuerpo.message, detalle: (cuerpo.detalle ?? {}) as Record<string, number> };
}

/** Los valores que aplica el backend cuando un evento no dice nada. */
export const MENSAJERIA_POR_DEFECTO: Mensajeria = {
  recordatoriosMin: [1440, 120],
  qrMin: 1440,
  encuestaPostMin: 120,
  topeMensajesDia: 8,
  cierreRegistroMin: -180,
  // Lo que hace el backend con un evento nuevo (GestionEventos.crear).
  recordarSinConfirmar: true,
};
