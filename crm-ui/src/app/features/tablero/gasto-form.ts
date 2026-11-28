import { Component, computed, inject, input, output, signal } from '@angular/core';
import { FilaTablero, TableroApi } from '../../core/tablero/tablero-api';
import { hoyEnLima } from '../../core/kpis/kpis';
import { errorLegible } from '../../core/eventos/gestion-eventos';

/**
 * Carga manual del gasto de un día, por campaña o por anuncio, en soles (spec 043, A-03 y Q-D6). Si la cuenta de Meta gasta en
 * dólares, se carga ya convertido. La lectura automática desde Meta queda apagada hasta tener el permiso.
 */
@Component({
  selector: 'app-gasto-form',
  template: `
    <form (submit)="$event.preventDefault(); guardar()" aria-label="Cargar gasto">
      <label>Campaña o anuncio
        <select name="gasto-objetivo" [value]="objetivo()" (change)="objetivo.set($any($event.target).value)">
          @for (o of opciones(); track o.valor) { <option [value]="o.valor">{{ o.texto }}</option> }
        </select>
      </label>
      <label>Día <input type="date" name="gasto-dia" [value]="dia()" (input)="dia.set($any($event.target).value)" /></label>
      <label>Gasto (S/) <input type="number" name="gasto-monto" min="0" step="0.01" inputmode="decimal" [value]="monto()" (input)="monto.set($any($event.target).value)" /></label>
      <button type="submit" class="primary" data-cargar-gasto [disabled]="!valido() || ocupado()">{{ ocupado() ? 'Guardando…' : 'Cargar gasto' }}</button>
    </form>
    @if (error(); as e) { <p class="error" role="alert">{{ e }}</p> }
    @if (aviso(); as a) { <p class="ok" role="status">{{ a }}</p> }
  `,
  styles: `
    form { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: end; }
    label { display: grid; gap: 0.2rem; font-size: var(--fs-sm); min-width: 0; }
    p { margin: var(--e-2) 0 0; }
    .error { color: var(--peligro); }
    .ok { color: var(--ok-texto); }
  `,
})
export class GastoForm {
  private readonly api = inject(TableroApi);

  readonly campanas = input.required<FilaTablero[]>();
  /** Ya se guardó: la página vuelve a pedir el tablero. */
  readonly guardado = output<void>();

  protected readonly objetivo = signal('');
  protected readonly dia = signal(hoyEnLima());
  protected readonly monto = signal('');
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);

  /** `campañaId|anuncioId` (el segundo vacío si el gasto es de toda la campaña). */
  protected readonly opciones = computed(() =>
    this.campanas().flatMap((c) => [
      { valor: `${c.id}|`, texto: c.nombre },
      ...(c.anuncios ?? []).map((a) => ({ valor: `${c.id}|${a.id}`, texto: `${c.nombre} · ${a.nombre}` })),
    ]),
  );
  protected readonly montoNumero = computed(() => Number.parseFloat(this.monto()));
  protected readonly valido = computed(() => !!this.dia() && Number.isFinite(this.montoNumero()) && this.montoNumero() >= 0 && !!this.elegido());
  private readonly elegido = computed(() => this.objetivo() || this.opciones()[0]?.valor || '');

  protected async guardar(): Promise<void> {
    if (!this.valido()) return;
    const [campanaId, varianteId] = this.elegido().split('|');
    this.ocupado.set(true);
    this.error.set(null);
    this.aviso.set(null);
    try {
      await this.api.cargarGasto({ campanaId, varianteId: varianteId || null, dia: this.dia(), monto: this.montoNumero() });
      this.aviso.set('Gasto guardado.');
      this.monto.set('');
      this.guardado.emit();
    } catch (e) {
      this.error.set(errorLegible(e, 'No se pudo guardar el gasto.'));
    } finally {
      this.ocupado.set(false);
    }
  }
}
