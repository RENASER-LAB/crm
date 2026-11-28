import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { falloEnLlano } from '../../shared/error-http';
import { fechaLocal } from '../../shared/fechas';

/**
 * El calendario de publicaciones de grupo de una campaña (spec 044, G1 y G2). La consola habla con el CRM
 * (`/api/admin`); el bot no interviene: el CRM le entrega lo que vence. Los teléfonos de las administradoras
 * nunca llegan a esta pantalla.
 */

export type TipoPublicacion = 'TEXTO' | 'IMAGEN' | 'AUDIO';
export type EstadoPublicacion = 'PROGRAMADA' | 'ENTREGADA' | 'PUBLICADA' | 'SIN_MARCAR' | 'CANCELADA' | 'SIN_ADMIN' | 'FALLIDA';

export interface Publicacion {
  id: string;
  grupoId: string;
  grupoNombre: string;
  /** Hora de la zona del evento: «2026-12-01T09:00». */
  fechaHora: string;
  tipo: TipoPublicacion;
  /** De 1 a 3 redacciones; el bot elige una por persona. */
  redacciones: string[];
  materialId: string | null;
  estado: EstadoPublicacion;
  revision: number;
}

export interface CalendarioGrupos {
  publicadorActivo: boolean;
  publicaciones: Publicacion[];
}

export interface PublicacionAGuardar {
  grupoId: string;
  fechaHora: string;
  tipo: TipoPublicacion;
  redacciones: string[];
  materialId: string | null;
}

export const MAX_REDACCION = 1024;
export const MAX_REDACCIONES = 3;

const ETIQUETAS: Record<EstadoPublicacion, string> = {
  PROGRAMADA: 'Programada',
  ENTREGADA: 'Entregada a la administradora',
  PUBLICADA: 'Publicada',
  SIN_MARCAR: 'Sin marcar',
  CANCELADA: 'Cancelada',
  SIN_ADMIN: 'Sin administradora',
  FALLIDA: 'No salió',
};
export const etiquetaDeEstado = (e: EstadoPublicacion): string => ETIQUETAS[e];

/** Lo que no se puede editar: ya salió o ya no sale (FR-02). */
export const esEditable = (e: EstadoPublicacion): boolean => e === 'PROGRAMADA' || e === 'SIN_ADMIN' || e === 'FALLIDA';

export const redaccionesLimpias = (r: readonly string[]): string[] => r.map((x) => x.trim()).filter(Boolean);

/** Los problemas del formulario, en llano; vacío = se puede guardar. */
export function validarPublicacion(p: PublicacionAGuardar): string[] {
  const m: string[] = [];
  if (!p.grupoId) m.push('Elige el grupo.');
  if (!p.fechaHora) m.push('Elige el día y la hora.');
  const r = redaccionesLimpias(p.redacciones);
  if (!r.length) m.push('Escribe el mensaje.');
  if (r.some((x) => x.length > MAX_REDACCION)) m.push(`Cada redacción admite hasta ${MAX_REDACCION} caracteres.`);
  if (p.tipo !== 'TEXTO' && !p.materialId) m.push('Elige la pieza de la biblioteca.');
  return m;
}

// ---------------------------------------------------------------- semana (fechas de solo día, sin zona horaria)

const aIso = (d: Date): string => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;

export function sumarDias(fecha: string, n: number): string {
  const d = fechaLocal(fecha);
  d.setDate(d.getDate() + n);
  return aIso(d);
}

/** El lunes de la semana de esa fecha. */
export function lunesDe(fecha: string): string {
  const atras = (fechaLocal(fecha).getDay() + 6) % 7;
  return sumarDias(fecha, -atras);
}

export const diasDeLaSemana = (lunes: string): string[] => Array.from({ length: 7 }, (_, i) => sumarDias(lunes, i));

export const errorDePublicacion = (e: unknown): string =>
  falloEnLlano(e, {
    publicacion_entregada: 'Esa publicación ya se entregó: cancela y crea otra.',
    revision_obsoleta: 'Alguien cambió esta publicación antes que tú. Recarga para ver la vigente.',
    grupo_de_otra_marca: 'Ese grupo es de otra marca.',
  });

@Injectable({ providedIn: 'root' })
export class PublicacionesApi {
  private readonly http = inject(HttpClient);

  listar(campanaId: string, desde: string, hasta: string, grupoId?: string): Promise<CalendarioGrupos> {
    let params = new HttpParams().set('desde', desde).set('hasta', hasta);
    if (grupoId) params = params.set('grupoId', grupoId);
    return firstValueFrom(this.http.get<CalendarioGrupos>(`/api/admin/campanas/${campanaId}/publicaciones-grupo`, { params }));
  }

  crear(campanaId: string, p: PublicacionAGuardar, clave: string): Promise<Publicacion> {
    return firstValueFrom(this.http.post<Publicacion>(`/api/admin/campanas/${campanaId}/publicaciones-grupo`, p, { headers: { 'Idempotency-Key': clave } }));
  }

  editar(id: string, p: PublicacionAGuardar, revisionVista: number): Promise<Publicacion> {
    return firstValueFrom(this.http.put<Publicacion>(`/api/admin/publicaciones-grupo/${id}`, { ...p, expectedRevision: revisionVista }));
  }

  cancelar(id: string, revisionVista: number): Promise<void> {
    const params = new HttpParams().set('expectedRevision', String(revisionVista));
    return firstValueFrom(this.http.delete<void>(`/api/admin/publicaciones-grupo/${id}`, { params }));
  }

  duplicar(id: string, fechaHora: string, clave: string): Promise<Publicacion> {
    return firstValueFrom(this.http.post<Publicacion>(`/api/admin/publicaciones-grupo/${id}/duplicar`, { fechaHora }, { headers: { 'Idempotency-Key': clave } }));
  }

  publicador(campanaId: string, activo: boolean): Promise<{ activo: boolean }> {
    return firstValueFrom(this.http.put<{ activo: boolean }>(`/api/admin/campanas/${campanaId}/publicador`, { activo }));
  }
}
