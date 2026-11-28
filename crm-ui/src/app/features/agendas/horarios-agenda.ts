import { Component, effect, inject, input, output, signal, untracked } from '@angular/core';
import { Agenda, AgendasApi, Bloqueo, DIAS, Tramo, avisoDeZona, errorDeAgenda, formatoEnZona } from '../../core/agendas/agendas-api';

/**
 * Horarios de una agenda (spec 040, FR-16): los tramos de cada semana, en los que se ofrecen citas cada «duración» minutos,
 * y los bloqueos, que quitan horarios (vacaciones, un feriado). Todo en la zona de la agenda.
 */
@Component({
  selector: 'app-horarios-agenda',
  template: `
    <section class="card bloque" aria-labelledby="t-horarios">
      <h2 id="t-horarios">Horarios de la semana</h2>
      @if (zona(); as z) { <p class="muted peque" role="note">{{ z }}</p> }
      <form novalidate (submit)="$event.preventDefault(); guardar()">
        @for (t of tramos(); track $index) {
          <div class="tramo" [attr.data-tramo]="$index">
            <label class="sr-only" [for]="'dia-' + $index">Día</label>
            <select [id]="'dia-' + $index" name="dia" (change)="cambiar($index, 'diaSemana', +$any($event.target).value)">
              @for (d of dias; track d; let i = $index) { <option [value]="i + 1" [selected]="t.diaSemana === i + 1">{{ d }}</option> }
            </select>
            <label class="sr-only" [for]="'desde-' + $index">Desde</label>
            <input [id]="'desde-' + $index" type="time" name="desde" [value]="t.desde" (input)="cambiar($index, 'desde', $any($event.target).value)" />
            <span aria-hidden="true">a</span>
            <label class="sr-only" [for]="'hasta-' + $index">Hasta</label>
            <input [id]="'hasta-' + $index" type="time" name="hasta" [value]="t.hasta" (input)="cambiar($index, 'hasta', $any($event.target).value)" />
            <button type="button" (click)="quitar($index)" [attr.aria-label]="'Quitar el tramo ' + ($index + 1)">Quitar</button>
          </div>
        } @empty {
          <p class="muted">Sin tramos: el bot no ofrece horarios hasta que agregues uno.</p>
        }
        @if (errorTramos(); as e) { <p class="error" role="alert">{{ e }}</p> }
        <div class="acciones">
          <button type="button" id="agregar-tramo" (click)="agregar()">Agregar tramo</button>
          <button type="submit" class="primary" [disabled]="ocupado()">Guardar horarios</button>
        </div>
      </form>
    </section>

    <section class="card bloque" aria-labelledby="t-bloqueos">
      <h2 id="t-bloqueos">Bloqueos</h2>
      <ul class="lista" aria-label="Bloqueos de la agenda">
        @for (b of bloqueos(); track b.id) {
          <li class="fila" [attr.data-bloqueo]="b.id">
            <span>{{ rango(b) }}@if (b.motivo) { · {{ b.motivo }} }</span>
            <button type="button" (click)="quitarBloqueo(b)" [disabled]="ocupado()">Quitar</button>
          </li>
        } @empty {
          <li class="muted">No hay bloqueos.</li>
        }
      </ul>
      <form class="nuevo" novalidate (submit)="$event.preventDefault(); bloquear()">
        <label class="campo"><span>Desde</span>
          <input type="datetime-local" name="bDesde" [value]="bDesde()" (input)="bDesde.set($any($event.target).value)" /></label>
        <label class="campo"><span>Hasta</span>
          <input type="datetime-local" name="bHasta" [value]="bHasta()" (input)="bHasta.set($any($event.target).value)" /></label>
        <label class="campo"><span>Motivo (opcional)</span>
          <input type="text" name="bMotivo" maxlength="120" [value]="bMotivo()" (input)="bMotivo.set($any($event.target).value)" /></label>
        <button type="submit" [disabled]="ocupado()">Bloquear</button>
      </form>
      @if (errorBloqueo(); as e) { <p class="error" role="alert">{{ e }}</p> }
    </section>
  `,
  styles: `
    :host { display: grid; gap: var(--e-4); }
    .sr-only { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); white-space: nowrap; }
    .bloque { display: grid; gap: var(--e-3); padding: var(--e-4); }
    h2 { font-size: 1.05rem; margin: 0; }
    p { margin: 0; }
    form { display: grid; gap: var(--e-2); }
    .tramo { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .acciones { display: flex; flex-wrap: wrap; gap: var(--e-2); }
    .lista { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-2); }
    .fila { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; justify-content: space-between; }
    .nuevo { grid-template-columns: repeat(auto-fit, minmax(12rem, 1fr)); align-items: end; }
    .campo { display: grid; gap: 0.25rem; }
    .peque { font-size: var(--fs-sm); }
    .error { color: var(--peligro); }
  `,
})
export class HorariosAgenda {
  private readonly api = inject(AgendasApi);

  readonly agenda = input.required<Agenda>();
  /** La agenda cambió en el servidor: la pantalla la vuelve a pedir. */
  readonly cambiada = output<void>();

  protected readonly dias = DIAS;
  protected readonly tramos = signal<Tramo[]>([]);
  protected readonly bloqueos = signal<Bloqueo[]>([]);
  protected readonly errorTramos = signal<string | null>(null);
  protected readonly errorBloqueo = signal<string | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly bDesde = signal('');
  protected readonly bHasta = signal('');
  protected readonly bMotivo = signal('');

  constructor() {
    effect(() => {
      const a = this.agenda();
      untracked(() => {
        this.tramos.set((a.tramos ?? []).map((t) => ({ ...t, desde: t.desde.slice(0, 5), hasta: t.hasta.slice(0, 5) })));
        this.bloqueos.set(a.bloqueos ?? []);
      });
    });
  }

  protected zona(): string | null {
    return avisoDeZona(this.agenda().zona);
  }

  protected rango(b: Bloqueo): string {
    return `${formatoEnZona(b.desde, this.agenda().zona)} → ${formatoEnZona(b.hasta, this.agenda().zona)}`;
  }

  protected agregar(): void {
    this.tramos.update((l) => [...l, { diaSemana: 1, desde: '09:00', hasta: '12:00' }]);
  }

  protected quitar(i: number): void {
    this.tramos.update((l) => l.filter((_, k) => k !== i));
  }

  protected cambiar<K extends keyof Tramo>(i: number, campo: K, valor: Tramo[K]): void {
    this.tramos.update((l) => l.map((t, k) => (k === i ? { ...t, [campo]: valor } : t)));
  }

  protected async guardar(): Promise<void> {
    const mal = this.tramos().findIndex((t) => !t.desde || !t.hasta || t.hasta <= t.desde);
    if (mal >= 0) return void this.errorTramos.set(`En el tramo ${mal + 1}, la hora de fin debe ser después de la de inicio.`);
    this.ocupado.set(true);
    this.errorTramos.set(null);
    try {
      await this.api.guardarHorarios(this.agenda().id, this.tramos());
      this.cambiada.emit();
    } catch (x) {
      this.errorTramos.set(errorDeAgenda(x));
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async bloquear(): Promise<void> {
    const desde = new Date(this.bDesde());
    const hasta = new Date(this.bHasta());
    if (Number.isNaN(desde.getTime()) || Number.isNaN(hasta.getTime()) || hasta <= desde) {
      return void this.errorBloqueo.set('Elige desde cuándo y hasta cuándo; el fin va después del inicio.');
    }
    this.ocupado.set(true);
    this.errorBloqueo.set(null);
    try {
      await this.api.agregarBloqueo(this.agenda().id, { desde: desde.toISOString(), hasta: hasta.toISOString(), motivo: this.bMotivo().trim() || null });
      this.bDesde.set('');
      this.bHasta.set('');
      this.bMotivo.set('');
      this.cambiada.emit();
    } catch (x) {
      this.errorBloqueo.set(errorDeAgenda(x));
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async quitarBloqueo(b: Bloqueo): Promise<void> {
    this.ocupado.set(true);
    this.errorBloqueo.set(null);
    try {
      await this.api.quitarBloqueo(this.agenda().id, b.id);
      this.cambiada.emit();
    } catch (x) {
      this.errorBloqueo.set(errorDeAgenda(x));
    } finally {
      this.ocupado.set(false);
    }
  }
}
