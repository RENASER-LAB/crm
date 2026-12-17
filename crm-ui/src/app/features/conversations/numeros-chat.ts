import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { Numero, etiquetaNumero, numeroLegible } from '../../core/numeros/numeros-api';
import { Icono } from '../../shared/icono';
import { Contador } from '../../shared/ui/contador';
import { colorDeNumero, siglasDeNumero } from './presentacion';

/**
 * Los números de WhatsApp siempre a la vista (spec 052): un riel a la izquierda en la computadora y una fila de botones en el
 * celular. Cada número tiene su color y sus chats sin leer; el mismo color marca sus chats en la lista. El nombre va siempre
 * escrito: el color no es lo único que lo dice.
 */
@Component({
  selector: 'app-numeros-chat',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Icono, Contador],
  host: { '[class.riel]': 'riel()' },
  template: `
    <nav aria-label="Números de WhatsApp">
      <button type="button" class="numero" [class.activo]="!elegido()" [attr.aria-pressed]="!elegido()" (click)="elegir.emit('')">
        @if (riel()) { <span class="cuadro todos"><app-icono nombre="chat" /></span> }
        <span class="nombre">Todos</span>
      </button>
      @for (n of numeros(); track n.id) {
        <button type="button" class="numero" [class.activo]="elegido() === n.id" [attr.aria-pressed]="elegido() === n.id"
                [title]="etiqueta(n)" [attr.data-color]="color(n)" (click)="elegir.emit(n.id)">
          @if (riel()) {
            <span class="cuadro" aria-hidden="true">{{ siglas(n) }}</span>
            <span class="nombre">{{ n.nombre || legible(n) }}</span>
            <app-contador class="globo" [valor]="sinLeer()[n.id]" tipo="urgente" etiqueta="chats sin leer" />
          } @else {
            <span class="punto"></span>
            <span class="nombre">{{ n.nombre || legible(n) }}</span>
            @if (sinLeer()[n.id]; as s) { <b class="globo">{{ s > 99 ? '99+' : s }}<span class="sr-only"> chats sin leer</span></b> }
          }
        </button>
      }
    </nav>
  `,
  styles: `
    :host { display: block; min-width: 0; }
    nav { display: flex; gap: var(--e-2); overflow-x: auto; padding: 2px var(--e-4); scrollbar-width: none; }
    .numero {
      display: flex; align-items: center; gap: var(--e-2); flex: none; min-height: 3rem; padding: 0 1rem 0 0.75rem;
      border: 1px solid var(--borde); border-radius: 1rem; background: var(--superficie); color: var(--texto); font-weight: 600;
    }
    .numero:first-child { padding: 0 1.125rem; }
    .punto { width: 0.75rem; height: 0.75rem; border: 2px solid #fff; border-radius: 50%; background: var(--color-numero); }
    .numero.activo, .numero.activo:hover { background: var(--color-numero, var(--acento)); border-color: var(--color-numero, var(--acento)); color: #fff; }
    .numero:first-child.activo { color: var(--sobre-acento); }

    :host(.riel) { background: var(--bg); border-right: 1px solid var(--borde); overflow-y: auto; }
    :host(.riel) nav { flex-direction: column; gap: var(--e-1); padding: 0.625rem var(--e-2); overflow: visible; }
    :host(.riel) .numero { position: relative; flex-direction: column; gap: 0.25rem; min-height: 0; padding: 0.45rem 0.125rem; border: 1px solid transparent; border-radius: 0.875rem; background: none; font-size: var(--fs-xs); font-weight: 500; }
    :host(.riel) .numero.activo { border-color: transparent; background: var(--acento-suave); color: var(--texto); }
    .cuadro { display: grid; place-items: center; width: 3rem; height: 3rem; border-radius: 1rem; background: var(--color-numero); color: #fff; font-size: var(--fs-xs); font-weight: 700; }
    .cuadro app-icono { width: 1.5rem; height: 1.5rem; }
    .cuadro.todos { background: var(--acento); color: var(--sobre-acento); }
    :host(.riel) .nombre { max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    :host(.riel) .globo { --contador-lado: 1.125rem; --contador-relleno: 0.2rem; position: absolute; top: 0.15rem; right: 0.95rem; border: 2px solid var(--bg); border-radius: var(--r-full); }
  `,
})
export class NumerosChat {
  readonly numeros = input.required<readonly Numero[]>();
  /** El `id` del número elegido, o '' = todos. */
  readonly elegido = input('');
  /** Chats sin leer de cada número. */
  readonly sinLeer = input<Record<string, number>>({});
  /** En columna, para la computadora; si no, en fila. */
  readonly riel = input(false);
  readonly elegir = output<string>();

  protected color(n: Numero) {
    return colorDeNumero(this.numeros(), n.id);
  }
  protected siglas(n: Numero) {
    return siglasDeNumero(n.nombre);
  }
  protected etiqueta(n: Numero) {
    return etiquetaNumero(n);
  }
  protected legible(n: Numero) {
    return numeroLegible(n.numeroVisible);
  }
}
