import { ChangeDetectionStrategy, Component, effect, input, output, signal } from '@angular/core';

export interface Breve {
  texto: string;
  /** Lo que se puede hacer: «Deshacer», «Ver». */
  accion: string;
  hacer: () => void;
  /** Un problema se queda hasta que alguien lo mira. */
  queda?: boolean;
}

/** Lo justo para leerlo y arrepentirse. */
export const DURA_BREVE_MS = 6_000;

/** «Chat archivado · Deshacer», al pie de la lista. Se va solo, pero no mientras se tiene el ratón o el foco encima. */
@Component({
  selector: 'app-aviso-breve',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    role: 'status', '[class.visible]': 'visible()',
    '(pointerenter)': "encima.set($event.pointerType === 'mouse')", '(pointerleave)': 'encima.set(false)', '(focusin)': 'encima.set(true)', '(focusout)': 'encima.set(false)',
  },
  template: `
    @if (aviso(); as a) {
      <div class="tarjeta" [attr.inert]="visible() ? null : ''">
        <span>{{ a.texto }}</span><button type="button" (click)="cerrar.emit(); a.hacer()">{{ a.accion }}</button>
        @if (a.queda) { <button type="button" class="cruz" (click)="cerrar.emit()" aria-label="Cerrar el aviso">✕</button> }
      </div>
    }
  `,
  styles: `
    :host { position: absolute; z-index: 4; pointer-events: none; }
    .tarjeta {
      display: flex; align-items: center; gap: 0.25rem; min-height: 3rem; padding: 0 0.375rem 0 1rem; border-radius: 0.75rem;
      background: var(--texto); color: var(--superficie); font-size: var(--fs-sm); box-shadow: var(--sombra-2);
      opacity: 0; transform: translateY(var(--desde, 0.75rem)); transition: opacity 150ms var(--ease-out), transform 150ms var(--ease-out);
    }
    :host(.visible) .tarjeta { opacity: 1; transform: none; pointer-events: auto; transition-duration: 220ms; }
    span { flex: 1; min-width: 0; padding: 0.5rem 0; line-height: 1.35; overflow-wrap: anywhere; }
    button, button:hover:not(:disabled) { flex: none; min-height: 2.75rem; padding: 0 0.75rem; border: 0; background: none; color: inherit; font-weight: 700; text-decoration: underline; text-underline-offset: 3px; }
    .cruz, .cruz:hover:not(:disabled) { width: 2.75rem; padding: 0; text-decoration: none; }
    :focus-visible { outline-color: currentColor; outline-offset: -4px; }
    @media (prefers-reduced-motion: reduce) { .tarjeta { transform: none; } }
  `,
})
export class AvisoBreve {
  /** El último: se conserva mientras la tarjeta se va. */
  readonly aviso = input<Breve | null>(null);
  readonly visible = input(false);
  readonly cerrar = output<void>();
  protected readonly encima = signal(false);

  constructor() {
    effect((alLimpiar) => {
      const a = this.aviso();
      if (!a || a.queda || !this.visible() || this.encima()) return;
      const t = setTimeout(() => this.cerrar.emit(), DURA_BREVE_MS);
      alLimpiar(() => clearTimeout(t));
    });
  }
}
