import { Component, computed, inject, resource, signal } from '@angular/core';
import { Campana, CampanasApi } from '../../core/campanas/campanas-api';
import { Playbook, PlaybooksApi } from '../../core/playbooks/playbooks-api';
import { ConversacionBot } from '../campanas/conversacion-bot/conversacion-bot';

/**
 * `/playbooks` (spec 039, C4): los modelos de fábrica con que se empieza una campaña. Cada uno es una campaña modelo
 * con su recorrido; al crear una campaña desde un playbook, el CRM le copia el borrador. Aquí se edita el modelo con
 * el mismo editor de «Conversación del bot», tras un aviso: las campañas nuevas saldrán con ese cambio (las que ya
 * existen no cambian). Un playbook no se publica: no es una campaña real.
 *
 * Los que todavía no tienen contenido se listan aparte y no se pueden elegir ni editar.
 */
@Component({
  selector: 'app-playbooks-page',
  imports: [ConversacionBot],
  template: `
    <header class="page-head">
      <h1>Playbooks</h1>
      <p class="muted intro">Modelos para empezar una campaña llenando solo sus variables.</p>
    </header>

    @if (lista.error() && !lista.hasValue()) {
      <p class="card vacio error" role="alert">No se pudieron cargar los playbooks. <button type="button" class="enlace" (click)="lista.reload()">Reintentar</button></p>
    } @else if (lista.isLoading() && !lista.hasValue()) {
      <p class="card vacio">Cargando…</p>
    } @else {
      <ul class="card playbooks" aria-label="Playbooks con contenido">
        @for (p of disponibles(); track p.tipo) {
          <li [attr.data-playbook]="p.tipo">
            <strong>{{ p.nombre }}</strong>
            <button type="button" (click)="pedirEditar(p)" [attr.aria-expanded]="abierto()?.tipo === p.tipo || avisando()?.tipo === p.tipo">Editar</button>
          </li>
        } @empty {
          <li class="muted">Todavía no hay playbooks con contenido.</li>
        }
      </ul>

      @if (sinContenido().length) {
        <p class="muted sin-contenido" data-sin-contenido>
          <strong>Sin contenido todavía:</strong> {{ nombresSinContenido() }}.
        </p>
      }

      @if (avisando(); as p) {
        <section class="card aviso" role="alertdialog" aria-labelledby="t-aviso">
          <h2 id="t-aviso">{{ p.nombre }}</h2>
          <p>Estás editando el playbook de fábrica: las campañas nuevas saldrán con este cambio.</p>
          <div class="acciones">
            <button type="button" class="primary" (click)="abrir(p)">Abrir el editor</button>
            <button type="button" class="enlace" (click)="avisando.set(null)">Volver</button>
          </div>
        </section>
      }

      @if (abierto(); as p) {
        <section class="card editor" [attr.aria-label]="'Editor de ' + p.nombre">
          @if (error()) {
            <p class="caja mal" role="alert">{{ error() }}</p>
          } @else if (modelo(); as m) {
            <app-conversacion-bot [campana]="m" [esModelo]="true" />
          } @else {
            <p class="muted">Abriendo…</p>
          }
          <div class="acciones"><button type="button" class="enlace" (click)="cerrar()">Cerrar</button></div>
        </section>
      }
    }
  `,
  styles: `
    .playbooks { list-style: none; margin: 0; padding: 0; }
    .playbooks li { display: flex; align-items: center; justify-content: space-between; gap: var(--e-3); min-height: 3.25rem; padding: var(--e-2) var(--e-4); }
    .playbooks li + li { border-top: 1px solid var(--borde); }
    .sin-contenido { margin: var(--e-3) 0; }
    .aviso h2 { margin: 0 0 var(--e-1); font-size: var(--fs-base); }
    .acciones { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; margin-top: var(--e-2); }
    button:focus-visible { outline: 2px solid var(--tinta); outline-offset: 2px; }
  `,
})
export class PlaybooksPage {
  private readonly api = inject(PlaybooksApi);
  private readonly campanas = inject(CampanasApi);

  protected readonly lista = resource({ loader: () => this.api.listar() });
  protected readonly disponibles = computed(() => (this.lista.value() ?? []).filter((p) => p.disponible && p.modeloId));
  protected readonly sinContenido = computed(() => (this.lista.value() ?? []).filter((p) => !p.disponible || !p.modeloId));
  protected readonly nombresSinContenido = computed(() => this.sinContenido().map((p) => p.nombre).join(', '));

  /** El aviso va antes del editor: no se abre hasta que la persona lo confirma. */
  protected readonly avisando = signal<Playbook | null>(null);
  protected readonly abierto = signal<Playbook | null>(null);
  protected readonly modelo = signal<Campana | null>(null);
  protected readonly error = signal<string | null>(null);

  protected pedirEditar(p: Playbook): void {
    this.abierto.set(null);
    this.modelo.set(null);
    this.avisando.set(p);
  }

  protected async abrir(p: Playbook): Promise<void> {
    if (!p.modeloId) return;
    this.avisando.set(null);
    this.abierto.set(p);
    this.modelo.set(null);
    this.error.set(null);
    try {
      this.modelo.set(await this.campanas.campana(p.modeloId));
    } catch {
      this.error.set('No se pudo abrir el playbook. Vuelve a intentarlo.');
    }
  }

  protected cerrar(): void {
    this.abierto.set(null);
    this.modelo.set(null);
  }
}
