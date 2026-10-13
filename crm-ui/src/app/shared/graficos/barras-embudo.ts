import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { miles, porcentaje } from '../numeros';

export interface FilaBarra {
  etiqueta: string;
  /** Nulo: Meta (o el CRM) no lo dio; se muestra «n/d», nunca 0. */
  valor: number | null | undefined;
  /** Un paso que aún no se puede medir («Agendas», «Ventas»): va rayado, sin cifra. */
  pendiente?: boolean;
  /** 1 a 6: el `--tono-n`. Sin él, por orden. */
  tono?: number;
}

export interface BarraPintada {
  etiqueta: string;
  /** Ancho de la barra, 0 a 100. */
  ancho: number;
  /** La cifra a la derecha: «1,248», «n/d» o «pendiente». */
  cifra: string;
  /** Debajo de la etiqueta: «base», «→ 12.5%», «—» o «pendiente» en el embudo; vacío en barras. */
  paso: string;
  tono: number;
  pendiente: boolean;
}

const esNumero = (v: number | null | undefined): v is number => v != null && Number.isFinite(v);

/** Barras proporcionales a la suma (`renderFormats` del tablero de partida). */
export function barrasProporcionales(filas: readonly FilaBarra[]): BarraPintada[] {
  const suma = filas.reduce((s, f) => s + (esNumero(f.valor) ? f.valor : 0), 0);
  return filas.map((f, i) => ({
    etiqueta: f.etiqueta,
    ancho: suma && esNumero(f.valor) ? (f.valor / suma) * 100 : 0,
    cifra: esNumero(f.valor) ? miles(f.valor) : 'n/d',
    paso: '',
    tono: f.tono ?? (i % 6) + 1,
    pendiente: false,
  }));
}

/**
 * El embudo en escala logarítmica (`renderFunnel` del tablero), para que se vean todos los pasos aunque
 * el primero sea mil veces mayor. Cada paso dice cuánto pasa del anterior.
 */
export function pasosDeEmbudo(filas: readonly FilaBarra[]): BarraPintada[] {
  const tope = Math.max(esNumero(filas[0]?.valor) ? filas[0].valor : 1, 1);
  return filas.map((f, i) => {
    if (f.pendiente) {
      return {
        etiqueta: f.etiqueta,
        ancho: 100,
        cifra: 'pendiente',
        paso: 'pendiente',
        tono: 1,
        pendiente: true,
      };
    }
    const v = f.valor;
    const anterior = i ? filas[i - 1].valor : null;
    const ancho =
      esNumero(v) && v > 0 ? Math.max(3, (Math.log10(v + 1) / Math.log10(tope + 1)) * 100) : 0;
    const paso =
      i === 0
        ? 'base'
        : esNumero(v) && esNumero(anterior) && anterior > 0
          ? `→ ${porcentaje(Math.round((v / anterior) * 1000) / 10)}`
          : '—';
    return {
      etiqueta: f.etiqueta,
      ancho,
      cifra: esNumero(v) ? miles(v) : 'n/d',
      paso,
      tono: 1,
      pendiente: false,
    };
  });
}

/**
 * Barras horizontales (specs/006, research R6; `barras-embudo.ts` de la 004, T025), en dos modos:
 * `barras`, proporcionales a la suma, y `embudo`, en escala logarítmica con el paso entre filas y las
 * filas pendientes rayadas. Las cifras van en texto, así que las barras son decorativas para el lector
 * de pantalla.
 */
@Component({
  selector: 'app-grafico-barras',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (vacio()) {
      <p class="vacio">{{ textoVacio() }}</p>
    } @else {
      <ol class="filas" [attr.aria-label]="etiqueta()" [class.embudo]="modo() === 'embudo'">
        @for (b of barras(); track b.etiqueta) {
          <li [class.pendiente]="b.pendiente">
            <span class="nombre">
              {{ b.etiqueta }}
              @if (b.paso) {
                <small>{{ ' ' }}{{ b.paso }}</small>
              }
            </span>
            <span class="pista" aria-hidden="true">
              <span class="barra" [attr.data-tono]="b.tono" [style.width.%]="b.ancho"></span>
            </span>
            <b class="num">{{ ' ' }}{{ b.cifra }}</b>
          </li>
        }
      </ol>
      @if (modo() === 'embudo') {
        <p class="nota">Barras en escala logarítmica para que se vean todos los pasos.</p>
      }
    }
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }
    .filas {
      list-style: none;
      margin: 0;
      padding: 0;
      display: grid;
      gap: var(--e-3);
    }
    li {
      display: grid;
      grid-template-columns: 8.5rem minmax(0, 1fr) 4.5rem;
      gap: var(--e-3);
      align-items: center;
      font-size: var(--fs-sm);
    }
    .nombre {
      display: flex;
      flex-direction: column;
      color: var(--texto);
    }
    .nombre small {
      font-size: var(--fs-xs);
      color: var(--texto-sec);
    }
    .pista {
      height: 0.6rem;
      background: var(--superficie-2);
      border-radius: var(--r-full);
      overflow: hidden;
    }
    .embudo .pista {
      height: 1.25rem;
      border-radius: var(--r-sm);
    }
    .barra {
      display: block;
      height: 100%;
      border-radius: inherit;
    }
    .barra[data-tono='1'] {
      background: var(--acento);
    }
    .barra[data-tono='2'] {
      background: var(--tono-2-texto);
    }
    .barra[data-tono='3'] {
      background: var(--tono-3-texto);
    }
    .barra[data-tono='4'] {
      background: var(--tono-4-texto);
    }
    .barra[data-tono='5'] {
      background: var(--tono-5-texto);
    }
    .barra[data-tono='6'] {
      background: var(--tono-6-texto);
    }
    .pendiente .barra {
      background: repeating-linear-gradient(
        45deg,
        var(--borde) 0 6px,
        var(--superficie-2) 6px 12px
      );
    }
    .pendiente .num {
      color: var(--texto-sec);
      font-weight: 500;
    }
    .num {
      text-align: right;
      font-weight: 600;
    }
    .nota {
      margin: var(--e-2) 0 0;
      font-size: var(--fs-xs);
      color: var(--texto-sec);
    }
    @media (prefers-reduced-motion: no-preference) {
      .barra {
        transition: width var(--t-normal) var(--curva);
      }
    }
  `,
})
export class GraficoBarras {
  readonly filas = input.required<readonly FilaBarra[]>();
  readonly etiqueta = input.required<string>();
  readonly modo = input<'barras' | 'embudo'>('barras');
  readonly textoVacio = input('Sin datos en el periodo');

  protected readonly barras = computed(() =>
    this.modo() === 'embudo' ? pasosDeEmbudo(this.filas()) : barrasProporcionales(this.filas()),
  );
  protected readonly vacio = computed(
    () => !this.filas().some((f) => f.pendiente || (esNumero(f.valor) && f.valor > 0)),
  );
}
