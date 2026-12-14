import { ChangeDetectionStrategy, Component, input, model } from '@angular/core';

export interface OpcionSegmentada<T extends string | number> {
  valor: T;
  etiqueta: string;
}

/**
 * Un grupo de botones del que se elige uno (el periodo, «Videos» o «Flyers»). Son botones de verdad con `aria-pressed`: se
 * alcanzan con Tab y se activan con Enter o espacio, sin la mecánica de pestañas, porque aquí no hay paneles que cambiar.
 */
@Component({
  selector: 'app-selector-segmentado',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="grupo" role="group" [attr.aria-label]="etiqueta()">
      @for (o of opciones(); track o.valor) {
        <button type="button" [attr.aria-pressed]="o.valor === valor()" (click)="valor.set(o.valor)">
          {{ o.etiqueta }}
        </button>
      }
    </div>
  `,
  styles: `
    :host {
      display: inline-block;
      max-width: 100%;
    }
    .grupo {
      display: inline-flex;
      gap: var(--e-1);
      padding: var(--e-1);
      background: var(--superficie-2);
      border: 1px solid var(--borde);
      border-radius: var(--r-md);
    }
    button {
      min-height: 2.25rem;
      padding: 0 var(--e-3);
      border: 1px solid transparent;
      border-radius: var(--r-sm);
      background: transparent;
      color: var(--texto-sec);
      font-size: var(--fs-sm);
      font-weight: 550;
      white-space: nowrap;
    }
    button[aria-pressed='true'] {
      background: var(--superficie);
      border-color: var(--borde);
      color: var(--texto);
      box-shadow: var(--sombra-1);
    }
    button:focus-visible {
      outline: 2px solid var(--acento);
      outline-offset: 2px;
    }
    @media (pointer: coarse) {
      button {
        min-height: 2.75rem;
      }
    }
  `,
})
export class SelectorSegmentado<T extends string | number> {
  readonly opciones = input.required<readonly OpcionSegmentada<T>[]>();
  readonly etiqueta = input.required<string>();
  readonly valor = model.required<T>();
}
