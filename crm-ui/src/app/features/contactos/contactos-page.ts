import { Component, computed, effect, inject, resource, signal } from '@angular/core';
import { DatePipe, Location } from '@angular/common';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { Campana, CampanasApi } from '../../core/campanas/campanas-api';
import {
  ContactosApi,
  ETAPAS,
  Etapa,
  EtiquetaUso,
  FiltroContactos,
  PaginaContactos,
  TemperaturaContacto,
  etiquetaEtapa,
  filtroContactosDesdeQuery,
  limpiarEtiqueta,
  queryContactos,
} from '../../core/contactos/contactos';
import { EventoAdminResumen, GestionEventos } from '../../core/eventos/gestion-eventos';
import { TEMPERATURAS, etiquetaTemperatura } from '../../core/interesados/interesados';

const POR_PAGINA = 50;

/**
 * `/contactos`: todas las personas, una vez cada una, con sus eventos juntos.
 *
 * Asistentes e Interesados siguen como estaban (son listas por evento y por tarea); esta es la
 * agenda: quién es quién, en qué etapa está y qué etiquetas le puso el equipo. Cada fila abre su
 * ficha. Los filtros quedan en la URL, como en Conversaciones.
 */
@Component({
  selector: 'app-contactos-page',
  imports: [DatePipe, RouterLink],
  template: `
    <header class="page-head">
      <h1>Contactos</h1>
      @if (lista.value(); as p) { <span class="conteo num">{{ p.total }}</span> }
      <p class="muted intro">Cada persona una sola vez, con todos sus eventos, etiquetas y notas.</p>
    </header>

    <section class="filtros">
      <input type="search" placeholder="Nombre o teléfono" aria-label="Buscar contacto"
             [value]="filtro().q" (input)="poner('q', $any($event.target).value)" />
      <select aria-label="Evento" [value]="filtro().eventoId ?? ''" (change)="poner('eventoId', $any($event.target).value)">
        <option value="">Todos los eventos</option>
        @for (e of eventos.value() ?? []; track e.id) {
          <option [value]="e.id">{{ e.nombre }}</option>
        }
      </select>
      @if (filtro().eventoId) {
        <select aria-label="Campaña" [value]="filtro().campanaId ?? ''" (change)="poner('campanaId', $any($event.target).value)">
          <option value="">Todas las campañas</option>
          @for (c of campanas.value() ?? []; track c.id) { <option [value]="c.id">{{ c.nombre }}</option> }
        </select>
      }
      <select aria-label="Temperatura" [value]="filtro().temperatura ?? ''"
              (change)="poner('temperatura', $any($event.target).value)">
        <option value="">Cualquier temperatura</option>
        @for (t of temperaturas; track t.valor) {
          <option [value]="t.valor">{{ t.etiqueta }}</option>
        }
      </select>
      <input type="text" list="etiquetas-contactos" aria-label="Etiqueta" placeholder="Etiqueta"
             [value]="filtro().etiqueta ?? ''" (change)="poner('etiqueta', $any($event.target).value)" />
      <datalist id="etiquetas-contactos">
        @for (e of etiquetas.value() ?? []; track e.etiqueta) {
          <option [value]="e.etiqueta">{{ e.personas }}</option>
        }
      </datalist>
    </section>

    <div class="chips" role="group" aria-label="Etapa">
      <button type="button" class="chip" [class.activo]="filtro().etapa === null" (click)="poner('etapa', '')">
        Todas <span class="num">{{ conteo('todas') }}</span>
      </button>
      @for (e of etapas; track e.valor) {
        <button type="button" class="chip" [class.activo]="filtro().etapa === e.valor" (click)="poner('etapa', e.valor)">
          {{ e.etiqueta }} <span class="num">{{ conteo(e.valor) }}</span>
        </button>
      }
    </div>

    @if (lista.error()) {
      <p class="card vacio error">No se pudo cargar la lista. Revisa la conexión y vuelve a intentarlo.</p>
    } @else if (lista.isLoading() && !lista.value()) {
      <p class="card vacio">Cargando…</p>
    } @else {
      <ul class="lista">
        @for (c of lista.value()?.items ?? []; track c.id) {
          <li class="card fila">
            <a class="quien" [routerLink]="['/contactos', c.id]">
              <b>{{ c.nombre ?? c.telefono }}</b>
              @if (c.nombre) { <span class="muted num">{{ c.telefono }}</span> }
            </a>
            <span class="datos">
              <span class="pildora" [attr.data-etapa]="c.etapa">{{ etapa(c.etapa) }}</span>
              @if (c.temperatura) {
                <span class="pildora" [attr.data-temperatura]="c.temperatura">{{ temperatura(c.temperatura) }}</span>
              }
              @if (c.baja) { <span class="pildora" data-etapa="PERDIDO">Baja</span> }
              @for (t of c.etiquetas; track t) { <span class="pildora">#{{ t }}</span> }
            </span>
            <span class="eventos muted">
              @for (e of c.eventos; track e.eventoId; let ultimo = $last) {
                {{ e.evento ?? 'Evento' }} ({{ etapa(e.etapa) }}){{ ultimo ? '' : ' · ' }}
              } @empty { Sin evento }
            </span>
            <span class="cuando muted">{{ c.ultimaActividad | date: 'short' }}</span>
          </li>
        } @empty {
          <li class="card vacio">{{ vacio() }}</li>
        }
      </ul>

      @if (paginas() > 1) {
        <footer class="pager">
          <button (click)="pagina(-1)" [disabled]="filtro().page === 0">Anterior</button>
          <span class="muted num">Página {{ filtro().page + 1 }} de {{ paginas() }}</span>
          <button (click)="pagina(1)" [disabled]="filtro().page + 1 >= paginas()">Siguiente</button>
        </footer>
      }
    }
  `,
  styles: `
    :host { display: block; }
    .intro { margin: 0; flex-basis: 100%; }
    .conteo {
      padding: 0.1rem 0.6rem;
      border-radius: var(--r-full);
      background: var(--c-100);
      font-size: var(--fs-sm);
      font-weight: 650;
    }

    .filtros { display: flex; flex-wrap: wrap; gap: var(--e-2); margin-bottom: var(--e-3); }
    .filtros input[type='search'] { flex: 1 1 14rem; }
    .filtros select, .filtros input[type='text'] { flex: 0 1 12rem; min-width: 0; }

    .chips { display: flex; gap: var(--e-2); overflow-x: auto; padding-bottom: var(--e-1); margin-bottom: var(--e-4); }
    .chips .chip { flex: none; }

    .lista { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-2); }
    .fila {
      display: grid;
      grid-template-columns: minmax(10rem, 1.2fr) 1.3fr auto;
      grid-template-areas: 'quien datos cuando' 'eventos eventos eventos';
      gap: var(--e-1) var(--e-3);
      align-items: center;
      padding: var(--e-3) var(--e-4);
    }
    .quien {
      grid-area: quien;
      display: flex;
      gap: var(--e-2);
      align-items: baseline;
      flex-wrap: wrap;
      color: inherit;
      text-decoration: none;
      &:hover b { text-decoration: underline; }
    }
    .datos { grid-area: datos; display: flex; flex-wrap: wrap; gap: var(--e-1); }
    .eventos { grid-area: eventos; font-size: var(--fs-sm); }
    .cuando { grid-area: cuando; font-size: var(--fs-sm); white-space: nowrap; }

    .pager { display: flex; gap: var(--e-3); align-items: center; justify-content: center; margin-top: var(--e-4); }

    @media (max-width: 640px) {
      .fila {
        grid-template-columns: 1fr auto;
        grid-template-areas: 'quien cuando' 'datos datos' 'eventos eventos';
      }
    }
  `,
})
export class ContactosPage {
  private readonly api = inject(ContactosApi);
  private readonly campanasApi = inject(CampanasApi);
  private readonly gestion = inject(GestionEventos);
  private readonly location = inject(Location, { optional: true });

  protected readonly etapas = ETAPAS;
  protected readonly temperaturas = TEMPERATURAS;

  protected readonly filtro = signal<FiltroContactos>(
    filtroContactosDesdeQuery(inject(ActivatedRoute, { optional: true })?.snapshot.queryParamMap ?? { get: () => null }),
  );

  protected readonly eventos = resource<EventoAdminResumen[], unknown>({ loader: () => this.gestion.listar() });
  /** Las campañas del evento elegido (el filtro por campaña solo aparece con un evento). */
  protected readonly campanas = resource<Campana[], string | undefined>({
    params: () => this.filtro().eventoId ?? undefined,
    loader: ({ params }) => this.campanasApi.listar(params).catch(() => []),
  });
  protected readonly etiquetas = resource<EtiquetaUso[], unknown>({ loader: () => this.api.etiquetasEnUso() });

  protected readonly lista = resource<PaginaContactos, FiltroContactos>({
    params: () => this.filtro(),
    loader: ({ params }) => this.api.listar(params),
  });

  protected readonly paginas = computed(() => Math.ceil((this.lista.value()?.total ?? 0) / POR_PAGINA));

  protected readonly vacio = computed(() => {
    const f = this.filtro();
    return f.q || f.eventoId || f.campanaId || f.etapa || f.etiqueta || f.temperatura
      ? 'Nadie coincide con estos filtros.'
      : 'Todavía no hay contactos. Aparecen solos cuando alguien escribe o se inscribe.';
  });

  constructor() {
    effect(() => {
      const query = new URLSearchParams(queryContactos(this.filtro())).toString();
      this.location?.replaceState('/contactos', query);
    });
  }

  protected poner(clave: 'q' | 'eventoId' | 'campanaId' | 'etapa' | 'etiqueta' | 'temperatura', valor: string): void {
    const limpio = clave === 'etiqueta' ? limpiarEtiqueta(valor) : clave === 'q' ? valor : valor.trim();
    this.filtro.update((f) => ({
      ...f,
      [clave]: clave === 'q' ? limpio : limpio || null,
      // La campaña es de un evento: al cambiar de evento se suelta.
      ...(clave === 'eventoId' ? { campanaId: null } : {}),
      page: 0,
    }));
  }

  protected pagina(delta: number): void {
    this.filtro.update((f) => ({ ...f, page: Math.max(0, f.page + delta) }));
  }

  protected conteo(clave: string): number {
    return this.lista.value()?.conteos?.[clave] ?? 0;
  }

  protected etapa(e: Etapa | null): string {
    return etiquetaEtapa(e);
  }

  protected temperatura(t: TemperaturaContacto): string {
    return etiquetaTemperatura(t);
  }
}
