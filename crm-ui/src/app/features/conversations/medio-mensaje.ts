import { Component, computed, input, signal } from '@angular/core';
import type { MensajeBandeja } from '../../core/conversaciones/bandeja-api';
import { Dialogo } from '../../shared/ui/dialogo';
import { medioDeMensaje, urlDeMedio } from './presentacion';

/**
 * El archivo de un mensaje ENTRANTE en la conversación (spec 048): imagen y sticker como imagen, video y audio con sus
 * controles, documento como enlace con su nombre. El navegador lo pide al CRM con la misma sesión (`/api/bandeja/…/medio`),
 * y solo cuando el mensaje se acerca a la pantalla (`loading="lazy"`, `preload` mínimo). Si Meta ya no lo tiene, dice
 * «Ya no está disponible» y deja la etiqueta de siempre. La leyenda la pone quien lo usa, debajo.
 */
@Component({
  selector: 'app-medio-mensaje',
  imports: [Dialogo],
  template: `
    @if (medio(); as md) {
      @if (fallo()) {
        <p class="no-disponible" role="status">Ya no está disponible</p>
      } @else {
        @switch (md.tipo) {
          @case ('imagen') {
            <button type="button" class="ampliar" (click)="ampliada.set(true)" aria-label="Ver la imagen grande">
              <img class="miniatura" [src]="url()" [alt]="alt()" loading="lazy" (error)="fallo.set(true)" />
            </button>
          }
          @case ('sticker') {
            <img class="sticker" [src]="url()" alt="Sticker enviado por la persona" loading="lazy" (error)="fallo.set(true)" />
          }
          @case ('video') {
            <video class="video" controls preload="metadata" [src]="url()" (error)="fallo.set(true)"></video>
          }
          @case ('audio') {
            <audio class="audio" controls preload="none" [src]="url()" (error)="fallo.set(true)"></audio>
          }
          @case ('documento') {
            <a class="documento" [href]="url()" [attr.download]="md.nombre ?? ''" target="_blank" rel="noopener">
              Descargar {{ md.nombre ?? 'el documento' }}
            </a>
          }
        }
      }
      @if (ampliada()) {
        <app-dialogo titulo="Imagen" (cerrar)="ampliada.set(false)">
          <img class="grande" [src]="url()" [alt]="alt()" />
          <button type="button" class="cerrar" data-foco (click)="ampliada.set(false)">Cerrar</button>
        </app-dialogo>
      }
    }
  `,
  styles: `
    :host { display: block; }
    .ampliar { display: block; min-width: 2.75rem; min-height: 2.75rem; padding: 0; border: 0; background: none; cursor: pointer; border-radius: var(--r-md); }
    .ampliar:focus-visible, .documento:focus-visible { outline: 2px solid var(--acento-texto); outline-offset: 2px; }
    .miniatura { display: block; max-width: min(15rem, 100%); height: auto; border-radius: var(--r-md); }
    .sticker { display: block; width: 7.5rem; height: auto; }
    .video { display: block; max-width: min(20rem, 100%); border-radius: var(--r-md); }
    .audio { display: block; max-width: 100%; }
    .documento { display: inline-flex; align-items: center; min-height: 2.75rem; color: var(--acento-texto); text-decoration: underline; overflow-wrap: anywhere; }
    .no-disponible { margin: 0; font-size: var(--fs-sm); color: var(--texto-sec); font-style: italic; }
    .grande { display: block; max-width: 100%; max-height: 70dvh; margin: 0 auto; object-fit: contain; }
    .cerrar { min-height: 2.75rem; align-self: flex-end; }
  `,
})
export class MedioMensaje {
  readonly conversacionId = input.required<string>();
  readonly mensaje = input.required<MensajeBandeja>();
  /** La leyenda, para el texto alternativo de la imagen. */
  readonly leyenda = input<string | null>(null);

  protected readonly fallo = signal(false);
  protected readonly ampliada = signal(false);
  protected readonly medio = computed(() => medioDeMensaje(this.mensaje()));
  protected readonly url = computed(() => urlDeMedio(this.conversacionId(), this.mensaje().message_id));
  protected readonly alt = computed(() => this.leyenda() ?? 'Imagen enviada por la persona');
}
