import { CdkMenu, CdkMenuItem } from '@angular/cdk/menu';
import { ChangeDetectionStrategy, Component, DestroyRef, inject, input } from '@angular/core';
import { Icono } from '../../shared/icono';
import { Capas, conHojas } from './capas';

/** En el celular los menús del chat suben desde abajo con su título (spec 052). Va dentro de cada `cdkMenu`; en computadora no pinta nada. */
@Component({
  selector: 'app-cabeza-menu',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CdkMenuItem, Icono],
  template: `
    @if (hoja) {
      <div class="fuera" aria-hidden="true" (click)="menu.menuStack.closeAll()"></div>
      <span class="titulo">{{ titulo() }}</span>
      <button type="button" cdkMenuItem class="cruz" aria-label="Cerrar"><app-icono nombre="cerrar" /></button>
    }
  `,
  styles: `
    :host { position: relative; display: flex; align-items: center; justify-content: space-between; padding: 0 0.5rem 0 1.125rem; }
    :host:empty { display: none; }
    /* El fondo oscuro lo pinta la sombra de la hoja; esto solo recibe el toque que la cierra. */
    .fuera { position: fixed; inset: 0; z-index: -1; }
    .titulo { font-size: 1.125rem; font-weight: 700; }
    .cruz { justify-content: center; width: 2.75rem; padding: 0; border-radius: var(--r-full); }
  `,
})
export class CabezaMenu {
  readonly titulo = input.required<string>();
  protected readonly menu = inject(CdkMenu);
  protected readonly hoja = conHojas();

  constructor() {
    if (!this.hoja) return;
    const capas = inject(Capas);
    const capa = capas.abrir('menu', () => this.menu.menuStack.closeAll());
    inject(DestroyRef).onDestroy(() => capas.cerrada(capa));
  }
}
