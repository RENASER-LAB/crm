import { Component, ElementRef, effect, input, output, viewChild } from '@angular/core';
import { Icono } from '../icono';

let siguiente = 0;

/**
 * Diálogo de confirmación accesible, sin `confirm()` del navegador: `role="dialog"` modal con su título, el foco entra
 * al abrirse (al primer campo o botón, o a `[data-foco]` si el contenido lo marca), Tab no sale de él, Escape lo cierra
 * y al cerrarse el foco vuelve a lo que lo abrió. El contenido y los botones los pone quien lo usa.
 *
 * Uso: `@if (abierto()) { <app-dialogo titulo="…" (cerrar)="abierto.set(false)"> … </app-dialogo> }`.
 */
@Component({
  selector: 'app-dialogo',
  imports: [Icono],
  template: `
    <div class="velo" [class.hoja]="hoja()" (click)="cerrar.emit()" aria-hidden="true"></div>
    <div #caja class="caja" [class.hoja]="hoja()" role="dialog" aria-modal="true" [attr.aria-labelledby]="idTitulo"
         (keydown.escape)="cerrar.emit()" (keydown)="atrapar($event)">
      @if (hoja()) {
        <div class="cabeza"><h2 [id]="idTitulo">{{ titulo() }}</h2><button type="button" class="cruz" (click)="cerrar.emit()" aria-label="Cerrar"><app-icono nombre="cerrar" /></button></div>
      } @else {
        <h2 [id]="idTitulo">{{ titulo() }}</h2>
      }
      <ng-content />
    </div>
  `,
  styles: `
    :host { display: contents; }
    .velo { position: fixed; inset: 0; z-index: var(--z-modal); background: rgb(0 0 0 / 0.4); }
    .caja {
      position: fixed; z-index: var(--z-modal); top: 50%; left: 50%; transform: translate(-50%, -50%);
      width: min(32rem, calc(100vw - 2rem)); max-height: calc(100dvh - 2rem); overflow-y: auto;
      padding: var(--e-5); display: flex; flex-direction: column; gap: var(--e-3);
      background: var(--superficie); border-radius: var(--r-lg); box-shadow: var(--sombra-2);
      animation: entra-caja 200ms var(--ease-out) both;
    }
    .velo { animation: entra-velo 200ms var(--ease-out) both; }
    /* Entra desde scale(0.96) y opacidad 0 (nunca desde 0); el translate mantiene la caja centrada. */
    @keyframes entra-caja {
      from { opacity: 0; transform: translate(-50%, -50%) scale(0.96); }
      to { opacity: 1; transform: translate(-50%, -50%) scale(1); }
    }
    @keyframes entra-velo { from { opacity: 0; } to { opacity: 1; } }
    @media (prefers-reduced-motion: reduce) {
      .caja { animation-name: entra-velo; }
    }
    h2 { margin: 0; font-size: 1.1rem; }

    /* En hoja (spec 052): pegada encima de lo que la abre y, en un chat angosto, desde abajo a todo el ancho. */
    .velo.hoja { background: transparent; }
    .caja.hoja {
      position: absolute; top: auto; left: 0.75rem; bottom: calc(100% + 0.5rem); transform: none; width: min(27rem, calc(100% - 1.5rem)); max-height: min(38rem, 70dvh);
      gap: 0; padding: 0 0 var(--e-3); border: 1px solid var(--borde); border-radius: 1rem; animation-name: entra-velo;
    }
    .cabeza { position: sticky; top: 0; z-index: 1; display: flex; align-items: center; justify-content: space-between; padding: 0.4rem 0.5rem 0.2rem 1.125rem; background: var(--superficie); }
    .cruz { display: grid; place-items: center; width: 2.75rem; min-height: 2.75rem; padding: 0; border: 0; border-radius: var(--r-full); background: none; color: var(--texto-sec); }
    @container chats (max-width: 700px) {
      .velo.hoja { background: rgb(8 14 24 / 0.45); }
      .caja.hoja { position: fixed; inset: auto 0 0; width: auto; max-height: 76%; padding-bottom: calc(1.375rem + env(safe-area-inset-bottom)); border: 0; border-radius: 1.375rem 1.375rem 0 0; animation-name: sube-hoja; }
    }
    @keyframes sube-hoja { from { transform: translateY(100%); } to { transform: none; } }
    @media (prefers-reduced-motion: reduce) { .caja.hoja { animation-name: entra-velo; } }
  `,
})
export class Dialogo {
  readonly titulo = input.required<string>();
  /** Al lado de lo que la abre, o desde abajo en el celular, con su botón de cerrar. Quien la usa lleva `position: relative`. */
  readonly hoja = input(false);
  /** Escape o un clic en el fondo: quien lo usa decide si cierra. */
  readonly cerrar = output<void>();

  protected readonly idTitulo = `dialogo-titulo-${++siguiente}`;
  private readonly caja = viewChild.required<ElementRef<HTMLElement>>('caja');
  private readonly vino = document.activeElement as HTMLElement | null;

  constructor() {
    // Al abrirse (el componente se crea al abrirse) el foco entra; al destruirse vuelve.
    effect((alLimpiar) => {
      const caja = this.caja().nativeElement;
      queueMicrotask(() => (caja.querySelector<HTMLElement>('[data-foco]') ?? this.enfocables(caja).find((e) => !e.matches('.cruz')) ?? this.enfocables(caja)[0] ?? caja)?.focus());
      alLimpiar(() => this.vino?.focus?.());
    });
  }

  /** Tab y Mayús+Tab dan la vuelta dentro del diálogo. */
  protected atrapar(e: KeyboardEvent): void {
    if (e.key !== 'Tab') return;
    const lista = this.enfocables(this.caja().nativeElement);
    if (lista.length === 0) return;
    const primero = lista[0];
    const ultimo = lista[lista.length - 1];
    const activo = document.activeElement;
    if (e.shiftKey && activo === primero) {
      e.preventDefault();
      ultimo.focus();
    } else if (!e.shiftKey && activo === ultimo) {
      e.preventDefault();
      primero.focus();
    }
  }

  private enfocables(raiz: HTMLElement): HTMLElement[] {
    return Array.from(
      raiz.querySelectorAll<HTMLElement>('button:not([disabled]), input:not([disabled]), a[href], [tabindex]:not([tabindex="-1"])'),
    );
  }
}
