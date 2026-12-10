import { Component, inject, input, linkedSignal, output, signal } from '@angular/core';
import {
  ETIQUETA_ESTADO_TESTIMONIO, ETIQUETA_PERMISO, Testimonio, TestimoniosApi, errorDeTestimonio, nombreVisible,
} from '../../core/testimonios/testimonios-api';
import { Etiqueta } from '../../shared/ui/etiqueta';

/**
 * Un testimonio del banco (spec 044, G8): su resumen, el video (el enlace firmado se pide solo al verlo: dura 15 minutos),
 * la transcripción que se corrige a mano y «Retirar». Nunca lleva teléfono, y el anónimo no lleva ni el nombre.
 */
@Component({
  selector: 'app-tarjeta-testimonio',
  imports: [Etiqueta],
  template: `
    <article class="tarjeta" [attr.data-testimonio]="t().id">
      <header class="cabeza">
        <b>{{ nombre() }}</b>
        <app-etiqueta [texto]="permiso()" [tono]="t().permiso === 'SIN_PERMISO' ? 'aviso' : 'ok'" />
        <app-etiqueta [texto]="estado()" />
      </header>
      <p class="muted">{{ t().marcaNombre }}{{ t().campanaNombre ? ' · ' + t().campanaNombre : '' }}{{ t().programa ? ' · ' + t().programa : '' }}</p>
      <p class="resumen">{{ t().resumen }}</p>

      @if (t().tieneArchivo) {
        @if (enlace(); as url) {
          <video controls preload="metadata" [attr.src]="url"></video>
        } @else {
          <button type="button" (click)="verVideo()" [disabled]="ocupado()">Ver video</button>
        }
      }

      <label class="campo">Transcripción
        <textarea rows="3" [value]="texto()" (input)="texto.set($any($event.target).value); guardada.set(false)"></textarea>
      </label>
      <div class="fila">
        <button type="button" (click)="guardarTranscripcion()" [disabled]="ocupado() || texto() === (t().transcripcion ?? '')">Guardar transcripción</button>
        @if (guardada()) { <span class="ok" role="status">Guardada.</span> }
        @if (confirmando()) {
          <span role="group" aria-label="Confirmar">Se borra el video a los 7 días. ¿Retirar?</span>
          <button type="button" (click)="confirmando.set(false)">No</button>
          <button type="button" class="primary" (click)="retirar()" [disabled]="ocupado()">Sí, retirar</button>
        } @else {
          <button type="button" (click)="confirmando.set(true)" [disabled]="ocupado()">Retirar</button>
        }
      </div>
      @if (error(); as e) { <p class="error" role="alert">{{ e }}</p> }
    </article>
  `,
  styles: `
    :host { display: block; }
    .tarjeta { display: grid; gap: var(--e-2); padding: var(--e-3); border: 1px solid var(--borde); border-radius: var(--r-md); }
    p { margin: 0; }
    .cabeza, .fila { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .resumen { overflow-wrap: anywhere; }
    video { width: 100%; max-height: 18rem; border-radius: var(--r-sm); background: #000; }
    .campo { display: grid; gap: 0.25rem; font-size: var(--fs-sm); }
    .ok { color: var(--ok-texto); }
    .error { color: var(--peligro); }
  `,
})
export class TarjetaTestimonio {
  private readonly api = inject(TestimoniosApi);

  readonly t = input.required<Testimonio>();
  /** Cambió (nueva revisión) o se retiró: la lista lo refleja sin volver a pedirla. */
  readonly cambiado = output<Testimonio>();
  readonly retirado = output<string>();

  protected readonly enlace = signal<string | null>(null);
  /** Lo que se ve en la caja: la transcripción guardada, y lo escrito mientras se corrige (si el CRM la cambia, vuelve a ella). */
  protected readonly texto = linkedSignal(() => this.t().transcripcion ?? '');
  protected readonly guardada = signal(false);
  protected readonly confirmando = signal(false);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);

  protected nombre = () => nombreVisible(this.t());
  protected permiso = () => ETIQUETA_PERMISO[this.t().permiso];
  protected estado = () => ETIQUETA_ESTADO_TESTIMONIO[this.t().estado];

  private async correr(accion: () => Promise<void>): Promise<void> {
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await accion();
    } catch (e) {
      this.error.set(errorDeTestimonio(e));
    } finally {
      this.ocupado.set(false);
    }
  }

  protected verVideo(): Promise<void> {
    return this.correr(async () => this.enlace.set((await this.api.archivo(this.t().id)).url));
  }

  protected guardarTranscripcion(): Promise<void> {
    return this.correr(async () => {
      const nuevo = await this.api.guardarTranscripcion(this.t().id, this.texto(), this.t().revision);
      this.cambiado.emit(nuevo);
      this.guardada.set(true);
    });
  }

  protected retirar(): Promise<void> {
    return this.correr(async () => {
      await this.api.revocar(this.t().id);
      this.retirado.emit(this.t().id);
    });
  }
}
