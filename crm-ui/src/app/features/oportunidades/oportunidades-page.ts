import { Component, computed, effect, inject, resource, signal } from '@angular/core';
import { DatePipe, Location } from '@angular/common';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { CampanasApi, Campana } from '../../core/campanas/campanas-api';
import {
  ContactosApi,
  ETAPAS,
  Etapa,
  EtapaManual,
  TableroOportunidades,
  Tarjeta,
  TemperaturaContacto,
  accionManual,
} from '../../core/contactos/contactos';
import { EventoAdminResumen, GestionEventos, errorLegible } from '../../core/eventos/gestion-eventos';
import { etiquetaTemperatura } from '../../core/interesados/interesados';
import { SettingsStore } from '../../core/settings/settings-store';

/**
 * `/oportunidades`: el pipeline de un evento, como las «Opportunities» de GoHighLevel.
 *
 * Nuevo (escribió) → Interesado (tibio o caliente) → Inscrito → Confirmado → Asistió, y Perdido
 * (baja, canceló, no vino). **Nadie tiene que mover tarjetas**: cada una cae sola en su columna por
 * lo que la persona hizo. Lo único que se toca a mano es darla por perdida (y deshacerlo), porque
 * pasar a alguien a «Confirmado» sin que confirmara sería mentirle al tablero.
 *
 * `?evento=<id>` abre ese evento; sin él, el elegido arriba en la consola o el primero.
 */
@Component({
  selector: 'app-oportunidades-page',
  imports: [DatePipe, RouterLink],
  template: `
    <header class="page-head">
      <h1>Oportunidades</h1>
      <select aria-label="Evento" [value]="eventoId() ?? ''" (change)="elegir($any($event.target).value)">
        @if (!eventoId()) { <option value="">Elige un evento</option> }
        @for (e of eventos.value() ?? []; track e.id) {
          <option [value]="e.id">{{ e.nombre }}</option>
        }
      </select>
      <select aria-label="Campaña" [value]="campanaId() ?? ''" (change)="campanaId.set($any($event.target).value || null)">
        <option value="">Todas las campañas</option>
        @for (c of campanas.value() ?? []; track c.id) { <option [value]="c.id">{{ c.nombre }}</option> }
      </select>
      <select aria-label="Etapa" [value]="etapaFiltro() ?? ''" (change)="etapaFiltro.set($any($event.target).value || null)">
        <option value="">Todas las etapas</option>
        @for (e of etapas; track e.valor) { <option [value]="e.valor">{{ e.etiqueta }}</option> }
      </select>
      @if (tablero.value(); as t) { <span class="muted num total">{{ t.total }} personas</span> }
      <p class="muted intro">Se llena solo con lo que cada persona hace. A mano se marca «Cita», «Cliente» o «Perdido».</p>
    </header>

    @if (!eventoId()) {
      <p class="card vacio">{{ eventos.isLoading() ? 'Cargando eventos…' : 'Crea un evento para ver su pipeline.' }}</p>
    } @else if (tablero.error()) {
      <p class="card vacio error">No se pudo cargar el pipeline. Revisa la conexión y vuelve a intentarlo.</p>
    } @else if (tablero.value(); as t) {
      <div class="tablero" role="list">
        @for (col of t.columnas; track col.etapa) {
          <section class="columna" role="listitem" [attr.data-etapa]="col.etapa">
            <header>
              <span class="pildora" [attr.data-etapa]="col.etapa">{{ col.etiqueta }}</span>
              <span class="num muted">{{ col.total }}</span>
            </header>
            <ul>
              @for (c of col.tarjetas; track c.contactoId) {
                <li class="tarjeta">
                  <a class="nombre" [routerLink]="['/contactos', c.contactoId]">{{ c.nombre ?? c.telefono }}</a>
                  @if (c.nombre) { <span class="muted num peque">{{ c.telefono }}</span> }
                  <span class="datos">
                    @if (c.temperatura) {
                      <span class="pildora" [attr.data-temperatura]="c.temperatura">{{ temperatura(c.temperatura) }}</span>
                    }
                    @for (e of c.etiquetas.slice(0, 2); track e) { <span class="pildora">#{{ e }}</span> }
                  </span>
                  @if (c.motivoTexto) { <span class="motivo peque">{{ c.motivoTexto }}</span> }
                  <span class="pie">
                    <span class="muted peque">{{ c.desde | date: 'short' }}</span>
                    @if (c.conversacionId) {
                      <a class="peque" routerLink="/conversaciones" [queryParams]="{ id: c.conversacionId }">Chat</a>
                    }
                    @if (c.motivo === null) {
                      <select class="mini etapa-mano" aria-label="Etapa a mano" [disabled]="ocupado()"
                              [value]="etapaManual(c, col.etapa)" (change)="marcarEtapa(c, $any($event.target).value)">
                        <option value="">Calculada</option>
                        <option value="CITA">Cita</option>
                        <option value="CLIENTE">Cliente</option>
                      </select>
                    }
                    @switch (accion(c)) {
                      @case ('perder') {
                        <button type="button" class="mini" (click)="perdiendo.set(c.contactoId)">Perdido</button>
                      }
                      @case ('volver') {
                        <button type="button" class="mini" [disabled]="ocupado()" (click)="volver(c)">Volver</button>
                      }
                    }
                  </span>
                  @if (perdiendo() === c.contactoId) {
                    <form class="perder" (submit)="$event.preventDefault(); perder(c)">
                      <input type="text" maxlength="200" placeholder="¿Por qué? (opcional)" aria-label="Motivo"
                             [value]="motivo()" (input)="motivo.set($any($event.target).value)" />
                      <button type="submit" class="primary mini" [disabled]="ocupado()">Marcar</button>
                      <button type="button" class="mini" (click)="perdiendo.set(null)">Cancelar</button>
                    </form>
                  }
                </li>
              } @empty {
                <li class="vacia muted peque">Nadie aquí.</li>
              }
            </ul>
          </section>
        }
      </div>
    } @else {
      <p class="card vacio">Cargando…</p>
    }

    @if (aviso(); as a) { <p class="card vacio error">{{ a }}</p> }
  `,
  styles: `
    :host { display: block; }
    .intro { margin: 0; flex-basis: 100%; }
    .total { font-size: var(--fs-sm); }
    .page-head select { max-width: 20rem; }
    .peque { font-size: var(--fs-xs); }

    /* Seis columnas que se desplazan de lado: en el celular se ve una y media, y se entiende
       que hay más. */
    .tablero {
      display: grid;
      grid-auto-flow: column;
      grid-auto-columns: minmax(15rem, 1fr);
      gap: var(--e-3);
      overflow-x: auto;
      padding-bottom: var(--e-3);
      scroll-snap-type: x proximity;
    }
    .columna {
      scroll-snap-align: start;
      background: var(--superficie-2);
      border: 1px solid var(--borde);
      border-radius: var(--r-md);
      padding: var(--e-2);
      min-width: 0;
    }
    .columna header { display: flex; justify-content: space-between; align-items: center; padding: var(--e-1) var(--e-1) var(--e-2); }
    .columna ul { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-2); max-height: 70dvh; overflow-y: auto; }

    .tarjeta {
      display: grid;
      gap: var(--e-1);
      padding: var(--e-2) var(--e-3);
      background: var(--superficie);
      border: 1px solid var(--borde);
      border-radius: var(--r-sm);
    }
    .nombre { font-weight: 650; color: var(--texto); text-decoration: none; overflow-wrap: anywhere; }
    .nombre:hover { text-decoration: underline; }
    .datos { display: flex; flex-wrap: wrap; gap: var(--e-1); }
    .motivo { color: var(--mal-texto); }
    .pie { display: flex; gap: var(--e-2); align-items: center; flex-wrap: wrap; }
    .pie button { margin-left: auto; }
    .etapa-mano { width: auto; }
    .mini { padding: 0.15rem 0.5rem; font-size: var(--fs-xs); }
    .perder { display: flex; flex-wrap: wrap; gap: var(--e-1); }
    .perder input { flex: 1 1 100%; font-size: var(--fs-sm); }
    .vacia { padding: var(--e-2); text-align: center; }

    @media (max-width: 640px) {
      .tablero { grid-auto-columns: 80%; }
    }
  `,
})
export class OportunidadesPage {
  private readonly api = inject(ContactosApi);
  private readonly campanasApi = inject(CampanasApi);
  private readonly gestion = inject(GestionEventos);
  private readonly settings = inject(SettingsStore);
  private readonly location = inject(Location, { optional: true });

  private readonly pedido =
    inject(ActivatedRoute, { optional: true })?.snapshot.queryParamMap.get('evento') ?? null;

  protected readonly eventos = resource<EventoAdminResumen[], unknown>({ loader: () => this.gestion.listar() });
  private readonly elegido = signal<string | null>(this.pedido ?? this.settings.eventoId());

  /** El evento a mirar: el pedido si existe; si no, el primero de la lista. */
  protected readonly eventoId = computed(() => {
    const lista = this.eventos.value();
    const e = this.elegido();
    if (!lista) return e;
    return lista.some((x) => x.id === e) ? e : (lista[0]?.id ?? null);
  });

  protected readonly etapas = ETAPAS;
  protected readonly campanaId = signal<string | null>(null);
  protected readonly etapaFiltro = signal<Etapa | null>(null);
  /** Las campañas del evento elegido, para filtrar. */
  protected readonly campanas = resource<Campana[], string | undefined>({
    params: () => this.eventoId() ?? undefined,
    loader: ({ params }) => this.campanasApi.listar(params).catch(() => []),
  });

  protected readonly tablero = resource<TableroOportunidades, { eventoId: string; etapa: Etapa | null; campanaId: string | null } | undefined>({
    params: () => {
      const eventoId = this.eventoId();
      return eventoId ? { eventoId, etapa: this.etapaFiltro(), campanaId: this.campanaId() } : undefined;
    },
    loader: ({ params }) => this.api.tablero(params.eventoId, { etapa: params.etapa, campanaId: params.campanaId }),
  });

  protected readonly perdiendo = signal<string | null>(null);
  protected readonly motivo = signal('');
  protected readonly ocupado = signal(false);
  protected readonly aviso = signal<string | null>(null);

  constructor() {
    effect(() => {
      const id = this.eventoId();
      if (id) this.location?.replaceState('/oportunidades', `evento=${id}`);
    });
  }

  protected elegir(id: string): void {
    this.elegido.set(id || null);
    this.campanaId.set(null);
    this.perdiendo.set(null);
  }

  protected accion(t: Tarjeta): 'perder' | 'volver' | null {
    return accionManual(t);
  }

  protected temperatura(t: TemperaturaContacto): string {
    return etiquetaTemperatura(t);
  }

  protected async perder(t: Tarjeta): Promise<void> {
    const evento = this.eventoId();
    if (!evento) return;
    await this.hacer(async () => {
      await this.api.marcarPerdida(t.contactoId, evento, this.motivo().trim() || null, this.settings.staffUsuario() || null);
      this.perdiendo.set(null);
      this.motivo.set('');
    });
  }

  /** La marca a mano se reconoce por `manual` en la columna Cita o Cliente; si no, la etapa es la calculada (`''`). */
  protected etapaManual(t: Tarjeta, columna: Etapa): '' | EtapaManual {
    return t.manual && (columna === 'CITA' || columna === 'CLIENTE') ? columna : '';
  }

  /** `''` («Calculada») hace `DELETE .../etapa`; Cita o Cliente hacen `PUT .../etapa`. */
  protected async marcarEtapa(t: Tarjeta, valor: string): Promise<void> {
    const evento = this.eventoId();
    if (!evento) return;
    if (valor === 'CITA' || valor === 'CLIENTE') {
      await this.hacer(() => this.api.marcarEtapa(t.contactoId, evento, valor as EtapaManual));
    } else {
      await this.hacer(() => this.api.volverEtapa(t.contactoId, evento));
    }
  }

  protected async volver(t: Tarjeta): Promise<void> {
    const evento = this.eventoId();
    if (!evento) return;
    await this.hacer(() => this.api.volver(t.contactoId, evento));
  }

  private async hacer(accion: () => Promise<void>): Promise<void> {
    this.ocupado.set(true);
    this.aviso.set(null);
    try {
      await accion();
      this.tablero.reload();
    } catch (e) {
      this.aviso.set(errorLegible(e, 'No se pudo guardar el cambio.'));
    } finally {
      this.ocupado.set(false);
    }
  }
}
