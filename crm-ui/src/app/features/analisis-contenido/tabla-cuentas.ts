import { ChangeDetectionStrategy, Component, computed, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { FilaCuenta, Medida, Red } from '../../core/analisis-contenido/modelos';
import { segmentoDeRed } from '../../core/analisis-contenido/analisis-contenido-api';
import { Etiqueta } from '../../shared/ui/etiqueta';
import { CeldaMedida } from './celda-medida';
import { Sentido, ariaSort, dias, entero, ordenar, tonoDias } from './presentacion';

type Clave =
  | 'nombre'
  | 'seguidores'
  | 'publicaciones'
  | 'interesVideo'
  | 'interesFlyer'
  | 'alcanceVideo'
  | 'alcanceFlyer'
  | 'diasSinPublicar';

interface Columna {
  clave: Clave;
  titulo: string;
}

/** Las columnas del tablero (maqueta aprobada). En Facebook el alcance se llama «espectadores» (FR-015). */
export function columnasDe(red: Red): Columna[] {
  const alcance = red === 'INSTAGRAM' ? 'Alcance' : 'Espectadores';
  return [
    { clave: 'nombre', titulo: red === 'INSTAGRAM' ? 'Cuenta' : 'Página' },
    { clave: 'seguidores', titulo: 'Seguidores' },
    { clave: 'publicaciones', titulo: 'Publicaciones' },
    { clave: 'interesVideo', titulo: 'Interés en videos' },
    { clave: 'interesFlyer', titulo: 'Interés en flyers' },
    { clave: 'alcanceVideo', titulo: `${alcance} por video` },
    { clave: 'alcanceFlyer', titulo: `${alcance} por flyer` },
    { clave: 'diasSinPublicar', titulo: 'Sin publicar' },
  ];
}

function valorDe(f: FilaCuenta, clave: Clave): string | number | null {
  switch (clave) {
    case 'nombre':
      return f.nombre;
    case 'interesVideo':
    case 'interesFlyer':
    case 'alcanceVideo':
    case 'alcanceFlyer':
      return (f[clave] as Medida).valor;
    default:
      return f[clave];
  }
}

/**
 * La tabla de las cuentas de una red (FR-018, FR-019, FR-020). Se ordena por cualquier columna: el encabezado es un botón y
 * la columna ordenada lleva `aria-sort`. Lo que no tiene valor va siempre al final.
 */
@Component({
  selector: 'app-tabla-cuentas',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, Etiqueta, CeldaMedida],
  template: `
    <div class="tabla" role="region" tabindex="0" [attr.aria-label]="'Tabla de ' + titulo()">
      <table>
        <caption class="sr-only">
          {{ titulo() }}: se puede ordenar por cualquier columna con el botón de su encabezado.
        </caption>
        <thead>
          <tr>
            @for (c of columnas(); track c.clave) {
              <th scope="col" [class.num]="c.clave !== 'nombre'" [attr.aria-sort]="ariaSort(c.clave, clave(), sentido())">
                <button type="button" class="orden" (click)="ordenarPor(c.clave)">
                  {{ c.titulo }}
                  <span class="flecha" aria-hidden="true">{{ c.clave === clave() ? (sentido() === 'asc' ? '▲' : '▼') : '' }}</span>
                </button>
              </th>
            }
          </tr>
        </thead>
        <tbody>
          @for (f of filasOrdenadas(); track f.cuentaId) {
            <tr>
              <th scope="row">
                <a [routerLink]="['/analisis-contenido', segmento(), f.cuentaId]">{{ f.nombre }}</a>
                @if (f.publicaciones === 0) {
                  <span class="nota">Sin publicaciones en este periodo</span>
                }
              </th>
              <td class="num">{{ entero(f.seguidores) }}</td>
              <td class="num">{{ entero(f.publicaciones) }}</td>
              <td class="num"><app-celda-medida [medida]="f.interesVideo" [decimales]="true" /></td>
              <td class="num"><app-celda-medida [medida]="f.interesFlyer" [decimales]="true" /></td>
              <td class="num"><app-celda-medida [medida]="f.alcanceVideo" /></td>
              <td class="num"><app-celda-medida [medida]="f.alcanceFlyer" /></td>
              <td class="num">
                @if (f.diasSinPublicar === null) {
                  <span class="sin">No disponible</span>
                } @else {
                  <app-etiqueta [texto]="dias(f.diasSinPublicar)" [tono]="tonoDias(f.diasSinPublicar)" />
                }
              </td>
            </tr>
          }
        </tbody>
      </table>
    </div>
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }
    /* relative: el título oculto de la tabla (sr-only) no debe agrandar la página al deslizar en el celular. */
    .tabla {
      position: relative;
      background: var(--superficie);
      border: 1px solid var(--borde);
      border-radius: var(--r-lg);
      overflow-x: auto;
    }
    .tabla:focus-visible {
      outline: 2px solid var(--acento);
      outline-offset: 2px;
    }
    table {
      min-width: 46rem;
    }
    th.num,
    td.num {
      text-align: right;
    }
    thead th {
      white-space: normal;
      vertical-align: bottom;
    }
    tbody th[scope='row'] {
      position: static;
      background: transparent;
      color: var(--texto);
      white-space: normal;
    }
    tbody th[scope='row'] a {
      color: var(--acento-texto);
    }
    .orden {
      display: inline-flex;
      align-items: flex-end;
      gap: var(--e-1);
      padding: 0;
      border: 0;
      background: transparent;
      color: inherit;
      font: inherit;
      font-weight: 550;
      text-align: inherit;
    }
    .orden:focus-visible,
    a:focus-visible {
      outline: 2px solid var(--acento);
      outline-offset: 2px;
      border-radius: var(--r-sm);
    }
    .flecha {
      display: inline-block;
      min-width: 0.8em;
      font-size: 0.7em;
    }
    .nota {
      display: block;
      font-weight: 400;
      font-size: var(--fs-xs);
      color: var(--texto-sec);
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
    /* La primera columna se queda a la vista cuando la tabla se desliza de lado en el celular. */
    @media (max-width: 767.98px) {
      thead th:first-child,
      tbody th[scope='row'] {
        position: sticky;
        left: 0;
        z-index: 1;
        background: var(--superficie);
        min-width: 7rem;
      }
      thead th:first-child {
        background: var(--superficie-2);
      }
    }
  `,
})
export class TablaCuentas {
  readonly red = input.required<Red>();
  readonly filas = input.required<readonly FilaCuenta[]>();

  /** Por defecto, las cuentas más grandes primero (como la maqueta). */
  protected readonly clave = signal<Clave>('seguidores');
  protected readonly sentido = signal<Sentido>('desc');

  protected readonly columnas = computed(() => columnasDe(this.red()));
  protected readonly segmento = computed(() => segmentoDeRed(this.red()));
  protected readonly titulo = computed(() => (this.red() === 'INSTAGRAM' ? 'cuentas de Instagram' : 'páginas de Facebook'));
  protected readonly filasOrdenadas = computed(() => {
    const clave = this.clave();
    return ordenar(this.filas(), (f) => valorDe(f, clave), this.sentido());
  });

  protected readonly ariaSort = ariaSort;
  protected readonly entero = entero;
  protected readonly dias = dias;
  protected readonly tonoDias = tonoDias;

  protected ordenarPor(clave: Clave): void {
    if (this.clave() === clave) {
      this.sentido.set(this.sentido() === 'asc' ? 'desc' : 'asc');
    } else {
      this.clave.set(clave);
      // Los nombres de la A a la Z; las cifras, de mayor a menor.
      this.sentido.set(clave === 'nombre' ? 'asc' : 'desc');
    }
  }
}
