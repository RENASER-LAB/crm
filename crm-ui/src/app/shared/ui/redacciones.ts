import { Component, input, output } from '@angular/core';
import { MAX_REDACCION, MAX_REDACCIONES } from '../../core/grupos/publicaciones-api';

/**
 * De 1 a 3 redacciones de un mismo mensaje (spec 044, G9): el bot elige una por persona y siempre la misma para ella.
 * Con una sola todo sigue igual que antes. Una pieza para la bienvenida, las lecciones y el calendario de grupos.
 */
@Component({
  selector: 'app-redacciones',
  template: `
    @for (v of valores(); track $index; let i = $index) {
      <div class="campo">
        <label class="etiqueta" [attr.for]="idBase() + '-' + i">{{ valores().length > 1 ? etiqueta() + ' · redacción ' + (i + 1) : etiqueta() }}</label>
        <textarea rows="3" [id]="idBase() + '-' + i" [maxLength]="max" [value]="v" (input)="poner(i, $any($event.target).value)"></textarea>
        <small class="muted num">{{ v.length }} / {{ max }}</small>
        @if (i > 0) { <button type="button" class="enlace" (click)="quitar(i)">Quitar esta redacción</button> }
      </div>
    }
    @if (valores().length < tope) {
      <button type="button" class="enlace" (click)="agregar()">+ Agregar otra redacción</button>
      @if (valores().length === 1) { <small class="muted">Cada persona recibe una de las redacciones, siempre la misma.</small> }
    }
  `,
  styles: `
    :host { display: grid; gap: var(--e-2); }
    .campo { display: grid; gap: 0.25rem; }
    .num { justify-self: end; font-variant-numeric: tabular-nums; }
    .enlace { justify-self: start; border: 0; background: none; padding: 0; color: var(--acento-texto); font-weight: 600; text-decoration: underline; cursor: pointer; }
  `,
})
export class Redacciones {
  readonly valores = input.required<string[]>();
  readonly etiqueta = input('Mensaje');
  /** Para que dos editores en la misma página no repitan los `id`. */
  readonly idBase = input('redaccion');
  readonly cambio = output<string[]>();

  protected readonly max = MAX_REDACCION;
  protected readonly tope = MAX_REDACCIONES;

  protected poner(i: number, texto: string): void {
    this.cambio.emit(this.valores().map((v, j) => (j === i ? texto : v)));
  }
  protected agregar(): void {
    this.cambio.emit([...this.valores(), '']);
  }
  protected quitar(i: number): void {
    this.cambio.emit(this.valores().filter((_, j) => j !== i));
  }
}
