import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { Icono } from '../../../shared/icono';
import { BurbujaChat } from '../burbuja-chat';
import { esPorLaVentana } from '../presentacion';
import { ArchivoEnCamino, comoMensaje, etiquetaDeArchivo } from './en-camino';

/**
 * Un archivo que está subiendo o saliendo, al final de los mensajes (spec 053). Es la misma burbuja que quedará en el hilo, con lo que falta
 * encima: el avance y la ✕ mientras sube, y «Reintentar» si no salió.
 */
@Component({
  selector: 'app-archivo-en-camino',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [BurbujaChat, Icono],
  host: { '[class.de-vista]': 'deVista()' },
  template: `
    @let a = archivo();
    <app-burbuja-chat [mensaje]="mensaje()" [conversacionId]="conversacionId()" [primera]="primera()" [attr.aria-busy]="subiendo()">
      <!-- Un sticker no se sube: con el reloj de la hora basta. -->
      @if (subiendo() && a.datos.clase !== 'sticker') {
        <span class="subida">
          <button type="button" (click)="cancelar.emit()" [attr.aria-label]="'Cancelar: ' + etiqueta()" title="Cancelar">
            <svg viewBox="0 0 48 48" aria-hidden="true"><circle cx="24" cy="24" r="21" /><circle class="va" cx="24" cy="24" r="21" pathLength="100" [attr.stroke-dashoffset]="100 - avance()" /></svg>
            <app-icono nombre="cerrar" />
          </button>
          <span class="sr-only" role="progressbar" [attr.aria-label]="'Subiendo: ' + etiqueta()" aria-valuemin="0" aria-valuemax="100" [attr.aria-valuenow]="avance()"></span>
        </span>
      }
    </app-burbuja-chat>
    @if (a.estado === 'fallo') {
      <div class="fallo" role="alert">
        <!-- Que pasaron las 24 horas lo dice la tarjeta de abajo. -->
        @if (!(vencida() && porLaVentana())) { <p>{{ a.motivo }}</p> }
        <button type="button" (click)="cancelar.emit()">Quitar</button>
        @if (vencida()) {
          <button type="button" class="otra" (click)="plantilla.emit()" [disabled]="espera()">Elegir plantilla</button>
        } @else {
          <button type="button" class="otra" (click)="reintentar.emit()" [disabled]="espera()">Reintentar</button>
        }
      </div>
    }
  `,
  styles: `
    :host { position: relative; display: flex; flex-direction: column; align-items: flex-end; width: 100%; min-width: 0; }
    /* El avance va donde estará el botón: en medio de la foto o el video; en un audio o un documento, sobre su icono. */
    .subida { position: absolute; inset: 0; display: grid; place-items: center; pointer-events: none; }
    .subida button { position: relative; display: grid; place-items: center; width: 3.25rem; height: 3.25rem; min-height: 0; padding: 0; border: 0; border-radius: 50%; color: #fff; pointer-events: auto; transition: transform var(--dur-rapida) var(--ease-out); }
    .subida button, .subida button:hover:not(:disabled) { background: rgb(11 20 26 / 0.62); }
    .subida button:active { transform: scale(0.97); }
    .subida app-icono { width: 1.375rem; height: 1.375rem; }
    svg { position: absolute; inset: 0; width: 100%; height: 100%; transform: rotate(-90deg); }
    circle { fill: none; stroke: currentColor; stroke-width: 3; opacity: 0.28; }
    .va { opacity: 1; stroke-dasharray: 100; stroke-linecap: round; transition: stroke-dashoffset 200ms linear; }
    :host(:not(.de-vista)) .subida { inset: 0 auto 0 0; width: 2.75rem; }
    :host(:not(.de-vista)) .subida button { width: 2.75rem; height: 2.75rem; }
    :host(:not(.de-vista)) .subida button, :host(:not(.de-vista)) .subida button:hover:not(:disabled) { background: var(--chat-saliente); color: var(--chat-sec); }
    .fallo { display: flex; flex-wrap: wrap; align-items: center; justify-content: flex-end; gap: 0.375rem 0.5rem; width: 100%; margin-top: 0.375rem; }
    .fallo p { flex: 0 1 auto; max-width: 22rem; margin: 0; padding: 0.375rem 0.75rem; border-radius: 0.75rem; background: var(--mal-fondo); color: var(--mal-texto); font-size: var(--fs-sm); line-height: 1.4; }
    .fallo button { min-height: 2.75rem; border-radius: var(--r-full); background: var(--superficie); font-size: var(--fs-sm); }
    .fallo .otra { color: var(--acento-texto); font-weight: 600; }
    @media (prefers-reduced-motion: reduce) { .va { transition: none; } }
  `,
})
export class ArchivoEnCaminoChat {
  readonly archivo = input.required<ArchivoEnCamino>();
  readonly conversacionId = input.required<string>();
  /** Lleva la cola de la burbuja: la primera de las que van seguidas. */
  readonly primera = input(true);
  /** Se mandó y no se sabe si llegó. */
  readonly incierto = input(false);
  /** Hay algo por comprobar antes: todavía no se puede reintentar. */
  readonly espera = input(false);
  /** Pasaron las 24 horas: reintentar volvería a fallar. */
  readonly vencida = input(false);
  readonly ahora = input.required<number>();

  readonly cancelar = output<void>();
  readonly reintentar = output<void>();
  readonly plantilla = output<void>();

  protected readonly porLaVentana = computed(() => esPorLaVentana(this.archivo().motivo));
  protected readonly subiendo = computed(() => this.archivo().estado === 'espera' || this.archivo().estado === 'subiendo');
  protected readonly avance = computed(() => Math.round(this.archivo().avance * 100));
  protected readonly deVista = computed(() => ['image', 'video'].includes(this.archivo().datos.clase));
  protected readonly etiqueta = computed(() => etiquetaDeArchivo(this.archivo().datos));
  /** El avance no cambia el mensaje: así la foto no se vuelve a pintar con cada paso. */
  protected readonly mensaje = computed(() => comoMensaje(this.archivo(), this.incierto(), this.ahora()), {
    equal: (x, y) => x.execution === y.execution && x.occurred_at === y.occurred_at && x.message_id === y.message_id && x.content['subiendo'] === y.content['subiendo'],
  });
}
