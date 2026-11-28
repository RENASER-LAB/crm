import { HttpClient, HttpHeaders, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { textoDeError } from '../../shared/error-http';

/**
 * Agendas y citas (spec 040, C7): `/api/admin/marcas/{id}/agendas`, `/api/admin/agendas/{id}/…` y `/api/admin/citas/{id}/…`.
 * Una agenda es de una marca y escribe por uno de sus números. Todo se calcula en la zona de la agenda y se guarda en UTC.
 */
export type TipoAviso = 'CONFIRMACION' | 'RECORDATORIO_LARGO' | 'RECORDATORIO_CORTO' | 'PREPARACION' | 'REAGENDAR';
export type EstadoCita = 'AGENDADA' | 'ASISTIO' | 'NO_ASISTIO' | 'CANCELADA' | 'REAGENDADA';
export type EstadoAviso = 'PENDIENTE' | 'ENVIADO' | 'OMITIDO' | 'CANCELADO';

/** Los cinco avisos que necesita una agenda (FR-29), en el orden en que se muestran. */
export const TIPOS_AVISO: readonly TipoAviso[] = ['CONFIRMACION', 'RECORDATORIO_LARGO', 'RECORDATORIO_CORTO', 'PREPARACION', 'REAGENDAR'];

export const ETIQUETA_AVISO: Record<TipoAviso, string> = {
  CONFIRMACION: 'Confirmación',
  RECORDATORIO_LARGO: 'Recordatorio largo',
  RECORDATORIO_CORTO: 'Recordatorio corto',
  PREPARACION: 'Preparación',
  REAGENDAR: 'Reagendar',
};

export const ETIQUETA_ESTADO_CITA: Record<EstadoCita, string> = {
  AGENDADA: 'Agendada', ASISTIO: 'Asistió', NO_ASISTIO: 'No asistió', CANCELADA: 'Cancelada', REAGENDADA: 'Reagendada',
};

export const ETIQUETA_ESTADO_AVISO: Record<EstadoAviso, string> = {
  PENDIENTE: 'Pendiente', ENVIADO: 'Enviado', OMITIDO: 'Omitido', CANCELADO: 'Cancelado',
};

export type CobroDeCita = 'SIN_COBRO' | 'PAGAR_ANTES_DE_ELEGIR' | 'RESERVAR_Y_PAGAR';

export const OPCIONES_COBRO: readonly { valor: CobroDeCita; etiqueta: string }[] = [
  { valor: 'SIN_COBRO', etiqueta: 'Sin cobro' },
  { valor: 'PAGAR_ANTES_DE_ELEGIR', etiqueta: 'Pagar antes de elegir horario' },
  { valor: 'RESERVAR_Y_PAGAR', etiqueta: 'Reservar y pagar antes de la cita' },
];

/** Si el servidor tiene credenciales de Google y si el calendario del responsable está conectado. */
export interface EstadoGoogle {
  /** El CRM tiene las credenciales de Google; sin ellas no se puede conectar nadie. */
  configurado: boolean;
  conectado: boolean;
  /** La cuenta de Google conectada, si la dice el CRM. */
  cuenta?: string | null;
}

export const DIAS = ['Lunes', 'Martes', 'Miércoles', 'Jueves', 'Viernes', 'Sábado', 'Domingo'] as const;

export interface Tramo {
  /** 1 = lunes … 7 = domingo. */
  diaSemana: number;
  desde: string;
  hasta: string;
}

export interface Bloqueo {
  id: string;
  desde: string;
  hasta: string;
  motivo: string | null;
}

export interface Agenda {
  id: string;
  marcaId: string;
  eventoId?: string | null;
  nombre: string;
  responsable: string;
  duracionMin: number;
  enlaceVideollamada: string | null;
  cuentaId: string | null;
  zona: string;
  anticipacionHoras: number;
  diasAdelante: number;
  avisoLargoMin: number;
  avisoCortoMin: number;
  textoPreparacion: string | null;
  /** Nulo = justo después de confirmar. */
  preparacionMinAntes: number | null;
  frases: string[];
  /** El nombre de la plantilla de Meta de cada aviso. */
  plantillas: Partial<Record<TipoAviso, string | null>>;
  /** El texto libre de la confirmación y de reagendar. */
  textos: Partial<Record<'CONFIRMACION' | 'REAGENDAR', string | null>>;
  /** Cómo se cobra la cita; ausente = sin cobro. */
  cobro?: CobroDeCita;
  /** Cuánto cuesta la cita, en soles; solo con cobro. */
  precio?: number | null;
  activa: boolean;
  archivadaEn?: string | null;
  tramos?: Tramo[];
  bloqueos?: Bloqueo[];
}

/** Lo que se guarda de una agenda (sin id, estado ni horarios). */
export type AgendaEntrada = Omit<Agenda, 'id' | 'marcaId' | 'activa' | 'archivadaEn' | 'tramos' | 'bloqueos'>;

/** Lo editable de una agenda, para armar el formulario (copia los objetos que el formulario cambia). */
export function aEntrada(a: Agenda): AgendaEntrada {
  const { id, marcaId, activa, archivadaEn, tramos, bloqueos, ...entrada } = a;
  void [id, marcaId, activa, archivadaEn, tramos, bloqueos];
  return { ...entrada, frases: [...entrada.frases], plantillas: { ...entrada.plantillas }, textos: { ...entrada.textos } };
}

export interface PlantillaDeAgenda {
  tipo: TipoAviso;
  nombre: string | null;
  /** `APROBADA`, `PENDIENTE`, `RECHAZADA`… o `NO_EXISTE` si no está en el número de la agenda. */
  estado: string;
  textoSugerido?: string | null;
}

export interface AvisoDeCita {
  tipo: TipoAviso;
  estado: EstadoAviso;
  enviarEn: string;
  motivo?: string | null;
}

export interface Cita {
  id: string;
  agendaId: string;
  /** Enmascarado. */
  telefono: string;
  nombre: string | null;
  inicio: string;
  fin: string;
  estado: EstadoCita;
  origen: 'BOT' | 'PANEL';
  /** La agenda tiene cobro y una persona del equipo coordina el pago; no bloquea la cita. */
  pagoPendiente?: boolean;
  avisos: AvisoDeCita[];
}

export interface Horario {
  /** UTC. Se muestra en la zona de la agenda. */
  inicio: string;
}

export interface PaginaHorarios {
  items: Horario[];
  total: number;
}

export interface CitaNueva {
  telefono: string;
  nombre: string;
  inicio: string;
}

export const AGENDA_NUEVA_POR_DEFECTO = {
  zona: 'America/Lima', anticipacionHoras: 0, diasAdelante: 14, avisoLargoMin: 1440, avisoCortoMin: 60,
} as const;

/** Por qué una agenda todavía no se puede activar; nulo si ya se puede (FR-29). */
export function motivoSinActivar(a: Pick<Agenda, 'cuentaId'>, plantillas: readonly PlantillaDeAgenda[]): string | null {
  if (!a.cuentaId) return 'Falta elegir el número por el que escribe.';
  if (!plantillas.length) return null;
  const faltan = plantillas.filter((p) => p.estado !== 'APROBADA').map((p) => ETIQUETA_AVISO[p.tipo].toLowerCase());
  return faltan.length ? `Falta la plantilla aprobada de: ${faltan.join(', ')}.` : null;
}

/** El CRM pide instantes (`2026-11-03T05:00:00.000Z`), no días: el día `2026-11-03` va como su primer o su último instante en la zona del navegador. */
export function instanteDelDia(dia: string, finDelDia: boolean): string {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(dia)) return dia;
  return new Date(`${dia}T${finDelDia ? '23:59:59.999' : '00:00:00'}`).toISOString();
}

/** Aviso cuando el navegador está en otra zona que la agenda; nulo si coinciden. */
export function avisoDeZona(zona: string, navegador: string = Intl.DateTimeFormat().resolvedOptions().timeZone): string | null {
  return zona === navegador ? null : `Los horarios se calculan en ${zona}; tu navegador está en ${navegador}.`;
}

/** «lun, 3 nov, 15:30» en la zona de la agenda. */
export function formatoEnZona(iso: string, zona: string): string {
  try {
    return new Intl.DateTimeFormat('es-PE', { timeZone: zona, weekday: 'short', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit', hour12: false }).format(new Date(iso));
  } catch {
    return new Intl.DateTimeFormat('es-PE', { weekday: 'short', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit', hour12: false }).format(new Date(iso));
  }
}

/** El día (`2026-11-03`) de un instante en la zona de la agenda, para agrupar las citas. */
export function diaEnZona(iso: string, zona: string): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone: zona, year: 'numeric', month: '2-digit', day: '2-digit' }).format(new Date(iso));
}

const POR_CODIGO: Record<string, string> = {
  horario_ocupado: 'Ese horario ya lo tomaron. Elige otro.',
  ya_tiene_cita: 'Esa persona ya tiene una cita en esta agenda: reagéndala en vez de crear otra.',
  horario_invalido: 'Ese horario ya no existe en la agenda. Elige otro.',
  agenda_incompleta: 'Falta una plantilla aprobada: revisa la sección Plantillas de la agenda.',
  marca_archivada: 'La marca está archivada: restáurala para cambiar sus agendas.',
};
export const errorDeAgenda = (e: unknown): string => textoDeError(e, POR_CODIGO);

const BASE = '/api/admin';

@Injectable({ providedIn: 'root' })
export class AgendasApi {
  private readonly http = inject(HttpClient);

  deMarca(marcaId: string): Promise<Agenda[]> {
    return firstValueFrom(this.http.get<Agenda[]>(`${BASE}/marcas/${marcaId}/agendas`));
  }

  crear(marcaId: string, a: AgendaEntrada): Promise<Agenda> {
    return firstValueFrom(this.http.post<Agenda>(`${BASE}/marcas/${marcaId}/agendas`, a));
  }

  detalle(id: string): Promise<Agenda> {
    return firstValueFrom(this.http.get<Agenda>(`${BASE}/agendas/${id}`));
  }

  guardar(id: string, a: AgendaEntrada): Promise<Agenda> {
    return firstValueFrom(this.http.put<Agenda>(`${BASE}/agendas/${id}`, a));
  }

  activar(id: string): Promise<Agenda> {
    return firstValueFrom(this.http.post<Agenda>(`${BASE}/agendas/${id}/activar`, {}));
  }

  archivar(id: string): Promise<Agenda> {
    return firstValueFrom(this.http.post<Agenda>(`${BASE}/agendas/${id}/archivar`, {}));
  }

  plantillas(id: string): Promise<PlantillaDeAgenda[]> {
    return firstValueFrom(this.http.get<PlantillaDeAgenda[]>(`${BASE}/agendas/${id}/plantillas`));
  }

  guardarHorarios(id: string, tramos: Tramo[]): Promise<Agenda> {
    return firstValueFrom(this.http.put<Agenda>(`${BASE}/agendas/${id}/horarios`, { tramos }));
  }

  agregarBloqueo(id: string, b: { desde: string; hasta: string; motivo: string | null }): Promise<Bloqueo> {
    return firstValueFrom(this.http.post<Bloqueo>(`${BASE}/agendas/${id}/bloqueos`, b));
  }

  googleEstado(id: string): Promise<EstadoGoogle> {
    return firstValueFrom(this.http.get<EstadoGoogle>(`${BASE}/agendas/${id}/google`));
  }

  /** Empieza el OAuth: el CRM devuelve la dirección de Google a la que hay que ir. */
  googleConectar(id: string): Promise<{ url: string }> {
    return firstValueFrom(this.http.post<{ url: string }>(`${BASE}/agendas/${id}/google`, {}));
  }

  googleDesconectar(id: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(`${BASE}/agendas/${id}/google`));
  }

  quitarBloqueo(id: string, bloqueoId: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(`${BASE}/agendas/${id}/bloqueos/${bloqueoId}`));
  }

  disponibilidad(id: string, desde?: string, hasta?: string, pagina = 0): Promise<PaginaHorarios> {
    let p = new HttpParams();
    if (desde) p = p.set('desde', desde);
    if (hasta) p = p.set('hasta', hasta);
    if (pagina > 0) p = p.set('pagina', String(pagina));
    return firstValueFrom(this.http.get<PaginaHorarios>(`${BASE}/agendas/${id}/disponibilidad`, { params: p }));
  }

  citas(id: string, desde?: string, hasta?: string, estado?: EstadoCita): Promise<Cita[]> {
    let p = new HttpParams();
    if (desde) p = p.set('desde', instanteDelDia(desde, false));
    if (hasta) p = p.set('hasta', instanteDelDia(hasta, true));
    if (estado) p = p.set('estado', estado);
    return firstValueFrom(this.http.get<Cita[]>(`${BASE}/agendas/${id}/citas`, { params: p }));
  }

  /** Agenda desde el panel; la `Idempotency-Key` hace que repetir no cree otra cita. */
  agendar(id: string, c: CitaNueva, clave: string): Promise<Cita> {
    return firstValueFrom(this.http.post<Cita>(`${BASE}/agendas/${id}/citas`, c, { headers: new HttpHeaders({ 'Idempotency-Key': clave }) }));
  }

  reagendar(citaId: string, inicio: string): Promise<Cita> {
    return firstValueFrom(this.http.post<Cita>(`${BASE}/citas/${citaId}/reagendar`, { inicio }));
  }

  cancelar(citaId: string, avisar: boolean): Promise<Cita> {
    return firstValueFrom(this.http.post<Cita>(`${BASE}/citas/${citaId}/cancelar`, { avisar }));
  }

  asistencia(citaId: string, asistio: boolean): Promise<Cita> {
    return firstValueFrom(this.http.post<Cita>(`${BASE}/citas/${citaId}/asistencia`, { asistio }));
  }
}
