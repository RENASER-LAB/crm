import { ChangeDetectionStrategy, Component, computed, effect, input, output, signal, untracked } from '@angular/core';
import { DetalleFormato, Publicacion, Red } from '../../core/analisis-contenido/modelos';
import { fechaLima } from '../../core/redes/formato';
import { Etiqueta } from '../../shared/ui/etiqueta';
import {
  NO_DISPONIBLE,
  Sentido,
  ariaSort,
  entero,
  multiplo,
  nombreFormato,
  nombreTipo,
  ordenar,
  porcentaje,
  referenciaSalida3s,
  segundos,
  unDecimal,
  veces,
} from './presentacion';

type Clave =
  | 'interes'
  | 'vecesLoNormal'
  | 'alcance'
  | 'guardados'
  | 'compartidos'
  | 'comentarios'
  | 'multiploVistas'
  | 'salida3s'
  | 'segundosVistos';

interface Columna {
  clave: Clave;
  titulo: string;
  solo?: 'reel';
}

const COLUMNAS: readonly Columna[] = [
  { clave: 'interes', titulo: 'Interés' },
  { clave: 'vecesLoNormal', titulo: 'Comparado con lo normal' },
  { clave: 'alcance', titulo: 'Alcance' },
  { clave: 'guardados', titulo: 'Guardados' },
  { clave: 'compartidos', titulo: 'Compartidos' },
  { clave: 'comentarios', titulo: 'Comentarios' },
  { clave: 'multiploVistas', titulo: 'Múltiplo de vistas', solo: 'reel' },
  { clave: 'salida3s', titulo: 'Salida a 3 s', solo: 'reel' },
  { clave: 'segundosVistos', titulo: 'Segundos vistos', solo: 'reel' },
];

/**
 * «Mejores y peores» de un formato (FR-022): las 3 con más interés y las 3 con menos, y la lista completa ordenable por
 * otra columna. Por defecto se ordena por interés, nunca por vistas. Tocar el título de una publicación abre su ficha.
 */
@Component({
  selector: 'app-mejores-peores',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Etiqueta],
  template: `
    @if (filas().length === 0) {
      <p class="vacio">
        {{
          detalle().publicaciones === 0
            ? 'No hay ' + plural() + ' en este periodo.'
            : 'Todavía no hay ' + plural() + ' con 3 días y 100 personas alcanzadas para decir cuáles fueron las mejores y las peores.'
        }}
      </p>
    } @else {
      <div class="tabla" role="region" tabindex="0" [attr.aria-label]="'Mejores y peores ' + plural()">
        <table>
          <caption class="sr-only">
            {{ completa() ? 'Lista completa de ' + plural() + ', ordenable por columna.' : 'Las tres con más interés y las tres con menos.' }}
          </caption>
          <thead>
            <tr>
              <th scope="col">{{ titulo() }}</th>
              @for (c of columnas(); track c.clave) {
                <th scope="col" class="num" [attr.aria-sort]="completa() ? ariaSort(c.clave, clave(), sentido()) : null">
                  @if (completa()) {
                    <button type="button" class="orden" (click)="ordenarPor(c.clave)">
                      {{ c.titulo }}
                      <span class="flecha" aria-hidden="true">{{ c.clave === clave() ? (sentido() === 'asc' ? '▲' : '▼') : '' }}</span>
                    </button>
                  } @else {
                    {{ c.titulo }}
                  }
                </th>
              }
            </tr>
          </thead>
          <tbody>
            @for (p of filas(); track p.publicacion.id) {
              <tr>
                <th scope="row">
                  <div class="publicacion">
                    @if (p.publicacion.imagen && !fallaron().has(p.publicacion.id)) {
                      <img
                        class="mini"
                        [src]="p.publicacion.imagen"
                        alt=""
                        width="44"
                        height="44"
                        loading="lazy"
                        referrerpolicy="no-referrer"
                        (error)="fallo(p.publicacion.id)"
                      />
                    } @else {
                      <span class="mini sin-imagen" aria-hidden="true">{{ titulo() }}</span>
                    }
                    <div class="texto">
                      <button type="button" class="enlace" (click)="abrir.emit(p.publicacion)">
                        @if (p.grupo) {
                          <span class="sr-only">{{ p.grupo }}: </span>
                        }
                        {{ p.publicacion.primeraLinea || 'Sin texto' }}
                      </button>
                      <span class="sub">{{ tipo(p.publicacion) }}, {{ fecha(p.publicacion.publicadaEn) }}</span>
                      <span class="marcas">
                        @if (p.publicacion.reciente) {
                          <app-etiqueta tono="info" texto="reciente" />
                        }
                        @if (p.publicacion.pocaGente) {
                          <app-etiqueta tono="aviso" texto="pocas personas" />
                        }
                        @if (p.publicacion.yaNoEsta) {
                          <app-etiqueta tono="neutro" texto="ya no está en la red" />
                        }
                      </span>
                    </div>
                  </div>
                </th>
                <td class="num">{{ unDecimal(p.publicacion.interes) }}</td>
                <td class="num">
                  @if (p.publicacion.vecesLoNormal == null) {
                    <span class="sin">{{ noDisponible }}</span>
                  } @else {
                    <app-etiqueta [texto]="veces(p.publicacion.vecesLoNormal)" [tono]="p.publicacion.vecesLoNormal >= 1 ? 'ok' : 'mal'" />
                  }
                </td>
                <td class="num">{{ entero(p.publicacion.alcance) }}</td>
                <td class="num">{{ entero(p.publicacion.guardados) }}</td>
                <td class="num">{{ entero(p.publicacion.compartidos) }}</td>
                <td class="num">{{ entero(p.publicacion.comentarios) }}</td>
                @if (esVideo()) {
                  <td class="num">{{ multiplo(p.publicacion.multiploVistas) }}</td>
                  <td class="num">
                    {{ porcentaje(p.publicacion.salida3s) }}
                    @if (referencia(p.publicacion.salida3s); as r) {
                      <app-etiqueta [texto]="r.texto" [tono]="r.tono" />
                    }
                  </td>
                  <td class="num">{{ segundos(p.publicacion.segundosVistos) }}</td>
                }
              </tr>
            }
          </tbody>
        </table>
      </div>
      <div class="pie">
        @if (detalle().mejores.length === 0 && detalle().peores.length) {
          <p class="nota">Nadie guardó, compartió ni comentó {{ plural() }} en este periodo, por eso no hay mejores.</p>
        }
        @if (esVideo()) {
          <p class="nota">
            Referencia gruesa: salir antes de los 3 segundos en menos del 50 % de los casos está bien y en más del 70 % está mal.
            Compartir 1 vez o más por cada 100 personas alcanzadas está bien.
          </p>
        }
        @if (detalle().todas.length > filasResumen().length || completa()) {
          <button type="button" class="ver-todas" [attr.aria-expanded]="completa()" (click)="completa.set(!completa())">
            {{ completa() ? 'Ver solo las mejores y las peores' : 'Ver la lista completa (' + detalle().todas.length + ')' }}
          </button>
        }
      </div>
    }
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
    .tabla:focus-visible,
    .enlace:focus-visible,
    .orden:focus-visible,
    .ver-todas:focus-visible {
      outline: 2px solid var(--acento);
      outline-offset: 2px;
    }
    table {
      min-width: 62rem;
    }
    thead th {
      white-space: normal;
      vertical-align: bottom;
    }
    th.num,
    td.num {
      text-align: right;
    }
    tbody th[scope='row'] {
      position: static;
      background: transparent;
      color: var(--texto);
      white-space: normal;
      min-width: 16rem;
    }
    .publicacion {
      display: flex;
      align-items: center;
      gap: var(--e-3);
    }
    .mini {
      flex: none;
      width: 2.75rem;
      height: 2.75rem;
      object-fit: cover;
      border-radius: var(--r-sm);
      background: var(--info-fondo);
    }
    .sin-imagen {
      display: grid;
      place-items: center;
      font-size: 0.6rem;
      font-weight: 650;
      color: var(--info-texto);
    }
    .texto {
      display: grid;
      gap: 0.1rem;
      min-width: 0;
    }
    .enlace {
      padding: 0;
      border: 0;
      background: transparent;
      color: var(--acento-texto);
      font: inherit;
      font-weight: 600;
      text-align: left;
      overflow-wrap: anywhere;
    }
    .enlace:hover {
      text-decoration: underline;
    }
    .sub {
      font-size: var(--fs-sm);
      font-weight: 400;
      color: var(--texto-sec);
    }
    .marcas {
      display: flex;
      flex-wrap: wrap;
      gap: var(--e-1);
    }
    .marcas:empty {
      display: none;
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
    .flecha {
      display: inline-block;
      min-width: 0.8em;
      font-size: 0.7em;
    }
    .pie {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--e-3);
      margin-top: var(--e-3);
    }
    .nota {
      flex: 1 1 24rem;
      margin: 0;
      font-size: var(--fs-sm);
      color: var(--texto-sec);
    }
    .vacio,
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
export class MejoresPeores {
  readonly detalle = input.required<DetalleFormato>();
  readonly red = input.required<Red>();
  /** Tocar una publicación pide su ficha. */
  readonly abrir = output<Publicacion>();

  protected readonly completa = signal(false);
  protected readonly clave = signal<Clave>('interes');
  protected readonly sentido = signal<Sentido>('desc');
  /** Las miniaturas que no cargaron: se cambian por el cuadro con el nombre del formato. */
  protected readonly fallaron = signal<ReadonlySet<string>>(new Set());

  protected readonly esVideo = computed(() => this.detalle().formato === 'VIDEO');
  protected readonly titulo = computed(() => (this.esVideo() ? 'Video' : 'Flyer'));
  protected readonly plural = computed(() => nombreFormato(this.detalle().formato, true));
  protected readonly columnas = computed(() => COLUMNAS.filter((c) => c.solo !== 'reel' || this.esVideo()));

  /** Las mejores y luego las peores, cada una con su grupo para el lector de pantalla. */
  protected readonly filasResumen = computed(() => {
    const d = this.detalle();
    return [
      ...d.mejores.map((publicacion) => ({ publicacion, grupo: 'Entre las mejores' })),
      ...d.peores.map((publicacion) => ({ publicacion, grupo: 'Entre las peores' })),
    ];
  });

  protected readonly filas = computed(() => {
    if (!this.completa()) return this.filasResumen();
    const clave = this.clave();
    return ordenar(this.detalle().todas, (p) => p[clave], this.sentido()).map((publicacion) => ({
      publicacion,
      grupo: '',
    }));
  });

  protected readonly noDisponible = NO_DISPONIBLE;
  protected readonly ariaSort = ariaSort;
  protected readonly entero = entero;
  protected readonly unDecimal = unDecimal;
  protected readonly veces = veces;
  protected readonly multiplo = multiplo;
  protected readonly segundos = segundos;
  protected readonly porcentaje = porcentaje;
  protected readonly referencia = referenciaSalida3s;

  constructor() {
    // Al cambiar de formato se vuelve a la vista corta, ordenada por interés.
    effect(() => {
      this.detalle().formato;
      untracked(() => {
        this.completa.set(false);
        this.clave.set('interes');
        this.sentido.set('desc');
      });
    });
  }

  protected tipo(p: Publicacion): string {
    return nombreTipo(p.tipo);
  }
  protected fecha(instante: string): string {
    return fechaLima(instante);
  }
  protected fallo(id: string): void {
    this.fallaron.update((s) => new Set(s).add(id));
  }
  protected ordenarPor(clave: Clave): void {
    if (this.clave() === clave) this.sentido.set(this.sentido() === 'asc' ? 'desc' : 'asc');
    else {
      this.clave.set(clave);
      this.sentido.set('desc');
    }
  }
}
