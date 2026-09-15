import { Injectable, inject } from '@angular/core';
import { Api } from '../api/api';
import { apiCheckinClavePublicaGet } from '../api/fn/operations/api-checkin-clave-publica-get';
import { abrirDb } from './db';
import { VerificadorTicket } from './verificador-ticket';

const CLAVE_GUARDADA = 'clavePublica';

/**
 * Clave pública del servidor para verificar tickets sin red.
 *
 * Se descarga con red y se guarda en IndexedDB. Si el primer arranque del día
 * es sin red y nunca se guardó, no hay forma de validar nada: eso se dice en
 * pantalla, no se falla en silencio.
 */
@Injectable({ providedIn: 'root' })
export class ClavePublicaStore {
  private readonly api = inject(Api);
  private readonly verificador = inject(VerificadorTicket);

  /** `true` si quedó una clave utilizable, venga de la red o del caché. */
  async asegurar(): Promise<boolean> {
    const guardada = await this.leerGuardada();

    // Con red se refresca siempre: si P2 rota la clave, el escáner la toma.
    const fresca = await this.descargar();
    const elegida = fresca ?? guardada;
    if (!elegida) return false;

    try {
      await this.verificador.cargarClave(elegida);
    } catch {
      return false;
    }

    if (fresca && fresca !== guardada) await this.guardar(fresca);
    return true;
  }

  private async descargar(): Promise<string | null> {
    if (!navigator.onLine) return null;
    try {
      const respuesta = await this.api.invoke(apiCheckinClavePublicaGet, {});
      return respuesta?.publicKey ?? null;
    } catch {
      return null;
    }
  }

  private async leerGuardada(): Promise<string | null> {
    try {
      const db = await abrirDb();
      return ((await db.get('config', CLAVE_GUARDADA)) as string | undefined) ?? null;
    } catch {
      return null;
    }
  }

  private async guardar(clave: string): Promise<void> {
    try {
      const db = await abrirDb();
      await db.put('config', clave, CLAVE_GUARDADA);
    } catch {
      /* sin almacenamiento: se seguirá pidiendo por red en cada arranque */
    }
  }
}
