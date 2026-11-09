import { Component, computed, effect, inject, resource, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { EventosStore } from '../../core/eventos/eventos-store';
import { SettingsStore } from '../../core/settings/settings-store';
import {
  Reporte,
  ReportesApi,
  bloquesDeMarkdown,
  enProceso,
  etiquetaEstado,
  etiquetaProveedor,
  etiquetaSemana,
  etiquetaValidacion,
  formatoCosto,
  mensajeDeError,
  ultimasSemanas,
} from '../../core/agentes/reportes';

/** Cada cuánto se vuelve a preguntar mientras el reporte está en la cola o redactándose. */
export const REFRESCO_MS = 3000;
const SEMANAS = 8;

/**
 * `/reportes-ia`: el reporte semanal de un evento, redactado por IA con cifras que calcula el CRM (specs/028).
 *
 * Se elige el evento y la semana y se pulsa «Generar reporte»: la tarea queda en la cola y la pantalla se refresca sola
 * mientras está en curso. Debajo del texto se ve qué dijo el Validador (con su regla en llano), quién lo redactó y cuánto costó.
 */
@Component({
  selector: 'app-reportes-page',
  imports: [DatePipe],
  template: `
    <header class="page-head">
      <h1>Reportes con IA</h1>
      <p class="muted intro">
        Un resumen de la semana de un evento. Las cifras las calcula el CRM; la IA solo las redacta y el Validador las revisa.
      </p>
    </header>

    <section class="controles">
      <label>
        <span class="muted">Evento</span>
        <select aria-label="Evento" [value]="eventoId() ?? ''" (change)="elegirEvento($any($event.target).value)">
          <option value="">Elige un evento</option>
          @for (e of eventos.eventos.value() ?? []; track e.id) {
            <option [value]="e.id" [selected]="e.id === eventoId()">{{ e.nombre }}</option>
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
      <button type="button" class="primary" [disabled]="!eventoId() || ocupado()" (click)="generar()">
        Generar reporte
      </button>
    </section>

    @if (error()) {
      <p class="card vacio error" role="alert">{{ error() }}</p>
    }

    @if (!eventoId()) {
      <p class="card vacio">Elige un evento para ver o generar su reporte.</p>
    } @else if (lista.error() && !lista.hasValue()) {
      <p class="card vacio error">{{ errorLista() }}</p>
    } @else if (lista.isLoading() && !lista.hasValue()) {
      <p class="card vacio">Cargando…</p>
    } @else {
      @if (reporte(); as r) {
        <article class="card reporte" [attr.data-estado]="r.estado">
          <header class="cabecera">
            <h2>{{ r.alcanceNombre }} · {{ etiquetaSemana(r.desde) }}</h2>
            <span class="estado" [attr.data-estado]="r.estado">{{ estado(r.estado) }}</span>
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
                    <h3>@for (x of b.partes; track $index) { @if (x.negrita) { <b>{{ x.texto }}</b> } @else { {{ x.texto }} } }</h3>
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
              <p class="validador" [attr.data-resultado]="v.resultado" data-validador>
                <b>{{ validacion(v.resultado) }}</b> · {{ v.reglaTexto }}
                @if (v.detalle) { <span class="muted"> ({{ v.detalle }})</span> }
              </p>
            }
            @if (p.decision; as d) {
              <p class="muted" data-decision>
                {{ d.accion === 'APROBADA' ? 'Aprobado' : 'Descartado' }} por {{ d.quien === 'SISTEMA' ? 'el sistema' : 'el equipo' }}
                el {{ d.decididaEn | date: 'short' }}
              </p>
            }

            <p class="meta muted" data-meta>
              {{ proveedor(p.proveedor) }}@if (p.modelo) { · {{ p.modelo }} }@if (p.esfuerzo) { · esfuerzo {{ p.esfuerzo }} }
              · {{ costo(p.costoUsd) }} · {{ p.creadaEn | date: 'short' }}
            </p>
          }

          <footer class="acciones">
            @if (r.estado === 'FALLIDA' || r.estado === 'PAUSADA_POR_TOPE') {
              <button type="button" class="primary" [disabled]="ocupado()" (click)="generar()">Reintentar</button>
            }
            @if (r.estado === 'LISTA') {
              <button type="button" [disabled]="ocupado()" (click)="regenerar(r)">Regenerar</button>
              @if (r.propuesta?.validacion?.resultado === 'REVISION' && !r.propuesta?.decision) {
                <button type="button" class="primary" [disabled]="ocupado()" (click)="decidir(r, 'APROBADA')">Aprobar</button>
              }
              @if (!r.propuesta?.decision) {
                <button type="button" [disabled]="ocupado()" (click)="decidir(r, 'DESCARTADA')">Descartar</button>
              }
            }
          </footer>
        </article>
      } @else {
        <p class="card vacio">Todavía no hay un reporte de esta semana. Pulsa «Generar reporte».</p>
      }

      @if (anteriores().length) {
        <h2 class="subtitulo">Otras semanas</h2>
        <ul class="otras">
          @for (o of anteriores(); track o.id) {
            <li>
              <button type="button" class="enlace" (click)="semana.set(o.desde)">
                {{ etiquetaSemana(o.desde) }} · {{ estado(o.estado) }}
              </button>
            </li>
          }
        </ul>
      }
    }
  `,
  styles: `
    :host { display: block; }
    .intro { margin: 0; }
    .controles { display: flex; flex-wrap: wrap; gap: var(--e-3); align-items: flex-end; margin-bottom: var(--e-4); }
    .controles label { display: grid; gap: 0.2rem; }
    .controles select { max-width: 18rem; }
    .reporte { display: grid; gap: var(--e-3); padding: var(--e-4); }
    .cabecera { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; justify-content: space-between; }
    .cabecera h2 { margin: 0; font-size: 1.05rem; }
    .estado { padding: 0.15rem 0.65rem; border-radius: 999px; font-size: 0.875rem; font-weight: 650;
              background: var(--info-fondo); color: var(--info-texto); }
    .estado[data-estado='LISTA'] { background: var(--ok-fondo); color: var(--ok-texto); }
    .estado[data-estado='FALLIDA'] { background: var(--mal-fondo); color: var(--mal-texto); }
    .estado[data-estado='PAUSADA_POR_TOPE'] { background: var(--aviso-fondo); color: var(--aviso-texto); }
    .motivo { margin: 0; color: var(--mal-texto); }
    .texto h3 { margin: var(--e-3) 0 var(--e-1); font-size: 1rem; }
    .texto p { margin: 0 0 var(--e-2); line-height: 1.5; }
    .texto .item { padding-left: var(--e-2); }
    .validador { margin: 0; padding: var(--e-2) var(--e-3); border-radius: 8px; background: var(--ok-fondo); color: var(--ok-texto); }
    .validador[data-resultado='REVISION'] { background: var(--aviso-fondo); color: var(--aviso-texto); }
    .validador[data-resultado='BLOQUEADO'] { background: var(--mal-fondo); color: var(--mal-texto); }
    .meta { margin: 0; font-size: 0.875rem; }
    .acciones { display: flex; flex-wrap: wrap; gap: var(--e-2); }
    .subtitulo { font-size: 1rem; margin: var(--e-5) 0 var(--e-2); }
    .otras { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-1); }
  `,
})
export class ReportesPage {
  private readonly api = inject(ReportesApi);
  private readonly settings = inject(SettingsStore);
  protected readonly eventos = inject(EventosStore);

  protected readonly semanas = ultimasSemanas(new Date(), SEMANAS);
  protected readonly semana = signal(this.semanas[0]);
  /** Empieza en el evento de la barra superior; aquí se puede cambiar sin tocarla. */
  protected readonly eventoId = signal<string | null>(this.settings.eventoId());
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly lista = resource({
    params: () => ({ eventoId: this.eventoId() }),
    loader: async ({ params }) => (params.eventoId ? this.api.listar(params.eventoId) : ([] as Reporte[])),
  });

  private readonly reportes = computed<Reporte[]>(() => (this.lista.hasValue() ? this.lista.value() : []));
  protected readonly reporte = computed(() => this.reportes().find((r) => r.desde === this.semana()) ?? null);
  protected readonly anteriores = computed(() => this.reportes().filter((r) => r.desde !== this.semana()));
  protected readonly errorLista = computed(() => mensajeDeError(this.lista.error()));

  protected readonly etiquetaSemana = etiquetaSemana;
  protected readonly bloques = bloquesDeMarkdown;
  protected readonly estado = etiquetaEstado;
  protected readonly validacion = etiquetaValidacion;
  protected readonly proveedor = etiquetaProveedor;
  protected readonly costo = formatoCosto;

  constructor() {
    // Mientras algún reporte sigue en la cola o redactándose, se vuelve a preguntar cada pocos segundos.
    effect((limpiar) => {
      if (!this.reportes().some((r) => enProceso(r.estado))) return;
      const id = setTimeout(() => this.lista.reload(), REFRESCO_MS);
      limpiar(() => clearTimeout(id));
    });
  }

  protected enCurso(r: Reporte): boolean {
    return enProceso(r.estado);
  }

  protected elegirEvento(id: string): void {
    this.error.set(null);
    this.eventoId.set(id || null);
  }

  protected generar(): Promise<void> {
    const eventoId = this.eventoId();
    return eventoId ? this.hacer(() => this.api.pedir(eventoId, this.semana())) : Promise.resolve();
  }

  protected regenerar(r: Reporte): Promise<void> {
    return this.hacer(() => this.api.regenerar(r.id));
  }

  protected decidir(r: Reporte, accion: 'APROBADA' | 'DESCARTADA'): Promise<void> {
    return this.hacer(() => this.api.decidir(r.id, accion));
  }

  private async hacer(llamada: () => Promise<Reporte>): Promise<void> {
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await llamada();
      this.lista.reload();
    } catch (e) {
      this.error.set(mensajeDeError(e));
    } finally {
      this.ocupado.set(false);
    }
  }
}
