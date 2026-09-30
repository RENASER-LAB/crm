import { Component, input, output } from '@angular/core';
import { Guia, SeccionVariante } from '../../core/campanas/campanas-api';

/**
 * Lo primero que se ve en una variante: en qué paso está y qué hay que hacer ahora.
 *
 * La pantalla tiene cinco secciones (subir, vista previa, revisión, aprobar, WhatsApp) y quien
 * no es técnico no sabía por dónde seguir. Esto no cambia ninguna de ellas: solo dice cuál toca
 * y lleva hasta ella.
 */
@Component({
  selector: 'app-guia-variante',
  template: `
    <nav class="pasos" aria-label="Pasos para publicar esta landing">
      <ol>
        @for (p of guia().pasos; track p.n) {
          <li [attr.data-estado]="p.estado" [attr.aria-current]="p.estado === 'actual' ? 'step' : null">
            <button type="button" (click)="ir.emit(p.seccion)">
              <span class="bolita" aria-hidden="true">{{ p.estado === 'hecho' ? '✓' : p.n }}</span>
              <span class="titulo">{{ p.titulo }}</span>
            </button>
          </li>
        }
      </ol>
    </nav>

    <div class="siguiente" [attr.data-tono]="guia().siguiente.tono" role="status" aria-live="polite">
      <div>
        <p class="kicker">Lo que sigue</p>
        <p class="texto">{{ guia().siguiente.texto }}</p>
      </div>
      <button type="button" class="primary" (click)="ir.emit(guia().siguiente.seccion)">
        {{ guia().siguiente.boton }} ↓
      </button>
    </div>
  `,
  styles: `
    :host { display: block; margin-bottom: var(--e-4); }
    .pasos ol { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: var(--e-2); margin: 0 0 var(--e-3); padding: 0; list-style: none; }
    .pasos button {
      display: flex; align-items: center; gap: var(--e-2); width: 100%; min-height: 3rem;
      padding: var(--e-2) var(--e-3); border: 1px solid var(--borde); border-radius: var(--r-md);
      background: var(--superficie); color: var(--texto-sec); font: inherit; font-size: 0.875rem;
      text-align: left; cursor: pointer;
    }
    .bolita {
      display: inline-grid; place-items: center; flex: none; width: 1.6rem; height: 1.6rem;
      border-radius: 50%; background: var(--c-100); color: var(--texto-sec); font-weight: 700; font-size: 0.8125rem;
    }
    .titulo { line-height: 1.25; }
    li[data-estado='hecho'] button { color: var(--texto); }
    li[data-estado='hecho'] .bolita { background: var(--ok-fondo); color: var(--ok-texto); }
    li[data-estado='actual'] button { border: 2px solid var(--tinta); color: var(--texto); font-weight: 650; }
    li[data-estado='actual'] .bolita { background: var(--tinta); color: var(--sobre-tinta); }
    .pasos button:focus-visible { outline: 2px solid var(--tinta); outline-offset: 2px; }

    .siguiente {
      display: flex; align-items: center; justify-content: space-between; gap: var(--e-3);
      padding: var(--e-3) var(--e-4); border-radius: var(--r-md); border: 1px solid var(--borde);
      background: var(--superficie);
    }
    .siguiente[data-tono='info'] { background: var(--info-fondo); border-color: transparent; }
    .siguiente[data-tono='aviso'] { background: var(--aviso-fondo); border-color: transparent; }
    .siguiente[data-tono='mal'] { background: var(--mal-fondo); border-color: transparent; }
    .siguiente[data-tono='ok'] { background: var(--ok-fondo); border-color: transparent; }
    .kicker { margin: 0; font-size: 0.6875rem; font-weight: 700; letter-spacing: 0.08em; text-transform: uppercase; color: var(--texto-sec); }
    .texto { margin: 0.2rem 0 0; font-size: 1rem; line-height: 1.4; color: var(--texto); font-weight: 550; }
    .siguiente button { flex: none; white-space: nowrap; }

    @media (max-width: 640px) {
      .pasos ol { grid-template-columns: repeat(2, minmax(0, 1fr)); }
      .siguiente { flex-direction: column; align-items: stretch; }
      .siguiente button { width: 100%; }
    }
  `,
})
export class GuiaVariante {
  readonly guia = input.required<Guia>();
  readonly ir = output<SeccionVariante>();
}
