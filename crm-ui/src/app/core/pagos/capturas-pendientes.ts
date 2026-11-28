import { DOCUMENT } from '@angular/common';
import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { Sesion } from '../auth/sesion';
import { PagosPorValidarApi } from './pagos-por-validar-api';

/** Cada cuánto se pregunta cuántas capturas esperan: más calmado que la bandeja, porque un pago no corre como un chat. */
export const SONDEO_CAPTURAS_MS = 30_000;

/**
 * Cuántas capturas de pago esperan a una persona (spec 042): el globo de «Pagos por validar» en el menú. Solo pregunta
 * con la pestaña visible y la sesión abierta; si el CRM no responde, el número se queda como estaba.
 */
@Injectable({ providedIn: 'root' })
export class CapturasPendientes {
  private readonly api = inject(PagosPorValidarApi);
  private readonly sesion = inject(Sesion);
  private readonly documento = inject(DOCUMENT);
  private readonly destruir = inject(DestroyRef);

  readonly total = signal(0);
  private iniciado = false;
  private turno = 0;

  /** Empieza a sondear. Lo llama el armazón una vez; llamarlo de nuevo no duplica. */
  iniciar(): void {
    if (this.iniciado) return;
    this.iniciado = true;
    void this.consultar();
    const reloj = setInterval(() => void this.consultar(), SONDEO_CAPTURAS_MS);
    const alVolver = () => void this.consultar();
    this.documento.addEventListener('visibilitychange', alVolver);
    this.destruir.onDestroy(() => {
      clearInterval(reloj);
      this.documento.removeEventListener('visibilitychange', alVolver);
    });
  }

  async consultar(): Promise<void> {
    if (!this.sesion.activa()) {
      this.total.set(0);
      return;
    }
    if (this.documento.visibilityState !== 'visible') return;
    const mio = ++this.turno;
    try {
      const capturas = await this.api.listar();
      if (mio === this.turno) this.total.set(capturas.length);
    } catch {
      // CRM caído o sin red: se conserva el último número.
    }
  }
}
