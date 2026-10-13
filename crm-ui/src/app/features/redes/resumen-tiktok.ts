import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { ResumenTiktok } from '../../core/redes/tiktok-api';
import { GraficoLinea } from '../../shared/graficos/linea';
import { miles } from '../../shared/numeros';
import { Indicador } from '../../shared/ui/indicador';
import {
  RAZON_NO_DISPONIBLE,
  lineaDelCambio,
  noDisponiblesTiktok,
  serieTiktok,
  tarjetasTiktok,
} from './resumen-tiktok-datos';

let siguiente = 0;

/**
 * La pestaña Resumen con TikTok elegido (specs/007, historia 2; FR-008 y FR-015).
 *
 * - **Las cuatro cifras de ahora** (seguidores, seguidos, «me gusta» totales y vídeos), con lo que
 *   cambiaron desde la primera foto del periodo y esa fecha. Una que TikTok no dio, «—».
 * - **Los seguidores por día**, solo con los días que tienen foto: un día sin foto deja un hueco, y el
 *   eje empieza cerca de las cifras para que se vea la subida. Con menos de dos fotos, «La evolución se
 *   verá a partir de mañana» (o desde qué día hay fotos), sin inventar días.
 * - **Lo que TikTok no da** (alcance, tiempo de visionado, fuentes de tráfico y audiencia), en cuatro
 *   tarjetas «No disponible» con la razón: nunca un 0.
 */
@Component({
  selector: 'app-resumen-tiktok',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Indicador, GraficoLinea],
  template: `
    <section class="resumen" [attr.aria-busy]="cargando()">
      <h2 class="sr-only">Cifras de la cuenta de TikTok</h2>
      <ul class="indicadores">
        @for (t of tarjetas(); track t.clave) {
          <li [attr.data-clave]="t.clave">
            <app-indicador
              [etiqueta]="t.etiqueta"
              [valor]="t.valor"
              [detalle]="t.detalle"
              [variacion]="t.variacion"
              [icono]="t.icono"
              [tono]="t.tono"
              [cargando]="cargando()"
            />
          </li>
        }
      </ul>
      <p class="nota" data-nota="cambio">{{ lineaDelCambio() }}</p>

      <section class="card panel" [attr.aria-labelledby]="uid + '-seg'">
        <div class="cabeza">
          <div>
            <h2 [id]="uid + '-seg'">Seguidores por día</h2>
            <p class="sub">
              Una foto de la cuenta cada día. Un día sin foto queda como hueco: no se rellena.
            </p>
          </div>
          @if (seguidoresAhora(); as s) {
            <p class="cifra num">{{ s }}<small>seguidores ahora</small></p>
          }
        </div>
        @if (serie().nota; as nota) {
          <p class="vacio" data-vacio="evolucion">{{ nota }}</p>
        } @else {
          <app-grafico-linea
            [puntos]="serie().puntos"
            etiqueta="Seguidores por día"
            nombreValor="Seguidores"
            [porFecha]="true"
            [ejeAjustado]="true"
          />
        }
      </section>

      <section class="card panel" [attr.aria-labelledby]="uid + '-no'">
        <h2 [id]="uid + '-no'">Lo que TikTok no da</h2>
        <ul class="indicadores no-disponibles">
          @for (n of noDisponibles(); track n.clave) {
            <li [attr.data-clave]="n.clave">
              <app-indicador
                [etiqueta]="n.etiqueta"
                [icono]="n.icono"
                [tono]="5"
                [noDisponible]="true"
                [detalle]="razon"
              />
            </li>
          }
        </ul>
      </section>
    </section>
  `,
  styles: `
    :host {
      display: block;
      container-type: inline-size;
    }
    .resumen {
      display: grid;
      gap: var(--e-4);
    }
    .indicadores {
      list-style: none;
      margin: 0;
      padding: 0;
      display: grid;
      gap: var(--e-3);
      grid-template-columns: minmax(0, 1fr);
    }
    .indicadores li {
      display: flex;
      min-width: 0;
    }
    .indicadores app-indicador {
      flex: 1;
    }
    @container (min-width: 30rem) {
      .indicadores {
        grid-template-columns: repeat(2, minmax(0, 1fr));
      }
    }
    @container (min-width: 56rem) {
      .indicadores {
        grid-template-columns: repeat(4, minmax(0, 1fr));
      }
    }
    .panel {
      padding: var(--e-4) var(--e-5);
      min-width: 0;
      display: flex;
      flex-direction: column;
      gap: var(--e-2);
    }
    .panel h2 {
      margin: 0;
      font-size: var(--fs-md);
    }
    .sub {
      margin: 0 0 var(--e-2);
      font-size: var(--fs-sm);
      color: var(--texto-sec);
    }
    .cabeza {
      display: flex;
      flex-wrap: wrap;
      justify-content: space-between;
      gap: var(--e-3);
      align-items: flex-start;
    }
    .cifra {
      margin: 0;
      text-align: right;
      font-size: var(--fs-xl);
      font-weight: 700;
      color: var(--acento-texto);
      white-space: nowrap;
    }
    .cifra small {
      display: block;
      font-size: var(--fs-xs);
      font-weight: 500;
      color: var(--texto-sec);
    }
    .nota,
    .vacio {
      margin: 0;
      font-size: var(--fs-sm);
      color: var(--texto-sec);
    }
    .vacio {
      padding: var(--e-5) var(--e-3);
      text-align: center;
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
export class ResumenTiktokVista {
  readonly resumen = input.required<ResumenTiktok>();
  readonly cargando = input(false);

  protected readonly uid = `resumen-tt-${++siguiente}`;
  protected readonly razon = RAZON_NO_DISPONIBLE;
  protected readonly tarjetas = computed(() => tarjetasTiktok(this.resumen()));
  protected readonly serie = computed(() => serieTiktok(this.resumen()));
  protected readonly noDisponibles = computed(() => noDisponiblesTiktok(this.resumen()));
  protected readonly lineaDelCambio = computed(() => lineaDelCambio(this.resumen()));
  protected readonly seguidoresAhora = computed(() => {
    const s = this.resumen().ahora?.seguidores;
    return s != null ? miles(s) : null;
  });
}
