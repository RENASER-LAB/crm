import { ChangeDetectionStrategy, Component, signal } from '@angular/core';
import type { OpcionPestana } from '../../../shared/ui/pestanas';
import { CuentasAuto } from './cuentas';
import { EmbudoAuto } from './embudo';
import { PuenteAuto } from './puente-qr';
import { RegistroAuto } from './registro';
import { ReglasAuto } from './reglas';
import { SaludAuto } from './salud';

export const SECCIONES_AUTOMATIZACIONES: readonly OpcionPestana[] = [
  { valor: 'cuentas', etiqueta: 'Cuentas' },
  { valor: 'reglas', etiqueta: 'Reglas' },
  { valor: 'registro', etiqueta: 'Registro' },
  { valor: 'salud', etiqueta: 'Salud' },
  { valor: 'embudo', etiqueta: 'Embudo' },
  { valor: 'enlace', etiqueta: 'Enlace y QR' },
];

/**
 * Redes ▸ **Automatizaciones** (spec 014): responder solo a los comentarios con una palabra y seguir la conversación
 * por mensaje privado y WhatsApp. Sin pantalla nueva en la barra lateral: vive como pestaña de «Redes sociales».
 * Cambiar de sección es instantáneo (se usa varias veces al día: sin animación).
 */
@Component({
  selector: 'app-automatizaciones',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CuentasAuto, ReglasAuto, RegistroAuto, SaludAuto, EmbudoAuto, PuenteAuto],
  template: `
    <section aria-label="Automatizaciones de redes">
      <!-- Botones de filtro (como los de la Bandeja) y no otra fila de pestañas: dos filas de pestañas se pisan. -->
      <div class="secciones" role="group" aria-label="Secciones de Automatizaciones">
        @for (s of secciones; track s.valor) {
          <button type="button" class="chip" [class.activo]="seccion() === s.valor" [attr.aria-pressed]="seccion() === s.valor" (click)="seccion.set(s.valor)">
            {{ s.etiqueta }}
          </button>
        }
      </div>
      @switch (seccion()) {
        @case ('reglas') { <app-auto-reglas /> }
        @case ('registro') { <app-auto-registro /> }
        @case ('salud') { <app-auto-salud /> }
        @case ('embudo') { <app-auto-embudo /> }
        @case ('enlace') { <app-auto-puente /> }
        @default { <app-auto-cuentas /> }
      }
    </section>
  `,
  styles: `
    :host { display: block; }
    .secciones { display: flex; flex-wrap: wrap; gap: var(--e-2); margin-bottom: var(--e-4); }
  `,
})
export class Automatizaciones {
  protected readonly secciones = SECCIONES_AUTOMATIZACIONES;
  protected readonly seccion = signal<string>('cuentas');
}
