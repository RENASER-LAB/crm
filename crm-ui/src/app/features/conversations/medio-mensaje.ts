import { Component, computed, inject, input, signal } from '@angular/core';
import type { MensajeBandeja } from '../../core/conversaciones/bandeja-api';
import { Icono } from '../../shared/icono';
import { ArchivosLocales } from './archivos/locales';
import { pesoLegible } from './archivos/tipos';
import { FotoGrande } from './foto-grande';
import { NotaDeVoz, duracionDeAudio } from './nota-de-voz';
import { medioDeMensaje, urlDeArchivoPropio, urlDeMedio } from './presentacion';
import { GuardarSticker } from './stickers/guardar-sticker';

/**
 * El archivo de un mensaje en la conversación, el que mandó la persona (spec 048) o el equipo desde aquí (spec 053): imagen y sticker como imagen (al tocar el sticker se puede guardar, spec 055), video
 * como su primera imagen con el botón de reproducir (se ve a pantalla completa, como la foto), audio como nota de voz, documento como una tarjeta con su nombre que lo descarga. El navegador lo pide al CRM con la misma sesión (`/api/bandeja/…/medio`),
 * y solo cuando el mensaje se acerca a la pantalla (`loading="lazy"`, `preload` mínimo). Las fotos y los videos guardan su sitio desde
 * antes de cargar: los mensajes no se mueven. Si Meta ya no lo tiene, dice «Ya no está disponible»; con cualquier otro fallo se puede
 * reintentar, y al volver internet se reintenta solo. La leyenda la pone quien lo usa, debajo.
 */
@Component({
  selector: 'app-medio-mensaje',
  // Las clases le dicen a la burbuja que no pinte marco: la foto, el video o el sticker van solos (`burbuja-chat.ts`).
  host: { '(window:online)': "fallo() === 'red' && reintentar()", '[class.a-la-vista]': "seVe() && (medio()?.tipo === 'imagen' || medio()?.tipo === 'video')", '[class.suelto]': "seVe() && medio()?.tipo === 'sticker'" },
  imports: [FotoGrande, GuardarSticker, Icono, NotaDeVoz],
  template: `
    @if (medio(); as md) {
      @if (falta() ? 'no-esta' : fallo(); as f) {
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
            <button type="button" class="ampliar" [style.aspect-ratio]="proporcion()" (click)="ampliada.set(true)" aria-label="Ver la imagen grande">
              <img class="miniatura" [class.cargada]="cargada()" [src]="url()" [alt]="alt()" loading="lazy" (load)="cargada.set(true)" (error)="alFallar()" />
            </button>
          }
          @case ('sticker') {
            <button type="button" class="tocar" (click)="ampliada.set(true)" [disabled]="!!md.propio?.subiendo"><img class="sticker" [src]="url()" [alt]="alt()" loading="lazy" (error)="alFallar()" /></button>
          }
          @case ('video') {
            <button type="button" class="ampliar video" [style.aspect-ratio]="proporcion()" (click)="ampliada.set(true)" [attr.aria-label]="'Ver el video' + (duracion() ? ', dura ' + duracion() : '')">
              <!-- Sin «#t», el iPhone lo deja en negro. -->
              <video #video [src]="url() + '#t=0.001'" preload="metadata" muted playsinline tabindex="-1" (loadedmetadata)="dura.set(video.duration)" (error)="alFallar()"></video>
              @if (!md.propio?.subiendo) { <svg class="play" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M8.5 5.5v13l10.5-6.5z" /></svg> }
            </button>
            @if (duracion(); as d) { <span class="dura" aria-hidden="true">{{ d }}</span> }
          }
          @case ('audio') {
            <app-nota-de-voz [url]="url()" [dura]="md.propio?.segundos ?? null" (fallo)="alFallar()" />
          }
          @case ('documento') {
            <a class="documento" [attr.href]="md.propio?.subiendo ? null : url()" [attr.download]="md.nombre ?? ''" target="_blank" rel="noopener">
              <span class="hoja-doc"><app-icono nombre="plantillas" /></span>
              <span class="datos"><b>{{ md.nombre ?? 'Documento' }}</b><span>{{ extension() }}{{ md.propio?.subiendo ? 'Subiendo…' : 'Descargar' }}</span></span>
            </a>
          }
        }
      }
      <!-- El avance de un archivo que está subiendo, encima de él. -->
      <ng-content />
      @if (ampliada()) {
        <app-foto-grande [url]="url()" [alt]="alt()" [video]="md.tipo === 'video'" [nombre]="md.tipo === 'sticker' ? 'Sticker' : ''" (cerrar)="ampliada.set(false)">
          @if (md.tipo === 'sticker') { <app-guardar-sticker [chat]="conversacionId()" [mensaje]="md.propio?.id ?? mensaje().message_id" [delEquipo]="!!md.propio" [url]="url()" /> }
        </app-foto-grande>
      }
    }
  `,
  styles: `
    :host { position: relative; display: block; }
    :host(.a-la-vista) { width: 15rem; max-width: 100%; }
    .ampliar { position: relative; display: block; width: 100%; min-width: 2.75rem; min-height: 2.75rem; margin: 0; padding: 0; border: 0; border-radius: inherit; aspect-ratio: 4 / 5; overflow: hidden; cursor: pointer; }
    /* No deja ver el fondo del chat mientras carga, ni a través de una imagen transparente. */
    .ampliar, .ampliar:hover:not(:disabled) { background: color-mix(in srgb, var(--texto) 10%, var(--chat-entrante)); }
    .ampliar:focus-visible, .tocar:focus-visible, .documento:focus-visible { outline: 2px solid var(--acento-texto); outline-offset: 2px; }
    .miniatura { display: block; width: 100%; height: 100%; object-fit: cover; opacity: 0; transition: opacity 150ms var(--ease-out); }
    .miniatura.cargada { opacity: 1; }
    .tocar, .tocar:hover:not(:disabled) { display: block; min-height: 0; padding: 0; border: 0; border-radius: 0.75rem; background: none; transition: transform var(--dur-rapida) var(--ease-out); }
    .tocar:active:not(:disabled) { transform: scale(0.97); }
    .tocar:disabled { opacity: 1; cursor: default; }
    .sticker { display: block; width: 7.5rem; height: 7.5rem; object-fit: contain; }
    .ampliar.video, .ampliar.video:hover:not(:disabled) { background: #0b141a; }
    .video video { display: block; width: 100%; height: 100%; object-fit: cover; pointer-events: none; }
    .play { position: absolute; inset: 0; width: 3.25rem; height: 3.25rem; margin: auto; padding: 0.625rem; border-radius: 50%; background: rgb(11 20 26 / 0.62); color: #fff; transition: transform var(--dur-rapida) var(--ease-out); }
    .ampliar:active .play { transform: scale(0.95); }
    /* En la esquina que deja libre la hora. */
    .dura { position: absolute; left: 0.5rem; bottom: 0.4375rem; padding: 0 0.375rem; border-radius: var(--r-full); background: rgb(11 20 26 / 0.62); color: #fff; font-size: 0.6875rem; font-variant-numeric: tabular-nums; line-height: 1.125rem; pointer-events: none; }
    .documento { display: flex; align-items: center; gap: 0.75rem; min-width: 13.8rem; margin: 0 -0.375rem; padding: 0.5rem 0.625rem; border-radius: 0.75rem; background: color-mix(in srgb, var(--texto) 6%, transparent); color: var(--texto); text-decoration: none; }
    .hoja-doc { display: grid; place-items: center; flex: none; width: 2.625rem; height: 2.875rem; border-radius: 0.56rem; background: #b42318; color: #fff; }
    .hoja-doc app-icono { width: 1.5rem; height: 1.5rem; }
    .datos { display: grid; min-width: 0; }
    .datos b { font-weight: 600; overflow-wrap: anywhere; }
    .datos span { font-size: var(--fs-xs); color: var(--texto-sec); }
    .documento[href]:hover .datos span { text-decoration: underline; }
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
  /** Los segundos del video, en cuanto el navegador los sabe. */
  protected readonly dura = signal(Number.NaN);
  protected readonly medio = computed(() => medioDeMensaje(this.mensaje()));
  private readonly locales = inject(ArchivosLocales);
  protected readonly url = computed(() => {
    const propio = this.medio()?.propio;
    if (propio) return this.locales.url(propio.id) ?? urlDeArchivoPropio(this.conversacionId(), propio.id);
    return urlDeMedio(this.conversacionId(), this.mensaje().message_id);
  });
  /** El CRM ya no lo tiene: ni se pide. */
  protected readonly falta = computed(() => {
    const propio = this.medio()?.propio;
    return !!propio && propio.bytes === null && !this.locales.url(propio.id);
  });
  protected readonly seVe = computed(() => !this.fallo() && !this.falta());
  protected readonly duracion = computed(() => duracionDeAudio(Number.isFinite(this.dura()) ? this.dura() : (this.medio()?.propio?.segundos ?? Number.NaN)));
  /** De lo mandado desde aquí se saben las medidas: se ve entero, como en WhatsApp, salvo lo muy alto o muy ancho. */
  protected readonly proporcion = computed(() => {
    const p = this.medio()?.propio;
    return p?.ancho && p.alto ? String(Math.min(16 / 9, Math.max(9 / 16, p.ancho / p.alto))) : null;
  });
  /** «PDF · 1.2 MB · »: el tipo del documento, por su nombre, y su peso si se sabe. */
  protected readonly extension = computed(() => {
    const md = this.medio();
    const e = md?.nombre?.match(/\.([a-z0-9]{2,5})$/i)?.[1];
    return (e ? `${e.toUpperCase()} · ` : '') + (md?.propio?.bytes ? `${pesoLegible(md.propio.bytes)} · ` : '');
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

  protected readonly alt = computed(() => {
    const { propio, tipo } = this.medio() ?? {};
    if (tipo === 'sticker') return propio ? 'Sticker enviado por el equipo' : 'Sticker enviado por la persona';
    return this.leyenda() ?? (propio ? 'Foto que mandaste' : 'Imagen enviada por la persona');
  });
}
