import { Injectable, inject } from '@angular/core';
import { CampanasApi } from '../campanas/campanas-api';
import { EventosStore } from '../eventos/eventos-store';

export interface OpcionCampana {
  id: string;
  nombre: string;
  codigo: string;
  evento: string;
}

/**
 * Las campañas activas de todos los eventos, para los selectores de «Reglas» y «Enlace y QR». Las campañas cuelgan
 * de un evento, así que se piden por evento y se juntan.
 */
@Injectable({ providedIn: 'root' })
export class OpcionesCampana {
  private readonly campanas = inject(CampanasApi);
  private readonly eventos = inject(EventosStore);

  async cargar(): Promise<OpcionCampana[]> {
    const lista = this.eventos.eventos.value() ?? [];
    return this.deEventos(lista);
  }

  async deEventos(eventos: readonly { id: string; nombre: string }[]): Promise<OpcionCampana[]> {
    const listas = await Promise.all(
      eventos.map((e) =>
        this.campanas
          .listar(e.id)
          .then((cs) => cs.filter((c) => c.estado === 'ACTIVA').map((c) => ({ id: c.id, nombre: c.nombre, codigo: c.codigo, evento: e.nombre })))
          .catch(() => [] as OpcionCampana[]),
      ),
    );
    return listas.flat();
  }
}
