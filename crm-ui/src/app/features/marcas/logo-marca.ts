import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { MarcasApi } from '../../core/marcas/marcas';

/**
 * El círculo de una marca: su logo si lo subieron y, si no (o si la imagen no carga), sus iniciales sobre su color.
 * `version` cambia la dirección para que el navegador no muestre el logo anterior tras reemplazarlo.
 */
@Component({
  selector: 'app-logo-marca',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (url(); as u) {
      <img [src]="u" alt="" (error)="falla.set(true)" />
    } @else {
      <span class="iniciales" [style.background]="color()" aria-hidden="true">{{ iniciales() }}</span>
    }
  `,
  styles: `
    :host { display: inline-flex; flex: none; width: var(--tam, 2.75rem); height: var(--tam, 2.75rem); }
    img, .iniciales { width: 100%; height: 100%; border-radius: 50%; }
    img { object-fit: cover; background: var(--superficie-2); }
    .iniciales { display: inline-grid; place-items: center; color: #fff; font-weight: 700; letter-spacing: 0.02em; }
  `,
})
export class LogoMarca {
  private readonly api = inject(MarcasApi);

  readonly id = input.required<string>();
  readonly tieneLogo = input<boolean | undefined>(false);
  readonly iniciales = input('');
  readonly color = input('#0f766e');
  readonly version = input<string | number>(0);

  protected readonly falla = signal(false);
  protected readonly url = computed(() => (this.tieneLogo() && !this.falla() ? this.api.urlLogo(this.id(), this.version()) : null));
}
