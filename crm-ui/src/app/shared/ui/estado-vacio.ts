import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { Icono, NombreIcono } from '../icono';

/**
 * Lo que se ve donde todavía no hay datos (specs/004, FR-033): dice qué irá ahí y cómo llenarlo,
 * en vez de un cero que parezca un resultado. La acción, si la hay (un enlace o un botón), entra
 * como contenido.
 */
@Component({
  selector: 'app-estado-vacio',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Icono],
  template: `
    @if (icono(); as i) { <app-icono [nombre]="i" class="icono" /> }
    <p class="titulo">{{ titulo() }}</p>
    @if (texto(); as t) { <p class="texto">{{ t }}</p> }
    <div class="accion"><ng-content /></div>
  `,
  styles: `
    :host {
      display: grid;
      justify-items: center;
      gap: var(--e-2);
      padding: var(--e-5) var(--e-4);
      text-align: center;
      border: 1px dashed var(--borde-fuerte);
      border-radius: var(--r-md);
    }
    .icono { width: 1.75rem; height: 1.75rem; color: var(--texto-sec); }
    .titulo { margin: 0; font-weight: 600; color: var(--texto); }
    .texto { margin: 0; max-width: 36ch; color: var(--texto-sec); font-size: var(--fs-sm); }
    .accion:empty { display: none; }
    .accion { margin-top: var(--e-2); }
  `,
})
export class EstadoVacio {
  /** Qué irá aquí: «Todavía no hay leads esta semana». */
  readonly titulo = input.required<string>();
  /** Cómo se llena: «Aparecen cuando alguien escribe por WhatsApp o se inscribe en una landing». */
  readonly texto = input<string | null>(null);
  readonly icono = input<NombreIcono | null>(null);
}
