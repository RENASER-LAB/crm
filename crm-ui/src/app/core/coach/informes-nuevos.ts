import { Injectable, inject, signal } from '@angular/core';
import { Sesion } from '../auth/sesion';
import { CoachApi } from './coach-api';

/**
 * Cuántos informes del coach nadie ha abierto (spec 043, A-08): la insignia de «Informe semanal» en el menú. El informe se avisa
 * solo en la consola, sin WhatsApp ni correo. Si el CRM no responde, el número se queda como estaba.
 */
@Injectable({ providedIn: 'root' })
export class InformesNuevos {
  private readonly api = inject(CoachApi);
  private readonly sesion = inject(Sesion);

  readonly total = signal(0);

  async consultar(): Promise<void> {
    if (!this.sesion.activa()) {
      this.total.set(0);
      return;
    }
    try {
      this.total.set((await this.api.informes()).filter((i) => i.nuevo).length);
    } catch {
      // CRM caído o sin red: se conserva el último número.
    }
  }
}
