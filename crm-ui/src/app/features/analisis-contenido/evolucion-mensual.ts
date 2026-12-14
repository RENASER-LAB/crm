import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { DetalleCuenta } from '../../core/analisis-contenido/modelos';
import { Tarjeta } from '../../shared/ui/tarjeta';
import { entero, mesLegible } from './presentacion';

/**
 * «Evolución por mes» (FR-024): la mediana de vistas por reel de cada mes, con cuántos reels hubo. Un mes sin reels dice «sin
 * reels», no cero. Es una tabla con una barra al lado de la cifra: la cifra es la que se lee.
 */
@Component({
  selector: 'app-evolucion-mensual',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Tarjeta],
  template: `
    <app-tarjeta titulo="Evolución por mes">
      @if (meses().length === 0) {
        <p class="vacio">Todavía no hay meses para enseñar.</p>
      } @else {
        <div class="tabla">
          <table>
            <caption class="sr-only">Mediana de vistas por {{ uno() }} en cada mes</caption>
            <thead>
              <tr>
                <th scope="col">Mes</th>
                <th scope="col" class="num">{{ varios() === 'reels' ? 'Reels' : 'Videos' }}</th>
                <th scope="col" class="num">Vistas por {{ uno() }} (mediana)</th>
                <th scope="col" class="barra-col"><span class="sr-only">Comparación</span></th>
              </tr>
            </thead>
            <tbody>
              @for (m of meses(); track m.mes) {
                <tr>
                  <th scope="row">{{ m.nombre }}</th>
                  <td class="num">{{ m.reels }}</td>
                  <td class="num">
                    @if (m.medianaVistas == null) {
                      <span class="sin">sin {{ varios() }}</span>
                    } @else {
                      {{ m.texto }}
                    }
                  </td>
                  <td class="barra-col" aria-hidden="true">
                    @if (m.ancho != null) {
                      <div class="barra" [style.width.%]="m.ancho"></div>
                    }
                  </td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      }
    </app-tarjeta>
  `,
  styles: `
    :host {
      display: block;
    }
    table {
      min-width: 0;
    }
    th.num,
    td.num {
      text-align: right;
    }
    tbody th[scope='row'] {
      position: static;
      background: transparent;
      color: var(--texto);
      white-space: nowrap;
    }
    tbody th[scope='row']::first-letter {
      text-transform: uppercase;
    }
    .barra-col {
      width: 30%;
    }
    .barra {
      height: 0.6rem;
      min-width: 0.25rem;
      border-radius: var(--r-sm);
      background: var(--acento);
    }
    .sin,
    .vacio {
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
export class EvolucionMensual {
  readonly detalle = input.required<DetalleCuenta>();

  /** Facebook no separa los reels: ahí son videos. */
  protected readonly uno = computed(() => (this.detalle().cuenta.red === 'INSTAGRAM' ? 'reel' : 'video'));
  protected readonly varios = computed(() => `${this.uno()}s`);
  protected readonly meses = computed(() => {
    const lista = this.detalle().evolucion;
    const tope = Math.max(0, ...lista.map((m) => m.medianaVistas ?? 0));
    return lista.map((m) => ({
      ...m,
      nombre: mesLegible(m.mes),
      texto: entero(m.medianaVistas),
      ancho: m.medianaVistas == null || tope === 0 ? null : Math.max(3, (m.medianaVistas / tope) * 100),
    }));
  });
}
