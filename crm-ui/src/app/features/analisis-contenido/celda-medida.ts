import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { Medida } from '../../core/analisis-contenido/modelos';
import { Etiqueta } from '../../shared/ui/etiqueta';
import { NO_DISPONIBLE, entero, unDecimal } from './presentacion';

/**
 * Una mediana con su muestra (FR-012, FR-013). Sin valor dice «No disponible», nunca 0. Con menos de 5 publicaciones lleva la
 * marca «muestra chica». Para quien lee con lector de pantalla dice con cuántas publicaciones se calculó.
 */
@Component({
  selector: 'app-celda-medida',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Etiqueta],
  template: `
    @if (medida().valor === null) {
      <span class="sin">{{ sinDato }}</span>
    } @else {
      <span class="valor">{{ texto() }}</span>
      <span class="sr-only"> (mediana de {{ medida().muestra }} publicaciones)</span>
      @if (medida().muestraChica) {
        <app-etiqueta class="chica" tono="aviso" texto="muestra chica" />
      }
    }
  `,
  styles: `
    :host {
      display: inline-flex;
      flex-direction: column;
      align-items: flex-end;
      gap: 0.15rem;
    }
    .sin {
      color: var(--texto-sec);
    }
    .sr-only {
      position: absolute;
      width: 1px;
      height: 1px;
      overflow: hidden;
      clip-path: inset(50%);
      white-space: nowrap;
    }
  `,
})
export class CeldaMedida {
  readonly medida = input.required<Medida>();
  /** Un decimal («3.1») para el interés; entero («900») para el alcance. */
  readonly decimales = input(false);

  protected readonly sinDato = NO_DISPONIBLE;
  protected readonly texto = computed(() =>
    this.decimales() ? unDecimal(this.medida().valor) : entero(this.medida().valor),
  );
}
