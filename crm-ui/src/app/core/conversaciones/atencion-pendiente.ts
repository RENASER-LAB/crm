import { HttpClient } from '@angular/common/http';
import { DOCUMENT } from '@angular/common';
import { DestroyRef, Injectable, effect, inject, signal } from '@angular/core';
import { Title } from '@angular/platform-browser';
import { firstValueFrom } from 'rxjs';
import { Sesion } from '../auth/sesion';

/** Cada cuánto se pregunta. Es un aviso, no un chat: medio minuto de retraso no cambia nada. */
export const SONDEO_ATENCION_MS = 30_000;

export const URL_PENDIENTES = '/api/conversaciones?pendientes=true&size=1';

/** «Renaser CRM» → «(3) Renaser CRM»; con 0 vuelve al título limpio. Nunca apila prefijos. */
export function tituloConContador(titulo: string, pendientes: number): string {
  const base = titulo.replace(/^\(\d+\)\s/, '');
  return pendientes > 0 ? `(${pendientes}) ${base}` : base;
}

/**
 * Cuántas conversaciones necesitan a una persona ahora mismo: alguien escribió y nadie le
 * contestó, o el bot le dijo que lo pasaba al equipo. Es el mismo criterio que «Solo las que
 * necesitan respuesta» en `/conversaciones`, que lo decide el backend.
 *
 * Existe porque el equipo no vive mirando esa pantalla: con el contador en la barra y en la
 * pestaña del navegador se entera desde cualquier otra parte de la consola, y a tiempo de
 * contestar dentro de la ventana de 24 h.
 *
 * Solo pregunta con la pestaña visible y la sesión abierta: una pestaña olvidada en segundo
 * plano no tiene por qué estar llamando a la API toda la noche.
 */
@Injectable({ providedIn: 'root' })
export class AtencionPendiente {
  private readonly http = inject(HttpClient);
  private readonly sesion = inject(Sesion);
  private readonly titulo = inject(Title);
  private readonly documento = inject(DOCUMENT);
  private readonly destruir = inject(DestroyRef);

  readonly total = signal(0);

  private iniciado = false;

  constructor() {
    effect(() => this.titulo.setTitle(tituloConContador(this.titulo.getTitle(), this.total())));
    effect(() => {
      if (!this.sesion.activa()) this.total.set(0);
    });
  }

  /** Empieza a sondear. Lo llama la barra de navegación una vez; llamarlo de nuevo no duplica. */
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

  /** Una consulta, si toca. Un fallo deja el número que había: el siguiente turno lo corrige. */
  async consultar(): Promise<void> {
    if (this.documento.visibilityState !== 'visible' || !this.sesion.activa()) return;
    try {
      const r = await firstValueFrom(this.http.get<{ total?: number }>(URL_PENDIENTES));
      this.total.set(Math.max(0, Number(r?.total ?? 0) || 0));
    } catch {
      /* sin red o redespliegue: se reintenta en el siguiente turno */
    }
  }
}
