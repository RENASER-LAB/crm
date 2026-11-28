import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { nuevoId } from '../../shared/id';

/**
 * Informe semanal del coach y sus cambios (spec 043, R26 y R27). Aprobar los aplica y crea una versión nueva (A-07);
 * revertir vuelve a la anterior sin borrar nada. Quien aprueba es quien administra la marca (A-04): el CRM guarda su nombre.
 */

/** Los tipos tal como los guarda y manda el CRM (`TipoDeCambio`). */
export type TipoCambio = 'INSTRUCCIONES_DEL_AGENTE' | 'DOCUMENTO_DEL_CEREBRO' | 'VARIANTE_GANADORA';
export type EstadoCambio = 'PROPUESTO' | 'APLICADO' | 'DESCARTADO' | 'REVERTIDO' | 'BLOQUEADO';
export type EstadoInforme = 'LISTO' | 'SIN_MODELO';

export interface Cambio {
  id: string;
  tipo: TipoCambio;
  titulo: string;
  antes: string;
  despues: string;
  /** La cifra que lo respalda, ya redactada («Respuesta 34 % → …»). */
  cifra: string;
  estado: EstadoCambio;
  aprobadoPor?: string | null;
  versionCreada?: number | null;
}

export interface Informe {
  id: string;
  marcaId: string;
  marcaNombre: string;
  /** Lunes de la semana, AAAA-MM-DD. */
  semana: string;
  estado: EstadoInforme;
  resumen: string;
  /** Aún no lo abrió nadie: es lo que cuenta la insignia del menú. */
  nuevo: boolean;
  cambios: Cambio[];
}

export interface InterruptoresCoach {
  califica: boolean;
  informe: boolean;
}

const MENSAJES: Record<number, string> = {
  0: 'No hay conexión con el servidor.',
  403: 'No tienes permiso para administrar esta marca.',
  409: 'El informe quedó desactualizado: alguien cambió el agente o este cambio. Ya lo recargamos, revísalo.',
  422: 'El CRM no aceptó este cambio.',
};

/** Un fallo ya en llano; nunca muestra el `message` crudo del servidor. */
export class ErrorCoach extends Error {
  constructor(mensaje: string, readonly status: number) {
    super(mensaje);
    this.name = 'ErrorCoach';
  }
  get desactualizado(): boolean {
    return this.status === 409;
  }
}

export function leerErrorCoach(e: unknown, porDefecto = 'No se pudo completar. Revisa la conexión y vuelve a intentarlo.'): ErrorCoach {
  if (e instanceof ErrorCoach) return e;
  if (e instanceof HttpErrorResponse) return new ErrorCoach(MENSAJES[e.status] ?? porDefecto, e.status);
  return new ErrorCoach(porDefecto, -1);
}

@Injectable({ providedIn: 'root' })
export class CoachApi {
  private readonly http = inject(HttpClient);

  async informes(marcaId?: string): Promise<Informe[]> {
    const params: Record<string, string> = marcaId ? { marcaId } : {};
    const r = await firstValueFrom(this.http.get<{ items: Informe[] }>('/api/admin/coach/informes', { params }));
    return r.items ?? [];
  }

  informe(id: string): Promise<Informe> {
    return firstValueFrom(this.http.get<Informe>(`/api/admin/coach/informes/${encodeURIComponent(id)}`));
  }

  regenerar(id: string, clave: string = nuevoId()): Promise<Informe> {
    return this.post<Informe>(`informes/${encodeURIComponent(id)}/regenerar`, clave);
  }

  aprobar(cambioId: string, clave: string = nuevoId()): Promise<Cambio> {
    return this.post<Cambio>(`cambios/${encodeURIComponent(cambioId)}/aprobar`, clave);
  }

  descartar(cambioId: string, clave: string = nuevoId()): Promise<Cambio> {
    return this.post<Cambio>(`cambios/${encodeURIComponent(cambioId)}/descartar`, clave);
  }

  revertir(cambioId: string, clave: string = nuevoId()): Promise<Cambio> {
    return this.post<Cambio>(`cambios/${encodeURIComponent(cambioId)}/revertir`, clave);
  }

  interruptores(marcaId: string): Promise<InterruptoresCoach> {
    return firstValueFrom(this.http.get<InterruptoresCoach>(`/api/admin/marcas/${encodeURIComponent(marcaId)}/coach`));
  }

  guardarInterruptores(marcaId: string, cuerpo: InterruptoresCoach): Promise<InterruptoresCoach> {
    return firstValueFrom(this.http.put<InterruptoresCoach>(`/api/admin/marcas/${encodeURIComponent(marcaId)}/coach`, cuerpo));
  }

  private post<T>(ruta: string, clave: string): Promise<T> {
    return firstValueFrom(this.http.post<T>(`/api/admin/coach/${ruta}`, {}, { headers: { 'Idempotency-Key': clave } }));
  }
}
