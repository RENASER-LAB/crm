import { Component, input, signal } from '@angular/core';
import { Marca } from '../../core/marcas/marcas';
import { OpcionPestana, Pestanas } from '../../shared/ui/pestanas';
import { AgendasMarca } from './agendas-marca';
import { ClientesMarca } from './clientes-marca';
import { MaterialMarca } from './material-marca';

/**
 * Lo que la marca ofrece a quien escribe (spec 040): su material, sus agendas y sus clientes, en tres pestañas.
 * Cada una pide sus datos recién cuando se abre.
 */
@Component({
  selector: 'app-extras-marca',
  imports: [Pestanas, MaterialMarca, AgendasMarca, ClientesMarca],
  template: `
    <section aria-labelledby="t-extras">
      <h2 id="t-extras">Material, agendas y clientes</h2>
      <app-pestanas [opciones]="opciones" etiqueta="Material, agendas y clientes" variante="subrayado" [(seleccionada)]="pestana">
        @switch (pestana()) {
          @case ('agendas') { <app-agendas-marca [marca]="marca()" /> }
          @case ('clientes') { <app-clientes-marca [marca]="marca()" /> }
          @default { <app-material-marca [marca]="marca()" /> }
        }
      </app-pestanas>
    </section>
  `,
  styles: `
    :host { display: block; margin-top: var(--e-5); }
    h2 { font-size: 1.05rem; margin: 0 0 var(--e-2); }
  `,
})
export class ExtrasMarca {
  readonly marca = input.required<Marca>();

  protected readonly opciones: OpcionPestana[] = [
    { valor: 'material', etiqueta: 'Material' },
    { valor: 'agendas', etiqueta: 'Agendas' },
    { valor: 'clientes', etiqueta: 'Clientes' },
  ];
  protected readonly pestana = signal<string | undefined>('material');
}
