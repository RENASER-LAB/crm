import { Component, computed, inject, input, resource, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { EventoAdminResumen, GestionEventos } from '../../core/eventos/gestion-eventos';
import { AtribucionMarca, CuentaMeta, MarcasApi, etiquetaEstado, etiquetaTipo, mensajeDeError } from '../../core/marcas/marcas';
import { formatoDia } from '../../shared/fechas';
import { AgenteMarca } from './agente-marca';
import { AlertasMarca } from './alertas-marca';
import { CoachMarca } from './coach-marca';
import { CerebroMarca } from './cerebro-marca';
import { ExtrasMarca } from './extras-marca';
import { IdentidadMarca } from './identidad-marca';
import { LogoMarca } from './logo-marca';
import { TestimoniosMarca } from './testimonios-marca';

/**
 * `/marcas/:id`: una marca por dentro (specs/029, fase 2). Sus eventos (la lista de eventos filtrada por la marca, con el
 * botón para crear uno dentro de ella), sus cuentas de Meta y el reporte de atribución: cuántas personas se registraron en sus
 * eventos y desde qué cuenta anunciaron, incluidas las cuentas de otras marcas.
 */
@Component({
  selector: 'app-marca-detalle',
  imports: [RouterLink, LogoMarca, IdentidadMarca, CerebroMarca, AgenteMarca, CoachMarca, AlertasMarca, TestimoniosMarca, ExtrasMarca],
  template: `
    <p class="atras"><a routerLink="/marcas">← Marcas</a></p>

    @if (marca.error() && !marca.hasValue()) {
      <p class="card vacio error" role="alert">{{ mensaje(marca.error()) }}</p>
    } @else if (!marca.hasValue()) {
      <p class="card vacio" role="status">Cargando la marca…</p>
    } @else {
      @let m = marca.value();
      <header class="page-head cabecera">
        <app-logo-marca style="--tam: 3rem" [id]="m.id" [tieneLogo]="m.tieneLogo" [iniciales]="m.iniciales" [color]="m.color"
                        [version]="logoVersion()" />
        <div>
          <h1>{{ m.nombre }}</h1>
          @if (m.archivada) { <p class="muted">Archivada: no admite eventos nuevos.</p> }
        </div>
        <a class="boton" id="propuestas-de-la-marca" routerLink="/propuestas-ia" [queryParams]="{ marca: m.id }">
          Ver propuestas con IA
        </a>
        @if (!m.archivada) {
          <a class="boton primary" id="nuevo-evento-en-marca" [routerLink]="['/eventos/nuevo']" [queryParams]="{ marca: m.id }">
            Nuevo evento en esta marca
          </a>
        }
      </header>

      <app-identidad-marca [marca]="m" (cambiada)="alCambiar()" />

      <app-cerebro-marca [marca]="m" />

      <app-agente-marca [marca]="m" />

      <app-coach-marca [marca]="m" />

      <app-alertas-marca [marca]="m" />

      <app-testimonios-marca [marca]="m" />

      <app-extras-marca [marca]="m" />

      <section aria-labelledby="t-eventos">
        <div class="titulo-seccion">
          <h2 id="t-eventos">Eventos</h2>
          <div class="filtro" role="group" aria-label="Qué eventos mostrar">
            <button type="button" [attr.aria-pressed]="!archivados()" (click)="archivados.set(false)">Activos</button>
            <button type="button" [attr.aria-pressed]="archivados()" (click)="archivados.set(true)">Archivados</button>
          </div>
        </div>
        @if (eventos.error() && !eventos.hasValue()) {
          <p class="card vacio error" role="alert">No se pudo cargar la lista de eventos. Revisa la conexión y vuelve a intentarlo.</p>
        } @else if (!eventos.hasValue()) {
          <p class="card vacio" role="status">Cargando eventos…</p>
        } @else {
          <ul class="lista" aria-label="Eventos de la marca">
            @for (e of eventos.value(); track e.id) {
              <li class="card fila" [attr.data-evento]="e.nombre">
                <a class="nombre" [routerLink]="['/eventos', e.id]">{{ e.nombre }}</a>
                <span class="badge">{{ e.archivado ? 'Archivado' : e.publicado ? 'Publicado' : 'Borrador' }}</span>
                <span class="muted">{{ fechas(e) }}</span>
                <span class="muted num">{{ e.registrados }} registrados</span>
                <a class="enlace" [routerLink]="['/eventos', e.id, 'campanas']">Campañas →</a>
              </li>
            } @empty {
              <li class="card vacio">
                {{ archivados() ? 'No hay eventos archivados.' : 'Esta marca todavía no tiene eventos.' }}
              </li>
            }
          </ul>
        }
      </section>

      <section aria-labelledby="t-cuentas">
        <h2 id="t-cuentas">Cuentas de Meta</h2>
        @if (!cuentasDeLaMarca().length) {
          <p class="card vacio">
            Todavía no tiene cuentas asignadas. Asígnalas en <a routerLink="/cuentas-meta">Cuentas de Meta</a>.
          </p>
        } @else {
          <ul class="lista" aria-label="Cuentas de la marca">
            @for (c of cuentasDeLaMarca(); track c.tipo + c.id) {
              <li class="card fila">
                <strong>{{ c.usuario || c.nombre }}</strong>
                <span class="muted">{{ tipo(c.tipo) }} · {{ estado(c.estado) }}</span>
              </li>
            }
          </ul>
        }
      </section>

      <section aria-labelledby="t-atribucion">
        <h2 id="t-atribucion">Registros por cuenta que anunció</h2>
        <form class="rango" (submit)="$event.preventDefault(); aplicar()">
          <label>Desde <input type="date" name="desde" [value]="desde()" (input)="desde.set($any($event.target).value)" /></label>
          <label>Hasta <input type="date" name="hasta" [value]="hasta()" (input)="hasta.set($any($event.target).value)" /></label>
          <button type="submit">Ver</button>
        </form>
        @if (atribucion.error() && !atribucion.hasValue()) {
          <p class="card vacio error" role="alert">{{ mensaje(atribucion.error()) }}</p>
        } @else if (!atribucion.hasValue()) {
          <p class="card vacio" role="status">Calculando…</p>
        } @else {
          @let a = atribucion.value();
          <p class="total" id="total-registros"><b>{{ a.totalRegistros }}</b> registros en sus eventos
            @if (a.sinCuenta) { · {{ a.sinCuenta }} sin cuenta (enlace general o directo) }</p>
          @if (a.porCuenta.length) {
            <table class="tabla" aria-label="Registros por cuenta">
              <thead><tr><th>Cuenta</th><th>Marca de la cuenta</th><th class="num">Registros</th></tr></thead>
              <tbody>
                @for (c of a.porCuenta; track c.cuentaId) {
                  <tr [attr.data-cuenta]="c.usuario">
                    <td>{{ c.usuario }}</td>
                    <td>{{ c.marca || 'Sin asignar' }} @if (c.deOtraMarca) { <span class="badge">otra marca</span> }</td>
                    <td class="num">{{ c.registros }}</td>
                  </tr>
                }
              </tbody>
            </table>
            <table class="tabla" aria-label="Registros por marca que trajo a la gente">
              <thead><tr><th>Marca que trajo a la gente</th><th class="num">Registros</th></tr></thead>
              <tbody>
                @for (x of a.porMarca; track x.marcaId ?? 'sin') {
                  <tr [attr.data-marca-trajo]="x.marca">
                    <td>{{ x.marca }} @if (x.esLaOrganizadora) { <span class="muted">(la organizadora)</span> }</td>
                    <td class="num">{{ x.registros }}</td>
                  </tr>
                }
              </tbody>
            </table>
          } @else {
            <p class="card vacio">Todavía no hay registros que vengan de una cuenta.</p>
          }
        }
      </section>
    }
  `,
  styles: `
    :host { display: block; }
    section { margin-top: var(--e-5); }
    h2 { font-size: 1.05rem; margin: 0 0 var(--e-2); }
    .atras { margin: 0 0 var(--e-2); }
    .cabecera { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-3); }
    .cabecera h1 { margin: 0; overflow-wrap: anywhere; }
    .cabecera .boton { margin-left: auto; }
    .boton { display: inline-flex; align-items: center; padding: 0.45rem 0.9rem; border-radius: var(--r-sm); border: 1px solid var(--tinta);
             font-weight: 550; text-decoration: none; }
    .boton.primary { background: var(--tinta); color: var(--sobre-tinta); }
    .titulo-seccion { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: var(--e-2); }
    .filtro { display: inline-flex; gap: var(--e-1); padding: 0.2rem; border: 1px solid var(--borde); border-radius: var(--r-full); }
    .filtro button { border: 0; background: transparent; border-radius: var(--r-full); padding: 0.3rem 0.9rem; min-height: 2.25rem;
                     color: var(--texto-sec); font-weight: 550; }
    .filtro button[aria-pressed='true'] { background: var(--tinta); color: var(--sobre-tinta); }
    .lista { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-2); }
    .fila { display: flex; flex-wrap: wrap; gap: var(--e-3); align-items: center; padding: var(--e-3) var(--e-4); }
    .fila .nombre { font-weight: 600; flex: 1 1 12rem; overflow-wrap: anywhere; }
    .rango { display: flex; flex-wrap: wrap; gap: var(--e-3); align-items: flex-end; margin-bottom: var(--e-3); }
    .rango label { display: grid; gap: 0.2rem; }
    .total { margin: 0 0 var(--e-2); }
    .tabla { width: 100%; border-collapse: collapse; margin-bottom: var(--e-3); }
    .tabla th, .tabla td { text-align: left; padding: 0.4rem 0.5rem; border-bottom: 1px solid var(--borde); }
    .tabla .num { text-align: right; }
    .error { color: var(--peligro); }
  `,
})
export class MarcaDetalle {
  private readonly api = inject(MarcasApi);
  private readonly gestion = inject(GestionEventos);

  /** El `:id` de la ruta (la consola enlaza las rutas con `withComponentInputBinding`). */
  readonly id = input.required<string>();

  protected readonly archivados = signal(false);
  protected readonly desde = signal('');
  protected readonly hasta = signal('');
  private readonly rango = signal<{ desde: string; hasta: string }>({ desde: '', hasta: '' });

  protected readonly marca = resource({ params: () => this.id(), loader: ({ params }) => this.api.detalle(params) });
  protected readonly eventos = resource<EventoAdminResumen[], { id: string; archivados: boolean }>({
    params: () => ({ id: this.id(), archivados: this.archivados() }),
    loader: ({ params }) => this.gestion.listar(params.archivados, params.id),
  });
  private readonly cuentas = resource({ loader: () => this.api.cuentas() });
  protected readonly atribucion = resource<AtribucionMarca, { id: string; desde: string; hasta: string }>({
    params: () => ({ id: this.id(), ...this.rango() }),
    loader: ({ params }) => this.api.atribucion(params.id, params.desde, params.hasta),
  });

  protected readonly cuentasDeLaMarca = computed<CuentaMeta[]>(() =>
    this.cuentas.hasValue() ? this.cuentas.value().cuentas.filter((c) => c.marcaId === this.id()) : [],
  );

  protected readonly mensaje = mensajeDeError;
  protected readonly tipo = etiquetaTipo;
  protected readonly estado = etiquetaEstado;

  /** Sube con cada logo nuevo para que la cabecera no muestre el anterior. */
  protected readonly logoVersion = signal(0);

  protected alCambiar(): void {
    this.logoVersion.update((v) => v + 1);
    this.marca.reload();
  }

  protected aplicar(): void {
    this.rango.set({ desde: this.desde(), hasta: this.hasta() });
  }

  protected fechas(e: EventoAdminResumen): string {
    if (!e.primerDia) return 'Sin fechas';
    if (!e.ultimoDia || e.ultimoDia === e.primerDia) return formatoDia(e.primerDia);
    return `${formatoDia(e.primerDia)} – ${formatoDia(e.ultimoDia)}`;
  }
}
