import { Injectable, inject, signal } from '@angular/core';
import { Api } from '../api/api';
import { apiCheckinScanLotePost } from '../api/fn/operations/api-checkin-scan-lote-post';
import { apiCheckinScanPost } from '../api/fn/operations/api-checkin-scan-post';
import { ScanResult } from '../api/models/scan-result';
import { EscaneoLocal, EscaneoPendiente, abrirDb } from './db';

/**
 * Cola de escaneos del dispositivo.
 *
 * La regla dura: **cada escaneo se guarda antes de intentar enviarlo.** Cerrar
 * la app a mitad de la cola no puede perder ingresos, y en la puerta la app se
 * cierra sola más de lo que uno quisiera.
 */
@Injectable({ providedIn: 'root' })
export class ColaEscaneos {
  private readonly api = inject(Api);

  /** Cuántos escaneos esperan envío. Se muestra en la pantalla de la puerta. */
  readonly pendientes = signal(0);

  /** `false` si IndexedDB no está disponible: hay que avisarlo en pantalla. */
  readonly persiste = signal(true);

  /** Respaldo en memoria cuando no hay IndexedDB. Se pierde al cerrar. */
  private readonly enMemoria: EscaneoPendiente[] = [];
  private readonly escaneadosEnMemoria = new Map<string, EscaneoLocal>();

  private sincronizando = false;

  async iniciar(): Promise<void> {
    try {
      await abrirDb();
      this.persiste.set(true);
    } catch {
      this.persiste.set(false);
    }
    await this.contar();
  }

  /** Guarda el escaneo. Devuelve cuando ya está en disco, no antes. */
  async encolar(token: string, dispositivoId: string, escaneadoEn: string): Promise<void> {
    const pendiente: EscaneoPendiente = { token, dispositivoId, escaneadoEn, intentos: 0 };

    if (this.persiste()) {
      try {
        const db = await abrirDb();
        await db.add('cola', pendiente);
      } catch {
        this.persiste.set(false);
        this.enMemoria.push(pendiente);
      }
    } else {
      this.enMemoria.push(pendiente);
    }

    await this.contar();
  }

  /** Lo que este dispositivo ya dejó pasar. Es lo que da el amarillo sin red. */
  async escaneoLocalDe(ticketId: string): Promise<EscaneoLocal | undefined> {
    if (!this.persiste()) return this.escaneadosEnMemoria.get(ticketId);
    try {
      const db = await abrirDb();
      return await db.get('escaneados', ticketId);
    } catch {
      return this.escaneadosEnMemoria.get(ticketId);
    }
  }

  async registrarLocal(entrada: EscaneoLocal): Promise<void> {
    this.escaneadosEnMemoria.set(entrada.ticketId, entrada);
    if (!this.persiste()) return;
    try {
      const db = await abrirDb();
      await db.put('escaneados', entrada);
    } catch {
      this.persiste.set(false);
    }
  }

  /**
   * Envía un escaneo suelto. Devuelve el veredicto del servidor, que **manda**
   * sobre el local: otro dispositivo pudo dejar pasar a esa persona antes.
   * `null` si no hubo respuesta; el escaneo sigue en la cola.
   */
  async enviarUno(token: string, dispositivoId: string, escaneadoEn: string): Promise<ScanResult | null> {
    if (!navigator.onLine) return null;
    try {
      const resultado = await this.api.invoke(apiCheckinScanPost, {
        body: { token, dispositivoId, escaneadoEn },
      });
      await this.quitarDeCola(token);
      // Sin esto el contador de la puerta sube y nunca baja, y quien escanea
      // cree que nada se está enviando.
      await this.contar();
      return resultado;
    } catch {
      return null;
    }
  }

  /** Vacía la cola contra `/scan/lote`. Se llama al recuperar red. */
  async sincronizar(): Promise<ScanResult[]> {
    if (this.sincronizando || !navigator.onLine) return [];
    this.sincronizando = true;

    try {
      const pendientes = await this.leerPendientes();
      if (pendientes.length === 0) return [];

      const resultados = await this.api.invoke(apiCheckinScanLotePost, {
        body: pendientes.map(({ token, dispositivoId, escaneadoEn }) => ({
          token,
          dispositivoId,
          escaneadoEn,
        })),
      });

      await this.quitarEnviados(pendientes, resultados ?? []);
      return resultados ?? [];
    } catch {
      return [];
    } finally {
      this.sincronizando = false;
      await this.contar();
    }
  }

  private async leerPendientes(): Promise<EscaneoPendiente[]> {
    if (!this.persiste()) return [...this.enMemoria];
    try {
      const db = await abrirDb();
      return await db.getAll('cola');
    } catch {
      return [...this.enMemoria];
    }
  }

  /**
   * `ScanResult.token` es opcional en el contrato, así que si no viene se cae
   * al orden del arreglo, que el servidor debe respetar. Pedido abierto a P2
   * para volverlo obligatorio y quitar esta ambigüedad.
   */
  private async quitarEnviados(enviados: EscaneoPendiente[], resultados: ScanResult[]): Promise<void> {
    const porToken = new Map(resultados.filter((r) => r.token).map((r) => [r.token!, r]));

    for (const [indice, pendiente] of enviados.entries()) {
      const resultado = porToken.get(pendiente.token) ?? resultados[indice];
      if (!resultado) continue; // sin confirmación: se reintenta en la próxima
      await this.quitarDeCola(pendiente.token, pendiente.id);
    }
  }

  private async quitarDeCola(token: string, id?: number): Promise<void> {
    const indice = this.enMemoria.findIndex((e) => e.token === token);
    if (indice >= 0) this.enMemoria.splice(indice, 1);

    if (!this.persiste()) return;
    try {
      const db = await abrirDb();
      if (id !== undefined) {
        await db.delete('cola', id);
      } else {
        for (const e of await db.getAll('cola')) {
          if (e.token === token && e.id !== undefined) await db.delete('cola', e.id);
        }
      }
    } catch {
      /* se reintenta en la próxima sincronización */
    }
  }

  private async contar(): Promise<void> {
    this.pendientes.set((await this.leerPendientes()).length);
  }
}
