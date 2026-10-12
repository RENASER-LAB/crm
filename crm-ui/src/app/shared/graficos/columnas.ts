import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { rejilla } from './escala';

export interface Columna {
  /** Debajo de la columna: «08/10». */
  etiqueta: string;
  valor: number;
  /** El texto completo, para el `<title>` y la tabla: el de la publicación. */
  titulo: string;
  /** Si la hay, la columna abre esta dirección en otra pestaña. */
  enlace?: string;
}

const ANCHO = 300;
const ALTO = 190;
const IZQ = 40;
const ABAJO = 30;
const ARRIBA = 24;

export interface ColumnaPintada extends Columna {
  x: number;
  y: number;
  ancho: number;
  alto: number;
  mejor: boolean;
}

/**
 * La geometría de las columnas del tablero de partida (`renderWatch`): hasta 8, la mejor destacada, y
 * una rejilla con 2 pasos «bonitos» en segundos.
 */
export function geometriaColumnas(columnas: readonly Columna[]): {
  lineas: { y: number; texto: string }[];
  columnas: ColumnaPintada[];
} | null {
  const lista = columnas.slice(-8);
  if (!lista.length) return null;
  const { paso, tope } = rejilla(Math.max(...lista.map((c) => c.valor)), 2);
  const mejor = Math.max(...lista.map((c) => c.valor));
  const y = (v: number) => ARRIBA + (ALTO - ARRIBA - ABAJO) * (1 - v / tope);
  const hueco = (ANCHO - IZQ - 4) / lista.length;

  const lineas: { y: number; texto: string }[] = [];
  for (let v = 0; v <= tope; v += paso) lineas.push({ y: y(v), texto: `${v}s` });
  return {
    lineas,
    columnas: lista.map((c, i) => {
      const alto = ((ALTO - ARRIBA - ABAJO) * c.valor) / tope;
      return {
        ...c,
        x: IZQ + 3 + i * hueco,
        y: ALTO - ABAJO - alto,
        ancho: Math.max(hueco - 6, 4),
        alto,
        mejor: c.valor === mejor,
      };
    }),
  };
}

/**
 * Columnas (specs/006, research R6): el tiempo medio de visualización de los últimos reels, con el mejor
 * destacado y cada columna enlazada a su publicación. Para lectores de pantalla, un resumen y una tabla.
 */
@Component({
  selector: 'app-grafico-columnas',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (geometria(); as g) {
      <svg [attr.viewBox]="viewBox" role="img" [attr.aria-label]="resumen()">
        @for (l of g.lineas; track l.y) {
          <line class="rejilla" [attr.x1]="izq" [attr.x2]="ancho" [attr.y1]="l.y" [attr.y2]="l.y" />
          <text class="eje" [attr.x]="izq - 6" [attr.y]="l.y + 5" text-anchor="end">
            {{ l.texto }}
          </text>
        }
        @for (c of g.columnas; track $index) {
          @if (c.enlace) {
            <a [attr.href]="c.enlace" target="_blank" rel="noopener">
              <title>{{ c.titulo }} · {{ c.valor }} s</title>
              <rect
                [attr.x]="c.x"
                [attr.y]="c.y"
                [attr.width]="c.ancho"
                [attr.height]="c.alto"
                rx="3"
                class="columna"
                [class.mejor]="c.mejor"
              />
            </a>
          } @else {
            <rect
              [attr.x]="c.x"
              [attr.y]="c.y"
              [attr.width]="c.ancho"
              [attr.height]="c.alto"
              rx="3"
              class="columna"
              [class.mejor]="c.mejor"
            >
              <title>{{ c.titulo }} · {{ c.valor }} s</title>
            </rect>
          }
          <text class="valor" [attr.x]="c.x + c.ancho / 2" [attr.y]="c.y - 6" text-anchor="middle">
            {{ c.valor }}
          </text>
          <text class="eje" [attr.x]="c.x + c.ancho / 2" [attr.y]="alto - 8" text-anchor="middle">
            {{ c.etiqueta }}
          </text>
        }
      </svg>
      <table class="sr-only">
        <caption>
          {{
            etiqueta()
          }}
        </caption>
        <thead>
          <tr>
            <th scope="col">Publicación</th>
            <th scope="col">Segundos</th>
          </tr>
        </thead>
        <tbody>
          @for (c of g.columnas; track $index) {
            <tr>
              <td>{{ c.titulo }}</td>
              <td>{{ c.valor }}</td>
            </tr>
          }
        </tbody>
      </table>
    } @else {
      <p class="vacio">{{ textoVacio() }}</p>
    }
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }
    svg {
      display: block;
      width: 100%;
      height: auto;
    }
    .rejilla {
      stroke: var(--borde);
    }
    .eje {
      fill: var(--texto-sec);
      font-size: 15px;
    }
    .valor {
      fill: var(--texto);
      font-size: 15px;
      font-variant-numeric: tabular-nums;
    }
    .columna {
      fill: var(--acento);
      opacity: 0.55;
    }
    .columna.mejor {
      opacity: 1;
    }
    a:focus-visible .columna {
      outline: 2px solid var(--acento);
      stroke: var(--texto);
      stroke-width: 1.5;
    }
    .sr-only {
      position: absolute;
      width: 1px;
      height: 1px;
      padding: 0;
      margin: -1px;
      overflow: hidden;
      clip-path: inset(50%);
      white-space: nowrap;
    }
  `,
})
export class GraficoColumnas {
  readonly columnas = input.required<readonly Columna[]>();
  readonly etiqueta = input.required<string>();
  readonly textoVacio = input('Sin datos');

  protected readonly geometria = computed(() => geometriaColumnas(this.columnas()));
  protected readonly resumen = computed(() => {
    const g = this.geometria();
    if (!g) return this.etiqueta();
    const mejor = g.columnas.find((c) => c.mejor)!;
    return `${this.etiqueta()}: ${g.columnas.length} reels; el mejor, ${mejor.valor} s (${mejor.titulo})`;
  });
  protected readonly viewBox = `0 0 ${ANCHO} ${ALTO}`;
  protected readonly ancho = ANCHO;
  protected readonly alto = ALTO;
  protected readonly izq = IZQ;
}
