import { DatePipe } from '@angular/common';
import { Component, effect, inject, input, resource, signal, untracked } from '@angular/core';
import { MensajeDeHistorial, PersonaApi } from '../../core/clientes/persona-api';
import { ACCIONES_EN_LLANO, ESTADOS_ACCION } from '../../core/agente/agente-modelos';
import { MarcasApi } from '../../core/marcas/marcas';

/**
 * «Historial» en la ficha (spec 040, FR-45): lo que se habló con esta persona por todos los números de una marca, en un solo
 * hilo ordenado por hora y con el número rotulado en cada mensaje. Se elige la marca; las demás marcas no se mezclan.
 */
@Component({
  selector: 'app-historial-persona',
  imports: [DatePipe],
  template: `
    <div class="titulo">
      <h2 id="t-historial-persona">Historial por marca</h2>
      @if (marcas.hasValue() && marcas.value().length) {
        <label class="sr-only" for="h-marca">Marca</label>
        <select id="h-marca" name="marca" (change)="elegir($any($event.target).value)">
          @for (m of marcas.value(); track m.id) { <option [value]="m.id" [selected]="marcaId() === m.id">{{ m.nombre }}</option> }
        </select>
      }
    </div>
    @if (marcas.error()) {
      <p class="muted" role="alert">No se pudieron cargar las marcas. <button type="button" class="enlace" (click)="marcas.reload()">Reintentar</button></p>
    } @else if (marcas.hasValue() && !marcas.value().length) {
      <p class="muted">Todavía no hay marcas con números.</p>
    } @else if (error()) {
      <p class="muted" role="alert">No se pudo cargar el historial. <button type="button" class="enlace" (click)="cargar(true)">Reintentar</button></p>
    } @else if (cargando() && !mensajes().length) {
      <p class="muted" role="status">Cargando el historial…</p>
    } @else {
      <ol class="hilo" aria-label="Historial de mensajes">
        @for (m of mensajes(); track m.id) {
          @if (m.tipo === 'ACCION_AGENTE') {
            <li class="accion" [attr.data-accion]="m.id">
              <span class="texto">{{ lineaAccion(m) }}</span>
              <span class="muted peque">{{ m.numero }} · {{ m.occurredAt | date: 'short' }}</span>
            </li>
          } @else {
          <li [class.saliente]="m.direccion === 'SALIENTE'" [attr.data-mensaje]="m.id">
            <span class="texto">{{ m.texto || (m.plantilla ? 'Plantilla ' + m.plantilla : m.tipo || '—') }}</span>
            <span class="muted peque">{{ m.numero }} · {{ m.occurredAt | date: 'short' }}</span>
          </li>
          }
        } @empty {
          <li class="muted">Todavía no hay mensajes con esta persona en esta marca.</li>
        }
      </ol>
      @if (siguiente()) {
        <button type="button" id="mas-historial" (click)="cargar(false)" [disabled]="cargando()">{{ cargando() ? 'Cargando…' : 'Ver mensajes anteriores' }}</button>
      }
    }
  `,
  styles: `
    :host { display: block; }
    .sr-only { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); white-space: nowrap; }
    .titulo { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; justify-content: space-between; margin-bottom: var(--e-3); }
    h2 { margin: 0; font-size: var(--fs-md); }
    .hilo { list-style: none; margin: 0 0 var(--e-2); padding: 0; display: grid; gap: var(--e-2); }
    .hilo li { display: grid; gap: 0.1rem; justify-items: start; }
    .hilo li.saliente { justify-items: end; text-align: right; }
    .texto { overflow-wrap: anywhere; white-space: pre-line; }
    .hilo li.accion { justify-items: center; text-align: center; font-style: italic; }
    .peque { font-size: var(--fs-sm); }
  `,
})
export class HistorialPersona {
  private readonly api = inject(PersonaApi);
  private readonly marcasApi = inject(MarcasApi);

  readonly contactoId = input.required<string>();

  protected readonly marcas = resource({ loader: async () => (await this.marcasApi.listar()).filter((m) => !m.archivada) });
  protected readonly marcaId = signal<string | null>(null);
  protected readonly mensajes = signal<MensajeDeHistorial[]>([]);
  protected readonly siguiente = signal<string | null>(null);
  protected readonly cargando = signal(false);
  protected readonly error = signal(false);

  constructor() {
    // Con las marcas a la mano parte de la primera; si cambia la persona o la marca, vuelve a empezar.
    effect(() => {
      if (this.marcas.hasValue() && this.marcaId() === null) this.marcaId.set(this.marcas.value()[0]?.id ?? null);
    });
    effect(() => {
      this.contactoId();
      if (this.marcaId() === null) return;
      untracked(() => void this.cargar(true));
    });
  }

  /** «El agente hizo: pasó la conversación al equipo (Hecho)». El motivo solo si no se hizo. */
  protected lineaAccion(m: MensajeDeHistorial): string {
    const que = ACCIONES_EN_LLANO[m.herramienta ?? ''] ?? 'intentó una acción';
    const est = ESTADOS_ACCION[m.estado ?? ''] ?? m.estado ?? '';
    const motivo = m.estado === 'RECHAZADA' && m.motivo ? `: ${m.motivo}` : '';
    return `El agente hizo: ${que} (${est}${motivo})${m.resumen ? ` · ${m.resumen}` : ''}`;
  }

  protected elegir(id: string): void {
    this.marcaId.set(id);
  }

  /** `desdeCero` vuelve a pedir la primera página; si no, trae la siguiente con el cursor. */
  protected async cargar(desdeCero: boolean): Promise<void> {
    const marca = this.marcaId();
    if (!marca) return;
    if (desdeCero) {
      this.mensajes.set([]);
      this.siguiente.set(null);
    }
    this.cargando.set(true);
    this.error.set(false);
    try {
      const p = await this.api.historial(this.contactoId(), marca, desdeCero ? null : this.siguiente());
      if (marca !== this.marcaId()) return;
      this.mensajes.update((l) => [...l, ...p.items]);
      this.siguiente.set(p.siguiente);
    } catch {
      this.error.set(true);
    } finally {
      this.cargando.set(false);
    }
  }
}
