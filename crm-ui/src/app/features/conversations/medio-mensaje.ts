import { Component, computed, input, signal } from '@angular/core';
import type { MensajeBandeja } from '../../core/conversaciones/bandeja-api';
import { Icono } from '../../shared/icono';
import { FotoGrande } from './foto-grande';
import { NotaDeVoz } from './nota-de-voz';
import { medioDeMensaje, urlDeMedio } from './presentacion';

/**
 * El archivo de un mensaje ENTRANTE en la conversación (spec 048): imagen y sticker como imagen, video con sus controles,
 * audio como nota de voz, documento como una tarjeta con su nombre que lo descarga. El navegador lo pide al CRM con la misma sesión (`/api/bandeja/…/medio`),
 * y solo cuando el mensaje se acerca a la pantalla (`loading="lazy"`, `preload` mínimo). Las fotos y los videos guardan su sitio desde
 * antes de cargar: los mensajes no se mueven. Si Meta ya no lo tiene, dice «Ya no está disponible»; con cualquier otro fallo se puede
 * reintentar, y al volver internet se reintenta solo. La leyenda la pone quien lo usa, debajo.
 */
@Component({
  selector: 'app-medio-mensaje',
  host: { '(window:online)': "fallo() === 'red' && reintentar()", '[class.a-la-vista]': "!fallo() && (medio()?.tipo === 'imagen' || medio()?.tipo === 'video')" },
  imports: [FotoGrande, Icono, NotaDeVoz],
  template: `
    @if (medio(); as md) {
      @if (fallo(); as f) {
        <p class="no-disponible" role="status">
          @switch (f) {
            @case ('no-esta') { Ya no está disponible }
            @case ('revisando') { Cargando… }
            @default { <span>No se pudo cargar</span><button type="button" (click)="reintentar()">Reintentar</button> }
          }
        </p>
      } @else {
        @switch (md.tipo) {
          @case ('imagen') {
            <button type="button" class="ampliar" (click)="ampliada.set(true)" aria-label="Ver la imagen grande">
              <img class="miniatura" [class.cargada]="cargada()" [src]="url()" [alt]="alt()" loading="lazy" (load)="cargada.set(true)" (error)="alFallar()" />
            </button>
          }
          @case ('sticker') {
            <img class="sticker" [src]="url()" alt="Sticker enviado por la persona" loading="lazy" (error)="alFallar()" />
          }
          @case ('video') {
            <video class="video" controls preload="metadata" [src]="url()" (error)="alFallar()"></video>
          }
          @case ('audio') {
            <app-nota-de-voz [url]="url()" (fallo)="alFallar()" />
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
        <app-foto-grande [url]="url()" [alt]="alt()" (cerrar)="ampliada.set(false)" />
      }
    }
  `,
  styles: `
    :host { display: block; }
    .ampliar { display: block; min-width: 2.75rem; min-height: 2.75rem; margin: -3px -6px 4px; padding: 0; border: 0; background: none; cursor: pointer; border-radius: 0.375rem; }
    .ampliar, .video { width: 15rem; max-width: calc(100% + 12px); aspect-ratio: 4 / 5; background: color-mix(in srgb, var(--texto) 8%, transparent); overflow: hidden; }
    .ampliar:focus-visible, .documento:focus-visible { outline: 2px solid var(--acento-texto); outline-offset: 2px; }
    .miniatura { display: block; width: 100%; height: 100%; object-fit: cover; opacity: 0; transition: opacity 150ms var(--ease-out); }
    .miniatura.cargada { opacity: 1; }
    .sticker { display: block; width: 7.5rem; height: 7.5rem; object-fit: contain; }
    .video { display: block; max-width: 100%; border-radius: 0.375rem; background: #000; }
    .documento { display: flex; align-items: center; gap: 0.75rem; min-width: 13.8rem; padding: 0.375rem 0.25rem; color: var(--texto); text-decoration: none; }
    .hoja-doc { display: grid; place-items: center; flex: none; width: 2.625rem; height: 2.875rem; border-radius: 0.56rem; background: #b42318; color: #fff; }
    .hoja-doc app-icono { width: 1.5rem; height: 1.5rem; }
    .datos { display: grid; min-width: 0; }
    .datos b { font-weight: 600; overflow-wrap: anywhere; }
    .datos span { font-size: var(--fs-xs); color: var(--texto-sec); }
    .documento:hover .datos span { text-decoration: underline; }
    .no-disponible { display: flex; flex-wrap: wrap; align-items: center; gap: 0.25rem 0.75rem; margin: 0; font-size: var(--fs-sm); color: var(--texto-sec); font-style: italic; }
    .no-disponible button { min-height: 2.75rem; padding: 0 1rem; border: 1px solid var(--borde-fuerte); border-radius: var(--r-full); background: none; color: var(--acento-texto); font-size: var(--fs-sm); font-weight: 600; }
  `,
})
export class MedioMensaje {
  readonly conversacionId = input.required<string>();
  readonly mensaje = input.required<MensajeBandeja>();
  /** La leyenda, para el texto alternativo de la imagen. */
  readonly leyenda = input<string | null>(null);

  /** `no-esta`: Meta ya no tiene el archivo. `red`: lo demás, que puede arreglarse solo. */
  protected readonly fallo = signal<'revisando' | 'no-esta' | 'red' | null>(null);
  protected readonly cargada = signal(false);
  protected readonly ampliada = signal(false);
  protected readonly medio = computed(() => medioDeMensaje(this.mensaje()));
  protected readonly url = computed(() => urlDeMedio(this.conversacionId(), this.mensaje().message_id));
  /** «PDF · »: el tipo del documento, por su nombre. */
  protected readonly extension = computed(() => {
    const e = this.medio()?.nombre?.match(/\.([a-z0-9]{2,5})$/i)?.[1];
    return e ? `${e.toUpperCase()} · ` : '';
  });
  /** Ni una imagen ni un audio dicen por qué no cargaron: se pregunta, sin bajar el archivo. */
  protected async alFallar(): Promise<void> {
    if (this.fallo()) return;
    this.fallo.set('revisando');
    const corte = new AbortController();
    const estado = await fetch(this.url(), { signal: corte.signal }).then((r) => r.status, () => 0);
    corte.abort();
    this.fallo.set(estado === 404 || estado === 410 ? 'no-esta' : 'red');
  }

  protected reintentar(): void {
    this.cargada.set(false);
    this.fallo.set(null);
  }

  protected readonly alt = computed(() => this.leyenda() ?? 'Imagen enviada por la persona');
}
