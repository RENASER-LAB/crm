import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, input, model } from '@angular/core';
import { Tab, TabContent, TabList, TabPanel, Tabs } from '@angular/aria/tabs';
import { Contador, TipoContador } from './contador';

/**
 * Pestañas del rediseño (specs/004), sobre las de Angular Aria: navegación con flechas, Inicio y
 * Fin, y los roles y atributos ARIA. Dos aspectos, los de las capturas de referencia:
 *
 * - `pildora`: los filtros de la bandeja («Todas 243», «No leídas 12»…), con la activa rellena;
 * - `subrayado`: las secciones de una ficha («Detalles», «Historial»).
 *
 * El contenido (la lista, la ficha…) entra una sola vez y se pinta en el panel de la pestaña
 * elegida. La selección es explícita (Enter o Espacio), no al mover el foco: así recorrer las
 * pestañas con las flechas no lanza una petición por cada una.
 */

export interface OpcionPestana {
  valor: string;
  etiqueta: string;
  /** Cuántos hay. Nulo o 0: sin contador. */
  contador?: number | null;
  tipoContador?: TipoContador;
}

export type VariantePestanas = 'pildora' | 'subrayado';

@Component({
  selector: 'app-pestanas',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Tabs, TabList, Tab, TabPanel, TabContent, Contador, NgTemplateOutlet],
  host: { '[class]': 'variante()' },
  template: `
    <div ngTabs>
      <ul ngTabList class="lista" [(selectedTab)]="seleccionada" selectionMode="explicit"
          [attr.aria-label]="etiqueta()">
        @for (o of opciones(); track o.valor) {
          <li ngTab [value]="o.valor" class="pestana">
            <!-- El espacio no se ve (lo pone el gap), pero separa la etiqueta del número para el
                 lector de pantalla: «Todas 243», no «Todas243». -->
            <span>{{ o.etiqueta }}</span>{{ ' ' }}<app-contador [valor]="o.contador" [tipo]="o.tipoContador ?? 'neutro'" />
          </li>
        }
      </ul>
      @for (o of opciones(); track o.valor) {
        <div ngTabPanel [value]="o.valor" class="panel">
          <!-- Aria exige ngTabContent. El @if mueve el contenido, que entra una sola vez, al panel elegido. -->
          <ng-template ngTabContent>
            @if (o.valor === seleccionada()) {
              <ng-container [ngTemplateOutlet]="contenido" />
            }
          </ng-template>
        </div>
      }
    </div>
    <ng-template #contenido><ng-content /></ng-template>
  `,
  styles: `
    :host { display: block; min-width: 0; }
    .lista {
      display: flex;
      gap: var(--e-2);
      margin: 0 0 var(--e-4);
      padding: 0;
      list-style: none;
      overflow-x: auto;
      scrollbar-width: thin;
    }
    .pestana {
      display: inline-flex;
      align-items: center;
      gap: var(--e-2);
      min-height: 2.5rem;
      padding: 0 var(--e-4);
      font-size: var(--fs-sm);
      font-weight: 550;
      color: var(--texto-sec);
      white-space: nowrap;
      cursor: pointer;
      user-select: none;
    }
    .pestana:focus-visible { outline: 2px solid var(--acento); outline-offset: 2px; }
    .panel[inert] { display: none; }

    :host(.pildora) .pestana {
      border: 1px solid var(--borde);
      border-radius: var(--r-full);
      background: var(--superficie);
    }
    :host(.pildora) .pestana:hover { border-color: var(--borde-fuerte); color: var(--texto); }
    :host(.pildora) .pestana[aria-selected='true'] {
      background: var(--acento);
      border-color: var(--acento);
      color: var(--sobre-acento);
    }

    :host(.subrayado) .lista { gap: var(--e-4); border-bottom: 1px solid var(--borde); }
    :host(.subrayado) .pestana { padding: 0; border-bottom: 2px solid transparent; margin-bottom: -1px; }
    :host(.subrayado) .pestana:hover { color: var(--texto); }
    :host(.subrayado) .pestana[aria-selected='true'] { color: var(--acento-texto); border-bottom-color: var(--acento); }

    @media (pointer: coarse) { .pestana { min-height: 2.75rem; } }
  `,
})
export class Pestanas {
  readonly opciones = input.required<readonly OpcionPestana[]>();
  /** Qué agrupan, para lectores de pantalla: «Filtrar conversaciones». */
  readonly etiqueta = input.required<string>();
  readonly variante = input<VariantePestanas>('pildora');
  readonly seleccionada = model<string | undefined>(undefined);
}
