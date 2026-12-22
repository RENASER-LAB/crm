import { Injectable, inject, signal } from '@angular/core';
import { Api } from '../../core/api/api';
import { apiBandejaConversacionesGet } from '../../core/api/fn/operations/api-bandeja-conversaciones-get';
import type { NoLeidasDeCuenta } from '../../core/api/models/no-leidas-de-cuenta';

/** Cuántos chats de una cuenta faltan leer y cuántos esperan a una persona. */
export interface Conteo {
  sinLeer: number;
  esperan: number;
}
const NADA: Conteo = { sinLeer: 0, esperan: 0 };

/**
 * Lo pendiente de cada WhatsApp y de cada cuenta de red, para que lo urgente se vea aunque se esté mirando otro.
 *
 * Los números vienen con cada página de la lista, pero el bot solo cuenta las cuentas del canal que se le pidió: con un WhatsApp
 * abierto no vienen los de Instagram, y al revés. Para esas, `contar()` pide aparte una página de un solo chat, sin filtros.
 */
@Injectable()
export class ConteoCuentas {
  private readonly api = inject(Api);
  readonly porCuenta = signal<Readonly<Record<string, Conteo>>>({});
  private pidiendo = false;

  de(id: string): Conteo {
    return this.porCuenta()[id] ?? NADA;
  }

  /** `cubiertas`: de qué cuentas habla esa página, o nulo si es de todas. Las que no vienen es que no tienen nada pendiente. */
  anotar(filas: readonly NoLeidasDeCuenta[], cubiertas: readonly string[] | null): void {
    const nuevo: Record<string, Conteo> = cubiertas ? { ...this.porCuenta() } : {};
    for (const id of cubiertas ?? []) delete nuevo[id];
    for (const f of filas) nuevo[f.cuentaId] = { sinLeer: f.no_leidas, esperan: f.esperan ?? 0 };
    this.porCuenta.set(nuevo);
  }

  /** Lo pendiente de todas las cuentas. Si falla, queda lo último que se supo: un cero falso haría creer que nadie espera. */
  async contar(): Promise<void> {
    if (this.pidiendo) return;
    this.pidiendo = true;
    try {
      const pagina = await this.api.invoke(apiBandejaConversacionesGet, { archivadas: false, limit: 1 });
      this.anotar(pagina.no_leidas_por_cuenta ?? [], null);
    } catch {
      // Sin conexión ya lo dice la lista.
    } finally {
      this.pidiendo = false;
    }
  }
}
