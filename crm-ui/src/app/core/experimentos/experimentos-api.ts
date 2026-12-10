import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

/** Pruebas A/B de los pasos de texto (spec 043, R25). «Avanzó» = etapa más avanzada a las 48 h del envío (A-05). */

export interface VarianteAb {
  clave: string;
  texto: string;
  envios: number;
  /** Envíos que ya cumplieron las 48 h y se pudieron medir. */
  medidos: number;
  avanzaron: number;
  /** Porcentaje 0 a 100 sobre los medidos; nulo si aún no hay medidos. */
  tasa: number | null;
}

export type EstadoVeredicto = 'EN_CURSO' | 'GANADORA' | 'SIN_DIFERENCIA';
export interface Veredicto {
  estado: EstadoVeredicto;
  ganadora: string | null;
  /** Envíos que faltan por variante para llegar al mínimo. */
  faltan: number;
}

export interface Experimento {
  id: string;
  nombre: string;
  paso?: string | null;
  variantes: VarianteAb[];
  veredicto: Veredicto;
}

export function textoDelVeredicto(v: Veredicto): string {
  if (v.estado === 'GANADORA') return `Gana la variante ${v.ganadora}.`;
  if (v.estado === 'SIN_DIFERENCIA') return 'Sin diferencia clara entre las variantes.';
  return `Faltan ${v.faltan} ${v.faltan === 1 ? 'envío' : 'envíos'} por variante para decidir.`;
}

@Injectable({ providedIn: 'root' })
export class ExperimentosApi {
  private readonly http = inject(HttpClient);

  async listar(marcaId?: string): Promise<Experimento[]> {
    const params: Record<string, string> = marcaId ? { marcaId } : {};
    const r = await firstValueFrom(this.http.get<{ items: Experimento[] }>('/api/admin/experimentos', { params }));
    return r.items ?? [];
  }
}
