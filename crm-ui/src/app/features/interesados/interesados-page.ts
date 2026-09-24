import { Component, computed, inject, resource, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { EventoAdminResumen, GestionEventos } from '../../core/eventos/gestion-eventos';
import {
  FiltroInteresados,
  Interesado,
  InteresadosApi,
  PaginaInteresados,
  TEMPERATURAS,
  Temperatura,
  etiquetaOrigen,
  etiquetaTemperatura,
  totalConteos,
} from '../../core/interesados/interesados';
import { SettingsStore } from '../../core/settings/settings-store';

/**
 * `/interesados`: quién escribió o preguntó y todavía no se inscribió.
 *
 * Arriba, cuántos hay de cada temperatura (se tocan para filtrar); abajo, del contacto más
 * reciente al más antiguo. Desde cada fila se abre su conversación: ahí se ve si la ventana de
 * 24 h sigue abierta, que es lo que decide si todavía se le puede escribir.
 */
@Component({
  selector: 'app-interesados-page',
  imports: [DatePipe, RouterLink],
  template: `
    <header class="page-head">
      <h1>Interesados</h1>
      <p class="muted intro">Gente que escribió o preguntó por un evento y todavía no se inscribió.</p>
    </header>

    <section class="filtros">
      <label>
        <select aria-label="Evento" [value]="eventoId() ?? ''" (change)="elegirEvento($any($event.target).value)">
          <option value="">Todos los eventos</option>
          @for (e of eventos.value() ?? []; track e.id) {
            <option [value]="e.id">{{ e.nombre }}</option>
          }
        </select>
      </label>

      <div class="chips" role="group" aria-label="Temperatura">
        <button type="button" class="chip" [class.activo]="temperatura() === null" (click)="elegirTemperatura(null)">
          Todos <span class="num">{{ total() }}</span>
        </button>
        @for (t of temperaturas; track t.valor) {
          <button type="button" class="chip" [attr.data-temperatura]="t.valor"
                  [class.activo]="temperatura() === t.valor" (click)="elegirTemperatura(t.valor)">
            {{ t.etiqueta }} <span class="num">{{ conteo(t.valor) }}</span>
          </button>
        }
      </div>
    </section>

    @if (lista.error()) {
      <p class="card vacio error">No se pudo cargar la lista. Revisa la conexión y vuelve a intentarlo.</p>
    } @else if (lista.isLoading() && !lista.value()) {
      <p class="card vacio">Cargando…</p>
    } @else {
      <ul class="lista">
        @for (i of lista.value()?.items ?? []; track i.id) {
          <li class="card fila">
            <span class="temp" [attr.data-temperatura]="i.temperatura">{{ etiqueta(i.temperatura) }}</span>
            <a class="quien" [routerLink]="['/contactos', i.id]">
              <b>{{ i.nombre ?? i.telefono }}</b>
              @if (i.nombre) { <span class="muted num">{{ i.telefono }}</span> }
            </a>
            <span class="que muted">
              {{ i.evento ?? 'Sin evento' }} · {{ origen(i.origen) }}
            </span>
            <span class="cuando muted">{{ i.ultimoContacto | date: 'short' }}</span>
            @if (i.conversacionId) {
              <a class="abrir" routerLink="/conversaciones" [queryParams]="{ id: i.conversacionId }">
                Abrir conversación
              </a>
            } @else {
              <span class="abrir muted">Sin conversación</span>
            }
          </li>
        } @empty {
          <li class="card vacio">{{ vacio() }}</li>
        }
      </ul>
    }
  `,
  styles: `
    :host { display: block; }
    .intro { margin: 0; }

    .filtros {
      display: flex;
      flex-wrap: wrap;
      gap: var(--e-3);
      align-items: center;
      margin-bottom: var(--e-4);
    }
    .filtros select { max-width: 18rem; }

    .chips { display: flex; flex-wrap: wrap; gap: var(--e-2); }
    .chip {
      display: inline-flex;
      gap: 0.4rem;
      align-items: center;
      padding: 0.3rem 0.75rem;
      border-radius: 999px;
      border: 1px solid var(--borde);
      background: transparent;
      color: inherit;
      font: inherit;
      font-size: 0.875rem;
      cursor: pointer;
    }
    .chip.activo { background: var(--tinta); border-color: var(--tinta); color: var(--sobre-tinta); }
    .chip .num { font-weight: 650; }

    .lista { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-2); }
    .fila {
      display: grid;
      grid-template-columns: auto 1fr auto auto;
      grid-template-areas: 'temp quien cuando abrir' 'temp que cuando abrir';
      gap: 0.15rem var(--e-3);
      align-items: center;
      padding: var(--e-3) var(--e-4);
    }
    .temp { grid-area: temp; }
    .quien { grid-area: quien; display: flex; gap: var(--e-2); align-items: baseline; flex-wrap: wrap;
             color: inherit; text-decoration: none; }
    .quien:hover b { text-decoration: underline; }
    .que { grid-area: que; font-size: 0.875rem; }
    .cuando { grid-area: cuando; font-size: 0.8125rem; }
    .abrir { grid-area: abrir; font-size: 0.875rem; white-space: nowrap; }

    .temp {
      padding: 0.15rem 0.55rem;
      border-radius: 999px;
      font-size: 0.75rem;
      font-weight: 700;
      background: var(--info-fondo);
      color: var(--info-texto);
    }
    .temp[data-temperatura='TIBIO'] { background: var(--aviso-fondo); color: var(--aviso-texto); }
    .temp[data-temperatura='CALIENTE'] { background: var(--mal-fondo); color: var(--mal-texto); }

    @media (max-width: 640px) {
      .fila {
        grid-template-columns: auto 1fr;
        grid-template-areas: 'temp quien' 'temp que' 'temp cuando' 'temp abrir';
      }
    }
  `,
})
export class InteresadosPage {
  private readonly api = inject(InteresadosApi);
  private readonly gestion = inject(GestionEventos);

  protected readonly temperaturas = TEMPERATURAS;

  /** Arranca con el evento elegido arriba en la consola, pero aquí se cambia sin tocar aquel. */
  protected readonly eventoId = signal<string | null>(inject(SettingsStore).eventoId());
  protected readonly temperatura = signal<Temperatura | null>(null);

  protected readonly eventos = resource<EventoAdminResumen[], unknown>({
    loader: () => this.gestion.listar(),
  });

  protected readonly lista = resource<PaginaInteresados, FiltroInteresados>({
    params: () => ({ eventoId: this.eventoId(), temperatura: this.temperatura() }),
    loader: ({ params }) => this.api.listar(params),
  });

  protected readonly total = computed(() => totalConteos(this.lista.value()?.conteos ?? {}));

  protected readonly vacio = computed(() =>
    this.temperatura() ? 'Nadie con esa temperatura por ahora.' : 'Nadie pendiente por ahora.',
  );

  protected elegirEvento(id: string): void {
    this.eventoId.set(id || null);
  }

  protected elegirTemperatura(t: Temperatura | null): void {
    this.temperatura.set(t);
  }

  protected conteo(t: Temperatura): number {
    return this.lista.value()?.conteos[t] ?? 0;
  }

  protected etiqueta(t: Interesado['temperatura']): string {
    return etiquetaTemperatura(t);
  }

  protected origen(o: string): string {
    return etiquetaOrigen(o);
  }
}
