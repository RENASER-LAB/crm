import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { DetalleCuenta, DetalleFormato, Formato } from '../../core/analisis-contenido/modelos';
import { Etiqueta } from '../../shared/ui/etiqueta';
import { Tarjeta } from '../../shared/ui/tarjeta';
import { NO_DISPONIBLE, cuantas, entero, fraseVideoContraFlyer, nombreFormato } from './presentacion';

interface Barra {
  formato: Formato;
  etiqueta: string;
  valor: string;
  ancho: number | null;
  chica: boolean;
}

/**
 * «Video contra flyer» (FR-021): las personas alcanzadas por publicación (mediana) de cada formato y, cuando los dos tienen
 * datos, cuántas veces más lejos llega uno que el otro. Con un solo formato no hay con qué comparar y lo dice.
 */
@Component({
  selector: 'app-video-contra-flyer',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Tarjeta, Etiqueta],
  template: `
    <app-tarjeta titulo="Video contra flyer">
      @if (barras().length === 0) {
        <p class="texto">Todavía no hay publicaciones en este periodo para comparar.</p>
      } @else {
        @if (frase(); as f) {
          <p class="texto">{{ f.antes }}<strong>{{ f.fuerte }}</strong>{{ f.despues }}</p>
        } @else if (barras().length === 1) {
          <p class="texto">
            Solo hay {{ solo() }} en este periodo, así que no hay con qué comparar.
          </p>
        } @else {
          <p class="texto">Falta la cifra de uno de los dos formatos, así que no se puede comparar.</p>
        }
        <ul class="barras">
          @for (b of barras(); track b.formato) {
            <li>
              <div class="fila">
                <span>{{ b.etiqueta }}</span>
                <strong>{{ b.valor }}</strong>
              </div>
              @if (b.ancho != null) {
                <div class="pista" aria-hidden="true">
                  <div class="barra" [class.flyer]="b.formato === 'FLYER'" [style.width.%]="b.ancho"></div>
                </div>
              }
              @if (b.chica) {
                <app-etiqueta tono="aviso" texto="muestra chica" />
              }
            </li>
          }
        </ul>
        <p class="pie">{{ unidad() }}, valor del medio.</p>
        @if (vistas(); as v) { <p class="pie vistas">Vistas por video: <strong>{{ v }}</strong></p> }
      }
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
    .texto {
      margin: 0 0 var(--e-4);
    }
    .barras {
      display: grid;
      gap: var(--e-3);
      margin: 0;
      padding: 0;
      list-style: none;
    }
    .fila {
      display: flex;
      justify-content: space-between;
      gap: var(--e-3);
      margin-bottom: var(--e-1);
    }
    .pista {
      height: 0.75rem;
    }
    .barra {
      height: 100%;
      min-width: 0.5rem;
      border-radius: var(--r-sm);
      background: var(--acento);
    }
    .barra.flyer {
      background: var(--azul, var(--acento));
      opacity: 0.55;
    }
    .pie {
      margin: var(--e-3) 0 0;
      font-size: var(--fs-sm);
      color: var(--texto-sec);
    }
  `,
})
export class VideoContraFlyer {
  readonly detalle = input.required<DetalleCuenta>();

  private readonly formatos = computed(() =>
    this.detalle().formatos.filter((f) => f.publicaciones > 0 || f.alcance.valor != null),
  );

  protected readonly barras = computed<Barra[]>(() => {
    const red = this.detalle().cuenta.red;
    const lista = this.formatos();
    const tope = Math.max(0, ...lista.map((f) => f.alcance.valor ?? 0));
    return lista.map((f: DetalleFormato) => {
      const v = f.alcance.valor;
      return {
        formato: f.formato,
        etiqueta: `${f.formato === 'VIDEO' ? 'Video' : 'Flyer'} (${cuantas(f.publicaciones, f.formato, red)})`,
        valor: v == null ? NO_DISPONIBLE : entero(v),
        ancho: v == null || tope === 0 ? null : Math.max(4, (v / tope) * 100),
        chica: v != null && f.alcance.muestraChica,
      };
    });
  });

  /** Solo con los dos formatos a la vista hay frase. */
  protected readonly frase = computed(() =>
    this.formatos().length === 2 ? fraseVideoContraFlyer(this.detalle().vecesVideoSobreFlyer) : null,
  );
  protected readonly solo = computed(() => {
    const f = this.formatos()[0];
    return f ? nombreFormato(f.formato, true) : '';
  });
  protected readonly vistas = computed(() => {
    const m = this.detalle().cuenta.vistasVideo;
    return m?.valor == null ? null : `${entero(m.valor)} (${cuantas(m.muestra, 'VIDEO', this.detalle().cuenta.red)})`;
  });
  protected readonly unidad = computed(() =>
    this.detalle().cuenta.red === 'INSTAGRAM' ? 'Personas alcanzadas' : 'Espectadores',
  );
}
