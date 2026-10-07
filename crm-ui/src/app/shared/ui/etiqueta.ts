import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { Icono, NombreIcono } from '../icono';

/**
 * Etiqueta de estado o de clasificación, la píldora tintada de las capturas (specs/004):
 * «Confirmado», «Perdido», «VIP», «WhatsApp»…
 *
 * Siempre lleva texto: el color nunca es la única pista (reglas de 40+), y el icono es opcional.
 * No se llama `chip` porque en la consola `.chip` ya es el botón de filtro.
 */

export type TonoEtiqueta = 'neutro' | 'ok' | 'info' | 'aviso' | 'mal' | 'acento';

@Component({
  selector: 'app-etiqueta',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Icono],
  host: { '[class]': 'tono()', '[attr.title]': 'texto()' },
  template: `
    @if (icono(); as i) { <app-icono [nombre]="i" /> }
    <span class="texto">{{ texto() }}</span>
  `,
  styles: `
    :host {
      display: inline-flex;
      align-items: center;
      gap: 0.3rem;
      max-width: 100%;
      padding: 0.15rem 0.6rem;
      border-radius: var(--r-full);
      font-size: var(--fs-xs);
      font-weight: 550;
      line-height: 1.4;
      white-space: nowrap;
      vertical-align: middle;
    }
    .texto { overflow: hidden; text-overflow: ellipsis; }
    app-icono { width: 1rem; height: 1rem; }
    :host(.neutro) { background: var(--borde);        color: var(--texto); }
    :host(.ok)     { background: var(--ok-fondo);     color: var(--ok-texto); }
    :host(.info)   { background: var(--info-fondo);   color: var(--info-texto); }
    :host(.aviso)  { background: var(--aviso-fondo);  color: var(--aviso-texto); }
    :host(.mal)    { background: var(--mal-fondo);    color: var(--mal-texto); }
    :host(.acento) { background: var(--acento-suave); color: var(--acento-texto); }
  `,
})
export class Etiqueta {
  readonly texto = input.required<string>();
  readonly tono = input<TonoEtiqueta>('neutro');
  readonly icono = input<NombreIcono | null>(null);
}
