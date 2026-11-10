import { Component, computed, effect, inject, resource, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { MarcasApi } from '../../core/marcas/marcas';
import {
  Reporte,
  ReportesApi,
  bloquesDeMarkdown,
  enProceso,
  etiquetaEstado,
  etiquetaSemana,
  mensajeDeError,
  ultimasSemanas,
} from '../../core/agentes/reportes';
import { AciertoPorTipo, PropuestaDeMejora, PropuestasApi, etiquetaRegla, etiquetaResultadoValidador } from '../../core/agentes/propuestas';
import { PropuestaCard } from './propuesta-card';

/** Cada cuánto se vuelve a preguntar mientras el reporte está en la cola o redactándose. */
export const REFRESCO_MS = 3000;
const SEMANAS = 8;

/**
 * `/propuestas-ia`: el reporte semanal de una marca y las propuestas para atraer más gente (specs/032).
 *
 * Se elige la marca y la semana (por defecto, la pasada) y se pulsa «Generar reporte de la marca»: la tarea queda en la cola
 * y la pantalla se refresca sola. Cada propuesta trae el dato del CRM que la respalda; el equipo las aprueba (queda como
 * tarea con responsable y fecha, no se ejecuta sola), las descarta o las edita, y cuando una tarea se marca hecha el CRM mide
 * a los 7 y 14 días si funcionó.
 */
@Component({
  selector: 'app-propuestas-page',
  imports: [PropuestaCard],
  template: `
    <header class="page-head">
      <h1>Propuestas con IA</h1>
      <p class="muted intro">
        Ideas para atraer más gente a cada marca, cada una respaldada por una cifra del CRM. Aprobar una no la ejecuta: queda como
        tarea para el equipo.
      </p>
    </header>

    <section class="controles" aria-label="Qué marca y qué semana">
      <label>
        <span class="muted">Marca</span>
        <select aria-label="Marca" [value]="marcaId() ?? ''" (change)="elegirMarca($any($event.target).value)">
          <option value="">Elige una marca</option>
          @for (m of marcas(); track m.id) {
            <option [value]="m.id" [selected]="m.id === marcaId()">{{ m.nombre }}</option>
          }
        </select>
      </label>
      <label>
        <span class="muted">Semana</span>
        <select aria-label="Semana" [value]="semana()" (change)="semana.set($any($event.target).value)">
          @for (s of semanas; track s) {
            <option [value]="s" [selected]="s === semana()">{{ etiquetaSemana(s) }}</option>
          }
        </select>
      </label>
      <button type="button" class="primary" [disabled]="!marcaId() || ocupado()" (click)="generar()">
        Generar reporte de la marca
      </button>
    </section>

    <div aria-live="polite" class="avisos">
      @if (error()) {
        <p class="card vacio error" role="alert">{{ error() }}</p>
      }
    </div>

    @if (marcasError()) {
      <p class="card vacio error" role="alert">
        No se pudieron cargar las marcas.
        <button type="button" (click)="listaDeMarcas.reload()">Reintentar</button>
      </p>
    } @else if (!marcaId()) {
      <p class="card vacio">Elige una marca para ver o generar su reporte y sus propuestas.</p>
    } @else if ((reportes.error() && !reportes.hasValue()) || (propuestas.error() && !propuestas.hasValue())) {
      <p class="card vacio error" role="alert">
        {{ errorCarga() }}
        <button type="button" (click)="recargar()">Reintentar</button>
      </p>
    } @else if ((reportes.isLoading() && !reportes.hasValue()) || (propuestas.isLoading() && !propuestas.hasValue())) {
      <p class="card vacio" role="status">Cargando…</p>
    } @else {
      <section aria-labelledby="t-reporte">
        <h2 id="t-reporte" class="subtitulo">Reporte de la semana</h2>
        @if (reporte(); as r) {
          <article class="card reporte" [attr.data-estado]="r.estado">
            <header class="cabecera">
              <h3>{{ r.alcanceNombre }} · {{ etiquetaSemana(r.desde) }}</h3>
              <span class="chip estado" [attr.data-estado]="r.estado">{{ estado(r.estado) }}</span>
            </header>
            @if (enCurso(r)) {
              <p class="muted" role="status">
                Esto puede tardar unos minutos. Puedes seguir con otra cosa: la pantalla se actualiza sola.
              </p>
            }
            @if (r.motivo) {
              <p class="motivo" data-motivo>{{ r.motivo }}</p>
            }
            @if (r.propuesta; as p) {
              <div class="texto" data-texto>
                @for (b of bloques(p.texto); track $index) {
                  @switch (b.tipo) {
                    @case ('titulo') {
                      <h4>@for (x of b.partes; track $index) { @if (x.negrita) { <b>{{ x.texto }}</b> } @else { {{ x.texto }} } }</h4>
                    }
                    @case ('item') {
                      <p class="item">• @for (x of b.partes; track $index) { @if (x.negrita) { <b>{{ x.texto }}</b> } @else { {{ x.texto }} } }</p>
                    }
                    @default {
                      <p>@for (x of b.partes; track $index) { @if (x.negrita) { <b>{{ x.texto }}</b> } @else { {{ x.texto }} } }</p>
                    }
                  }
                }
              </div>
              @if (p.validacion; as v) {
                <p class="validador" [attr.data-resultado]="v.resultado" data-validador-reporte>
                  <b>{{ validador(v.resultado) }}</b> · {{ regla(v.regla, v.reglaTexto) }}
                </p>
              }
            }
          </article>
        } @else {
          <p class="card vacio">Todavía no hay un reporte de esta semana. Pulsa «Generar reporte de la marca».</p>
        }
      </section>

      <section aria-labelledby="t-propuestas">
        <div class="titulo-seccion">
          <h2 id="t-propuestas" class="subtitulo">Propuestas</h2>
          <label class="todas">
            <input type="checkbox" [checked]="todas()" (change)="todas.set($any($event.target).checked)" />
            Ver las de todas las semanas
          </label>
        </div>
        @if (visibles().length) {
          <ul class="lista" aria-label="Propuestas de la marca">
            @for (p of visibles(); track p.id) {
              <li><app-propuesta-card [propuesta]="p" (cambio)="alCambiar()" /></li>
            }
          </ul>
        } @else {
          <p class="card vacio" data-vacio>Todavía no hay propuestas para esta marca y semana.</p>
        }
      </section>

      <section aria-labelledby="t-acierto">
        <h2 id="t-acierto" class="subtitulo">Acierto por tipo</h2>
        @if (resumen.error() && !resumen.hasValue()) {
          <p class="card vacio error" role="alert">
            No se pudo cargar el resumen.
            <button type="button" (click)="resumen.reload()">Reintentar</button>
          </p>
        } @else if (filasResumen().length) {
          <div class="tabla-envoltorio" tabindex="0" role="region" aria-label="Acierto por tipo de propuesta">
            <table class="tabla" data-resumen>
              <caption class="solo-lectores">Cuántas propuestas medidas funcionaron, por tipo</caption>
              <thead>
                <tr>
                  <th scope="col">Tipo</th>
                  <th scope="col" class="num">Medidas</th>
                  <th scope="col" class="num">Funcionaron</th>
                  <th scope="col" class="num">No funcionaron</th>
                  <th scope="col" class="num">Sin evidencia</th>
                  <th scope="col" class="num">Acierto</th>
                </tr>
              </thead>
              <tbody>
                @for (f of filasResumen(); track f.tipo) {
                  <tr [attr.data-tipo]="f.tipo">
                    <th scope="row">{{ f.tipoTexto }}</th>
                    <td class="num">{{ f.medidas }}</td>
                    <td class="num">{{ f.funcionaron }}</td>
                    <td class="num">{{ f.noFuncionaron }}</td>
                    <td class="num">{{ f.sinEvidencia }}</td>
                    <td class="num">{{ f.aciertoPct == null ? 'Sin datos' : redondear(f.aciertoPct) + ' %' }}</td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        } @else {
          <p class="card vacio" data-resumen-vacio>Todavía no hay propuestas medidas para esta marca.</p>
        }
      </section>
    }
  `,
  styles: `
    :host { display: block; }
    .intro { margin: 0; }
    .controles { display: flex; flex-wrap: wrap; gap: var(--e-3); align-items: flex-end; margin-bottom: var(--e-4); }
    .controles label { display: grid; gap: 0.2rem; min-width: 0; }
    .controles select { max-width: 100%; }
    .controles button { min-height: 2.75rem; }
    .avisos:empty { display: none; }
    .reporte { display: grid; gap: var(--e-3); padding: var(--e-4); min-width: 0; }
    .cabecera { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; justify-content: space-between; }
    .cabecera h3 { margin: 0; font-size: 1.05rem; overflow-wrap: anywhere; }
    .chip { padding: 0.15rem 0.65rem; border-radius: 999px; font-size: 0.875rem; font-weight: 650;
            background: var(--info-fondo); color: var(--info-texto); }
    .estado[data-estado='LISTA'] { background: var(--ok-fondo); color: var(--ok-texto); }
    .estado[data-estado='FALLIDA'] { background: var(--mal-fondo); color: var(--mal-texto); }
    .estado[data-estado='PAUSADA_POR_TOPE'] { background: var(--aviso-fondo); color: var(--aviso-texto); }
    .motivo { margin: 0; color: var(--mal-texto); }
    .texto h4 { margin: var(--e-3) 0 var(--e-1); font-size: 1rem; }
    .texto p { margin: 0 0 var(--e-2); line-height: 1.5; overflow-wrap: anywhere; }
    .texto .item { padding-left: var(--e-2); }
    .validador { margin: 0; padding: var(--e-2) var(--e-3); border-radius: 8px; background: var(--ok-fondo); color: var(--ok-texto); }
    .validador[data-resultado='REVISION'] { background: var(--aviso-fondo); color: var(--aviso-texto); }
    .validador[data-resultado='BLOQUEADO'] { background: var(--mal-fondo); color: var(--mal-texto); }
    .subtitulo { font-size: 1.05rem; margin: var(--e-5) 0 var(--e-2); }
    .titulo-seccion { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; justify-content: space-between; }
    .todas { display: flex; gap: var(--e-2); align-items: center; min-height: 2.75rem; }
    .lista { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-3); }
    .tabla-envoltorio { overflow-x: auto; }
    .tabla { width: 100%; border-collapse: collapse; }
    .tabla th, .tabla td { padding: var(--e-2) var(--e-3); text-align: left; border-bottom: 1px solid var(--borde, #ddd); }
    .tabla .num { text-align: right; white-space: nowrap; }
    .solo-lectores { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); white-space: nowrap; }
  `,
})
export class PropuestasPage {
  private readonly marcasApi = inject(MarcasApi);
  private readonly reportesApi = inject(ReportesApi);
  private readonly propuestasApi = inject(PropuestasApi);
  private readonly ruta = inject(ActivatedRoute, { optional: true });

  protected readonly semanas = ultimasSemanas(new Date(), SEMANAS);
  /** Por defecto, el lunes de la semana pasada: la última semana completa. */
  protected readonly semana = signal(this.semanas[1]);
  /** Puede venir de `?marca=` (el enlace de la pantalla de la marca). */
  protected readonly marcaId = signal<string | null>(this.ruta?.snapshot?.queryParamMap?.get('marca') ?? null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly todas = signal(false);

  protected readonly listaDeMarcas = resource({ loader: () => this.marcasApi.listar() });
  protected readonly marcas = computed(() => (this.listaDeMarcas.hasValue() ? this.listaDeMarcas.value() : []).filter((m) => !m.archivada));
  protected readonly marcasError = computed(() => !!this.listaDeMarcas.error() && !this.listaDeMarcas.hasValue());

  protected readonly reportes = resource({
    params: () => ({ marcaId: this.marcaId() }),
    loader: async ({ params }) => (params.marcaId ? this.reportesApi.deLaMarca(params.marcaId) : ([] as Reporte[])),
  });
  protected readonly propuestas = resource({
    params: () => ({ marcaId: this.marcaId() }),
    loader: async ({ params }) => (params.marcaId ? this.propuestasApi.listar(params.marcaId) : ([] as PropuestaDeMejora[])),
  });
  protected readonly resumen = resource({
    params: () => ({ marcaId: this.marcaId() }),
    loader: async ({ params }) => (params.marcaId ? this.propuestasApi.resumen(params.marcaId) : ([] as AciertoPorTipo[])),
  });

  private readonly losReportes = computed<Reporte[]>(() => (this.reportes.hasValue() ? this.reportes.value() : []));
  protected readonly reporte = computed(() => this.losReportes().find((r) => r.desde === this.semana()) ?? null);
  protected readonly visibles = computed<PropuestaDeMejora[]>(() => {
    const todas = this.propuestas.hasValue() ? this.propuestas.value() : [];
    return this.todas() ? todas : todas.filter((p) => !p.semanaDesde || p.semanaDesde === this.semana());
  });
  protected readonly filasResumen = computed<AciertoPorTipo[]>(() => (this.resumen.hasValue() ? this.resumen.value() : []).filter((f) => f.medidas > 0));
  protected readonly errorCarga = computed(() => mensajeDeError(this.reportes.error() ?? this.propuestas.error()));

  protected readonly etiquetaSemana = etiquetaSemana;
  protected readonly bloques = bloquesDeMarkdown;
  protected readonly estado = etiquetaEstado;
  protected readonly validador = etiquetaResultadoValidador;
  protected readonly regla = etiquetaRegla;

  constructor() {
    // Mientras el reporte de la semana sigue en la cola o redactándose, se vuelve a preguntar cada pocos segundos; al
    // terminar, las propuestas ya están en la lista.
    effect((limpiar) => {
      if (!this.losReportes().some((r) => enProceso(r.estado))) return;
      const id = setTimeout(() => {
        this.reportes.reload();
        this.propuestas.reload();
      }, REFRESCO_MS);
      limpiar(() => clearTimeout(id));
    });
  }

  protected enCurso(r: Reporte): boolean {
    return enProceso(r.estado);
  }

  protected redondear(p: number): string {
    return String(Math.round(p));
  }

  protected elegirMarca(id: string): void {
    this.error.set(null);
    this.marcaId.set(id || null);
  }

  protected recargar(): void {
    this.reportes.reload();
    this.propuestas.reload();
    this.resumen.reload();
  }

  /** Una propuesta cambió: se vuelven a leer la lista y el resumen. */
  protected alCambiar(): void {
    this.propuestas.reload();
    this.resumen.reload();
  }

  protected async generar(): Promise<void> {
    const marcaId = this.marcaId();
    if (!marcaId) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await this.reportesApi.pedirDeMarca(marcaId, this.semana());
      this.reportes.reload();
      this.propuestas.reload();
    } catch (e) {
      this.error.set(mensajeDeError(e));
    } finally {
      this.ocupado.set(false);
    }
  }
}
