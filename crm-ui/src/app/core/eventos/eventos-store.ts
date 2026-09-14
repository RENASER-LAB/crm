import { HttpClient } from '@angular/common/http';
import { Injectable, inject, resource } from '@angular/core';
import { firstValueFrom } from 'rxjs';

export interface EventoResumen {
  id: string;
  nombre: string;
}

/**
 * Lista de eventos.
 *
 * DEUDA DE CONTRATO: `GET /api/eventos` no declara schema en
 * `contracts/openapi-crm.yaml`, así que el cliente generado devuelve `void` y
 * no sirve. Pedido abierto a P2. Hasta entonces se lee con HttpClient y se
 * tolera la forma que llegue. Cuando el contrato tenga schema: borrar esto y
 * usar `apiEventosGet` del cliente generado.
 */
@Injectable({ providedIn: 'root' })
export class EventosStore {
  private readonly http = inject(HttpClient);

  readonly eventos = resource<EventoResumen[], unknown>({
    loader: async () => {
      const crudo = await firstValueFrom(this.http.get<unknown>('/api/eventos'));
      return this.normalizar(crudo);
    },
  });

  private normalizar(crudo: unknown): EventoResumen[] {
    const lista = Array.isArray(crudo)
      ? crudo
      : Array.isArray((crudo as { items?: unknown[] })?.items)
        ? (crudo as { items: unknown[] }).items
        : Array.isArray((crudo as { content?: unknown[] })?.content)
          ? (crudo as { content: unknown[] }).content
          : [];

    return lista
      .map((e) => {
        const o = (e ?? {}) as Record<string, unknown>;
        const id = o['id'] ?? o['eventoId'];
        if (typeof id !== 'string') return null;
        const nombre = o['nombre'] ?? o['name'] ?? o['slug'] ?? id;
        return { id, nombre: String(nombre) };
      })
      .filter((e): e is EventoResumen => e !== null);
  }
}
