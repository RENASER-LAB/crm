import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import type { BienvenidaArchivo, BienvenidaGuardar, BienvenidaPaso, BienvenidaVista } from '../api';

export type { BienvenidaArchivo, BienvenidaGuardar, BienvenidaPaso, BienvenidaVista };

export type DuenoBienvenida = 'campana' | 'evento';
export type TipoPaso = BienvenidaPaso['tipo'];
export type OrdenBienvenida = NonNullable<BienvenidaGuardar['orden']>;

const BASE = '/api/admin/bienvenidas';

/** El error del CRM en llano (viene en español en `detail`/`message`); si no, uno general. */
export function mensajeDeBienvenida(e: unknown, respaldo = 'No se pudo guardar la bienvenida. Vuelve a intentarlo.'): string {
  if (e instanceof HttpErrorResponse) {
    if (e.status === 0) return 'No hay conexión con el servidor.';
    const cuerpo = e.error as { detail?: unknown; message?: unknown } | null;
    for (const t of [cuerpo?.detail, cuerpo?.message]) if (typeof t === 'string' && t.trim()) return t;
  }
  return respaldo;
}

/** La bienvenida «Al confirmarse» de una campaña, o la de respaldo de un evento (specs/019). */
@Injectable({ providedIn: 'root' })
export class BienvenidaApi {
  private readonly http = inject(HttpClient);

  /** `null` si todavía no tiene (el CRM responde 404). */
  async obtener(dueno: DuenoBienvenida, id: string): Promise<BienvenidaVista | null> {
    try {
      return await firstValueFrom(this.http.get<BienvenidaVista>(`${BASE}/${dueno}/${id}`));
    } catch (e) {
      if (e instanceof HttpErrorResponse && e.status === 404) return null;
      throw e;
    }
  }

  guardar(dueno: DuenoBienvenida, id: string, cuerpo: BienvenidaGuardar): Promise<BienvenidaVista> {
    return firstValueFrom(this.http.put<BienvenidaVista>(`${BASE}/${dueno}/${id}`, cuerpo));
  }

  async borrar(dueno: DuenoBienvenida, id: string): Promise<void> {
    await firstValueFrom(this.http.delete<void>(`${BASE}/${dueno}/${id}`));
  }

  subir(tipo: Exclude<TipoPaso, 'TEXTO'>, archivo: File): Promise<BienvenidaArchivo> {
    const datos = new FormData();
    datos.append('tipo', tipo);
    datos.append('archivo', archivo, archivo.name);
    return firstValueFrom(this.http.post<BienvenidaArchivo>(`${BASE}/archivos`, datos));
  }
}
