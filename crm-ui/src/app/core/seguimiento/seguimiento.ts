import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

/**
 * Calificación y seguimiento de interesados (specs/031): `/api/admin/seguimiento`.
 *
 * Cada caso es una persona que mostró interés en un evento y no terminó: el CRM le calcula un puntaje, la IA propone etiquetas
 * con la frase que las respalda y un borrador, y una persona del equipo lo toma, lo revisa y lo aprueba o lo descarta.
 * Nada se envía sin esa aprobación.
 */

export type AccesoSeguimiento = 'PAGO' | 'GRATIS';
export type EtapaSeguimiento = 'DATOS' | 'DIA';
export type EstadoCaso = 'SIN_ANALISIS' | 'BORRADOR' | 'ENVIADO' | 'DESCARTADO' | 'BLOQUEADO';

export interface SenalDelPuntaje {
  senal: string;
  etiqueta: string;
  puntos: number;
  maximo: number;
}

export interface PuntajeDelCaso {
  base: number;
  ajuste: number;
  total: number;
  motivoAjuste?: string | null;
  calculadoEn: string;
  desglose: SenalDelPuntaje[];
}

export interface EtiquetaDelCaso {
  codigo: string;
  texto: string;
  frase: string;
}

export interface BorradorDelCaso {
  texto: string;
  modalidad: 'TEXTO' | 'PLANTILLA';
  plantilla?: string | null;
}

export interface ValidacionDelCaso {
  resultado: 'AUTOMATICO' | 'REVISION' | 'BLOQUEADO';
  regla: string;
  descripcion: string;
  detalle?: string | null;
}

export interface CasoSeguimiento {
  id: string;
  nombre: string;
  telefono: string;
  marca: { id: string; nombre: string };
  evento: { id: string; nombre: string };
  acceso: AccesoSeguimiento;
  etapa: EtapaSeguimiento;
  ofrecidoEn?: string | null;
  ultimaActividad: string;
  puntaje: PuntajeDelCaso;
  etiquetas: EtiquetaDelCaso[];
  estado: EstadoCaso;
  borrador?: BorradorDelCaso | null;
  verificarPago: boolean;
  validacion?: ValidacionDelCaso | null;
  motivoBloqueo?: string | null;
  ultimoEnvio?: { resultado: string; motivo?: string | null; en: string } | null;
  tomadoPor?: string | null;
  tomadoEn?: string | null;
  analizadoEn?: string | null;
  analisisEnCola: boolean;
  comentarios: { autor: string; texto: string; creadoEn: string }[];
}

export interface ListaSeguimiento {
  items: CasoSeguimiento[];
  total: number;
}

export interface RangoDeAcierto {
  desde: number;
  hasta: number;
  calificados: number;
  inscritos: number;
  pagaron: number;
  asistieron: number;
  tasaInscripcion: number;
}

const BASE = '/api/admin/seguimiento';

@Injectable({ providedIn: 'root' })
export class SeguimientoApi {
  private readonly http = inject(HttpClient);

  /** Ordenada por puntaje total, de mayor a menor. `marcaId` es obligatorio; `eventoId` y `estado` filtran. */
  listar(marcaId: string, eventoId?: string | null, estado?: EstadoCaso | null): Promise<ListaSeguimiento> {
    const params: Record<string, string> = { marcaId };
    if (eventoId) params['eventoId'] = eventoId;
    if (estado) params['estado'] = estado;
    return firstValueFrom(this.http.get<ListaSeguimiento>(BASE, { params }));
  }

  detalle(id: string): Promise<CasoSeguimiento> {
    return firstValueFrom(this.http.get<CasoSeguimiento>(`${BASE}/${id}`));
  }

  tomar(id: string): Promise<CasoSeguimiento> {
    return firstValueFrom(this.http.post<CasoSeguimiento>(`${BASE}/${id}/tomar`, {}));
  }

  soltar(id: string): Promise<CasoSeguimiento> {
    return firstValueFrom(this.http.post<CasoSeguimiento>(`${BASE}/${id}/soltar`, {}));
  }

  /** Aprueba el texto final y lo envía. */
  aprobar(id: string, texto: string): Promise<CasoSeguimiento> {
    return firstValueFrom(this.http.post<CasoSeguimiento>(`${BASE}/${id}/aprobar`, { texto }));
  }

  descartar(id: string, motivo: string | null): Promise<CasoSeguimiento> {
    return firstValueFrom(this.http.post<CasoSeguimiento>(`${BASE}/${id}/descartar`, { motivo }));
  }

  /** Vuelve a analizar el caso con el comentario de la persona; responde 202 con `analisisEnCola`. */
  recalcular(id: string, comentario: string | null): Promise<CasoSeguimiento> {
    return firstValueFrom(this.http.post<CasoSeguimiento>(`${BASE}/${id}/recalcular`, { comentario }));
  }

  /** Encola el análisis de los casos de la marca (o del evento). */
  analizar(marcaId: string, eventoId: string | null): Promise<{ encoladas: number }> {
    return firstValueFrom(this.http.post<{ encoladas: number }>(`${BASE}/analizar`, { marcaId, eventoId }));
  }

  acierto(marcaId: string): Promise<{ rangos: RangoDeAcierto[] }> {
    return firstValueFrom(this.http.get<{ rangos: RangoDeAcierto[] }>(`${BASE}/acierto`, { params: { marcaId } }));
  }
}

// ------------------------------------------------------------------ textos

export function etiquetaEstadoCaso(e: EstadoCaso): string {
  switch (e) {
    case 'SIN_ANALISIS':
      return 'Sin analizar';
    case 'BORRADOR':
      return 'Borrador por revisar';
    case 'ENVIADO':
      return 'Enviado';
    case 'DESCARTADO':
      return 'Descartado';
    case 'BLOQUEADO':
      return 'Bloqueado: no se le escribe';
  }
}

export function etiquetaEtapa(e: EtapaSeguimiento): string {
  return e === 'DATOS' ? 'Se quedó en los datos' : 'Se quedó en elegir el día';
}

/** Cómo saldrá el borrador: texto libre dentro de las 24 horas, o la plantilla aprobada fuera de ellas. */
export function descripcionModalidad(b: BorradorDelCaso): string {
  return b.modalidad === 'PLANTILLA'
    ? `Saldrá con la plantilla ${b.plantilla ?? 'seguimiento_interes'} (pasaron más de 24 horas desde su último mensaje).`
    : 'Saldrá como texto libre (la conversación sigue abierta).';
}

/** Un caso bloqueado nunca ofrece enviar. */
export function puedeEnviarse(c: CasoSeguimiento): boolean {
  return c.estado === 'BORRADOR' && !!c.borrador && !c.motivoBloqueo && c.validacion?.resultado !== 'BLOQUEADO';
}

/** Ancho en % para la barra del desglose. */
export function porcentaje(puntos: number, maximo: number): number {
  if (maximo <= 0) return 0;
  return Math.max(0, Math.min(100, Math.round((puntos / maximo) * 100)));
}

/** El motivo del rechazo del CRM en llano, según su `code`; si no hay, uno genérico. */
export function mensajeDeSeguimiento(e: unknown): string {
  if (e instanceof HttpErrorResponse) {
    const cuerpo = e.error as { code?: string; message?: string } | null;
    switch (cuerpo?.code) {
      case 'caso_tomado_por_otra_persona':
        return 'Otra persona del equipo ya tomó este caso. Se actualizó la lista.';
      case 'plantilla_no_aprobada':
        return 'La plantilla seguimiento_interes todavía no está aprobada en Meta, así que no se puede escribir fuera de las 24 horas.';
      case 'envio_no_permitido':
        return 'No se puede enviar este mensaje: la persona pidió no recibir mensajes o no hay permiso de contacto.';
      case 'caso_bloqueado':
        return 'Este caso está bloqueado y no se le escribe.';
      case 'texto_no_valido':
        return cuerpo.message || 'El texto no es válido. Revísalo y vuelve a intentarlo.';
    }
    if (e.status === 503 || cuerpo?.code === 'bot_no_disponible') {
      return 'El bot de WhatsApp no está disponible ahora. No se envió nada; inténtalo en unos minutos.';
    }
    if (e.status === 404) return 'Ese caso ya no existe o el seguimiento no está encendido en este servidor.';
    if (cuerpo?.message) return cuerpo.message;
  }
  return 'No se pudo completar. Revisa la conexión y vuelve a intentarlo.';
}
