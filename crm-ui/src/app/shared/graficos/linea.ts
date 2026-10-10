import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { miles } from '../numeros';
import { diaMes, rejilla } from './escala';

export interface PuntoLinea {
  /** AAAA-MM-DD */
  fecha: string;
  valor: number;
}

const ANCHO = 640;
const ALTO = 220;
const IZQ = 60;
const DER = 14;
const ARRIBA = 16;
const ABAJO = 34;

export interface GeometriaLinea {
  lineas: { y: number; texto: string }[];
  marcas: { x: number; texto: string; ancla: 'start' | 'middle' | 'end' }[];
  camino: string;
  area: string;
  ultimo: { x: number; y: number };
}

/**
 * La geometría de la serie diaria del tablero de partida (`renderLine`): rejilla con 3 pasos
 * «bonitos», marcas de inicio, mitad y fin, el camino, el área y el último punto. Nula sin puntos.
 */
export function geometriaLinea(puntos: readonly PuntoLinea[]): GeometriaLinea | null {
  const n = puntos.length;
  if (!n) return null;
  const { paso, tope } = rejilla(Math.max(...puntos.map((p) => p.valor)), 3);
  const x = (i: number) => IZQ + (ANCHO - IZQ - DER) * (n === 1 ? 0.5 : i / (n - 1));
  const y = (v: number) => ARRIBA + (ALTO - ARRIBA - ABAJO) * (1 - v / tope);

  const lineas: { y: number; texto: string }[] = [];
  for (let v = 0; v <= tope; v += paso) lineas.push({ y: y(v), texto: miles(v) });
  // Las marcas de los extremos se alinean hacia dentro: centradas, se cortarían.
  const marcas = [...new Set([0, Math.floor((n - 1) / 2), n - 1])].map((i) => ({
    x: x(i),
    texto: diaMes(puntos[i].fecha),
    ancla: (n === 1 ? 'middle' : i === 0 ? 'start' : i === n - 1 ? 'end' : 'middle') as
      'start' | 'middle' | 'end',
  }));
  const camino = puntos
    .map((p, i) => `${i ? 'L' : 'M'}${x(i).toFixed(1)},${y(p.valor).toFixed(1)}`)
    .join(' ');
  const area = `${camino} L${x(n - 1).toFixed(1)},${y(0).toFixed(1)} L${x(0).toFixed(1)},${y(0).toFixed(1)} Z`;
  return { lineas, marcas, camino, area, ultimo: { x: x(n - 1), y: y(puntos[n - 1].valor) } };
}

/**
 * Serie diaria con área (specs/006, research R6; `linea.ts` de la 004, T024). Colores de los tokens
 * de la consola, así que sigue el tema y el acento. Para lectores de pantalla, la imagen lleva un
 * resumen y debajo va una tabla con los datos.
 */
@Component({
  selector: 'app-grafico-linea',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (geometria(); as g) {
      <svg [attr.viewBox]="viewBox" role="img" [attr.aria-label]="resumen()">
        @for (l of g.lineas; track l.y) {
          <line
            class="rejilla"
            [attr.x1]="izq"
            [attr.x2]="ancho - der"
            [attr.y1]="l.y"
            [attr.y2]="l.y"
          />
          <text class="eje" [attr.x]="izq - 8" [attr.y]="l.y + 5" text-anchor="end">
            {{ l.texto }}
          </text>
        }
        @for (m of g.marcas; track m.x) {
          <text class="eje" [attr.x]="m.x" [attr.y]="alto - 8" [attr.text-anchor]="m.ancla">
            {{ m.texto }}
          </text>
        }
        <path class="area" [attr.d]="g.area" />
        <path class="trazo" [attr.d]="g.camino" />
        <circle class="ultimo" [attr.cx]="g.ultimo.x" [attr.cy]="g.ultimo.y" r="5" />
      </svg>
      <table class="sr-only">
        <caption>
          {{
            etiqueta()
          }}
        </caption>
        <thead>
          <tr>
            <th scope="col">Día</th>
            <th scope="col">{{ nombreValor() }}</th>
          </tr>
        </thead>
        <tbody>
          @for (p of puntos(); track p.fecha) {
            <tr>
              <td>{{ p.fecha }}</td>
              <td>{{ miles(p.valor) }}</td>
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
      font-size: 16px;
      font-variant-numeric: tabular-nums;
    }
    .area {
      fill: var(--acento);
      opacity: 0.16;
    }
    .trazo {
      fill: none;
      stroke: var(--acento);
      stroke-width: 2.5;
      stroke-linejoin: round;
    }
    .ultimo {
      fill: var(--acento);
      stroke: var(--superficie);
      stroke-width: 2;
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
export class GraficoLinea {
  readonly puntos = input.required<readonly PuntoLinea[]>();
  /** Qué muestra, para el lector de pantalla: «Alcance diario». */
  readonly etiqueta = input.required<string>();
  readonly nombreValor = input('Valor');
  readonly textoVacio = input('Sin datos en el periodo');

  protected readonly geometria = computed(() => geometriaLinea(this.puntos()));
  protected readonly resumen = computed(() => {
    const p = this.puntos();
    if (!p.length) return this.etiqueta();
    const pico = Math.max(...p.map((x) => x.valor));
    return `${this.etiqueta()}: ${p.length} días, pico de ${miles(pico)}, último día ${miles(p[p.length - 1].valor)}`;
  });
  protected readonly miles = miles;
  protected readonly viewBox = `0 0 ${ANCHO} ${ALTO}`;
  protected readonly ancho = ANCHO;
  protected readonly alto = ALTO;
  protected readonly izq = IZQ;
  protected readonly der = DER;
}
