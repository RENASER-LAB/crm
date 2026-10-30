import { Component, inject, input, model, output, signal } from '@angular/core';
import { Numero, NumerosApi, numeroLegible } from '../../core/numeros/numeros-api';

/**
 * «Números que lo atienden» (spec 025, AC-08): las casillas de los números de WhatsApp por los que se
 * inscribe la gente a un evento. Hace falta al menos uno. En un evento nuevo viene marcado el principal.
 * `seleccion` es la lista ordenada de `cuentaId` (el orden en que se marcaron); quien lo usa la envía como
 * `numeros`. Si la lista no carga (bot caído), se avisa sin tocar lo que el evento ya tenía.
 */
@Component({
  selector: 'app-selector-numeros',
  template: `
    <fieldset class="numeros">
      <legend class="etiqueta">Números que lo atienden</legend>
      @if (cargando()) {
        <p class="muted" role="status">Cargando los números…</p>
      } @else if (error()) {
        <p class="error" role="status">
          No se pudo cargar la lista de números. El evento conserva los que ya tenía.
          <button type="button" class="enlace" (click)="cargar()">Reintentar</button>
        </p>
      } @else {
        @for (n of numeros(); track n.id) {
          <label class="opcion">
            <input type="checkbox" [checked]="marcado(n.id)" (change)="alternar(n.id, $any($event.target).checked)" />
            <span>
              <strong>{{ n.nombre || 'Sin nombre' }}</strong>
              <span class="muted"> · {{ legible(n) }}</span>
              @if (n.principal) { <small class="muted"> · principal</small> }
              @if (n.estado !== 'ACTIVO') { <small class="aviso"> · {{ n.estado === 'PAUSADO' ? 'pausado' : n.estado === 'POR_CONECTAR' ? 'por conectar' : 'desconectado' }}</small> }
            </span>
          </label>
        } @empty {
          <p class="muted">Todavía no hay números conectados. Conéctalos en Ajustes.</p>
        }
      }
    </fieldset>
  `,
  styles: `
    .numeros { display: grid; gap: var(--e-2); border: 0; margin: 0; padding: 0; min-width: 0; }
    .numeros legend { padding: 0; margin-bottom: 0.25rem; }
    .opcion { display: flex; align-items: flex-start; gap: var(--e-2); min-height: 2.5rem; overflow-wrap: anywhere; }
    .opcion input { margin-top: 0.3rem; flex: none; }
    .aviso { color: var(--aviso-texto); }
    .error { color: var(--mal-texto); margin: 0; }
    .enlace { border: 0; background: none; padding: 0; color: var(--acento-texto); text-decoration: underline; font: inherit; cursor: pointer; }
  `,
})
export class SelectorNumeros {
  private readonly api = inject(NumerosApi);

  readonly seleccion = model<string[]>([]);
  /** Evento nuevo: si no hay nada marcado, se marca el principal. */
  readonly predeterminar = input(false);
  /** Cuántos números hay para elegir (0 si no cargó): quien lo usa exige al menos uno solo si hay de dónde. */
  readonly disponibles = output<number>();

  protected readonly numeros = signal<Numero[]>([]);
  protected readonly cargando = signal(true);
  protected readonly error = signal(false);

  constructor() {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.cargando.set(true);
    this.error.set(false);
    try {
      const lista = await this.api.listar();
      this.numeros.set(lista);
      this.disponibles.emit(lista.length);
      if (this.predeterminar() && this.seleccion().length === 0 && lista.length) {
        const principal = lista.find((n) => n.principal) ?? lista[0];
        this.seleccion.set([principal.id]);
      }
    } catch {
      this.error.set(true);
      this.disponibles.emit(0);
    } finally {
      this.cargando.set(false);
    }
  }

  protected marcado(id: string): boolean {
    return this.seleccion().includes(id);
  }

  protected legible(n: Numero): string {
    return numeroLegible(n.numeroVisible);
  }

  protected alternar(id: string, marcar: boolean): void {
    const actual = this.seleccion();
    this.seleccion.set(marcar ? (actual.includes(id) ? actual : [...actual, id]) : actual.filter((x) => x !== id));
  }
}
