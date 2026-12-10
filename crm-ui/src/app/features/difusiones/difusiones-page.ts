import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { DifusionesApi, ResumenDifusion, errorDeDifusion } from '../../core/difusiones/difusiones-api';
import { Marca, MarcasApi } from '../../core/marcas/marcas';
import { formatoFechaHora } from '../../shared/fechas';
import { EstadoVacio } from '../../shared/ui/estado-vacio';

const ESTADOS: Record<string, string> = { PENDIENTE: 'Pendiente', EN_CURSO: 'En curso', ENVIANDO: 'Enviando', TERMINADA: 'Terminada', CANCELADA: 'Cancelada' };

/**
 * `/difusiones`: las difusiones con plantilla de una marca, con su estado, y los dos caminos para crear: importar una
 * lista de personas que aceptaron y armar una difusión nueva (spec 046).
 */
@Component({
  selector: 'app-difusiones-page',
  imports: [RouterLink, EstadoVacio],
  template: `
    <header class="page-head">
      <h1>Difusiones</h1>
      <div class="acciones">
        <a class="boton-enlace" id="difusion-importar" routerLink="/difusiones/importar">Importar lista</a>
        <a class="boton-enlace primary" id="difusion-nueva" routerLink="/difusiones/nueva">Nueva difusión</a>
      </div>
    </header>

    <label class="campo"><span>Marca</span>
      <select id="difusiones-marca" (change)="elegirMarca($any($event.target).value)">
        @for (m of marcas(); track m.id) { <option [value]="m.id" [selected]="m.id === marcaId()">{{ m.nombre }}</option> }
      </select></label>

    @if (cargando()) {
      <p class="card estado" role="status">Cargando…</p>
    } @else if (error(); as e) {
      <div class="card estado" id="difusiones-error" role="alert">
        <p>{{ e }}</p>
        <button type="button" id="difusiones-reintentar" (click)="cargar()">Reintentar</button>
      </div>
    } @else if (difusiones().length === 0) {
      <app-estado-vacio titulo="Todavía no hay difusiones" texto="Importa una lista de personas que aceptaron y envíales una plantilla aprobada." />
    } @else {
      <ul class="lista">
        @for (d of difusiones(); track d.id) {
          <li>
            <a class="card fila" [attr.data-difusion]="d.id" [routerLink]="['/difusiones', d.id]">
              <span class="titulo">{{ d.plantilla }}</span>
              <span class="estado-texto">{{ estado(d.estado) }}</span>
              <span class="muted peque">{{ fecha(d.creadoEn) }}</span>
              <span class="muted peque">{{ d.enviados }} de {{ d.publico }} enviados@if (d.enEspera > 0) { · {{ d.enEspera }} en espera}</span>
            </a>
          </li>
        }
      </ul>
    }
  `,
  styles: `
    :host { display: block; max-width: 40rem; }
    .page-head h1 { margin: 0; }
    .boton-enlace { display: inline-flex; align-items: center; min-height: 2.75rem; transition: transform 160ms ease-out; }
    .boton-enlace:active { transform: scale(0.97); }
    .campo { display: grid; gap: 0.25rem; margin-bottom: var(--e-4); max-width: 20rem; }
    .campo select { min-height: 2.75rem; }
    .peque { font-size: var(--fs-sm); }
    .card.estado { padding: var(--e-5); text-align: center; color: var(--texto-sec); display: grid; justify-items: center; gap: var(--e-3); }
    .card.estado p { margin: 0; }
    .lista { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-3); }
    .fila { display: grid; grid-template-columns: 1fr auto; gap: 0.15rem var(--e-3); padding: var(--e-4); min-height: 2.75rem;
            color: inherit; text-decoration: none; transition: transform 160ms ease-out; }
    .fila:active { transform: scale(0.98); }
    .titulo { font-weight: 600; overflow-wrap: anywhere; }
    .estado-texto { font-size: var(--fs-sm); font-weight: 600; text-align: right; }
    button { min-height: 2.75rem; }
    @media (prefers-reduced-motion: reduce) {
      .boton-enlace, .fila { transition: none; }
      .boton-enlace:active, .fila:active { transform: none; }
    }
  `,
})
export class DifusionesPage {
  private readonly api = inject(DifusionesApi);
  private readonly marcasApi = inject(MarcasApi);

  protected readonly fecha = formatoFechaHora;
  protected readonly marcas = signal<Marca[]>([]);
  protected readonly marcaId = signal('');
  protected readonly difusiones = signal<ResumenDifusion[]>([]);
  protected readonly cargando = signal(true);
  protected readonly error = signal<string | null>(null);

  constructor() {
    void this.iniciar();
  }

  protected estado(e: string): string {
    return ESTADOS[e] ?? e;
  }

  private async iniciar(): Promise<void> {
    try {
      const activas = (await this.marcasApi.listar()).filter((m) => !m.archivada);
      this.marcas.set(activas);
      if (!activas.length) {
        this.cargando.set(false);
        return;
      }
      this.marcaId.set(activas[0].id);
      await this.cargar();
    } catch (e) {
      this.error.set(errorDeDifusion(e, 'No se pudieron cargar las marcas.'));
      this.cargando.set(false);
    }
  }

  protected elegirMarca(id: string): void {
    this.marcaId.set(id);
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    if (!this.marcaId()) return;
    this.cargando.set(true);
    this.error.set(null);
    try {
      this.difusiones.set(await this.api.listar(this.marcaId()));
    } catch (e) {
      this.error.set(errorDeDifusion(e, 'No se pudieron cargar las difusiones.'));
    } finally {
      this.cargando.set(false);
    }
  }
}
