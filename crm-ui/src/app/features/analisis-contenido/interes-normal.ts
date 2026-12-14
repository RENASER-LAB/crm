import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { DetalleCuenta, Medida } from '../../core/analisis-contenido/modelos';
import { Etiqueta } from '../../shared/ui/etiqueta';
import { Tarjeta } from '../../shared/ui/tarjeta';
import { muestraLegible, unDecimal } from './presentacion';

/**
 * «Interés normal de esta cuenta» (maqueta): la mediana del interés de sus videos y de sus flyers. Cada publicación se
 * compara con el valor de su mismo formato. Si el formato no tiene cifra, dice «No disponible».
 */
@Component({
  selector: 'app-interes-normal',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Tarjeta, Etiqueta],
  template: `
    <app-tarjeta titulo="Interés normal de esta cuenta">
      <div class="cifras">
        @for (c of cifras(); track c.nombre) {
          <div class="cifra">
            <p class="valor" [class.sin]="c.medida.valor === null">{{ texto(c.medida) }}</p>
            <p class="nombre">en {{ c.nombre }}@if (c.medida.valor !== null) {, {{ muestraLegible(c.medida.muestra) }}}</p>
            @if (c.medida.valor !== null && c.medida.muestraChica) {
              <app-etiqueta tono="aviso" texto="muestra chica" />
            }
          </div>
        }
      </div>
      <p class="pie">Cada publicación se compara con este valor, video con video y flyer con flyer.</p>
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
    .cifras {
      display: flex;
      flex-wrap: wrap;
      gap: var(--e-5);
    }
    .valor {
      margin: 0;
      font-size: var(--fs-2xl);
      font-weight: 650;
      letter-spacing: -0.02em;
      line-height: 1.1;
    }
    .valor.sin {
      font-size: var(--fs-md);
      font-weight: 550;
      color: var(--texto-sec);
    }
    .nombre {
      margin: var(--e-1) 0 var(--e-1);
      color: var(--texto-sec);
    }
    .pie {
      margin: var(--e-4) 0 0;
      font-size: var(--fs-sm);
      color: var(--texto-sec);
    }
  `,
})
export class InteresNormal {
  readonly detalle = input.required<DetalleCuenta>();

  protected readonly muestraLegible = muestraLegible;
  protected readonly cifras = computed(() => {
    const por = (f: 'VIDEO' | 'FLYER', nombre: string) => ({
      nombre,
      medida: this.detalle().formatos.find((x) => x.formato === f)?.interes ?? { valor: null, muestra: 0, muestraChica: false },
    });
    return [por('VIDEO', 'videos'), por('FLYER', 'flyers')];
  });

  protected texto(m: Medida): string {
    return unDecimal(m.valor);
  }
}
