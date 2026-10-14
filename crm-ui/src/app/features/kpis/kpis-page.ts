import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, resource, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { EventosStore } from '../../core/eventos/eventos-store';
import {
  KpisApi,
  MetricasBot,
  conteoBot,
  costoTotalBot,
  deMayorAMenor,
  dinero,
  etiquetaCanal,
  etiquetaEstado,
  etiquetaMotivo,
  etiquetaOperacion,
  etiquetaRecurso,
  grafico,
  latenciaBot,
  notaCostoBot,
  pasosDelEmbudo,
  porcentaje,
  rangoUltimos,
  textoPorcentaje,
  tonoEstado,
} from '../../core/kpis/kpis';
import { SettingsStore } from '../../core/settings/settings-store';
import { formatoDia, formatoFechaHora } from '../../shared/fechas';

const ANCHO = 300;
const ALTO = 100;

/**
 * `/kpis`: cómo van las ventas y el bot en un rango de fechas.
 *
 * Pantalla aparte de `/metricas` a propósito: aquella se proyecta en la sala durante el evento y
 * se refresca sola; esta se mira con calma, para decidir, y no necesita refrescarse. El evento es
 * el de la barra superior, como en el resto de la consola.
 */
/** Los botones de rango rápido. */
export const RAPIDOS: readonly number[] = [7, 30, 90];

/**
 * Por qué no hay cifras del bot, en llano. El proxy nunca devuelve 401 (no cierra la sesión del panel):
 * 503 si el bot no responde, 502 si no aceptó la clave del CRM.
 */
export function errorDelBot(e: unknown): string {
  const codigo = e instanceof HttpErrorResponse ? (e.error as { code?: unknown } | null)?.code : null;
  if (codigo === 'bandeja_credencial') return 'El bot no aceptó la clave del CRM. Avísale a quien administra el sistema.';
  return 'Sin conexión con el bot: sus cifras no están disponibles ahora.';
}

/**
 * `?dias=7` abre la pantalla con ese botón ya elegido: lo usa la tarjeta «Inscritos» de Inicio
 * para que se vea la misma cifra (specs/004, FR-021). Cualquier otro valor deja los 30 de siempre.
 */
export function diasDeLaUrl(valor: string | null): number {
  const n = Number(valor);
  return RAPIDOS.includes(n) ? n : 30;
}

@Component({
  selector: 'app-kpis-page',
  template: `
    <header class="page-head">
      <div>
        <h1>KPIs</h1>
        <p class="muted sub">Ventas y bot · {{ nombreEvento() }}</p>
      </div>
      <div class="acciones filtros">
        <div class="rapidos" role="group" aria-label="Rango rápido">
          @for (d of rapidos; track d) {
            <button type="button" [class.activo]="rapido() === d" (click)="ultimos(d)">{{ d }} días</button>
          }
        </div>
        <label>
          <span class="etiqueta">Desde</span>
          <input type="date" [value]="desde()" [max]="hasta()" (change)="cambiarDesde($any($event.target).value)" />
        </label>
        <label>
          <span class="etiqueta">Hasta</span>
          <input type="date" [value]="hasta()" [min]="desde()" (change)="cambiarHasta($any($event.target).value)" />
        </label>
      </div>
    </header>

    @if (kpis.error()) {
      <p class="card vacio error">
        No se pudieron cargar los KPIs.<br />
        <span class="muted">Revisa la conexión o el rango de fechas y vuelve a intentarlo.</span>
      </p>
    } @else if (kpis.isLoading() && !kpis.value()) {
      <p class="card vacio">Cargando KPIs…</p>
    } @else if (kpis.value(); as k) {
      <!-- ===================== Embudo ===================== -->
      <section aria-labelledby="t-embudo">
        <h2 id="t-embudo">Del primer mensaje a la puerta</h2>
        <div class="card embudo">
          @for (p of pasos(); track p.clave) {
            <div class="paso">
              <div class="paso-cabeza">
                <span class="paso-nombre">{{ p.etiqueta }}</span>
                <span class="n num">{{ p.valor }}</span>
              </div>
              <div class="pista" aria-hidden="true"><span [style.width.%]="p.ancho"></span></div>
              <p class="muted nota">
                @if (p.conversion !== null) {
                  <b class="num">{{ texto(p.conversion) }}</b>
                } @else if (p.clave !== 'conversaciones') {
                  <b>—</b>
                }
                {{ p.nota }}
              </p>
              @if (p.clave === 'inscritos' && k.embudo.inscritosPorCanal.length) {
                <ul class="chips">
                  @for (c of k.embudo.inscritosPorCanal; track c.clave) {
                    <li><span class="num">{{ c.cantidad }}</span> {{ canal(c.clave) }}</li>
                  }
                </ul>
              }
            </div>
          }
        </div>
      </section>

      <!-- ===================== Bot =====================
           Las cifras del bot nuevo (spec 011, R6), de toda la cuenta de WhatsApp: el bot no las separa
           por evento. Cargan por su lado: si el bot no responde, el resto de la pantalla se ve igual. -->
      <section aria-labelledby="t-bot">
        <h2 id="t-bot">El bot <span class="muted alcance">· todos los eventos@if (metricasBot(); as m) { · al {{ fechaHora(m.as_of) }} }</span></h2>
        @if (bot.error()) {
          <div class="card sin-bot" role="status">
            <p>{{ errorBot() }}</p>
            <button type="button" (click)="bot.reload()">Reintentar</button>
          </div>
        } @else if (bot.isLoading() && !bot.hasValue()) {
          <p class="card vacio">Cargando las cifras del bot…</p>
        } @else if (metricasBot(); as m) {
          <div class="tiles">
            <div class="tile"><span class="n num">{{ conteo(m.conversations) }}</span><span class="l">Conversaciones</span></div>
            <div class="tile">
              <span class="n num">{{ conteo(m.confirmed_conversions) }}</span>
              <span class="l">Inscripciones confirmadas</span>
              <span class="d">solo las que el CRM confirmó</span>
            </div>
            <div class="tile">
              <span class="n num">{{ conteo(m.captured) }}</span>
              <span class="l">Datos recogidos</span>
              <span class="d">nombre, ciudad y lo que dejó la gente</span>
            </div>
            <div class="tile"><span class="n num">{{ conteo(m.derived_to_human) }}</span><span class="l">Pasadas a una persona</span></div>
            <div class="tile">
              <span class="n num">{{ conteo(m.pending) }}</span>
              <span class="l">Esperando ahora</span>
              @if (m.pending_detail; as p) {
                <span class="d">{{ p.human }} a una persona · {{ p.business_operations }} al CRM · {{ p.capture_sync }} datos por guardar ·
                  {{ p.media }} audios</span>
              }
            </div>
            <div class="tile">
              <span class="n num">{{ latencia(m.latency?.p50_ms) }}</span>
              <span class="l">Tiempo de respuesta</span>
              <span class="d">lo normal; 95 de cada 100 en {{ latencia(m.latency?.p95_ms) }}</span>
            </div>
            <div class="tile">
              <span class="n num">{{ costo(m) }}</span>
              <span class="l">Costo de la IA</span>
              <span class="d">{{ notaCosto(m) }}</span>
            </div>
            <div class="tile">
              <span class="n num">{{ conteo(m.failed_sends) }}</span>
              <span class="l">Mensajes que no salieron</span>
              <span class="d">y {{ conteo(m.uncertain_sends) }} sin confirmar</span>
            </div>
          </div>

          <div class="rejilla">
            <div class="card">
              <h3>Lo que el CRM confirmó</h3>
              <ul class="lista">
                @for (o of mayorAMenor(m.confirmed_operations); track o[0]) {
                  <li><span>{{ operacion(o[0]) }}</span><span class="num">{{ o[1] }}</span></li>
                } @empty {
                  <li class="muted">El bot no pidió nada al CRM en estas fechas.</li>
                }
              </ul>
            </div>
            <div class="card">
              <h3>Respuestas de la IA</h3>
              <ul class="lista">
                @for (o of mayorAMenor(m.executions_by_model); track o[0]) {
                  <li><span>{{ o[0] }}</span><span class="num">{{ o[1] }}</span></li>
                } @empty {
                  <li class="muted">La IA no respondió en estas fechas.</li>
                }
              </ul>
            </div>
            <div class="card">
              <h3>Presupuesto de la IA</h3>
              <ul class="estados">
                @for (b of m.budgets ?? []; track b.resource + b.currency) {
                  <li>
                    <span class="fila"><span>{{ recurso(b.resource) }}@if (b.stopped) { · <b class="detenido">detenido</b> }</span>
                      <span class="num">{{ plata(b.used) }} de {{ plata(b.limit) }} {{ b.currency }}</span></span>
                    <span class="pista" aria-hidden="true">
                      <span [attr.data-tono]="b.stopped || b.percent >= 100 ? 'mal' : 'neutro'" [style.width.%]="b.percent > 100 ? 100 : b.percent"></span>
                    </span>
                  </li>
                } @empty {
                  <li class="muted">Sin presupuesto configurado.</li>
                }
              </ul>
            </div>
          </div>
        }
      </section>

      <!-- ===================== Flujos ===================== -->
      @if (k.flujos; as fl) {
        <section aria-labelledby="t-flujos">
          <h2 id="t-flujos">Flujos del bot</h2>
          <div class="tiles">
            <div class="tile"><span class="n num">{{ fl.iaRespondio }}</span><span class="l">Respondió la IA</span>
              <span class="d">{{ fl.iaNoSupo }} veces no supo</span></div>
            <div class="tile"><span class="n num">{{ fl.flujosOfrecidos }}</span><span class="l">Flujos ofrecidos</span>
              <span class="d">tras dos «no te entendí»</span></div>
          </div>
          <div class="card">
            <h3>Por dónde entra la gente</h3>
            <div class="tabla">
              <table>
                <thead><tr><th>Flujo</th><th class="der">Personas</th><th class="der">Tocaron Inscribirme</th></tr></thead>
                <tbody>
                  @for (x of fl.porFlujo; track x.respuestaId) {
                    <tr>
                      <td>{{ x.titulo }}</td>
                      <td class="num der">{{ x.personas }}</td>
                      <td class="num der">{{ x.inscribirme }} <span class="muted">({{ texto(pct(x.inscribirme, x.personas)) }})</span></td>
                    </tr>
                  } @empty {
                    <tr><td colspan="3" class="muted">Nadie abrió un flujo en estas fechas. Créalos en «Bot → Flujos del evento».</td></tr>
                  }
                </tbody>
              </table>
            </div>
          </div>
        </section>
      }

      <!-- ===================== Día a día ===================== -->
      <section aria-labelledby="t-dias">
        <h2 id="t-dias">Día a día</h2>
        <div class="card grafico">
          <ul class="leyenda">
            <li><i class="barra"></i>Inscritos</li>
            <li><i class="linea"></i>Conversaciones nuevas</li>
            <li class="muted">máx. {{ dibujo().max }} por día</li>
          </ul>
          <svg [attr.viewBox]="'0 0 ' + ancho + ' ' + alto" preserveAspectRatio="none" role="img"
               [attr.aria-label]="resumenSerie()">
            @for (b of dibujo().barras; track b.fecha) {
              <rect [attr.x]="b.x" [attr.y]="b.y" [attr.width]="b.ancho" [attr.height]="b.alto" rx="1">
                <title>{{ dia(b.fecha) }}: {{ b.valor }} inscritos</title>
              </rect>
            }
            <polyline [attr.points]="dibujo().linea" vector-effect="non-scaling-stroke" />
          </svg>
          <div class="ejes muted">
            <span>{{ dia(k.rango.desde) }}</span><span>{{ dia(k.rango.hasta) }}</span>
          </div>
        </div>
      </section>

      <!-- ===================== Canal ===================== -->
      <section aria-labelledby="t-canal">
        <h2 id="t-canal">Salud del canal <span class="muted alcance">· {{ k.canal.total }} envíos</span></h2>
        <div class="rejilla">
          <div class="card">
            <h3>Cómo terminaron los envíos</h3>
            <ul class="estados">
              @for (e of k.canal.porEstado; track e.clave) {
                <li>
                  <span class="fila"><span>{{ estado(e.clave) }}</span>
                    <span class="num">{{ e.cantidad }} · {{ texto(pct(e.cantidad, k.canal.total)) }}</span></span>
                  <span class="pista" aria-hidden="true">
                    <span [attr.data-tono]="tono(e.clave)" [style.width.%]="pct(e.cantidad, k.canal.total) ?? 0"></span>
                  </span>
                </li>
              } @empty {
                <li class="muted">No hubo envíos en estas fechas.</li>
              }
            </ul>
          </div>
          <div class="card">
            <h3>Por qué los frenamos</h3>
            <div class="tabla">
              <table>
                <thead><tr><th>Motivo</th><th class="der">Veces</th></tr></thead>
                <tbody>
                  @for (m of k.canal.topMotivosRechazo; track m.clave) {
                    <tr><td>{{ motivo(m.clave) }}</td><td class="num der">{{ m.cantidad }}</td></tr>
                  } @empty {
                    <tr><td colspan="2" class="muted">No se frenó ningún envío.</td></tr>
                  }
                </tbody>
              </table>
            </div>
          </div>
          <div class="card">
            <h3>Plantillas que más fallan</h3>
            <div class="tabla">
              <table>
                <thead><tr><th>Plantilla</th><th class="der">No salieron</th></tr></thead>
                <tbody>
                  @for (p of k.canal.plantillasConFallos; track p.plantilla) {
                    <tr>
                      <td>{{ p.etiqueta }}</td>
                      <td class="num der">{{ p.fallos }} de {{ p.total }}</td>
                    </tr>
                  } @empty {
                    <tr><td colspan="2" class="muted">Todas las plantillas salieron bien.</td></tr>
                  }
                </tbody>
              </table>
            </div>
          </div>
        </div>
      </section>
    }
  `,
  styles: `
    :host { display: block; }

    .sub { margin: var(--e-1) 0 0; font-size: 0.875rem; }

    .filtros {
      flex-wrap: wrap;
      align-items: flex-end;
      label { display: flex; flex-direction: column; gap: 2px; }
      input { min-width: 0; }
    }
    .rapidos {
      display: flex;
      gap: 0;
      button { border-radius: 0; margin-left: -1px; }
      button:first-child { border-radius: var(--r-sm) 0 0 var(--r-sm); margin-left: 0; }
      button:last-child { border-radius: 0 var(--r-sm) var(--r-sm) 0; }
      button.activo { background: var(--tinta); border-color: var(--tinta); color: var(--sobre-tinta); }
    }

    section { margin-bottom: var(--e-6); }
    h2 { margin: 0 0 var(--e-3); }
    h3 {
      margin: 0;
      padding: var(--e-3) var(--e-4);
      font-size: 0.875rem;
      font-weight: 600;
      border-bottom: 1px solid var(--borde);
    }
    .alcance { font-weight: 400; font-size: 0.875rem; }

    /* ---- Embudo: una barra por paso, todas en la misma escala. ---- */
    .embudo { padding: var(--e-2) var(--e-4); }
    .paso {
      padding: var(--e-3) 0;
      & + .paso { border-top: 1px solid var(--c-100); }
    }
    .paso-cabeza {
      display: flex;
      justify-content: space-between;
      align-items: baseline;
      gap: var(--e-3);
      .paso-nombre { font-weight: 550; }
      .n { font-size: 1.5rem; font-weight: 650; letter-spacing: -0.02em; }
    }
    .pista {
      display: block;
      height: 0.625rem;
      margin: var(--e-1) 0;
      border-radius: var(--r-full);
      background: var(--c-100);
      overflow: hidden;
      > span {
        display: block;
        height: 100%;
        border-radius: inherit;
        background: var(--c-800);
        transition: width var(--t-normal) var(--curva);
      }
    }
    .paso:last-child .pista > span { background: var(--puerta-ok); }
    .nota { margin: 0; font-size: 0.875rem; b { color: var(--texto); } }
    .chips {
      display: flex;
      flex-wrap: wrap;
      gap: var(--e-2);
      margin: var(--e-2) 0 0;
      padding: 0;
      list-style: none;
      li {
        padding: 2px var(--e-2);
        border: 1px solid var(--borde);
        border-radius: var(--r-full);
        font-size: 0.875rem;
      }
      .num { font-weight: 600; }
    }

    /* ---- Tiles ---- */
    .tiles {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(min(10.5rem, 100%), 1fr));
      gap: var(--e-3);
      margin-bottom: var(--e-3);
    }
    .tile {
      display: flex;
      flex-direction: column;
      gap: 2px;
      padding: var(--e-4);
      background: var(--superficie);
      border: 1px solid var(--borde);
      border-radius: var(--r-md);
      .n { font-size: 1.75rem; font-weight: 650; line-height: 1.1; letter-spacing: -0.02em; }
      .n small { font-size: 1rem; font-weight: 500; color: var(--texto-sec); }
      .l { font-size: 0.875rem; font-weight: 550; }
      .d { font-size: 0.875rem; color: var(--texto-sec); }
    }

    .rejilla {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(min(18rem, 100%), 1fr));
      gap: var(--e-3);
      align-items: start;
    }
    .der { text-align: right; }
    .sin-bot { display: flex; align-items: center; justify-content: space-between; gap: var(--e-3); padding: var(--e-4); }
    .sin-bot p { margin: 0; color: var(--texto-sec); }
    .detenido { color: var(--mal-texto); }

    .lista, .estados {
      margin: 0;
      padding: var(--e-2) var(--e-4) var(--e-3);
      list-style: none;
    }
    .lista li {
      display: flex;
      justify-content: space-between;
      gap: var(--e-3);
      padding: var(--e-1) 0;
      .num { font-weight: 600; }
    }
    .estados li { padding: var(--e-1) 0; }
    .estados .fila {
      display: flex;
      justify-content: space-between;
      gap: var(--e-3);
      font-size: 0.875rem;
    }
    .estados .pista { height: 0.375rem; }
    .estados .pista > span[data-tono='ok'] { background: var(--puerta-ok); }
    .estados .pista > span[data-tono='mal'] { background: var(--peligro); }
    .estados .pista > span[data-tono='neutro'] { background: var(--c-400); }

    /* ---- Gráfico ---- */
    .grafico { padding: var(--e-3) var(--e-4); }
    .leyenda {
      display: flex;
      flex-wrap: wrap;
      gap: var(--e-1) var(--e-4);
      margin: 0 0 var(--e-2);
      padding: 0;
      list-style: none;
      font-size: 0.875rem;
      i { display: inline-block; margin-right: var(--e-1); vertical-align: middle; }
      .barra { width: 0.75rem; height: 0.75rem; border-radius: 2px; background: var(--c-300); }
      .linea { width: 1rem; height: 2px; background: var(--tinta); }
    }
    svg {
      display: block;
      width: 100%;
      height: 9rem;
      rect { fill: var(--c-300); }
      rect:hover { fill: var(--c-500); }
      polyline { fill: none; stroke: var(--tinta); stroke-width: 2; stroke-linejoin: round; }
    }
    .ejes {
      display: flex;
      justify-content: space-between;
      margin-top: var(--e-1);
      font-size: 0.875rem;
    }
  `,
})
export class KpisPage {
  private readonly api = inject(KpisApi);
  private readonly ruta = inject(ActivatedRoute, { optional: true });
  private readonly settings = inject(SettingsStore);
  private readonly eventos = inject(EventosStore);

  protected readonly ancho = ANCHO;
  protected readonly alto = ALTO;

  protected readonly rapidos = RAPIDOS;
  private readonly diasIniciales = diasDeLaUrl(this.ruta?.snapshot.queryParamMap.get('dias') ?? null);
  private readonly inicial = rangoUltimos(this.diasIniciales);
  protected readonly desde = signal(this.inicial.desde);
  protected readonly hasta = signal(this.inicial.hasta);
  /** El botón rápido que corresponde al rango, o ninguno si se eligió a mano. */
  protected readonly rapido = signal<number | null>(this.diasIniciales);

  protected readonly kpis = resource({
    params: () => ({ eventoId: this.settings.eventoId(), desde: this.desde(), hasta: this.hasta() }),
    loader: ({ params }) => this.api.leer(params),
  });

  /** Las cifras del bot nuevo para el mismo rango de días; no dependen del evento elegido. */
  protected readonly bot = resource({
    params: () => ({ desde: this.desde(), hasta: this.hasta() }),
    loader: ({ params }) => this.api.metricasBot(params.desde, params.hasta),
  });

  /** Lo cargado, o `null`: un resource en error lanza al leer `value()`. */
  protected readonly metricasBot = computed<MetricasBot | null>(() => (this.bot.hasValue() ? this.bot.value() : null));
  protected readonly errorBot = computed(() => errorDelBot(this.bot.error()));

  protected readonly nombreEvento = computed(() => {
    const id = this.settings.eventoId();
    if (!id) return 'todos los eventos';
    return this.eventos.eventos.value()?.find((e) => e.id === id)?.nombre ?? 'el evento elegido';
  });

  protected readonly pasos = computed(() => {
    const k = this.kpis.value();
    return k ? pasosDelEmbudo(k.embudo) : [];
  });

  protected readonly dibujo = computed(() => grafico(this.kpis.value()?.serie ?? [], ANCHO, ALTO));

  protected readonly resumenSerie = computed(() => {
    const serie = this.kpis.value()?.serie ?? [];
    const inscritos = serie.reduce((s, d) => s + d.inscritos, 0);
    const conversaciones = serie.reduce((s, d) => s + d.conversaciones, 0);
    return `${inscritos} inscritos y ${conversaciones} conversaciones nuevas en ${serie.length} días`;
  });

  protected ultimos(dias: number): void {
    const r = rangoUltimos(dias);
    this.desde.set(r.desde);
    this.hasta.set(r.hasta);
    this.rapido.set(dias);
  }

  protected cambiarDesde(valor: string): void {
    if (!valor) return;
    this.desde.set(valor);
    this.rapido.set(null);
  }

  protected cambiarHasta(valor: string): void {
    if (!valor) return;
    this.hasta.set(valor);
    this.rapido.set(null);
  }

  protected readonly texto = textoPorcentaje;
  protected readonly pct = porcentaje;
  protected readonly dia = formatoDia;
  protected readonly fechaHora = formatoFechaHora;
  protected readonly canal = etiquetaCanal;
  protected readonly estado = etiquetaEstado;
  protected readonly motivo = etiquetaMotivo;
  protected readonly tono = tonoEstado;
  protected readonly conteo = conteoBot;
  protected readonly latencia = latenciaBot;
  protected readonly costo = costoTotalBot;
  protected readonly notaCosto = notaCostoBot;
  protected readonly plata = dinero;
  protected readonly operacion = etiquetaOperacion;
  protected readonly recurso = etiquetaRecurso;
  protected readonly mayorAMenor = deMayorAMenor;
}
