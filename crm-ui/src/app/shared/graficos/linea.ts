import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { miles } from '../numeros';
import { diaMes, pasoBonito, rejilla } from './escala';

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
  /** El trazo; con huecos, un tramo por cada racha de días seguidos (cada uno empieza con `M`). */
  camino: string;
  area: string;
  ultimo: { x: number; y: number };
  /** Los puntos sin vecinos: un tramo de un solo día no tiene línea y se dibuja como un punto. */
  sueltos: { x: number; y: number }[];
  /** Los días sin punto entre el primero y el último (solo `porFecha`). */
  huecos: number;
  /** Dónde empieza el eje: 0, salvo con `ejeAjustado` y los valores lejos del cero. */
  base: number;
}

/** Cómo se colocan los puntos. Sin opciones, como siempre: uno detrás de otro y el eje desde 0. */
export interface OpcionesLinea {
  /**
   * Cada punto en su fecha, entre la primera y la última: un día sin punto deja un hueco y corta la
   * línea (specs/007, R10). Sirve para las fotos diarias de TikTok, donde un día puede faltar.
   */
  porFecha?: boolean;
  /**
   * Un eje que no empieza en 0 cuando los valores están lejos de él (el menor pasa de la mitad del
   * mayor): 67 500 seguidores que cambian de 20 en 20 serían una línea plana.
   */
  ejeAjustado?: boolean;
}

const DIA_MS = 86_400_000;

/** 'AAAA-MM-DD' → número de día (UTC), para medir la distancia entre fechas sin husos horarios. */
function numeroDeDia(fecha: string): number {
  const [a, m, d] = fecha.slice(0, 10).split('-').map(Number);
  return Math.round(Date.UTC(a, m - 1, d) / DIA_MS);
}

function fechaDeNumero(n: number): string {
  return new Date(n * DIA_MS).toISOString().slice(0, 10);
}

/** El tramo del eje: desde 0, o, con `ajustado` y los valores lejos del cero, cerca de ellos. */
function rangoDelEje(
  valores: readonly number[],
  ajustado: boolean,
): { base: number; paso: number; tope: number } {
  const max = Math.max(...valores);
  const min = Math.min(...valores);
  if (!ajustado || min <= 0 || min < max / 2) return { base: 0, ...rejilla(max, 3) };
  const paso = Math.max(1, pasoBonito((max - min) / 3));
  let base = Math.floor(min / paso) * paso;
  let tope = Math.ceil(max / paso) * paso;
  // Todos iguales: una línea en medio, no pegada al borde.
  if (tope === base) {
    base -= paso;
    tope += paso;
  }
  return { base, paso, tope };
}

/**
 * La geometría de la serie diaria del tablero de partida (`renderLine`): rejilla con 3 pasos
 * «bonitos», marcas de inicio, mitad y fin, el camino, el área y el último punto. Nula sin puntos.
 *
 * Con `porFecha`, la x sale de la fecha y cada racha de días seguidos es un tramo propio (con su
 * área); con `ejeAjustado`, el eje puede empezar por encima de 0.
 */
export function geometriaLinea(
  entrada: readonly PuntoLinea[],
  opciones: OpcionesLinea = {},
): GeometriaLinea | null {
  const n = entrada.length;
  if (!n) return null;
  const porFecha = !!opciones.porFecha;
  const puntos = porFecha
    ? [...entrada].sort((a, b) => numeroDeDia(a.fecha) - numeroDeDia(b.fecha))
    : entrada;
  const { base, paso, tope } = rangoDelEje(
    puntos.map((p) => p.valor),
    !!opciones.ejeAjustado,
  );
  const ancho = ANCHO - IZQ - DER;
  const primero = numeroDeDia(puntos[0].fecha);
  const dias = porFecha ? numeroDeDia(puntos[n - 1].fecha) - primero : n - 1;
  // La posición en el eje x, de 0 a `dias`: el orden o el día.
  const pos = (i: number) => (porFecha ? numeroDeDia(puntos[i].fecha) - primero : i);
  const xDe = (d: number) => IZQ + ancho * (dias === 0 ? 0.5 : d / dias);
  const x = (i: number) => xDe(pos(i));
  const y = (v: number) => ARRIBA + (ALTO - ARRIBA - ABAJO) * (1 - (v - base) / (tope - base));

  const lineas: { y: number; texto: string }[] = [];
  for (let v = base; v <= tope; v += paso) lineas.push({ y: y(v), texto: miles(v) });

  // Las marcas de los extremos se alinean hacia dentro: centradas, se cortarían.
  const ancla = (d: number): 'start' | 'middle' | 'end' =>
    dias === 0 ? 'middle' : d === 0 ? 'start' : d === dias ? 'end' : 'middle';
  const marcas = porFecha
    ? [...new Set([0, Math.round(dias / 2), dias])].map((d) => ({
        x: xDe(d),
        texto: diaMes(fechaDeNumero(primero + d)),
        ancla: ancla(d),
      }))
    : [...new Set([0, Math.floor((n - 1) / 2), n - 1])].map((i) => ({
        x: x(i),
        texto: diaMes(puntos[i].fecha),
        ancla: ancla(i),
      }));

  // Los tramos: sin `porFecha`, uno solo; con él, se corta donde falta un día.
  const tramos: number[][] = [];
  puntos.forEach((_, i) => {
    if (i && (!porFecha || pos(i) - pos(i - 1) === 1)) tramos[tramos.length - 1].push(i);
    else tramos.push([i]);
  });
  const xy = (i: number) => `${x(i).toFixed(1)},${y(puntos[i].valor).toFixed(1)}`;
  const suelo = y(base).toFixed(1);
  const camino = tramos.map((t) => t.map((i, k) => `${k ? 'L' : 'M'}${xy(i)}`).join(' ')).join(' ');
  const area = tramos
    .filter((t) => t.length > 1)
    .map(
      (t) =>
        `${t.map((i, k) => `${k ? 'L' : 'M'}${xy(i)}`).join(' ')} L${x(t[t.length - 1]).toFixed(1)},${suelo} L${x(t[0]).toFixed(1)},${suelo} Z`,
    )
    .join(' ');
  const sueltos = tramos
    .filter((t) => t.length === 1 && n > 1)
    .map(([i]) => ({ x: x(i), y: y(puntos[i].valor) }));
  return {
    lineas,
    marcas,
    camino,
    area,
    ultimo: { x: x(n - 1), y: y(puntos[n - 1].valor) },
    sueltos,
    huecos: porFecha ? dias + 1 - n : 0,
    base,
  };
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
        @if (g.area) {
          <path class="area" [attr.d]="g.area" />
        }
        <path class="trazo" [attr.d]="g.camino" />
        @for (p of g.sueltos; track p.x) {
          <circle class="suelto" [attr.cx]="p.x" [attr.cy]="p.y" r="4" />
        }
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
    .suelto {
      fill: var(--acento);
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
  /** Cada punto en su fecha: un día sin punto deja un hueco (ver {@link OpcionesLinea}). */
  readonly porFecha = input(false);
  /** El eje empieza cerca de los valores cuando están lejos del 0 (ver {@link OpcionesLinea}). */
  readonly ejeAjustado = input(false);

  protected readonly geometria = computed(() =>
    geometriaLinea(this.puntos(), { porFecha: this.porFecha(), ejeAjustado: this.ejeAjustado() }),
  );
  protected readonly resumen = computed(() => {
    const p = this.puntos();
    const g = this.geometria();
    if (!p.length || !g) return this.etiqueta();
    const pico = Math.max(...p.map((x) => x.valor));
    // El último por fecha, aunque lleguen desordenados.
    const ultimo = this.porFecha()
      ? [...p].sort((a, b) => a.fecha.localeCompare(b.fecha))[p.length - 1]
      : p[p.length - 1];
    const dias = g.huecos
      ? `${p.length} días con datos de ${p.length + g.huecos}`
      : `${p.length} días`;
    const eje = g.base ? `, el eje empieza en ${miles(g.base)}` : '';
    return `${this.etiqueta()}: ${dias}, pico de ${miles(pico)}, último día ${miles(ultimo.valor)}${eje}`;
  });
  protected readonly miles = miles;
  protected readonly viewBox = `0 0 ${ANCHO} ${ALTO}`;
  protected readonly ancho = ANCHO;
  protected readonly alto = ALTO;
  protected readonly izq = IZQ;
  protected readonly der = DER;
}
