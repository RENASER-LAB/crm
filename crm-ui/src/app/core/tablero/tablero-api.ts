import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { nuevoId } from '../../shared/id';

/**
 * Tablero por campaña y por anuncio (spec 043, R28). Anuncio = variante de campaña (Q-D4); venta = etapa Cliente con los
 * ingresos de las órdenes pagadas al lado (A-06); el gasto se carga a mano en soles (A-03, Q-D6).
 */

export interface FilaTablero {
  id: string;
  nombre: string;
  /** Código `(c:…)` del anuncio; nulo en la fila de la campaña. */
  codigo?: string | null;
  leads: number;
  respuesta: number;
  /** % de leads que contestaron, 0 a 100. */
  respuestaPct: number | null;
  calientes: number;
  vip: number;
  confirmados: number;
  asistentes: number;
  citas: number;
  ventas: number;
  /** Ingresos de órdenes pagadas, en soles. */
  ingresos: number;
  /** Gasto cargado en el rango, en soles; nulo si no hay. */
  gasto: number | null;
  anuncios?: FilaTablero[];
}

export interface Tablero {
  desde: string;
  hasta: string;
  campanas: FilaTablero[];
}

export interface ConsultaTablero {
  marcaId: string;
  desde: string;
  hasta: string;
}

export interface Gasto {
  campanaId: string;
  /** Nulo: el gasto es de toda la campaña. */
  varianteId: string | null;
  dia: string;
  monto: number;
}

export function costoPorVenta(gasto: number | null, ventas: number): number | null {
  return gasto && gasto > 0 && ventas > 0 ? gasto / ventas : null;
}

export function soles(monto: number): string {
  return `S/ ${monto.toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
}

export function textoCostoPorVenta(gasto: number | null, ventas: number): string {
  if (!gasto || gasto <= 0) return 'sin gasto';
  if (ventas <= 0) return 'sin ventas';
  return soles(gasto / ventas);
}

@Injectable({ providedIn: 'root' })
export class TableroApi {
  private readonly http = inject(HttpClient);

  leer(q: ConsultaTablero): Promise<Tablero> {
    return firstValueFrom(this.http.get<Tablero>('/api/admin/tablero', { params: { marcaId: q.marcaId, desde: q.desde, hasta: q.hasta } }));
  }

  cargarGasto(g: Gasto, clave: string = nuevoId()): Promise<Gasto> {
    return firstValueFrom(this.http.put<Gasto>('/api/admin/tablero/gasto', g, { headers: { 'Idempotency-Key': clave } }));
  }
}
