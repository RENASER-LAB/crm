import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { ResumenPagina } from '../../core/redes/redes-api';
import { GraficoBarras } from '../../shared/graficos/barras-embudo';
import { GraficoDonut } from '../../shared/graficos/donut';
import { GraficoLinea } from '../../shared/graficos/linea';
import { Indicador } from '../../shared/ui/indicador';
import {
  DIMENSIONES_SEGUIDORES,
  LO_QUE_META_NO_DA,
  SIN_ESTADISTICAS,
  paisesDePagina,
  publicoDePagina,
  reaccionesDePagina,
  seguidoresHoy,
  serieDeSeguidores,
  serieDeVisualizaciones,
  sinEstadisticas,
  tarjetasDePagina,
} from './resumen-pagina-datos';

let siguiente = 0;

/**
 * La pestaña Resumen con una página de Facebook elegida (specs/008, historia 4; FR-027 a FR-034),
 * como el Resumen de Instagram de la 006 hasta donde Meta da las cifras de una página: los diez
 * indicadores con su variación, la serie diaria de visualizaciones, los seguidores ganados y
 * perdidos por día, las reacciones por tipo, el público y los seguidores por país.
 *
 * - **Espectadores** solo con 7 días; con 14 y 30, «No disponible para este periodo» (FR-029).
 * - Lo que Meta no dio dice «No disponible» con su motivo, nunca 0.
 * - Las gráficas no dependen del color: los seguidores ganados van hacia arriba del cero y los
 *   perdidos hacia abajo, las cifras van en texto y cada imagen tiene su texto alternativo.
 * - **Sin la tarea «Estadísticas»**: el aviso, qué hace el dueño y ninguna cifra (FR-034).
 * - Una línea dice lo que Business Suite enseña y la API no da (FR-033).
 */
@Component({
  selector: 'app-resumen-pagina',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Indicador, GraficoLinea, GraficoDonut, GraficoBarras],
  template: `
    <section class="resumen" [attr.aria-busy]="cargando()">
      @if (sinEstadisticas()) {
        <section class="card panel sin-permiso" [attr.aria-labelledby]="uid + '-permiso'">
          <h2 [id]="uid + '-permiso'">Estadísticas de la página</h2>
          <p class="aviso" role="note">{{ textoSinEstadisticas }}</p>
          @if (hoy(); as h) {
            <p class="hoy">La página tiene {{ h }}.</p>
          }
          <p>
            <button type="button" (click)="verContenido.emit()">
              Ver las publicaciones de la página
            </button>
          </p>
        </section>
      } @else {
        <h2 class="sr-only">Indicadores</h2>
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
                [noDisponible]="t.noDisponible"
                [mejorSiBaja]="t.mejorSiBaja"
                [cargando]="cargando()"
              />
            </li>
          }
        </ul>

        <div class="rejilla dos">
          <section class="card panel" [attr.aria-labelledby]="uid + '-vis'">
            <div class="cabeza">
              <div>
                <h2 [id]="uid + '-vis'">Visualizaciones por día</h2>
                <p class="sub">
                  Veces que se vio el contenido de la página cada día, con los días como los cuenta
                  Meta.
                </p>
              </div>
              @if (visualizaciones().puntos.length) {
                <p class="cifra num">{{ visualizaciones().cifra }}<small>pico diario</small></p>
              }
            </div>
            <app-grafico-linea
              [puntos]="visualizaciones().puntos"
              etiqueta="Visualizaciones por día"
              nombreValor="Visualizaciones"
              [textoVacio]="visualizaciones().vacio"
            />
          </section>

          <section class="card panel" [attr.aria-labelledby]="uid + '-seg'">
            <div class="cabeza">
              <div>
                <h2 [id]="uid + '-seg'">Seguidores por día</h2>
                <p class="sub">Ganados y perdidos cada día, estimados por Meta.</p>
              </div>
              @if (seguidoresDeHoy(); as h) {
                <p class="cifra num">
                  {{ h.cifra }}<small>{{ h.pie }}</small>
                </p>
              }
            </div>
            @if (seguidores().geometria; as g) {
              <svg
                class="seguidores"
                [attr.viewBox]="viewBoxSeguidores"
                role="img"
                [attr.aria-label]="seguidores().resumen"
              >
                @for (l of g.lineas; track $index) {
                  <line
                    class="rejilla-linea"
                    [class.cero]="l.y === g.eje"
                    [attr.x1]="dim.izq"
                    [attr.x2]="dim.ancho - dim.der"
                    [attr.y1]="l.y"
                    [attr.y2]="l.y"
                  />
                  <text class="eje" [attr.x]="dim.izq - 8" [attr.y]="l.y + 5" text-anchor="end">
                    {{ l.texto }}
                  </text>
                }
                @for (c of g.columnas; track c.fecha) {
                  @if (c.ganados; as a) {
                    <rect
                      class="ganados"
                      [attr.x]="c.x"
                      [attr.y]="a.y"
                      [attr.width]="c.ancho"
                      [attr.height]="a.alto"
                    />
                  }
                  @if (c.perdidos; as b) {
                    <rect
                      class="perdidos"
                      [attr.x]="c.x"
                      [attr.y]="b.y"
                      [attr.width]="c.ancho"
                      [attr.height]="b.alto"
                    />
                  }
                }
                @for (m of g.marcas; track m.x) {
                  <text
                    class="eje"
                    [attr.x]="m.x"
                    [attr.y]="dim.alto - 8"
                    [attr.text-anchor]="m.ancla"
                  >
                    {{ m.texto }}
                  </text>
                }
              </svg>
              <ul class="leyenda" aria-hidden="true">
                <li><i class="ganados"></i>Ganados: hacia arriba del 0</li>
                <li><i class="perdidos"></i>Perdidos: hacia abajo del 0</li>
              </ul>
              @if (seguidores().diasSinDato; as n) {
                <p class="nota">
                  Meta no dio los seguidores de {{ n === 1 ? 'un día' : n + ' días' }}: no tienen
                  columna, y no quiere decir que fueran 0.
                </p>
              }
              <table class="sr-only">
                <caption>
                  Seguidores ganados y perdidos por día
                </caption>
                <thead>
                  <tr>
                    <th scope="col">Día</th>
                    <th scope="col">Ganados</th>
                    <th scope="col">Perdidos</th>
                  </tr>
                </thead>
                <tbody>
                  @for (f of seguidores().filas; track f.fecha) {
                    <tr>
                      <td>{{ f.fecha }}</td>
                      <td>{{ f.ganados }}</td>
                      <td>{{ f.perdidos }}</td>
                    </tr>
                  }
                </tbody>
              </table>
            } @else {
              <p class="vacio" data-vacio="seguidores">{{ seguidores().vacio }}</p>
            }
          </section>
        </div>

        <div class="rejilla abajo">
          <section class="card panel reac" [attr.aria-labelledby]="uid + '-reac'">
            <h2 [id]="uid + '-reac'">Reacciones por tipo</h2>
            <p class="sub">A las publicaciones del periodo.</p>
            @if (reacciones().nota; as nota) {
              <p class="nota" data-desglose="reacciones">{{ nota }}</p>
            } @else {
              <app-grafico-donut
                [partes]="reacciones().partes"
                etiqueta="Reacciones por tipo"
                unidad="reacciones"
                textoVacio="Sin reacciones en el periodo."
              />
            }
          </section>

          <section class="card panel pub" [attr.aria-labelledby]="uid + '-pub'">
            <h2 [id]="uid + '-pub'">Público</h2>
            <p class="sub">De dónde vinieron las visualizaciones.</p>
            @for (g of publico(); track g.clave) {
              <h3>{{ g.titulo }}</h3>
              @if (g.filas.length) {
                <app-grafico-barras
                  [filas]="g.filas"
                  [etiqueta]="g.titulo"
                  textoVacio="Sin visualizaciones en el periodo."
                />
              }
              @if (g.nota) {
                <p class="nota" [attr.data-desglose]="g.clave">{{ g.nota }}</p>
              }
            }
          </section>

          <section class="card panel pais" [attr.aria-labelledby]="uid + '-pais'">
            <h2 [id]="uid + '-pais'">Seguidores por país</h2>
            <p class="sub">Los diez primeros.</p>
            @if (paises().filas.length) {
              <app-grafico-barras [filas]="paises().filas" etiqueta="Seguidores por país" />
            } @else {
              <p class="nota" data-desglose="pais">{{ paises().nota }}</p>
            }
          </section>
        </div>

        <p class="fuera">{{ loQueMetaNoDa }}</p>
      }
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
    /* Diez indicadores: dos filas de cinco desde unos 900 px (1366 × 768 con el menú abierto). */
    @container (min-width: 900px) {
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
        grid-template-columns: repeat(2, minmax(0, 1fr));
      }
      /* Dos columnas, con el público (dos desgloses) a lo alto: a un tercio del ancho, las barras
         se quedaban en unos 50 px a 1366 × 768. */
      .rejilla.abajo {
        grid-template-columns: repeat(2, minmax(0, 1fr));
        grid-template-areas:
          'reac pub'
          'pais pub';
      }
      .reac {
        grid-area: reac;
      }
      .pub {
        grid-area: pub;
      }
      .pais {
        grid-area: pais;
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
    .panel h3 {
      margin: var(--e-2) 0 0;
      font-size: var(--fs-base);
      font-weight: 600;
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
    .nota,
    .vacio,
    .fuera {
      margin: 0;
      font-size: var(--fs-sm);
      color: var(--texto-sec);
    }
    .vacio {
      padding: var(--e-4) 0;
    }
    .fuera {
      padding-top: var(--e-2);
      border-top: 1px dashed var(--borde);
    }
    svg.seguidores {
      display: block;
      width: 100%;
      height: auto;
    }
    .rejilla-linea {
      stroke: var(--borde);
    }
    .rejilla-linea.cero {
      stroke: var(--texto-sec);
      stroke-width: 1.5;
    }
    .eje {
      fill: var(--texto-sec);
      font-size: 16px;
      font-variant-numeric: tabular-nums;
    }
    rect.ganados {
      fill: var(--ok-texto);
    }
    rect.perdidos {
      fill: var(--mal-texto);
    }
    .leyenda {
      list-style: none;
      margin: 0;
      padding: 0;
      display: flex;
      flex-wrap: wrap;
      gap: var(--e-2) var(--e-4);
      font-size: var(--fs-sm);
      color: var(--texto);
    }
    .leyenda li {
      display: flex;
      align-items: center;
      gap: var(--e-2);
    }
    .leyenda i {
      flex: none;
      width: 0.75rem;
      height: 0.75rem;
      border-radius: 3px;
    }
    .leyenda i.ganados {
      background: var(--ok-texto);
    }
    .leyenda i.perdidos {
      background: var(--mal-texto);
    }
    .sin-permiso p {
      margin: 0;
    }
    .aviso {
      padding: var(--e-3) var(--e-4);
      border: 1px solid currentColor;
      border-radius: var(--r-md);
      background: var(--aviso-fondo);
      color: var(--aviso-texto);
      font-size: var(--fs-sm);
    }
    .hoy {
      font-size: var(--fs-base);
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
export class ResumenPaginaVista {
  readonly resumen = input.required<ResumenPagina>();
  readonly cargando = input(false);
  /** Sin la tarea «Estadísticas»: llevar a Contenido, donde se ven las publicaciones sin cifras. */
  readonly verContenido = output<void>();

  protected readonly uid = `resumen-fb-${++siguiente}`;
  protected readonly dim = DIMENSIONES_SEGUIDORES;
  protected readonly viewBoxSeguidores = `0 0 ${DIMENSIONES_SEGUIDORES.ancho} ${DIMENSIONES_SEGUIDORES.alto}`;
  protected readonly textoSinEstadisticas = SIN_ESTADISTICAS;
  protected readonly loQueMetaNoDa = LO_QUE_META_NO_DA;

  protected readonly sinEstadisticas = computed(() => sinEstadisticas(this.resumen()));
  protected readonly tarjetas = computed(() => tarjetasDePagina(this.resumen()));
  protected readonly visualizaciones = computed(() => serieDeVisualizaciones(this.resumen()));
  protected readonly seguidores = computed(() => serieDeSeguidores(this.resumen()));
  protected readonly reacciones = computed(() => reaccionesDePagina(this.resumen()));
  protected readonly publico = computed(() => publicoDePagina(this.resumen()));
  protected readonly paises = computed(() => paisesDePagina(this.resumen()));
  protected readonly hoy = computed(() => seguidoresHoy(this.resumen()));

  /** El total de hoy junto a la serie, aparte y sin variación (FR-028). */
  protected readonly seguidoresDeHoy = computed(() => {
    const hoy = this.hoy();
    if (!hoy) return null;
    const [cifra, ...resto] = hoy.split(' ');
    return { cifra, pie: resto.join(' ') };
  });
}
