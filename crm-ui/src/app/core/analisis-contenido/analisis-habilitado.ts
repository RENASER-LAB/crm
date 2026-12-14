import { Injectable, inject, signal } from '@angular/core';
import { AnalisisContenidoApi } from './analisis-contenido-api';

/**
 * ¿Está encendido el análisis de contenido en el servidor? (spec 050, FR-003). Apagado, la entrada del menú no aparece. Si el
 * CRM no contesta, se queda apagado: no se enseña una entrada que quizá no funcione.
 */
@Injectable({ providedIn: 'root' })
export class AnalisisHabilitado {
  private readonly api = inject(AnalisisContenidoApi);

  readonly habilitado = signal(false);

  async consultar(): Promise<void> {
    try {
      this.habilitado.set((await this.api.estado()).habilitado === true);
    } catch {
      this.habilitado.set(false);
    }
  }
}
