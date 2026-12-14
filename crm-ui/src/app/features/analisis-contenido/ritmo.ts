import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { DetalleCuenta } from '../../core/analisis-contenido/modelos';
import { Tarjeta } from '../../shared/ui/tarjeta';
import { NO_DISPONIBLE, dias, diaLegible, haceDias, unDecimal } from './presentacion';

/** «Ritmo» (FR-023): publicaciones por semana y por mes de cada formato, el hueco más largo, cuánto hace de la última y el día con más publicaciones. */
@Component({
  selector: 'app-ritmo',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Tarjeta],
  template: `
    <app-tarjeta titulo="Ritmo">
      <dl>
        <div>
          <dt>Por semana</dt>
          <dd>{{ unDecimal(detalle().ritmo.porSemana) }}</dd>
        </div>
        @for (f of detalle().ritmo.porFormato ?? []; track f.formato) {
          <div>
            <dt>{{ f.formato === 'VIDEO' ? 'Videos' : 'Flyers' }}</dt>
            <dd>{{ unDecimal(f.porSemana) }} por semana, {{ unDecimal(f.porMes) }} al mes</dd>
          </div>
        }
        <div>
          <dt>Hueco más largo</dt>
          <dd>{{ dias(detalle().ritmo.huecoMasLargoDias) }}</dd>
        </div>
        <div>
          <dt>Última publicación</dt>
          <dd>{{ haceDias(detalle().ritmo.diasSinPublicar) }}</dd>
        </div>
        @if (detalle().ritmo.diaConMas) {
          <div>
            <dt>Día con más publicaciones</dt>
            <dd>{{ diaLegible(detalle().ritmo.diaConMas) }}</dd>
          </div>
        }
      </dl>
    </app-tarjeta>
  `,
  styles: `
    :host {
      display: block;
      height: 100%;
    }
    app-tarjeta {
      height: 100%;
    }
    dl {
      display: grid;
      gap: var(--e-2);
      margin: 0;
    }
    dl > div {
      display: flex;
      justify-content: space-between;
      gap: var(--e-3);
    }
    dt {
      color: var(--texto);
    }
    dd {
      margin: 0;
      font-weight: 650;
      text-align: right;
    }
  `,
})
export class Ritmo {
  readonly detalle = input.required<DetalleCuenta>();

  protected readonly noDisponible = NO_DISPONIBLE;
  protected readonly unDecimal = unDecimal;
  protected readonly dias = dias;
  protected readonly haceDias = haceDias;
  protected readonly diaLegible = diaLegible;
}
