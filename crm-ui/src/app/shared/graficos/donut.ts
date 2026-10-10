import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { miles, porcentaje } from '../numeros';

export interface ParteDonut {
  etiqueta: string;
  /** Nula o cero: no se dibuja ni sale en la leyenda. */
  valor: number | null | undefined;
}

const RADIO = 50;
const CIRCUNFERENCIA = 2 * Math.PI * RADIO;

export interface SegmentoDonut {
  etiqueta: string;
  valor: number;
  /** 1 a 6: el `--tono-n` de la consola. */
  tono: number;
  /** «6.8%». */
  parte: string;
  /** `stroke-dasharray` y `stroke-dashoffset` del arco. */
  trazo: string;
  desplazamiento: number;
}

/**
 * Los arcos del donut del tablero de partida (`renderDonut`): uno por parte con valor, en orden, con
 * un hueco de 1.5 entre arcos. Vacío si el total es cero.
 */
export function segmentosDonut(partes: readonly ParteDonut[]): {
  total: number;
  segmentos: SegmentoDonut[];
} {
  const conValor = partes.filter(
    (p): p is ParteDonut & { valor: number } => !!p.valor && p.valor > 0,
  );
  const total = conValor.reduce((s, p) => s + p.valor, 0);
  let recorrido = 0;
  const segmentos = conValor.map((p, i) => {
    const largo = (CIRCUNFERENCIA * p.valor) / total;
    const segmento: SegmentoDonut = {
      etiqueta: p.etiqueta,
      valor: p.valor,
      tono: (i % 6) + 1,
      parte: porcentaje(Math.round((p.valor / total) * 100)),
      trazo: `${Math.max(largo - 1.5, 0.5).toFixed(2)} ${CIRCUNFERENCIA.toFixed(2)}`,
      desplazamiento: -recorrido,
    };
    recorrido += largo;
    return segmento;
  });
  return { total, segmentos };
}

/**
 * Donut con el total al centro y la leyenda con cantidad y porcentaje (specs/006, research R6; `donut.ts`
 * de la 004, T023). Los colores son los `--tono-n` de la consola. La leyenda ya da las cifras en texto,
 * así que la imagen solo lleva su resumen.
 */
@Component({
  selector: 'app-grafico-donut',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (datos().total > 0) {
      <div class="donut">
        <div class="figura">
          <svg viewBox="0 0 130 130" role="img" [attr.aria-label]="resumen()">
            @for (s of datos().segmentos; track s.etiqueta) {
              <circle
                cx="65"
                cy="65"
                [attr.r]="radio"
                class="arco"
                [attr.data-tono]="s.tono"
                [attr.stroke-dasharray]="s.trazo"
                [attr.stroke-dashoffset]="s.desplazamiento"
                transform="rotate(-90 65 65)"
              />
            }
            <text x="65" y="72" text-anchor="middle" class="total">{{ miles(datos().total) }}</text>
          </svg>
          <p class="unidad">{{ unidad() }}</p>
        </div>
        <ul class="leyenda">
          @for (s of datos().segmentos; track s.etiqueta) {
            <li>
              <i [attr.data-tono]="s.tono" aria-hidden="true"></i>
              <span>{{ s.etiqueta }}</span
              >{{ ' ' }}
              <b class="num">{{ miles(s.valor) }} · {{ s.parte }}</b>
            </li>
          }
        </ul>
      </div>
    } @else {
      <p class="vacio">{{ textoVacio() }}</p>
    }
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }
    .donut {
      display: grid;
      grid-template-columns: 8rem minmax(0, 1fr);
      gap: var(--e-4);
      align-items: center;
    }
    svg {
      width: 8rem;
      height: 8rem;
    }
    .arco {
      fill: none;
      stroke-width: 16;
    }
    .total {
      fill: var(--texto);
      font-size: 22px;
      font-weight: 700;
    }
    .unidad {
      margin: var(--e-1) 0 0;
      text-align: center;
      font-size: var(--fs-xs);
      color: var(--texto-sec);
    }
    .leyenda {
      list-style: none;
      margin: 0;
      padding: 0;
      display: grid;
      gap: var(--e-2);
      font-size: var(--fs-sm);
    }
    .leyenda li {
      display: flex;
      align-items: center;
      gap: var(--e-2);
      color: var(--texto-sec);
    }
    .leyenda i {
      flex: none;
      width: 0.7rem;
      height: 0.7rem;
      border-radius: 3px;
    }
    .leyenda b {
      margin-left: auto;
      color: var(--texto);
      font-weight: 600;
      white-space: nowrap;
    }
    [data-tono='1'] {
      stroke: var(--tono-1-texto);
      background: var(--tono-1-texto);
    }
    [data-tono='2'] {
      stroke: var(--tono-2-texto);
      background: var(--tono-2-texto);
    }
    [data-tono='3'] {
      stroke: var(--tono-3-texto);
      background: var(--tono-3-texto);
    }
    [data-tono='4'] {
      stroke: var(--tono-4-texto);
      background: var(--tono-4-texto);
    }
    [data-tono='5'] {
      stroke: var(--tono-5-texto);
      background: var(--tono-5-texto);
    }
    [data-tono='6'] {
      stroke: var(--tono-6-texto);
      background: var(--tono-6-texto);
    }
    @media (max-width: 30rem) {
      .donut {
        grid-template-columns: 1fr;
        justify-items: center;
      }
      .leyenda {
        width: 100%;
      }
    }
  `,
})
export class GraficoDonut {
  readonly partes = input.required<readonly ParteDonut[]>();
  /** Qué muestra: «Reparto de las interacciones». */
  readonly etiqueta = input.required<string>();
  /** Lo que va bajo el total: «interacciones». */
  readonly unidad = input('en total');
  readonly textoVacio = input('Sin datos en el periodo');

  protected readonly datos = computed(() => segmentosDonut(this.partes()));
  protected readonly resumen = computed(() => {
    const { total, segmentos } = this.datos();
    const partes = segmentos.map((s) => `${s.etiqueta} ${miles(s.valor)} (${s.parte})`).join(', ');
    return `${this.etiqueta()}: ${miles(total)} ${this.unidad()}. ${partes}`;
  });
  protected readonly miles = miles;
  protected readonly radio = RADIO;
}
