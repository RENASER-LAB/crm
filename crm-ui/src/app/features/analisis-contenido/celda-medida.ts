import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { Medida } from '../../core/analisis-contenido/modelos';
import { Etiqueta } from '../../shared/ui/etiqueta';
import { NO_DISPONIBLE, entero, muestraLegible, unDecimal } from './presentacion';

/**
 * Una mediana con su muestra (FR-012, FR-013). Sin valor dice «No disponible», nunca 0. Con menos de 5 publicaciones lleva la
 * marca «muestra chica».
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
      <small class="muestra" title="Publicaciones con las que se calculó">{{ muestraLegible(medida().muestra) }}</small>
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
    .muestra {
      color: var(--texto-sec);
      font-size: var(--fs-xs);
      white-space: nowrap;
    }
  `,
})
export class CeldaMedida {
  readonly medida = input.required<Medida>();
  /** Un decimal («3.1») para el interés; entero («900») para el alcance. */
  readonly decimales = input(false);

  protected readonly sinDato = NO_DISPONIBLE;
  protected readonly muestraLegible = muestraLegible;
  protected readonly texto = computed(() =>
    this.decimales() ? unDecimal(this.medida().valor) : entero(this.medida().valor),
  );
}
