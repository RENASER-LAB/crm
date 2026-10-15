import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

/**
 * Interruptor encendido/apagado con texto («Encendida», «Apagada») para quien no ve bien el color.
 * Solo se mueve `transform` (120 ms, `--ease-out`); el texto cambia al instante. Sin confirmación: se deshace
 * con el mismo toque (LEEME-diseno.md §1).
 */
@Component({
  selector: 'app-interruptor',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <button
      type="button"
      role="switch"
      class="interruptor"
      [attr.aria-checked]="encendido()"
      [attr.aria-label]="etiqueta()"
      [disabled]="deshabilitado()"
      (click)="cambiar.emit(!encendido())"
    >
      <span class="pista" aria-hidden="true"><span class="bola"></span></span>
      <span class="texto">{{ texto() }}</span>
    </button>
  `,
  styles: `
    :host { display: inline-block; }
    .interruptor {
      display: inline-flex;
      align-items: center;
      gap: var(--e-3);
      min-height: 2.5rem;
      padding: 0 var(--e-3) 0 var(--e-2);
      background: transparent;
      border-color: transparent;
      color: var(--texto);
    }
    .pista {
      position: relative;
      width: 2.75rem;
      height: 1.5rem;
      border-radius: var(--r-full);
      background: var(--borde-fuerte);
      transition: background-color var(--dur-media) var(--ease-out);
    }
    .bola {
      position: absolute;
      top: 0.19rem;
      left: 0.19rem;
      width: 1.12rem;
      height: 1.12rem;
      border-radius: 50%;
      background: #fff;
      box-shadow: var(--sombra-1);
      transition: transform var(--dur-rapida) var(--ease-out);
    }
    [aria-checked='true'] .pista { background: var(--acento); }
    [aria-checked='true'] .bola { transform: translateX(1.25rem); }
    .texto { min-width: 5.5ch; text-align: left; font-size: var(--fs-sm); font-weight: 600; }
    .interruptor:focus-visible { outline: 2px solid var(--acento); outline-offset: 2px; }
  `,
})
export class Interruptor {
  readonly encendido = input.required<boolean>();
  /** Para el lector de pantalla: «Cuenta @renaser». */
  readonly etiqueta = input.required<string>();
  readonly deshabilitado = input(false);
  readonly textoEncendido = input('Encendida');
  readonly textoApagado = input('Apagada');
  /** Texto mientras el CRM contesta («Encendiendo…»). Nulo: el de siempre. */
  readonly enCurso = input<string | null>(null);
  readonly cambiar = output<boolean>();

  protected texto(): string {
    return this.enCurso() ?? (this.encendido() ? this.textoEncendido() : this.textoApagado());
  }
}
