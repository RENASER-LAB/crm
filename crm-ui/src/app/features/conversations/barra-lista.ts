import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/**
 * Lo de encima de los chats de un WhatsApp: su nombre, su número y los botones, sobre blanco como en WhatsApp. En cuál se está se sabe
 * por el nombre, que va del color de ese WhatsApp: el mismo de la columna.
 */
@Component({
  selector: 'app-barra-lista',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <header class="barra" [class.con-volver]="conVolver()" [attr.data-cuenta]="cuenta()">
      <ng-content select="[volver]" />
      <div class="titulo">
        <h1>{{ nombre() }}</h1>
        @if (detalle(); as d) { <p>{{ d }}</p> }
      </div>
      <ng-content />
    </header>
  `,
  styles: `
    :host { display: block; flex: none; }
    .barra { display: flex; align-items: center; gap: 0.25rem; min-height: 3.75rem; padding: 0.375rem 0.375rem 0.125rem 1.125rem; color: var(--texto); }
    .con-volver { padding-left: 0.25rem; }
    .titulo { flex: 1; min-width: 0; }
    h1 { display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: 2; overflow: hidden; margin: 0; font-size: 1.375rem; font-weight: 600; line-height: 1.2; letter-spacing: -0.01em; overflow-wrap: anywhere; }
    [data-cuenta] h1 { color: var(--cuenta-texto); }
    p { margin: 0; overflow: hidden; color: var(--texto-sec); font-size: 0.8125rem; line-height: 1.35; text-overflow: ellipsis; white-space: nowrap; font-variant-numeric: tabular-nums; }
  `,
})
export class BarraLista {
  readonly nombre = input.required<string>();
  readonly detalle = input('');
  /** El color de ese WhatsApp; nulo si solo hay uno. */
  readonly cuenta = input<string | number | null>(null);
  /** Lleva un botón delante. */
  readonly conVolver = input(false);
}
