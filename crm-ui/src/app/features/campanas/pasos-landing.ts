import { NgTemplateOutlet } from '@angular/common';
import { Component, computed, input, output } from '@angular/core';
import { PasoLanding } from '../../core/campanas/campanas-api';

/**
 * Los seis pasos de una landing (spec 033), a la izquierda del detalle: bolita con su número (o ✓), nombre y una
 * nota corta. Qué está hecho, cuál toca y cuál está bloqueado lo decide el servidor; aquí solo se pinta y se elige
 * cuál mirar. El que toca lleva `aria-current="step"`; los bloqueados se ven atenuados y con candado, y abrirlos
 * enseña por qué no se puede todavía.
 *
 * Por debajo de 768 px la lista se pliega en una línea «Paso N de 6 · <nombre>» que la despliega.
 */
@Component({
  selector: 'app-pasos-landing',
  imports: [NgTemplateOutlet],
  template: `
    <ng-template #lista let-plegable="plegable">
      <ol>
        @for (p of pasos(); track p.n) {
          <li [attr.data-estado]="p.estado" [class.elegido]="p.n === elegido()"
              [attr.aria-current]="p.estado === 'ACTUAL' ? 'step' : null">
            <button type="button" (click)="elegir(p.n, plegable)"
                    [attr.aria-label]="'Paso ' + p.n + ': ' + p.titulo + ' · ' + p.nota">
              <span class="bolita" aria-hidden="true">{{ p.estado === 'HECHO' ? '✓' : p.n }}</span>
              <span class="textos">
                <span class="titulo">{{ p.titulo }}</span>
                <span class="nota">@if (p.estado === 'BLOQUEADO') { <span aria-hidden="true">🔒 </span> }{{ p.nota }}</span>
              </span>
            </button>
          </li>
        }
      </ol>
    </ng-template>

    <nav class="escritorio" aria-label="Pasos de esta landing">
      <ng-container *ngTemplateOutlet="lista; context: { plegable: null }" />
    </nav>

    <details class="movil" #plegable>
      <summary>Paso {{ elegido() }} de {{ pasos().length }} · {{ nombreElegido() }}</summary>
      <nav aria-label="Pasos de esta landing">
        <ng-container *ngTemplateOutlet="lista; context: { plegable }" />
      </nav>
    </details>
  `,
  styles: `
    :host { display: block; min-width: 0; }
    ol { display: flex; flex-direction: column; gap: var(--e-1); margin: 0; padding: 0; list-style: none; }
    button {
      display: flex; align-items: center; gap: var(--e-3); width: 100%; min-height: 3.25rem;
      padding: var(--e-2) var(--e-3); border: 1px solid transparent; border-radius: var(--r-md);
      background: none; color: var(--texto); font: inherit; text-align: left; cursor: pointer;
    }
    button:hover { background: var(--superficie-2); }
    button:focus-visible { outline: 2px solid var(--tinta); outline-offset: 2px; }
    .bolita {
      display: inline-grid; place-items: center; flex: none; width: 1.75rem; height: 1.75rem;
      border-radius: 50%; border: 1px solid var(--borde-fuerte); background: var(--superficie);
      color: var(--texto-sec); font-weight: 700; font-size: 0.875rem;
    }
    .textos { display: flex; flex-direction: column; min-width: 0; }
    .titulo { font-weight: 650; line-height: 1.25; overflow-wrap: anywhere; }
    .nota { font-size: 0.875rem; color: var(--texto-sec); line-height: 1.3; overflow-wrap: anywhere; }
    li[data-estado='HECHO'] .bolita { background: var(--ok-fondo); border-color: transparent; color: var(--ok-texto); }
    li[data-estado='ACTUAL'] .bolita { background: var(--tinta); border-color: var(--tinta); color: var(--sobre-tinta); }
    li[data-estado='BLOQUEADO'] button { color: var(--texto-sec); }
    li[data-estado='BLOQUEADO'] .titulo { font-weight: 500; }
    li[data-estado='BLOQUEADO'] .textos, li[data-estado='BLOQUEADO'] .bolita { opacity: 0.7; }
    li.elegido button { border-color: var(--tinta); background: var(--info-fondo); }

    .movil { display: none; }
    .movil summary {
      padding: var(--e-3) var(--e-4); border: 1px solid var(--borde); border-radius: var(--r-md);
      background: var(--superficie); font-weight: 650; cursor: pointer; overflow-wrap: anywhere;
    }
    .movil[open] summary { margin-bottom: var(--e-2); }

    @media (max-width: 767.98px) {
      .escritorio { display: none; }
      .movil { display: block; }
    }
  `,
})
export class PasosLanding {
  readonly pasos = input.required<PasoLanding[]>();
  /** El paso cuyo contenido se ve a la derecha. */
  readonly elegido = input.required<number>();
  readonly elegir$ = output<number>({ alias: 'elegir' });

  protected readonly nombreElegido = computed(() => this.pasos().find((p) => p.n === this.elegido())?.titulo ?? '');

  protected elegir(n: number, plegable: HTMLDetailsElement | null): void {
    if (plegable) plegable.open = false;
    this.elegir$.emit(n);
  }
}
