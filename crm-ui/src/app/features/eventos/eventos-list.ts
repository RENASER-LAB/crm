import { Component, inject, resource } from '@angular/core';
import { RouterLink } from '@angular/router';
import { EventoAdminResumen, GestionEventos } from '../../core/eventos/gestion-eventos';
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
                <span class="badge" [attr.data-publicado]="e.publicado">
                  {{ e.publicado ? 'Publicado' : 'Borrador' }}
                </span>
              </span>
              <span class="muted">{{ fechas(e) }}{{ e.sede ? ' · ' + e.sede : '' }}</span>
              <span class="cifras num">
                <span><b>{{ e.registrados }}</b> registrados</span>
                <span><b>{{ e.confirmados }}</b> confirmados</span>
              </span>
            </a>
            <div class="accesos">
              <a class="tablero" [routerLink]="['/eventos', e.id, 'campanas']">Campañas →</a>
              <a class="tablero" [routerLink]="['/eventos', e.id, 'tablero']">Ver tablero →</a>
            </div>
          </li>
        } @empty {
          <li class="card vacio">
            Todavía no hay eventos.
            <a routerLink="/eventos/nuevo">Crea el primero</a>.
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

  protected readonly eventos = resource<EventoAdminResumen[], unknown>({
    loader: () => this.gestion.listar(),
  });

  /** «sáb, 26 sep» o «mié, 16 sep – sáb, 19 sep». */
  protected fechas(e: EventoAdminResumen): string {
    if (!e.primerDia) return 'Sin fechas';
    if (!e.ultimoDia || e.ultimoDia === e.primerDia) return formatoDia(e.primerDia);
    return `${formatoDia(e.primerDia)} – ${formatoDia(e.ultimoDia)}`;
  }
}
