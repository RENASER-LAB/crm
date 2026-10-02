import { Component, computed, inject, resource, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { EventosStore } from '../../core/eventos/eventos-store';
import {
  KpisApi,
  NO_SON_DEL_BOT,
  atendidoPorElBot,
  duracion,
  etiquetaCanal,
  etiquetaEstado,
  etiquetaMotivo,
  etiquetaOrigen,
  grafico,
  pasosDelEmbudo,
  porcentaje,
  rangoUltimos,
  textoPorcentaje,
  tonoEstado,
} from '../../core/kpis/kpis';
import { SettingsStore } from '../../core/settings/settings-store';
import { formatoDia } from '../../shared/fechas';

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

      <!-- ===================== Bot ===================== -->
      <section aria-labelledby="t-bot">
        <h2 id="t-bot">El bot <span class="muted alcance">· todos los eventos</span></h2>
        <div class="tiles">
          <div class="tile"><span class="n num">{{ k.bot.mensajesEntrantes }}</span><span class="l">Mensajes recibidos</span></div>
          <div class="tile"><span class="n num">{{ k.bot.respuestasDelBot }}</span><span class="l">Respuestas del bot</span></div>
          <div class="tile">
            <span class="n num">{{ texto(atendido()) }}</span>
            <span class="l">Resuelto por el bot</span>
            <span class="d">{{ k.bot.fallbacks }} pasados al equipo</span>
          </div>
          <div class="tile"><span class="n num">{{ k.bot.pidieronPersona }}</span><span class="l">Pidieron hablar con alguien</span></div>
          <div class="tile">
            <span class="n num">{{ dur(k.bot.primeraRespuestaMedianaSeg) }}</span>
            <span class="l">Primera respuesta</span>
            <span class="d">lo normal, en {{ k.bot.conversacionesConRespuesta }} conversaciones</span>
          </div>
          <div class="tile">
            <span class="n num">{{ k.bot.inscripcionesTerminadas }}<small> / {{ k.bot.inscripcionesEmpezadas }}</small></span>
            <span class="l">Inscripciones por chat</span>
            <span class="d">terminadas / empezadas</span>
          </div>
        </div>

        <div class="rejilla">
          <div class="card">
            <h3>Lo más tocado del menú</h3>
            <div class="tabla">
              <table>
                <thead><tr><th>Opción</th><th class="der">Veces</th></tr></thead>
                <tbody>
                  @for (o of k.bot.topMenu; track o.id) {
                    <tr><td>{{ o.titulo }}</td><td class="num der">{{ o.veces }}</td></tr>
                  } @empty {
                    <tr><td colspan="2" class="muted">Nadie tocó el menú en estas fechas.</td></tr>
                  }
                </tbody>
              </table>
            </div>
          </div>
          <div class="card">
            <h3>Respuestas más usadas</h3>
            <div class="tabla">
              <table>
                <thead><tr><th>Respuesta</th><th class="der">Veces</th></tr></thead>
                <tbody>
                  @for (o of k.bot.topRespuestas; track o.id) {
                    <tr><td>{{ o.titulo }}</td><td class="num der">{{ o.veces }}</td></tr>
                  } @empty {
                    <tr><td colspan="2" class="muted">Ninguna respuesta se abrió desde un botón.</td></tr>
                  }
                </tbody>
              </table>
            </div>
          </div>
          <div class="card">
            <h3>Qué mandamos</h3>
            <ul class="lista">
              @for (o of k.bot.respuestasPorOrigen; track o.clave) {
                <li [class.fuera]="noEsBot(o.clave)">
                  <span>{{ origen(o.clave) }}</span><span class="num">{{ o.cantidad }}</span>
                </li>
              } @empty {
                <li class="muted">No salió ningún mensaje.</li>
              }
            </ul>
          </div>
        </div>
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
      /* La agenda y el equipo no son el bot: se ven, pero apagados. */
      &.fuera { color: var(--texto-sec); .num { font-weight: 400; } }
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

  protected readonly nombreEvento = computed(() => {
    const id = this.settings.eventoId();
    if (!id) return 'todos los eventos';
    return this.eventos.eventos.value()?.find((e) => e.id === id)?.nombre ?? 'el evento elegido';
  });

  protected readonly pasos = computed(() => {
    const k = this.kpis.value();
    return k ? pasosDelEmbudo(k.embudo) : [];
  });

  protected readonly atendido = computed(() => {
    const k = this.kpis.value();
    return k ? atendidoPorElBot(k.bot.fallbacks, k.bot.entrantesTexto) : null;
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
  protected readonly dur = duracion;
  protected readonly dia = formatoDia;
  protected readonly canal = etiquetaCanal;
  protected readonly origen = etiquetaOrigen;
  protected readonly estado = etiquetaEstado;
  protected readonly motivo = etiquetaMotivo;
  protected readonly tono = tonoEstado;
  protected noEsBot(o: string): boolean {
    return NO_SON_DEL_BOT.has(o);
  }
}
