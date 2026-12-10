import { Component, effect, inject, input, signal, untracked } from '@angular/core';
import { ETIQUETA_ESTADO_CITA, formatoEnZona } from '../../core/agendas/agendas-api';
import { CitaDePersona, PersonaApi } from '../../core/clientes/persona-api';
import { Etiqueta } from '../../shared/ui/etiqueta';

/** «Citas» en la ficha (spec 040, FR-33): las que tiene o tuvo esta persona, con su estado y quién las pidió. */
@Component({
  selector: 'app-citas-persona',
  imports: [Etiqueta],
  template: `
    <h2 id="t-citas-persona">Citas</h2>
    @if (cargando()) {
      <p class="muted" role="status">Cargando las citas…</p>
    } @else if (error()) {
      <p class="muted" role="alert">No se pudieron cargar las citas. <button type="button" class="enlace" (click)="cargar()">Reintentar</button></p>
    } @else {
      <ul class="lista" aria-label="Citas de la persona">
        @for (c of citas(); track c.id) {
          <li [attr.data-cita]="c.id">
            <b>{{ cuando(c) }}</b>
            <app-etiqueta [texto]="estados[c.estado]" [tono]="c.estado === 'AGENDADA' ? 'info' : c.estado === 'ASISTIO' ? 'ok' : c.estado === 'NO_ASISTIO' ? 'mal' : 'neutro'" />
            <span class="muted peque">{{ c.agenda }}@if (c.marca) { · {{ c.marca }} } · {{ c.origen === 'BOT' ? 'por chat' : 'en el panel' }}</span>
          </li>
        } @empty {
          <li class="muted">Todavía no tiene citas.</li>
        }
      </ul>
    }
  `,
  styles: `
    :host { display: block; }
    h2 { margin: 0 0 var(--e-3); font-size: var(--fs-md); }
    .lista { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-2); }
    li { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .peque { font-size: var(--fs-sm); }
  `,
})
export class CitasPersona {
  private readonly api = inject(PersonaApi);

  readonly contactoId = input.required<string>();

  protected readonly estados = ETIQUETA_ESTADO_CITA;
  protected readonly citas = signal<CitaDePersona[]>([]);
  protected readonly cargando = signal(true);
  protected readonly error = signal(false);

  constructor() {
    effect(() => {
      this.contactoId();
      untracked(() => void this.cargar());
    });
  }

  protected cuando(c: CitaDePersona): string {
    return formatoEnZona(c.inicio, c.zona || 'America/Lima');
  }

  protected async cargar(): Promise<void> {
    this.cargando.set(true);
    this.error.set(false);
    try {
      this.citas.set(await this.api.citas(this.contactoId()));
    } catch {
      this.error.set(true);
    } finally {
      this.cargando.set(false);
    }
  }
}
