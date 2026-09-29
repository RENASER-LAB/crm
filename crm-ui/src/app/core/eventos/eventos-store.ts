import { HttpClient } from '@angular/common/http';
import { Injectable, effect, inject, resource } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Sesion } from '../auth/sesion';
import { SettingsStore } from '../settings/settings-store';
import { EventoAdminResumen } from './gestion-eventos';

export interface EventoResumen {
  id: string;
  nombre: string;
}

/**
 * Lista de eventos.
 *
 * Con sesión abierta en la consola se lee la lista de gestión (`/api/admin/eventos`), que trae
 * también los eventos sin publicar: el equipo los prepara y les carga gente antes de anunciarlos,
 * y el selector de arriba tiene que poder filtrarlos. Se marcan «sin publicar» para no confundirlos.
 * Sin sesión (un móvil de la puerta que solo abre el escáner) o si la gestión está apagada, la
 * lista pública, que solo trae los publicados.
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
  private readonly settings = inject(SettingsStore);
  private readonly sesion = inject(Sesion);

  readonly eventos = resource<EventoResumen[], { conSesion: boolean }>({
    params: () => ({ conSesion: this.sesion.activa() }),
    loader: async ({ params }) => {
      if (params.conSesion) {
        try {
          const todos = await firstValueFrom(this.http.get<EventoAdminResumen[]>('/api/admin/eventos'));
          return todos.map((e) => ({ id: e.id, nombre: e.publicado ? e.nombre : `${e.nombre} · sin publicar` }));
        } catch {
          // Gestión apagada en este servidor: la lista pública, como antes.
        }
      }
      const crudo = await firstValueFrom(this.http.get<unknown>('/api/eventos'));
      return this.normalizar(crudo);
    },
  });

  constructor() {
    this.olvidarEventoQueYaNoExiste();
  }

  /**
   * El evento elegido vive en el navegador y el servidor no sabe nada de él. Si
   * ese id desaparece —se recreó la base, se sembró otro evento, se cambió de
   * servidor— la consola sigue filtrando por un fantasma: el servidor responde
   * cero asistentes y el desplegable, que no encuentra esa opción, muestra
   * «Todos los eventos». Las dos cosas mienten a la vez y lo que se lee en la
   * puerta es «todavía no hay asistentes registrados».
   *
   * Al llegar la lista real se comprueba, y si el id guardado no está se
   * descarta. Se prefiere quedarse sin filtro antes que con uno invisible: ver
   * asistentes de más se nota, ver cero cuando hay gente esperando no.
   */
  private olvidarEventoQueYaNoExiste(): void {
    effect(() => {
      const lista = this.eventos.value();
      const elegido = this.settings.eventoId();
      if (!lista || !elegido) return;

      if (!lista.some((e) => e.id === elegido)) {
        console.warn(`[renaser] el evento ${elegido} ya no existe; se quita el filtro`);
        this.settings.eventoId.set(null);
      }
    });
  }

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
