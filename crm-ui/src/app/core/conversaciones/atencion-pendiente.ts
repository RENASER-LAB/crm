import { DOCUMENT } from '@angular/common';
import { DestroyRef, Injectable, computed, effect, inject, signal } from '@angular/core';
import { Title } from '@angular/platform-browser';
import { Sesion } from '../auth/sesion';
import type { ConversacionBandeja } from '../api/models/conversacion-bandeja';
import { BandejaApi } from './bandeja-api';

/**
 * Cada cuánto se pregunta: 5 s, para que quien escribe y queda esperando aparezca en el contador
 * en menos de 10 s (SC-005). Es una consulta pequeña: el CRM la resuelve con una sola llamada al bot.
 */
export const SONDEO_ATENCION_MS = 5_000;

/** Cuántas de las que esperan se traen para la campana: las más recientes. */
export const MUESTRA_CAMPANA = 10;

/** «Renaser CRM» → «(3) Renaser CRM»; con más de 99, «(99+)»; con 0 vuelve al título limpio. Nunca apila prefijos. */
export function tituloConContador(titulo: string, pendientes: number): string {
  const base = titulo.replace(/^\(\d+\+?\)\s/, '');
  if (pendientes <= 0) return base;
  return `(${pendientes > 99 ? '99+' : pendientes}) ${base}`;
}

/**
 * Cuántas conversaciones esperan a una persona ahora mismo, según el bot nuevo
 * (`/api/bandeja/pendientes`, spec 011). Lo leen el globo del menú, el menú del móvil, la campana
 * y el «(N)» de la pestaña: todos usan `total()` y no saben de dónde sale.
 *
 * Existe porque el equipo no vive mirando Conversaciones: con el contador se entera desde cualquier
 * otra parte de la consola, a tiempo de contestar dentro de la ventana de 24 h.
 *
 * Solo pregunta con la pestaña visible y la sesión abierta; al volver a la pestaña pregunta enseguida.
 * Si el bot no responde, el número se queda como estaba y `sinConexion()` lo dice: un cero falso
 * haría creer que nadie espera.
 */
@Injectable({ providedIn: 'root' })
export class AtencionPendiente {
  private readonly bandeja = inject(BandejaApi);
  private readonly sesion = inject(Sesion);
  private readonly titulo = inject(Title);
  private readonly documento = inject(DOCUMENT);
  private readonly destruir = inject(DestroyRef);

  private readonly cuenta = signal(0);
  private readonly hayMas = signal(false);

  /** Cuántas esperan. Si el bot dice que hay más de 100, vale 100 y el contador pinta «99+». */
  readonly total = computed(() => (this.hayMas() ? Math.max(100, this.cuenta()) : this.cuenta()));
  /** Las más recientes de las que esperan, para la campana. */
  readonly items = signal<ConversacionBandeja[]>([]);
  /** La última consulta no llegó al bot: el número puede estar viejo. */
  readonly sinConexion = signal(false);
  /** Ya hubo al menos una respuesta del bot. */
  readonly listo = signal(false);

  private iniciado = false;
  private turno = 0;

  constructor() {
    effect(() => this.titulo.setTitle(tituloConContador(this.titulo.getTitle(), this.total())));
    effect(() => {
      if (!this.sesion.activa()) {
        this.cuenta.set(0);
        this.hayMas.set(false);
        this.items.set([]);
        this.sinConexion.set(false);
      }
    });
  }

  /** Empieza a sondear. Lo llama el armazón una vez; llamarlo de nuevo no duplica. */
  iniciar(): void {
    if (this.iniciado) return;
    this.iniciado = true;
    void this.consultar();

    const reloj = setInterval(() => void this.consultar(), SONDEO_ATENCION_MS);
    // Al volver a la pestaña se pregunta enseguida, sin esperar al siguiente turno.
    const alVolver = () => void this.consultar();
    this.documento.addEventListener('visibilitychange', alVolver);
    this.destruir.onDestroy(() => {
      clearInterval(reloj);
      this.documento.removeEventListener('visibilitychange', alVolver);
    });
  }

  /**
   * Una consulta, si toca. Conversaciones la llama al tomar, devolver o resolver para que el
   * número baje sin esperar al siguiente turno. Una respuesta que llega después de otra más nueva
   * se descarta.
   */
  async consultar(): Promise<void> {
    if (this.documento.visibilityState !== 'visible' || !this.sesion.activa()) return;
    const mio = ++this.turno;
    try {
      const r = await this.bandeja.pendientes(MUESTRA_CAMPANA);
      if (mio !== this.turno) return;
      this.cuenta.set(Math.max(0, Number(r?.total ?? 0) || 0));
      this.hayMas.set(r?.hayMas === true);
      this.items.set(Array.isArray(r?.items) ? r.items : []);
      this.sinConexion.set(false);
      this.listo.set(true);
    } catch {
      if (mio !== this.turno) return;
      // Bot caído, credencial vencida o sin red: se conserva lo último y se avisa.
      this.sinConexion.set(true);
    }
  }
}
