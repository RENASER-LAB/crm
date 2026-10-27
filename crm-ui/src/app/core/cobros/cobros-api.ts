import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

/** Una cuenta de cobro (specs/018). Nunca trae secretos: solo el NOMBRE del secreto con las credenciales. */
export interface CuentaCobro {
  id: string;
  proveedor: string;
  alias: string;
  referenciaCredenciales: string;
  datosAbono: string | null;
  activa: boolean;
  vigenteDesde: string;
  vigenteHasta: string | null;
  /** La ruta que hay que poner como webhook en la pasarela; se le antepone el dominio del CRM. */
  urlAviso: string;
}

export interface Cobros {
  proveedoresDisponibles: string[];
  cuentas: CuentaCobro[];
}

export interface CuentaNueva {
  proveedor: string;
  alias: string;
  referenciaCredenciales: string;
  datosAbono: string | null;
}

const BASE = '/api/admin/cobros';

/** El error del CRM en llano (viene en español en `detail`); si no, uno general. */
export function mensajeDeCobro(e: unknown): string {
  if (e instanceof HttpErrorResponse) {
    const detalle = (e.error as { detail?: unknown } | null)?.detail;
    if (typeof detalle === 'string' && detalle.trim()) return detalle;
    if (e.status === 0) return 'No hay conexión con el servidor.';
  }
  return 'No se pudo guardar la cuenta de cobro. Vuelve a intentarlo.';
}

@Injectable({ providedIn: 'root' })
export class CobrosApi {
  private readonly http = inject(HttpClient);

  listar(): Promise<Cobros> {
    return firstValueFrom(this.http.get<Cobros>(BASE));
  }

  /** Activa una cuenta nueva; la anterior queda en el historial y sigue recibiendo los avisos de sus órdenes. */
  activar(cuenta: CuentaNueva): Promise<CuentaCobro> {
    return firstValueFrom(this.http.post<CuentaCobro>(`${BASE}/cuentas`, cuenta));
  }
}
