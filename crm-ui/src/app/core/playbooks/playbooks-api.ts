import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

/**
 * Los playbooks de fábrica (spec 039, C4): `GET /api/admin/playbooks`. Un playbook es una campaña modelo del CRM; la
 * consola solo los lista y, al empezar una campaña desde uno, manda su `modeloId` como `copiarDe` en el alta.
 * Los que no tienen contenido todavía (`disponible = false`) no se pueden elegir: pedirlos es 409
 * `playbook_sin_contenido`.
 */

export type TipoPlaybook =
  | 'EVENTO_GRATUITO'
  | 'EVENTO_PAGADO'
  | 'MASTERCLASS_VIRTUAL'
  | 'RETIRO'
  | 'CITA_UNO_A_UNO'
  | 'VENTA_PRODUCTO'
  | 'FIDELIZACION'
  | 'REACTIVACION';

/** Lo que el playbook le pide a la persona: `clave` es la variable (`fecha`, `lugar`, `enlace`, `precio`, `cupos`…). */
export interface VariablePlaybook {
  clave: string;
  nombre?: string;
}

export interface Playbook {
  tipo: TipoPlaybook;
  nombre: string;
  disponible: boolean;
  /** La campaña modelo; `null` si no hay contenido. */
  modeloId: string | null;
  variables: VariablePlaybook[];
}

/** Lo que manda el servidor: las variables pueden venir como texto suelto o como `{clave, nombre}`. */
interface PlaybookCrudo extends Omit<Playbook, 'variables'> {
  variables?: Array<string | VariablePlaybook> | null;
}

export function normalizarPlaybook(p: PlaybookCrudo): Playbook {
  return {
    ...p,
    modeloId: p.modeloId ?? null,
    variables: (p.variables ?? []).map((v) => (typeof v === 'string' ? { clave: v } : v)),
  };
}

@Injectable({ providedIn: 'root' })
export class PlaybooksApi {
  private readonly http = inject(HttpClient);

  async listar(): Promise<Playbook[]> {
    const crudo = await firstValueFrom(this.http.get<PlaybookCrudo[]>('/api/admin/playbooks'));
    return (crudo ?? []).map(normalizarPlaybook);
  }
}
