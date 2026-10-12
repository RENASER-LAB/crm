import { ChangeDetectionStrategy, Component, computed, effect, model, signal } from '@angular/core';
import { Tab, TabContent, TabList, TabPanel, Tabs } from '@angular/aria/tabs';
import { Icono, type NombreIcono } from '../../../shared/icono';

/** Las cinco pestañas de la columna izquierda, en su orden. */
export type PestanaFlyer = 'disenos' | 'texto' | 'foto' | 'datos' | 'chat';

export const PESTANAS_FLYER: readonly { id: PestanaFlyer; nombre: string; icono: NombreIcono }[] = [
  { id: 'disenos', nombre: 'Diseños', icono: 'disenos' },
  { id: 'texto', nombre: 'Texto', icono: 'texto' },
  { id: 'foto', nombre: 'Foto', icono: 'imagen' },
  { id: 'datos', nombre: 'Datos', icono: 'ajustes' },
  { id: 'chat', nombre: 'Chat', icono: 'conversaciones' },
];

/** Dónde se recuerda la pestaña mientras dura la sesión de la página. */
export const CLAVE_PESTANA_FLYER = 'crm.flyer.pestana';

const PRIMERA: PestanaFlyer = 'disenos';

function esPestana(v: unknown): v is PestanaFlyer {
  return PESTANAS_FLYER.some((p) => p.id === v);
}

/** La recordada, o null. Sin `sessionStorage` (modo privado, bloqueado…) no hay memoria y ya. */
function leerRecordada(): PestanaFlyer | null {
  try {
    const v = sessionStorage.getItem(CLAVE_PESTANA_FLYER);
    return esPestana(v) ? v : null;
  } catch {
    return null;
  }
}

function recordar(p: PestanaFlyer): void {
  try {
    sessionStorage.setItem(CLAVE_PESTANA_FLYER, p);
  } catch {
    // Sin memoria: la próxima vez abre Diseños.
  }
}

/**
 * Las pestañas de la columna izquierda de la pantalla del flyer (specs/005, T008; FR-102 y FR-107):
 * Diseños, Texto, Foto, Datos y Chat, sobre las de Angular Aria (roles, `aria-selected`, flechas,
 * Inicio y Fin).
 *
 * - **El contenido** lo pone el panel con `ng-content` y un atributo `pestana`:
 *   `<app-editor-contenido pestana="texto" … />`. Los cinco selectores son `[pestana=disenos]`,
 *   `[pestana=texto]`, `[pestana=foto]`, `[pestana=datos]` y `[pestana=chat]`; lo que no lleva
 *   ninguno no se pinta. El atributo es estático: `ng-content` no ve enlaces (`[attr.pestana]`).
 * - **Una abierta a la vez.** Cada panel se pinta la primera vez que se abre y luego se conserva
 *   oculto (`preserveContent`), para no perder lo que se estaba escribiendo al cambiar de pestaña.
 *   Ojo: lo proyectado lo crea siempre el panel padre, aunque su pestaña no se haya abierto nunca.
 * - **El teclado**: las flechas, Inicio y Fin mueven el foco y eligen a la vez (`follow`): abrir
 *   una pestaña no pide nada al servidor, así que no hace falta Enter para confirmar.
 * - **Abrir desde fuera**: `[(abierta)]="pestana"`. El panel hace `pestana.set('texto')` y se abre
 *   Texto («Corregir a mano»); al elegir otra, `pestana` la sigue. Si el panel la empieza en
 *   `undefined`, se abre la recordada, o Diseños.
 * - **La memoria** es `sessionStorage`: dura lo que la pestaña del navegador, también al recargar,
 *   y es la misma para todas las campañas.
 * - **El alto**: el componente llena el alto que le da la rejilla y solo se desplaza el panel
 *   abierto, por dentro; la página no (FR-102).
 */
@Component({
  selector: 'app-pestanas-flyer',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Tabs, TabList, Tab, TabPanel, TabContent, Icono],
  template: `
    <div ngTabs class="pestanas">
      <ul
        ngTabList
        class="lista"
        aria-label="Herramientas del flyer"
        orientation="vertical"
        selectionMode="follow"
        [selectedTab]="elegida()"
        (selectedTabChange)="elegir($event)"
      >
        @for (p of pestanas; track p.id) {
          <li ngTab [value]="p.id" class="pestana">
            <app-icono [nombre]="p.icono" />
            <span>{{ p.nombre }}</span>
          </li>
        }
      </ul>
      <!-- Cinco paneles a mano: el select de ng-content tiene que ser estático. -->
      <div ngTabPanel value="disenos" class="panel" [preserveContent]="true">
        <ng-template ngTabContent><ng-content select="[pestana=disenos]" /></ng-template>
      </div>
      <div ngTabPanel value="texto" class="panel" [preserveContent]="true">
        <ng-template ngTabContent><ng-content select="[pestana=texto]" /></ng-template>
      </div>
      <div ngTabPanel value="foto" class="panel" [preserveContent]="true">
        <ng-template ngTabContent><ng-content select="[pestana=foto]" /></ng-template>
      </div>
      <div ngTabPanel value="datos" class="panel" [preserveContent]="true">
        <ng-template ngTabContent><ng-content select="[pestana=datos]" /></ng-template>
      </div>
      <div ngTabPanel value="chat" class="panel" [preserveContent]="true">
        <ng-template ngTabContent><ng-content select="[pestana=chat]" /></ng-template>
      </div>
    </div>
  `,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      height: 100%;
      min-height: 0;
      min-width: 0;
    }
    /*
     * Tipo Canva (revisión T013 del dueño, 12/10): un carril de iconos con su nombre debajo a la
     * izquierda, y al lado el panel de la herramienta abierta. Las flechas arriba y abajo cambian de
     * herramienta (orientation="vertical").
     */
    .pestanas {
      display: grid;
      grid-template-columns: 4.75rem minmax(0, 1fr);
      flex: 1 1 auto;
      min-height: 0;
    }
    .lista {
      grid-row: 1 / span 5;
      display: flex;
      flex-direction: column;
      gap: var(--e-1);
      margin: 0;
      padding: var(--e-2) var(--e-1);
      list-style: none;
      border-right: 1px solid var(--borde);
      background: var(--superficie-2);
      overflow-y: auto;
      overflow-x: hidden;
      scrollbar-width: thin;
    }
    .pestana {
      display: flex;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      gap: var(--e-1);
      min-height: 4rem;
      padding: var(--e-2) var(--e-1);
      border-radius: var(--r-md);
      font-size: var(--fs-xs);
      font-weight: 550;
      color: var(--texto-sec);
      text-align: center;
      cursor: pointer;
      user-select: none;
      app-icono {
        width: 1.5rem;
        height: 1.5rem;
      }
      &:hover {
        color: var(--texto);
        background: var(--superficie);
      }
      &[aria-selected='true'] {
        color: var(--acento-texto);
        background: var(--acento-suave);
      }
      &:focus-visible {
        outline: 2px solid var(--acento);
        outline-offset: -2px;
      }
    }
    .panel {
      grid-column: 2;
      grid-row: 1 / span 5;
      min-height: 0;
      overflow: auto;
      overscroll-behavior: contain;
      padding: var(--e-4);
      background: var(--superficie);
      &[inert] {
        display: none;
      }
      &:focus-visible {
        outline: 2px solid var(--acento);
        outline-offset: -2px;
      }
    }
    /*
     * Una sola superficie (decisión del dueño, 12/10: «simple y fácil»). Las piezas de la 003 traen su
     * tarjeta y su título; dentro de una pestaña sobran: la pestaña ya es el marco y su nombre el
     * título. El título se queda para el lector de pantalla.
     */
    .panel ::ng-deep .card.seccion {
      padding: 0;
      margin: 0;
      border: 0;
      border-radius: 0;
      background: transparent;
      box-shadow: none;
      overflow: visible;
    }
    .panel ::ng-deep .card.seccion > h2:first-child {
      position: absolute;
      width: 1px;
      height: 1px;
      padding: 0;
      margin: -1px;
      overflow: hidden;
      clip-path: inset(50%);
      white-space: nowrap;
    }
  `,
})
export class PestanasFlyer {
  /**
   * La pestaña abierta, de ida y vuelta: el panel la cambia desde fuera y la lee cuando el usuario
   * elige otra. `undefined`: la recordada de esta sesión, o Diseños.
   */
  readonly abierta = model<PestanaFlyer | undefined>(undefined);

  protected readonly pestanas = PESTANAS_FLYER;
  private readonly recordada = signal(leerRecordada() ?? PRIMERA);
  protected readonly elegida = computed(() => this.abierta() ?? this.recordada());

  constructor() {
    // Se recuerda también la que se abre desde fuera: si se recarga, vuelve donde estaba.
    effect(() => recordar(this.elegida()));
  }

  protected elegir(v: unknown): void {
    if (esPestana(v) && v !== this.elegida()) {
      this.abierta.set(v);
    }
  }
}
