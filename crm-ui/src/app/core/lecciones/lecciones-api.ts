import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { falloEnLlano } from '../../shared/error-http';
import { MAX_REDACCION, redaccionesLimpias } from '../grupos/publicaciones-api';

/**
 * Las lecciones de una campaña (spec 044, G5 y G6): `/api/admin/campanas/{id}/lecciones`. Salen por interno, una por vez,
 * cuando la persona responde la pregunta de la anterior. `PEDIDO_RESUMEN` es la que pide el resumen para el testimonio.
 */
export type TipoLeccion = 'LECCION' | 'PEDIDO_RESUMEN';

export interface Leccion {
  id: string;
  orden: number;
  /** Días después de confirmarse la inscripción. */
  dia: number;
  hora: string;
  tipo: TipoLeccion;
  titulo: string;
  redacciones: string[];
  pregunta: string;
  materialId: string | null;
  plantillaRespaldo: string | null;
  revision: number;
}

export type LeccionAGuardar = Omit<Leccion, 'id' | 'revision'>;

export interface LeccionesCampana {
  activas: boolean;
  lecciones: Leccion[];
}

export const MAX_PREGUNTA = 200;
export const MAX_LECCIONES = 30;

export function validarLeccion(l: LeccionAGuardar): string[] {
  const m: string[] = [];
  if (!Number.isInteger(l.orden) || l.orden < 1 || l.orden > MAX_LECCIONES) m.push(`El orden va de 1 a ${MAX_LECCIONES}.`);
  if (!Number.isInteger(l.dia) || l.dia < 0) m.push('El día no puede ser negativo.');
  if (!l.hora) m.push('Elige la hora.');
  if (!l.titulo.trim()) m.push('Ponle un título.');
  const r = redaccionesLimpias(l.redacciones);
  if (!r.length) m.push('Escribe el texto de la lección.');
  if (r.some((x) => x.length > MAX_REDACCION)) m.push(`Cada redacción admite hasta ${MAX_REDACCION} caracteres.`);
  if (l.tipo === 'LECCION') {
    const q = l.pregunta.trim();
    if (!q) m.push('Escribe la pregunta de cierre: es lo que hace que la persona responda.');
    else if (q.length > MAX_PREGUNTA) m.push(`La pregunta admite hasta ${MAX_PREGUNTA} caracteres.`);
    else if (!q.endsWith('?')) m.push('La pregunta debe terminar en «?».');
  }
  return m;
}

export const errorDeLeccion = (e: unknown): string =>
  falloEnLlano(e, { orden_repetido: 'Ya hay una lección con ese orden. Elige otro.' });

@Injectable({ providedIn: 'root' })
export class LeccionesApi {
  private readonly http = inject(HttpClient);

  listar(campanaId: string): Promise<LeccionesCampana> {
    return firstValueFrom(this.http.get<LeccionesCampana>(`/api/admin/campanas/${campanaId}/lecciones`));
  }

  crear(campanaId: string, l: LeccionAGuardar, clave: string): Promise<Leccion> {
    return firstValueFrom(this.http.post<Leccion>(`/api/admin/campanas/${campanaId}/lecciones`, l, { headers: { 'Idempotency-Key': clave } }));
  }

  editar(campanaId: string, id: string, l: LeccionAGuardar, revisionVista: number): Promise<Leccion> {
    return firstValueFrom(this.http.put<Leccion>(`/api/admin/campanas/${campanaId}/lecciones/${id}`, { ...l, expectedRevision: revisionVista }));
  }

  borrar(campanaId: string, id: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(`/api/admin/campanas/${campanaId}/lecciones/${id}`));
  }

  activar(campanaId: string, activas: boolean): Promise<{ activas: boolean }> {
    return firstValueFrom(this.http.put<{ activas: boolean }>(`/api/admin/campanas/${campanaId}/lecciones/activas`, { activas }));
  }
}
