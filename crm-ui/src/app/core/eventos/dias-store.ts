import { Injectable, inject, resource } from '@angular/core';
import { Api } from '../api/api';
import { apiEventosIdMetricasGet } from '../api/fn/operations/api-eventos-id-metricas-get';
import { SettingsStore } from '../settings/settings-store';

export interface DiaEvento {
  diaEventoId: string;
  /** Fecha ISO de solo día, tal como llega en el detalle del asistente. */
  fecha: string;
}

/**
 * Días del evento activo, con su identificador.
 *
 * DEUDA DE CONTRATO: `reenviar-qr` y `checkin/manual` piden `diaEventoId`, pero
 * `GET /api/asistentes/{id}` devuelve `dias` como fechas sueltas y no dice a qué
 * evento pertenece la persona. El único sitio del contrato que expone la
 * correspondencia fecha → diaEventoId es `porDia` de las métricas, así que se
 * lee de ahí y se cruza por fecha.
 *
 * Pedido a P2: que `dias` del asistente lleve `{ diaEventoId, fecha }` y que el
 * detalle incluya `eventoId`. Con eso esto se borra entero.
 */
@Injectable({ providedIn: 'root' })
export class DiasStore {
  private readonly api = inject(Api);
  private readonly settings = inject(SettingsStore);

  readonly dias = resource({
    params: () => {
      const id = this.settings.eventoId();
      return id ? { id } : undefined;
    },
    loader: async ({ params }): Promise<DiaEvento[]> => {
      const metricas = await this.api.invoke(apiEventosIdMetricasGet, { id: params.id });
      return (metricas.porDia ?? [])
        .filter((d): d is { diaEventoId: string; fecha: string } =>
          typeof d.diaEventoId === 'string' && typeof d.fecha === 'string')
        .map(({ diaEventoId, fecha }) => ({ diaEventoId, fecha }));
    },
  });

  /** `undefined` si el evento activo no declara esa fecha. */
  idDeFecha(fecha: string): string | undefined {
    return this.dias.value()?.find((d) => d.fecha === fecha)?.diaEventoId;
  }

  /** Los días del evento activo a los que esta persona está inscrita. */
  diasDelAsistente(fechas: readonly string[] | undefined): DiaEvento[] {
    const delEvento = this.dias.value() ?? [];
    if (!fechas?.length) return delEvento;
    return delEvento.filter((d) => fechas.includes(d.fecha));
  }
}
