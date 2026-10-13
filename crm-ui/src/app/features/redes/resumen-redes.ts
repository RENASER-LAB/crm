import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { ResumenCuenta } from '../../core/redes/redes-api';
import { GraficoBarras } from '../../shared/graficos/barras-embudo';
import { GraficoColumnas } from '../../shared/graficos/columnas';
import { GraficoDonut } from '../../shared/graficos/donut';
import { GraficoLinea } from '../../shared/graficos/linea';
import { Indicador } from '../../shared/ui/indicador';
import {
  embudoDelResumen,
  formatosDelResumen,
  interaccionesDelResumen,
  reelsDelResumen,
  serieDelResumen,
  tarjetasDelResumen,
} from './resumen-redes-datos';

/**
 * La pestaña Resumen (specs/006, historia 1; FR-009 y FR-010): los diez indicadores con su variación,
 * la serie diaria, el embudo hasta las conversaciones, el reparto de las interacciones, el alcance por
 * formato y el tiempo de visualización de los últimos reels. Lo de venta no viene de Meta: se dice.
 */
@Component({
  selector: 'app-resumen-redes',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Indicador, GraficoLinea, GraficoBarras, GraficoDonut, GraficoColumnas],
  template: `
    <section class="resumen" [attr.aria-busy]="cargando()">
      <h2 class="sr-only">Indicadores</h2>
      <ul class="indicadores">
        @for (t of tarjetas(); track t.clave) {
          <li>
            <app-indicador
              [etiqueta]="t.etiqueta"
              [valor]="t.valor"
              [detalle]="t.detalle"
              [variacion]="t.variacion"
              [icono]="t.icono"
              [tono]="t.tono"
              [noDisponible]="t.noDisponible"
              [cargando]="cargando()"
            />
          </li>
        }
      </ul>

      <div class="rejilla dos">
        <section class="card panel" aria-labelledby="t-serie">
          <div class="cabeza">
            <div>
              <h2 id="t-serie">{{ serie().titulo }}</h2>
              <p class="sub">{{ serie().subtitulo }}</p>
            </div>
            <p class="cifra num">
              {{ serie().cifra }}<small>{{ serie().pie }}</small>
            </p>
          </div>
          <app-grafico-linea [puntos]="serie().puntos" [etiqueta]="serie().titulo" />
        </section>
        <section class="card panel" aria-labelledby="t-embudo">
          <h2 id="t-embudo">Embudo de conversión</h2>
          <p class="sub">Del alcance a la conversación. Lo de venta se conecta después.</p>
          <app-grafico-barras [filas]="embudo()" etiqueta="Embudo de conversión" modo="embudo" />
        </section>
      </div>

      <div class="rejilla tres">
        <section class="card panel" aria-labelledby="t-interacciones">
          <h2 id="t-interacciones">Tipos de interacción</h2>
          <p class="sub">Reparto de las interacciones del periodo</p>
          <app-grafico-donut
            [partes]="interacciones()"
            etiqueta="Reparto de las interacciones"
            unidad="interacciones"
            textoVacio="Sin interacciones en el periodo"
          />
        </section>
        <section class="card panel" aria-labelledby="t-formatos">
          <h2 id="t-formatos">Alcance por formato</h2>
          <p class="sub">Cuentas alcanzadas según el tipo de contenido</p>
          <app-grafico-barras
            [filas]="formatos().filas"
            etiqueta="Alcance por formato"
            textoVacio="Sin alcance en el periodo"
          />
          @if (formatos().aviso; as aviso) {
            <p class="aviso">{{ aviso }}</p>
          }
        </section>
        <section class="card panel" aria-labelledby="t-reels">
          <h2 id="t-reels">Tiempo medio de visualización</h2>
          <p class="sub">Segundos promedio por reel (últimas publicaciones)</p>
          <app-grafico-columnas
            [columnas]="reels()"
            etiqueta="Tiempo medio de visualización por reel"
            textoVacio="No hay reels en las últimas publicaciones"
          />
        </section>
      </div>

      <section class="card panel" aria-labelledby="t-ventas">
        <h2 id="t-ventas">Datos de venta</h2>
        <p class="sub">Instagram no los entrega: saldrán de la agenda y del CRM.</p>
        <ul class="pendientes">
          <li><b>Agendas y asistencia</b>Por conectar con la agenda</li>
          <li><b>Cierre y ticket</b>Por conectar con el CRM</li>
          <li><b>Facturación</b>Por conectar con pagos</li>
          <li><b>Ventas por pieza</b>Guardar en el CRM la palabra clave o el UTM de origen</li>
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
      grid-template-columns: repeat(2, minmax(0, 1fr));
    }
    .indicadores li {
      display: flex;
      min-width: 0;
    }
    .indicadores app-indicador {
      flex: 1;
    }
    @container (min-width: 760px) {
      .indicadores {
        grid-template-columns: repeat(3, minmax(0, 1fr));
      }
    }
    @container (min-width: 1100px) {
      .indicadores {
        grid-template-columns: repeat(5, minmax(0, 1fr));
      }
    }
    .rejilla {
      display: grid;
      gap: var(--e-4);
      grid-template-columns: minmax(0, 1fr);
    }
    @container (min-width: 860px) {
      .rejilla.dos {
        grid-template-columns: minmax(0, 1.6fr) minmax(0, 1fr);
      }
      .rejilla.tres {
        grid-template-columns: repeat(3, minmax(0, 1fr));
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
    .aviso {
      margin: var(--e-2) 0 0;
      padding-top: var(--e-2);
      border-top: 1px dashed var(--borde);
      font-size: var(--fs-sm);
      color: var(--aviso-texto);
    }
    .pendientes {
      list-style: none;
      margin: 0;
      padding: 0;
      display: grid;
      gap: var(--e-3);
      grid-template-columns: repeat(auto-fit, minmax(12rem, 1fr));
    }
    .pendientes li {
      border: 1px dashed var(--borde);
      border-radius: var(--r-md);
      padding: var(--e-3);
      font-size: var(--fs-sm);
      color: var(--texto-sec);
    }
    .pendientes b {
      display: block;
      color: var(--texto);
      font-weight: 600;
      margin-bottom: 0.15rem;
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
export class ResumenRedes {
  readonly resumen = input.required<ResumenCuenta>();
  readonly cargando = input(false);

  protected readonly tarjetas = computed(() => tarjetasDelResumen(this.resumen()));
  protected readonly serie = computed(() => serieDelResumen(this.resumen()));
  protected readonly embudo = computed(() => embudoDelResumen(this.resumen()));
  protected readonly interacciones = computed(() =>
    interaccionesDelResumen(this.resumen().totales),
  );
  protected readonly formatos = computed(() => formatosDelResumen(this.resumen()));
  protected readonly reels = computed(() => reelsDelResumen(this.resumen()));
}
