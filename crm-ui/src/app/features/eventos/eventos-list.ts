import { Component, inject, resource, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { EventoAdminResumen, GestionEventos, errorLegible } from '../../core/eventos/gestion-eventos';
import { formatoDia } from '../../shared/fechas';

/**
 * `/eventos`: todos los eventos, publicados o no. Es la puerta de entrada para crear uno nuevo
 * y para llegar a su editor y su tablero.
 */
@Component({
  selector: 'app-eventos-list',
  imports: [RouterLink],
  template: `
    <header class="page-head">
      <h1>Eventos</h1>
      <div class="acciones">
        <a class="boton primary" routerLink="/eventos/nuevo">Nuevo evento</a>
      </div>
    </header>

    <div class="filtro" role="group" aria-label="Qué eventos mostrar">
      <button type="button" id="filtro-activos" [attr.aria-pressed]="!archivados()" (click)="archivados.set(false)">Activos</button>
      <button type="button" id="filtro-archivados" [attr.aria-pressed]="archivados()" (click)="archivados.set(true)">Archivados</button>
    </div>
    @if (aviso(); as a) { <p class="error" role="alert">{{ a }}</p> }

    @if (eventos.error()) {
      <p class="card vacio error">
        No se pudo cargar la lista de eventos.<br />
        <span class="muted">Revisa la conexión y vuelve a intentarlo.</span>
      </p>
    } @else if (eventos.isLoading() && !eventos.value()) {
      <p class="card vacio">Cargando eventos…</p>
    } @else {
      <ul class="rejilla">
        @for (e of eventos.value() ?? []; track e.id) {
          <li class="card evento">
            <a class="cuerpo" [routerLink]="['/eventos', e.id]">
              <span class="fila">
                <span class="nombre">{{ e.nombre }}</span>
                <span class="badge" [attr.data-publicado]="e.publicado && !e.archivado">
                  {{ e.archivado ? 'Archivado' : e.publicado ? 'Publicado' : 'Borrador' }}
                </span>
              </span>
              @if (e.marcaNombre) { <span class="muted marca-evento">{{ e.marcaNombre }}</span> }
              <span class="muted">{{ fechas(e) }}{{ e.sede ? ' · ' + e.sede : '' }}</span>
              <span class="cifras num">
                <span><b>{{ e.registrados }}</b> registrados</span>
                <span><b>{{ e.confirmados }}</b> confirmados</span>
              </span>
            </a>
            <div class="accesos">
              @if (e.archivado) {
                <button type="button" class="tablero restaurar" (click)="restaurar(e)" [disabled]="restaurando() === e.id"
                        [attr.aria-label]="'Restaurar ' + e.nombre">Restaurar</button>
              }
              <a class="tablero" [routerLink]="['/eventos', e.id, 'campanas']">Campañas →</a>
              <a class="tablero" [routerLink]="['/eventos', e.id, 'tablero']">Ver tablero →</a>
            </div>
          </li>
        } @empty {
          <li class="card vacio">
            @if (archivados()) {
              No hay eventos archivados.
            } @else {
              Todavía no hay eventos.
              <a routerLink="/eventos/nuevo">Crea el primero</a>.
            }
          </li>
        }
      </ul>
    }
  `,
  styles: `
    :host { display: block; }

    .boton {
      display: inline-flex;
      align-items: center;
      padding: 0.45rem 0.9rem;
      border-radius: var(--r-sm);
      border: 1px solid var(--tinta);
      font-weight: 550;
      text-decoration: none;
    }
    .boton.primary { background: var(--tinta); color: var(--sobre-tinta); }
    .boton.primary:hover { background: var(--tinta-suave); }

    .filtro { display: inline-flex; gap: var(--e-1); margin: 0 0 var(--e-3); padding: 0.2rem; border: 1px solid var(--borde);
              border-radius: var(--r-full); }
    .filtro button { border: 0; background: transparent; border-radius: var(--r-full); padding: 0.3rem 0.9rem; min-height: 2.25rem;
                     color: var(--texto-sec); font-weight: 550; }
    .filtro button[aria-pressed='true'] { background: var(--tinta); color: var(--sobre-tinta); }
    .error { color: var(--peligro); }
    button.tablero { border: 0; border-radius: 0; background: transparent; text-align: left; cursor: pointer; font: inherit;
                     font-size: 0.875rem; font-weight: 600; color: var(--acento-texto); }

    .rejilla {
      list-style: none;
      margin: 0;
      padding: 0;
      display: grid;
      gap: var(--e-3);
      grid-template-columns: repeat(auto-fill, minmax(min(100%, 18rem), 1fr));
    }

    .evento { display: flex; flex-direction: column; }
    .cuerpo {
      display: flex;
      flex-direction: column;
      gap: var(--e-2);
      padding: var(--e-4);
      color: inherit;
      text-decoration: none;
      flex: 1;
    }
    .cuerpo:hover .nombre { text-decoration: underline; text-underline-offset: 3px; }
    .fila { display: flex; gap: var(--e-2); align-items: start; justify-content: space-between; }
    .nombre { font-weight: 600; letter-spacing: -0.01em; }
    .cifras { display: flex; gap: var(--e-4); font-size: 0.875rem; color: var(--texto-sec); }
    .cifras b { color: var(--texto); }

    .badge[data-publicado='true'] { background: var(--ok-fondo); color: var(--ok-texto); }

    .tablero {
      padding: var(--e-2) var(--e-4);
      border-top: 1px solid var(--borde);
      font-size: 0.875rem;
      color: var(--texto-sec);
      text-decoration: none;
    }
    .tablero:hover { color: var(--texto); background: var(--superficie-2); }
    .accesos { display: flex; }
    .accesos .tablero { flex: 1; }
    .accesos .tablero + .tablero { border-left: 1px solid var(--borde); }
  `,
})
export class EventosList {
  private readonly gestion = inject(GestionEventos);

  /** Activos (por defecto) o archivados (spec 030). */
  protected readonly archivados = signal(false);
  protected readonly restaurando = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);

  protected readonly eventos = resource<EventoAdminResumen[], boolean>({
    params: () => this.archivados(),
    loader: ({ params }) => this.gestion.listar(params),
  });

  protected async restaurar(e: EventoAdminResumen): Promise<void> {
    this.restaurando.set(e.id);
    this.aviso.set(null);
    try {
      await this.gestion.restaurar(e.id);
      this.eventos.reload();
    } catch (error) {
      this.aviso.set(errorLegible(error, 'No se pudo restaurar el evento.'));
    } finally {
      this.restaurando.set(null);
    }
  }

  /** «sáb, 26 sep» o «mié, 16 sep – sáb, 19 sep». */
  protected fechas(e: EventoAdminResumen): string {
    if (!e.primerDia) return 'Sin fechas';
    if (!e.ultimoDia || e.ultimoDia === e.primerDia) return formatoDia(e.primerDia);
    return `${formatoDia(e.primerDia)} – ${formatoDia(e.ultimoDia)}`;
  }
}
