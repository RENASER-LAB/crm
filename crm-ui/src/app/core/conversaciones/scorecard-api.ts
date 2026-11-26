import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

/**
 * Puntaje del coach por conversación (spec 043, R24). La consola no habla con el bot: pide al CRM (`/api/bandeja/**`),
 * que lo trae del bot. Nunca lleva teléfono: solo el id de la conversación.
 */

export type EstadoScorecard = 'CALIFICADA' | 'SIN_CALIFICAR' | 'COACH_APAGADO';

export interface CriterioScorecard {
  clave: string;
  etiqueta: string;
  puntos: number;
  max: number;
  nota?: string | null;
}

export interface Scorecard {
  conversacionId: string;
  estado: EstadoScorecard;
  /** 0 a 100; nulo si no está calificada. Con veto, el total se topa en 59. */
  total: number | null;
  veto: boolean;
  ganadora: boolean;
  evaluados: number;
  criterios: CriterioScorecard[];
  momentoClave: string | null;
  mejoras: string[];
}

export type ClaveTramo = 'ganadora' | 'bien' | 'regular' | 'mejorar';
export interface Tramo {
  clave: ClaveTramo;
  texto: string;
  tono: 'ok' | 'info' | 'aviso' | 'mal';
}

/** El color nunca va solo: cada tramo lleva su palabra. */
export function tramoDelPuntaje(total: number): Tramo {
  if (total >= 90) return { clave: 'ganadora', texto: 'Ganadora', tono: 'ok' };
  if (total >= 75) return { clave: 'bien', texto: 'Bien', tono: 'info' };
  if (total >= 60) return { clave: 'regular', texto: 'Regular', tono: 'aviso' };
  return { clave: 'mejorar', texto: 'Mejorar', tono: 'mal' };
}

const sinCalificar = (conversacionId: string): Scorecard => ({
  conversacionId, estado: 'SIN_CALIFICAR', total: null, veto: false, ganadora: false, evaluados: 0, criterios: [], momentoClave: null, mejoras: [],
});

@Injectable({ providedIn: 'root' })
export class ScorecardApi {
  private readonly http = inject(HttpClient);
  private readonly memoria = new Map<string, Promise<Scorecard>>();

  /** Un 404 quiere decir que aún no hay ciclo cerrado: «sin calificar». Una misma conversación se pide una sola vez. */
  deConversacion(id: string): Promise<Scorecard> {
    let p = this.memoria.get(id);
    if (!p) {
      p = firstValueFrom(this.http.get<Scorecard>(`/api/bandeja/conversaciones/${encodeURIComponent(id)}/scorecard`)).catch((e: unknown) => {
        this.memoria.delete(id);
        if (e instanceof HttpErrorResponse && e.status === 404) return sinCalificar(id);
        throw e;
      });
      this.memoria.set(id, p);
    }
    return p;
  }
}
