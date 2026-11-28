import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { falloEnLlano } from '../../shared/error-http';

/**
 * El banco de testimonios (spec 044, G7 y G8): `/api/admin/testimonios` y, por marca, `…/marcas/{id}/testimonios` y
 * `…/marcas/{id}/publicador`. Ninguna respuesta lleva teléfono. Un testimonio anónimo no lleva el nombre ni en la lista.
 */
export type PermisoTestimonio = 'CON_NOMBRE' | 'ANONIMO' | 'SIN_PERMISO';
export type EstadoTestimonio = 'RESUMEN' | 'CON_PERMISO' | 'CON_ARCHIVO' | 'PUBLICABLE' | 'REVOCADO';

export interface Testimonio {
  id: string;
  marcaId: string;
  marcaNombre: string;
  campanaId: string | null;
  campanaNombre: string | null;
  programa: string | null;
  permiso: PermisoTestimonio;
  estado: EstadoTestimonio;
  nombrePublico: string | null;
  resumen: string;
  transcripcion: string | null;
  tieneArchivo: boolean;
  revision: number;
}

export interface FiltroTestimonios {
  marcaId: string;
  permiso: PermisoTestimonio | '';
  programa: string;
  campanaId: string;
  estado: EstadoTestimonio | '';
}

export interface BancoTestimonios {
  /** Solo quien administra la marca ve el filtro «Sin permiso». */
  puedeVerSinPermiso: boolean;
  items: Testimonio[];
}

export const MINUTOS_RECORDATORIO = 30;
export const MINUTOS_AVISO = 60;
const MAX_MINUTOS = 240;

export const ETIQUETA_PERMISO: Record<PermisoTestimonio, string> = { CON_NOMBRE: 'Con su nombre', ANONIMO: 'Anónimo', SIN_PERMISO: 'Sin permiso' };
export const ETIQUETA_ESTADO_TESTIMONIO: Record<EstadoTestimonio, string> = {
  RESUMEN: 'Solo resumen', CON_PERMISO: 'Con permiso', CON_ARCHIVO: 'Con video', PUBLICABLE: 'Listo para usar', REVOCADO: 'Retirado',
};

export function nombreVisible(t: Pick<Testimonio, 'permiso' | 'nombrePublico'>): string {
  if (t.permiso === 'ANONIMO') return 'Anónimo';
  return t.nombrePublico?.trim() || 'Sin nombre';
}

export function validarMinutos(recordatorio: number, aviso: number): string[] {
  const fuera = (n: number) => !Number.isInteger(n) || n < 1 || n > MAX_MINUTOS;
  if (fuera(recordatorio) || fuera(aviso)) return [`Los minutos van de 1 a ${MAX_MINUTOS}.`];
  return aviso <= recordatorio ? ['El aviso al jefe debe ir después del recordatorio.'] : [];
}

export const errorDeTestimonio = (e: unknown): string => falloEnLlano(e);

@Injectable({ providedIn: 'root' })
export class TestimoniosApi {
  private readonly http = inject(HttpClient);

  listar(f: FiltroTestimonios): Promise<BancoTestimonios> {
    let params = new HttpParams();
    for (const [k, v] of Object.entries(f)) if (v) params = params.set(k, v);
    return firstValueFrom(this.http.get<BancoTestimonios>('/api/admin/testimonios', { params }));
  }

  /** El enlace firmado del video: dura 15 minutos. */
  archivo(id: string): Promise<{ url: string }> {
    return firstValueFrom(this.http.get<{ url: string }>(`/api/admin/testimonios/${id}/archivo`));
  }

  guardarTranscripcion(id: string, transcripcion: string, revisionVista: number): Promise<Testimonio> {
    return firstValueFrom(this.http.put<Testimonio>(`/api/admin/testimonios/${id}/transcripcion`, { transcripcion, expectedRevision: revisionVista }));
  }

  revocar(id: string): Promise<Testimonio> {
    return firstValueFrom(this.http.post<Testimonio>(`/api/admin/testimonios/${id}/revocar`, {}));
  }

  pedirTestimonios(marcaId: string, pedirTestimonios: boolean): Promise<{ pedirTestimonios: boolean }> {
    return firstValueFrom(this.http.put<{ pedirTestimonios: boolean }>(`/api/admin/marcas/${marcaId}/testimonios`, { pedirTestimonios }));
  }

  minutosDelPublicador(marcaId: string, minutosRecordatorio: number, minutosAviso: number): Promise<{ minutosRecordatorio: number; minutosAviso: number }> {
    return firstValueFrom(this.http.put<{ minutosRecordatorio: number; minutosAviso: number }>(`/api/admin/marcas/${marcaId}/publicador`, { minutosRecordatorio, minutosAviso }));
  }
}
