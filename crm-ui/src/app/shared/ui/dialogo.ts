import { Component, ElementRef, effect, input, output, viewChild } from '@angular/core';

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
  template: `
    <div class="velo" (click)="cerrar.emit()" aria-hidden="true"></div>
    <div #caja class="caja" role="dialog" aria-modal="true" [attr.aria-labelledby]="idTitulo"
         (keydown.escape)="cerrar.emit()" (keydown)="atrapar($event)">
      <h2 [id]="idTitulo">{{ titulo() }}</h2>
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
  `,
})
export class Dialogo {
  readonly titulo = input.required<string>();
  /** Escape o un clic en el fondo: quien lo usa decide si cierra. */
  readonly cerrar = output<void>();

  protected readonly idTitulo = `dialogo-titulo-${++siguiente}`;
  private readonly caja = viewChild.required<ElementRef<HTMLElement>>('caja');
  private readonly vino = document.activeElement as HTMLElement | null;

  constructor() {
    // Al abrirse (el componente se crea al abrirse) el foco entra; al destruirse vuelve.
    effect((alLimpiar) => {
      const caja = this.caja().nativeElement;
      queueMicrotask(() => (caja.querySelector<HTMLElement>('[data-foco]') ?? this.enfocables(caja)[0] ?? caja)?.focus());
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
