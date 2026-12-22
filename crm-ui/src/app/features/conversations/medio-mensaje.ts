import { Component, computed, input, signal } from '@angular/core';
import type { MensajeBandeja } from '../../core/conversaciones/bandeja-api';
import { Icono } from '../../shared/icono';
import { Dialogo } from '../../shared/ui/dialogo';
import { CapaDeDialogo } from './capas';
import { NotaDeVoz } from './nota-de-voz';
import { medioDeMensaje, urlDeMedio } from './presentacion';

/**
 * El archivo de un mensaje ENTRANTE en la conversación (spec 048): imagen y sticker como imagen, video con sus controles,
 * audio como nota de voz, documento como una tarjeta con su nombre que lo descarga. El navegador lo pide al CRM con la misma sesión (`/api/bandeja/…/medio`),
 * y solo cuando el mensaje se acerca a la pantalla (`loading="lazy"`, `preload` mínimo). Si Meta ya no lo tiene, dice
 * «Ya no está disponible» y deja la etiqueta de siempre. La leyenda la pone quien lo usa, debajo.
 */
@Component({
  selector: 'app-medio-mensaje',
  host: { '[class.a-la-vista]': "!fallo() && (medio()?.tipo === 'imagen' || medio()?.tipo === 'video')" },
  imports: [Dialogo, CapaDeDialogo, Icono, NotaDeVoz],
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
            <app-nota-de-voz [url]="url()" (fallo)="fallo.set(true)" />
          }
          @case ('documento') {
            <a class="documento" [href]="url()" [attr.download]="md.nombre ?? ''" target="_blank" rel="noopener">
              <span class="hoja-doc"><app-icono nombre="plantillas" /></span>
              <span class="datos"><b>{{ md.nombre ?? 'Documento' }}</b><span>{{ extension() }}Descargar</span></span>
            </a>
          }
        }
      }
      @if (ampliada()) {
        <app-dialogo appCapa titulo="Imagen" (cerrar)="ampliada.set(false)">
          <img class="grande" [src]="url()" [alt]="alt()" />
          <button type="button" class="cerrar" data-foco (click)="ampliada.set(false)">Cerrar</button>
        </app-dialogo>
      }
    }
  `,
  styles: `
    :host { display: block; }
    .ampliar { display: block; min-width: 2.75rem; min-height: 2.75rem; margin: -3px -6px 4px; padding: 0; border: 0; background: none; cursor: pointer; border-radius: 0.375rem; }
    .ampliar:focus-visible, .documento:focus-visible { outline: 2px solid var(--acento-texto); outline-offset: 2px; }
    .miniatura { display: block; width: 15rem; max-width: 100%; height: auto; border-radius: 0.375rem; }
    .sticker { display: block; width: 7.5rem; height: auto; }
    .video { display: block; max-width: min(20rem, 100%); border-radius: var(--r-md); }
    .documento { display: flex; align-items: center; gap: 0.75rem; min-width: 13.8rem; padding: 0.375rem 0.25rem; color: var(--texto); text-decoration: none; }
    .hoja-doc { display: grid; place-items: center; flex: none; width: 2.625rem; height: 2.875rem; border-radius: 0.56rem; background: #b42318; color: #fff; }
    .hoja-doc app-icono { width: 1.5rem; height: 1.5rem; }
    .datos { display: grid; min-width: 0; }
    .datos b { font-weight: 600; overflow-wrap: anywhere; }
    .datos span { font-size: var(--fs-xs); color: var(--texto-sec); }
    .documento:hover .datos span { text-decoration: underline; }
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
  /** «PDF · »: el tipo del documento, por su nombre. */
  protected readonly extension = computed(() => {
    const e = this.medio()?.nombre?.match(/\.([a-z0-9]{2,5})$/i)?.[1];
    return e ? `${e.toUpperCase()} · ` : '';
  });
  protected readonly alt = computed(() => this.leyenda() ?? 'Imagen enviada por la persona');
}
