import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

/**
 * Capturas de pago por validar (spec 042, R22). La consola habla con el CRM (`/api/admin/pagos`). Validar es aplicar
 * un pago más por la ruta de siempre (cupo, entrada, auditoría): el CRM confirma con la pasarela y, si no hay pago,
 * anula la orden y libera el cupo (A-07). Quien valida es cualquier usuario de la consola (A-08).
 */

export interface CapturaPorValidar {
  id: string;
  marcaId: string | null;
  /** Solo el primer nombre. */
  persona: string;
  evento: string | null;
  /** Lo que cuesta la orden pendiente. */
  monto: number;
  moneda?: string | null;
  recibidaEn: string;
  /** false: no se guardó la imagen (se ve en la app de WhatsApp). */
  conImagen: boolean;
  ordenId?: string | null;
}

export function dinero(monto: number, moneda: string | null = 'PEN'): string {
  const simbolo = moneda === 'USD' ? 'US$' : 'S/';
  return `${simbolo} ${monto.toFixed(2)}`;
}

const POR_CODIGO: Record<string, string> = {
  sin_cupo: 'No hay cupo: la orden se anuló y el pago no se aplicó. Avisa a la persona.',
  ya_validada: 'Ya la resolvió otra persona del equipo. Recarga la lista.',
  captura_resuelta: 'Ya la resolvió otra persona del equipo. Recarga la lista.',
  pasarela_sin_pago: 'La pasarela no confirmó el pago: se anuló la orden y se liberó el cupo.',
};

/** Un fallo del CRM ya en llano. Nunca muestra el `message` crudo. */
export function errorDeValidacion(e: unknown): string {
  if (e instanceof HttpErrorResponse) {
    const codigo = (e.error as { code?: unknown } | null)?.code;
    if (typeof codigo === 'string' && POR_CODIGO[codigo]) return POR_CODIGO[codigo];
    if (e.status === 0) return 'No hay conexión con el servidor. Nada se cambió: vuelve a intentarlo.';
    if (e.status === 403) return 'No tienes permiso para validar pagos. Pídeselo a Ricardo.';
    if (e.status === 404) return 'Esa captura ya no está en la lista.';
    if (e.status === 409) return POR_CODIGO['ya_validada'];
  }
  return 'No se pudo completar. Vuelve a intentarlo: el pago no se aplica dos veces.';
}

@Injectable({ providedIn: 'root' })
export class PagosPorValidarApi {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/admin/pagos';

  async listar(marcaId?: string | null): Promise<CapturaPorValidar[]> {
    const url = marcaId ? `${this.base}/por-validar?marcaId=${encodeURIComponent(marcaId)}` : `${this.base}/por-validar`;
    const r = await firstValueFrom(this.http.get<CapturaPorValidar[] | { items?: CapturaPorValidar[] }>(url));
    return Array.isArray(r) ? r : (r.items ?? []);
  }

  /** La imagen privada: solo la sirve el CRM con la sesión, por eso se trae como archivo y no como `src`. */
  archivo(id: string): Promise<Blob> {
    return firstValueFrom(this.http.get(`${this.base}/capturas/${encodeURIComponent(id)}/archivo`, { responseType: 'blob' }));
  }

  /** Reintentar con la misma `clave` no valida dos veces. */
  validar(id: string, clave: string, nota?: string): Promise<unknown> {
    const cuerpo = nota?.trim() ? { nota: nota.trim() } : {};
    return firstValueFrom(
      this.http.post(`${this.base}/capturas/${encodeURIComponent(id)}/validar`, cuerpo, { headers: { 'Idempotency-Key': clave } }),
    );
  }

  rechazar(id: string, motivo: string, clave: string): Promise<unknown> {
    return firstValueFrom(
      this.http.post(`${this.base}/capturas/${encodeURIComponent(id)}/rechazar`, { motivo: motivo.trim() }, { headers: { 'Idempotency-Key': clave } }),
    );
  }
}
