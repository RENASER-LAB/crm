import { Component, computed, effect, inject, resource, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { GestionEventos } from '../../core/eventos/gestion-eventos';
import { MarcasApi } from '../../core/marcas/marcas';
import { CasoSeguimiento, RangoDeAcierto, SeguimientoApi, mensajeDeSeguimiento } from '../../core/seguimiento/seguimiento';
import { CasoCard } from './caso-card';

/** Cada cuánto se vuelve a preguntar mientras algún caso se está analizando. */
export const REFRESCO_MS = 3000;

/**
 * `/seguimiento`: las personas que mostraron interés en un evento y no terminaron, de la más prometedora a la menos (specs/031).
 *
 * Se elige la marca (y, si se quiere, un evento de ella). Cada caso trae su puntaje con el desglose, lo que dijo la persona y un
 * borrador de mensaje; el equipo lo toma, lo edita, lo aprueba (recién ahí se envía) o lo descarta.
 */
@Component({
  selector: 'app-seguimiento-page',
  imports: [CasoCard],
  template: `
    <header class="page-head">
      <h1>Seguimiento</h1>
      <p class="muted intro">
        Personas que se interesaron y no terminaron, ordenadas por puntaje. La IA propone el mensaje; nada se envía hasta que alguien
        del equipo lo aprueba.
      </p>
    </header>

    <section class="controles" aria-label="Qué marca y qué evento">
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
        <span class="muted">Evento (opcional)</span>
        <select aria-label="Evento" [disabled]="!marcaId()" [value]="eventoId() ?? ''" (change)="eventoId.set($any($event.target).value || null)">
          <option value="">Todos los eventos</option>
          @for (e of eventos(); track e.id) {
            <option [value]="e.id" [selected]="e.id === eventoId()">{{ e.nombre }}</option>
          }
        </select>
      </label>
      <button type="button" class="primary" [disabled]="!marcaId() || ocupado()" (click)="analizar()">Analizar</button>
    </section>

    <div aria-live="polite" class="avisos">
      @if (aviso()) {
        <p class="card vacio" role="status" data-aviso>{{ aviso() }}</p>
      }
      @if (error()) {
        <p class="card vacio error" role="alert" data-error>{{ error() }}</p>
      }
    </div>

    @if (marcasError()) {
      <p class="card vacio error" role="alert">
        No se pudieron cargar las marcas.
        <button type="button" (click)="listaDeMarcas.reload()">Reintentar</button>
      </p>
    } @else if (!marcaId()) {
      <p class="card vacio">Elige una marca para ver a quién dar seguimiento.</p>
    } @else if (casos.error() && !casos.hasValue()) {
      <p class="card vacio error" role="alert" data-error-carga>
        {{ errorCarga() }}
        <button type="button" (click)="recargar()">Reintentar</button>
      </p>
    } @else if (casos.isLoading() && !casos.hasValue()) {
      <p class="card vacio" role="status">Cargando…</p>
    } @else {
      <section aria-labelledby="t-casos">
        <h2 id="t-casos" class="subtitulo">Casos ({{ lista().length }})</h2>
        @if (lista().length) {
          <ol class="lista" aria-label="Casos de seguimiento, del puntaje más alto al más bajo">
            @for (c of lista(); track c.id) {
              <li><app-caso-card [caso]="c" (cambio)="alCambiar()" /></li>
            }
          </ol>
        } @else {
          <p class="card vacio" data-vacio>No hay casos para esta marca. Pulsa «Analizar» si hay interesados nuevos.</p>
        }
      </section>

      <section aria-labelledby="t-acierto">
        <h2 id="t-acierto" class="subtitulo">Acierto por rango de puntaje</h2>
        @if (acierto.error() && !acierto.hasValue()) {
          <p class="card vacio error" role="alert">
            No se pudo cargar el acierto.
            <button type="button" (click)="acierto.reload()">Reintentar</button>
          </p>
        } @else if (rangos().length) {
          <div class="tabla-envoltorio" tabindex="0" role="region" aria-label="Acierto por rango de puntaje">
            <table class="tabla" data-acierto>
              <caption class="solo-lectores">De cada rango de puntaje, cuántos se inscribieron, pagaron y asistieron</caption>
              <thead>
                <tr>
                  <th scope="col">Puntaje</th>
                  <th scope="col" class="num">Calificados</th>
                  <th scope="col" class="num">Inscritos</th>
                  <th scope="col" class="num">Pagaron</th>
                  <th scope="col" class="num">Asistieron</th>
                  <th scope="col" class="num">Inscripción</th>
                </tr>
              </thead>
              <tbody>
                @for (r of rangos(); track r.desde) {
                  <tr>
                    <th scope="row">{{ r.desde }} a {{ r.hasta }}</th>
                    <td class="num">{{ r.calificados }}</td>
                    <td class="num">{{ r.inscritos }}</td>
                    <td class="num">{{ r.pagaron }}</td>
                    <td class="num">{{ r.asistieron }}</td>
                    <td class="num">{{ pct(r.tasaInscripcion) }}</td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        } @else {
          <p class="card vacio" data-acierto-vacio>Todavía no hay datos de acierto para esta marca.</p>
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
    .subtitulo { font-size: 1.05rem; margin: var(--e-5) 0 var(--e-2); }
    .lista { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-3); }
    .tabla-envoltorio { overflow-x: auto; }
    .tabla { width: 100%; border-collapse: collapse; }
    .tabla th, .tabla td { padding: var(--e-2) var(--e-3); text-align: left; border-bottom: 1px solid var(--borde, #ddd); }
    .tabla .num { text-align: right; white-space: nowrap; }
    .solo-lectores { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); white-space: nowrap; }
  `,
})
export class SeguimientoPage {
  private readonly marcasApi = inject(MarcasApi);
  private readonly eventosApi = inject(GestionEventos);
  private readonly api = inject(SeguimientoApi);
  private readonly ruta = inject(ActivatedRoute, { optional: true });

  /** Puede venir de `?marca=`. */
  protected readonly marcaId = signal<string | null>(this.ruta?.snapshot?.queryParamMap?.get('marca') ?? null);
  protected readonly eventoId = signal<string | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);

  protected readonly listaDeMarcas = resource({ loader: () => this.marcasApi.listar() });
  protected readonly marcas = computed(() => (this.listaDeMarcas.hasValue() ? this.listaDeMarcas.value() : []).filter((m) => !m.archivada));
  protected readonly marcasError = computed(() => !!this.listaDeMarcas.error() && !this.listaDeMarcas.hasValue());

  private readonly listaDeEventos = resource({
    params: () => ({ marcaId: this.marcaId() }),
    loader: async ({ params }) => (params.marcaId ? this.eventosApi.listar(false, params.marcaId) : []),
  });
  protected readonly eventos = computed(() => (this.listaDeEventos.hasValue() ? this.listaDeEventos.value() : []));

  protected readonly casos = resource({
    params: () => ({ marcaId: this.marcaId(), eventoId: this.eventoId() }),
    loader: async ({ params }) => (params.marcaId ? this.api.listar(params.marcaId, params.eventoId) : null),
  });
  protected readonly acierto = resource({
    params: () => ({ marcaId: this.marcaId() }),
    loader: async ({ params }) => (params.marcaId ? this.api.acierto(params.marcaId) : null),
  });

  /** Tal cual la manda el CRM: ya viene de mayor a menor puntaje. */
  protected readonly lista = computed<CasoSeguimiento[]>(() => (this.casos.hasValue() ? (this.casos.value()?.items ?? []) : []));
  protected readonly rangos = computed<RangoDeAcierto[]>(() => (this.acierto.hasValue() ? (this.acierto.value()?.rangos ?? []) : []));
  protected readonly errorCarga = computed(() => mensajeDeSeguimiento(this.casos.error()));

  constructor() {
    // Mientras algún caso se está analizando, se vuelve a leer la lista cada pocos segundos.
    effect((limpiar) => {
      if (!this.lista().some((c) => c.analisisEnCola)) return;
      const id = setTimeout(() => this.casos.reload(), REFRESCO_MS);
      limpiar(() => clearTimeout(id));
    });
  }

  protected pct(t: number): string {
    return `${Math.round(t <= 1 ? t * 100 : t)} %`;
  }

  protected elegirMarca(id: string): void {
    this.error.set(null);
    this.aviso.set(null);
    this.eventoId.set(null);
    this.marcaId.set(id || null);
  }

  protected recargar(): void {
    this.casos.reload();
    this.acierto.reload();
  }

  /** Un caso cambió: se vuelven a leer la lista y el acierto. */
  protected alCambiar(): void {
    this.casos.reload();
    this.acierto.reload();
  }

  protected async analizar(): Promise<void> {
    const marcaId = this.marcaId();
    if (!marcaId) return;
    this.ocupado.set(true);
    this.error.set(null);
    this.aviso.set(null);
    try {
      const r = await this.api.analizar(marcaId, this.eventoId());
      this.aviso.set(
        r.encoladas === 0 ? 'No hay casos nuevos para analizar.' : `Analizando ${r.encoladas} ${r.encoladas === 1 ? 'caso' : 'casos'}…`,
      );
      this.casos.reload();
    } catch (e) {
      this.error.set(mensajeDeSeguimiento(e));
    } finally {
      this.ocupado.set(false);
    }
  }
}
