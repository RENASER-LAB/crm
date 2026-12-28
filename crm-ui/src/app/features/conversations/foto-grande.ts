import { Component, DestroyRef, ElementRef, afterNextRender, inject, input, output, signal, viewChild } from '@angular/core';
import { Icono } from '../../shared/icono';
import { Capas } from './capas';
import { NotaDeVoz } from './nota-de-voz';

/** Una foto o un video a pantalla completa sobre fondo oscuro. Los cierran la ✕, Escape, «atrás» en el celular o un toque fuera. */
@Component({
  selector: 'app-foto-grande',
  imports: [Icono],
  template: `
    <!-- \`dialog\` va encima de todo sin que lo recorte el chat, y el foco no sale de él. -->
    <dialog #marco role="dialog" aria-modal="true" [attr.aria-label]="nombre() || (video() ? 'Video' : 'Foto')" (cancel)="$event.preventDefault(); cerrar.emit()" (keydown.escape)="$event.stopPropagation(); cerrar.emit()" (click)="cerrar.emit()">
      @if (video()) {
        <video class="grande" [src]="url()" controls autoplay playsinline (click)="$event.stopPropagation()"></video>
      } @else {
        <!-- Un sticker no llena la pantalla: mientras llega solo se vería negro. -->
        @if (nombre() && !llego()) { <p class="cargando" role="status">Cargando…</p> }
        <img class="grande" [src]="url()" [alt]="alt()" (load)="llego.set(true)" (error)="llego.set(true)" (click)="$event.stopPropagation()" />
      }
      <!-- Lo que se puede hacer con ella, debajo. -->
      <ng-content />
      <button type="button" class="cerrar" autofocus [attr.aria-label]="nombre() ? 'Cerrar' : video() ? 'Cerrar el video' : 'Cerrar la foto'"><app-icono nombre="cerrar" /></button>
    </dialog>
  `,
  styles: `
    dialog { position: fixed; inset: 0; box-sizing: border-box; width: 100%; max-width: none; height: 100%; max-height: none; margin: 0; padding: 3.75rem 0.75rem 0.75rem; border: 0; background: rgb(0 0 0 / 0.97); overflow: hidden; transition: opacity 180ms var(--ease-out); }
    dialog[open] { display: grid; grid-template: minmax(0, 1fr) / minmax(0, 1fr); place-items: center; }
    dialog::backdrop { background: none; }
    @starting-style { dialog[open] { opacity: 0; } }
    .grande { display: block; max-width: 100%; max-height: 100%; object-fit: contain; }
    .grande, .cargando { grid-area: 1 / 1; }
    .cargando { margin: 0; color: rgb(255 255 255 / 0.75); font-size: var(--fs-sm); }
    .cerrar, .cerrar:hover:not(:disabled) { position: absolute; top: calc(0.5rem + env(safe-area-inset-top)); right: 0.5rem; display: grid; place-items: center; width: 2.75rem; min-height: 2.75rem; padding: 0; border: 0; border-radius: var(--r-full); background: rgb(255 255 255 / 0.14); color: #fff; }
    .cerrar app-icono { width: 1.375rem; height: 1.375rem; }
  `,
})
export class FotoGrande {
  readonly url = input.required<string>();
  readonly alt = input('');
  readonly video = input(false);
  /** Si no es ni una foto ni un video. */
  readonly nombre = input('');
  readonly cerrar = output<void>();
  protected readonly llego = signal(false);
  private readonly marco = viewChild.required<ElementRef<HTMLDialogElement>>('marco');

  constructor() {
    const vino = document.activeElement as HTMLElement | null;
    NotaDeVoz.callar(); // Un video no suena encima de una nota de voz.
    const capas = inject(Capas);
    const capa = capas.abrir('foto', () => this.cerrar.emit());
    afterNextRender(() => {
      const d = this.marco().nativeElement;
      if (d.showModal) d.showModal();
      else d.setAttribute('open', '');
    });
    inject(DestroyRef).onDestroy(() => {
      capas.cerrada(capa);
      vino?.focus?.({ preventScroll: true });
    });
  }
}
