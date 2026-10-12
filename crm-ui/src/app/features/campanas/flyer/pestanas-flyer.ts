import { ChangeDetectionStrategy, Component, computed, effect, model, signal } from '@angular/core';
import { Tab, TabContent, TabList, TabPanel, Tabs } from '@angular/aria/tabs';

/** Las cinco pestañas de la columna izquierda, en su orden. */
export type PestanaFlyer = 'disenos' | 'texto' | 'foto' | 'datos' | 'chat';

export const PESTANAS_FLYER: readonly { id: PestanaFlyer; nombre: string }[] = [
  { id: 'disenos', nombre: 'Diseños' },
  { id: 'texto', nombre: 'Texto' },
  { id: 'foto', nombre: 'Foto' },
  { id: 'datos', nombre: 'Datos' },
  { id: 'chat', nombre: 'Chat' },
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
  imports: [Tabs, TabList, Tab, TabPanel, TabContent],
  template: `
    <div ngTabs class="pestanas">
      <ul
        ngTabList
        class="lista"
        aria-label="Herramientas del flyer"
        selectionMode="follow"
        [selectedTab]="elegida()"
        (selectedTabChange)="elegir($event)"
      >
        @for (p of pestanas; track p.id) {
          <li ngTab [value]="p.id" class="pestana">{{ p.nombre }}</li>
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
    .pestanas {
      display: flex;
      flex-direction: column;
      flex: 1 1 auto;
      min-height: 0;
    }
    .lista {
      display: flex;
      flex: none;
      gap: var(--e-1);
      margin: 0;
      padding: 0;
      list-style: none;
      border-bottom: 1px solid var(--borde);
      /* Solo en horizontal: con overflow-x a secas salía una barra vertical por el borde de 1 px. */
      overflow-x: auto;
      overflow-y: hidden;
      scrollbar-width: thin;
    }
    .pestana {
      display: inline-flex;
      flex: 1 0 auto;
      align-items: center;
      justify-content: center;
      min-height: 2.5rem;
      padding: 0 var(--e-3);
      margin-bottom: -1px;
      border-bottom: 2px solid transparent;
      border-radius: var(--r-sm) var(--r-sm) 0 0;
      font-size: var(--fs-sm);
      font-weight: 550;
      color: var(--texto-sec);
      white-space: nowrap;
      cursor: pointer;
      user-select: none;
      &:hover {
        color: var(--texto);
      }
      &[aria-selected='true'] {
        color: var(--acento-texto);
        border-bottom-color: var(--acento);
        background: var(--acento-suave);
      }
      &:focus-visible {
        outline: 2px solid var(--acento);
        outline-offset: -2px;
      }
    }
    .panel {
      flex: 1 1 auto;
      min-height: 0;
      overflow: auto;
      overscroll-behavior: contain;
      padding: var(--e-4) var(--e-1) var(--e-4) 0;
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
    @media (pointer: coarse) {
      .pestana {
        min-height: 2.75rem;
      }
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
