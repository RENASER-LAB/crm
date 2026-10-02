import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Canal } from '../../shared/canales';

/**
 * Cliente de {@code /api/admin/panel} (specs/004-rediseno-panel-crm, contracts/openapi-crm.yaml):
 * lo que necesita el panel rediseñado. Cada ruta se añade en la tarea que crea su endpoint.
 */

export type EstadoCanal = 'CONECTADO' | 'PRUEBA' | 'SIN_CONECTAR' | 'PROXIMAMENTE';

export interface PanelCanales {
  canales: { canal: Canal; estado: EstadoCanal }[];
}

/** `SEMANA`: los últimos 7 días en Lima, contando hoy; `MES`: los últimos 30. Se comparan con el bloque anterior. */
export type Periodo = 'SEMANA' | 'MES';

export type ClaveIndicador = 'LEADS_NUEVOS' | 'NECESITAN_PERSONA' | 'INSCRITOS' | 'ASISTENCIA_ULTIMO_EVENTO';

/** Lo que no aplica no viaja: `undefined` y `null` se leen igual. */
export interface Indicador {
  clave: ClaveIndicador;
  valor: number;
  anterior?: number | null;
  /** En %, con un decimal. Nula si `anterior` es nulo o 0. */
  variacion?: number | null;
  /** Solo en la asistencia: los registrados del evento. */
  total?: number | null;
  eventoId?: string | null;
  evento?: string | null;
}

export interface PanelIndicadores {
  desde: string;
  hasta: string;
  indicadores: Indicador[];
}

/** Cómo se lee cada estado en el bloque «Canales conectados». */
export function etiquetaEstadoCanal(estado: EstadoCanal): string {
  switch (estado) {
    case 'CONECTADO':
      return 'Conectado';
    case 'PRUEBA':
      return 'En prueba';
    case 'SIN_CONECTAR':
      return 'Sin conectar';
    case 'PROXIMAMENTE':
      return 'Próximamente';
  }
}

@Injectable({ providedIn: 'root' })
export class PanelApi {
  private readonly http = inject(HttpClient);

  canales(): Promise<PanelCanales> {
    return firstValueFrom(this.http.get<PanelCanales>('/api/admin/panel/canales'));
  }

  indicadores(periodo: Periodo = 'SEMANA'): Promise<PanelIndicadores> {
    const params = new HttpParams().set('periodo', periodo);
    return firstValueFrom(this.http.get<PanelIndicadores>('/api/admin/panel/indicadores', { params }));
  }
}
