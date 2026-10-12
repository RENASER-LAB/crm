import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  input,
  model,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { FORMATOS } from './descarga';
import type { FormatoFlyer } from './plantilla';

let siguienteId = 0;

/**
 * La barra de arriba de la pantalla del flyer (specs/005, T005; FR-101, FR-104 y FR-105): el nombre de
 * la campaña, el formato que se ve, «Descargar» y el costo de IA.
 *
 * - **El formato** son tres radios nativos con el mismo `name`: el navegador ya mueve la selección con
 *   las flechas y Tab entra y sale del grupo de una vez.
 * - **«Descargar»** baja el formato que se ve. A su lado, «Otros formatos» despliega los otros dos y
 *   «Los tres». Escape lo cierra y devuelve el foco al botón que lo abrió.
 * - **Desactivada**, el motivo se lee a la vista junto al botón, no solo en un `title` (FR-105). Una
 *   campaña archivada sí se descarga: solo se avisa de que no se puede cambiar.
 *
 * No sabe nada de versiones ni de la API: el panel le pasa lo que pinta y escucha `descargar`. El
 * estado del guardado y deshacer llegan en T029.
 */
@Component({
  selector: 'app-barra-flyer',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '(document:click)': 'fuera($event)' },
  template: `
    <div class="barra">
      <div class="titulo">
        <span class="campana">{{ campana() }}</span>
        @if (archivada()) {
          <span class="archivada">Archivada: se ve y se descarga, no se cambia</span>
        }
        <span class="costo">{{ costo() }}</span>
      </div>

      <fieldset class="formatos">
        <legend class="sr-only">Formato</legend>
        @for (f of formatos; track f.id) {
          <label class="formato" [class.elegido]="formato() === f.id">
            <input
              type="radio"
              [name]="nombreGrupo"
              [value]="f.id"
              [checked]="formato() === f.id"
              (change)="formato.set(f.id)"
            />
            <span>{{ f.nombre }}</span>
            <small>{{ f.medidas }}</small>
          </label>
        }
      </fieldset>

      <div class="descarga">
        <div class="grupo">
          <button
            type="button"
            class="primary"
            [disabled]="desactivada()"
            [attr.aria-describedby]="bloqueo() ? idMotivo : null"
            (click)="bajar([formato()])"
          >
            {{ ocupada() ? 'Descargando…' : 'Descargar ' + nombreDe(formato()) }}
          </button>
          <button
            #abrir
            type="button"
            class="mas"
            [disabled]="desactivada()"
            [attr.aria-expanded]="abierto()"
            [attr.aria-controls]="idMenu"
            (click)="alternar()"
          >
            Otros formatos
          </button>
        </div>
        @if (abierto()) {
          <div
            class="menu"
            [id]="idMenu"
            role="group"
            aria-label="Otros formatos"
            (keydown.escape)="cerrar(true)"
          >
            @for (f of otros(); track f.id) {
              <button type="button" (click)="bajar([f.id])">
                {{ f.nombre }} <small>{{ f.medidas }}</small>
              </button>
            }
            <button type="button" (click)="bajar(todos)">Los tres</button>
          </div>
        }
        @if (bloqueo(); as b) {
          <p class="motivo" [id]="idMotivo">{{ b }}</p>
        }
      </div>
    </div>
  `,
  styles: `
    :host {
      display: block;
    }
    .barra {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--e-3) var(--e-4);
    }
    /*
     * Dos líneas finas (FR-102): arriba el nombre, «archivada» y el costo, sin partirse (lo que no cabe
     * se corta con «…»); debajo el formato, «Descargar» y su motivo.
     */
    .titulo {
      display: flex;
      align-items: baseline;
      gap: var(--e-3);
      min-width: 0;
      flex: 1 1 100%;
      white-space: nowrap;
      overflow: hidden;
      > * {
        overflow: hidden;
        text-overflow: ellipsis;
      }
    }
    .campana {
      flex: 0 1 auto;
      font-size: var(--fs-md);
      font-weight: 650;
    }
    .archivada {
      font-size: var(--fs-xs);
      color: var(--texto-sec);
    }
    .formatos {
      display: inline-flex;
      margin: 0;
      padding: 0;
      border: 1px solid var(--borde-fuerte);
      border-radius: var(--r-sm);
      overflow: hidden;
    }
    .formato {
      position: relative;
      display: inline-flex;
      align-items: baseline;
      gap: var(--e-1);
      min-height: 2.5rem;
      padding: 0.45rem 0.85rem;
      font-size: var(--fs-sm);
      font-weight: 550;
      cursor: pointer;
      & + & {
        border-left: 1px solid var(--borde-fuerte);
      }
      small {
        font-size: var(--fs-xs);
        font-weight: 400;
        color: var(--texto-sec);
      }
      /* Las medidas solo donde sobra ancho; en el menú de descarga se ven siempre. */
      @media (max-width: 100rem) {
        small {
          display: none;
        }
      }
      &.elegido {
        background: var(--acento-suave);
        color: var(--acento-texto);
      }
      &:has(input:focus-visible) {
        outline: 2px solid var(--acento);
        outline-offset: -2px;
      }
    }
    .formato input {
      position: absolute;
      opacity: 0;
      inset: 0;
      margin: 0;
      cursor: pointer;
    }
    /* El motivo va al lado de los botones, no debajo: la barra se queda en una fila (FR-102). */
    .descarga {
      position: relative;
      display: flex;
      align-items: center;
      gap: var(--e-1) var(--e-3);
      /* Se encoge el motivo antes que saltar de línea: la base es la de los dos botones. */
      flex: 1 1 20rem;
      min-width: 0;
    }
    .grupo {
      flex: none;
      display: inline-flex;
      gap: var(--e-1);
    }
    .menu {
      position: absolute;
      top: calc(100% + var(--e-1));
      right: 0;
      z-index: 5;
      display: flex;
      flex-direction: column;
      min-width: 14rem;
      padding: var(--e-1);
      border: 1px solid var(--borde);
      border-radius: var(--r-md);
      background: var(--superficie);
      box-shadow: var(--sombra-2);
      button {
        justify-content: flex-start;
        border: 0;
        text-align: left;
      }
      small {
        color: var(--texto-sec);
        font-weight: 400;
      }
    }
    .motivo {
      flex: 1 1 auto;
      min-width: 0;
      margin: 0;
      max-width: 24rem;
      font-size: var(--fs-xs);
      color: var(--texto-sec);
    }
    .costo {
      font-size: var(--fs-xs);
      color: var(--texto-sec);
    }
    .sr-only {
      position: absolute;
      width: 1px;
      height: 1px;
      padding: 0;
      margin: -1px;
      overflow: hidden;
      clip-path: inset(50%);
      white-space: nowrap;
    }
    @media (pointer: coarse), (max-width: 40rem) {
      .formato {
        min-height: 2.75rem;
      }
    }
  `,
})
export class BarraFlyer {
  /** El nombre de la campaña. */
  readonly campana = input('');
  /** El formato que se ve en el lienzo. */
  readonly formato = model<FormatoFlyer>('vertical');
  /** Por qué no se puede descargar, o null (FR-105). */
  readonly bloqueo = input<string | null>(null);
  /** El costo de IA ya escrito para leer (`costoLegible`), que nunca dice «0» si no se sabe. */
  readonly costo = input('');
  /** Mientras baja una descarga. */
  readonly ocupada = input(false);
  readonly archivada = input(false);

  /** Los formatos que se piden; el panel compone y guarda cada PNG. */
  readonly descargar = output<FormatoFlyer[]>();

  protected readonly formatos = FORMATOS;
  protected readonly todos: FormatoFlyer[] = FORMATOS.map((f) => f.id);
  private readonly id = ++siguienteId;
  protected readonly nombreGrupo = `formato-flyer-${this.id}`;
  protected readonly idMenu = `descargas-flyer-${this.id}`;
  protected readonly idMotivo = `motivo-descarga-${this.id}`;

  protected readonly abierto = signal(false);
  protected readonly desactivada = computed(() => !!this.bloqueo() || this.ocupada());
  protected readonly otros = computed(() => FORMATOS.filter((f) => f.id !== this.formato()));

  private readonly botonOtros = viewChild.required<ElementRef<HTMLElement>>('abrir');

  protected nombreDe(f: FormatoFlyer): string {
    return FORMATOS.find((x) => x.id === f)?.nombre ?? f;
  }

  protected alternar(): void {
    this.abierto.update((a) => !a);
  }

  protected cerrar(devolverFoco = false): void {
    if (!this.abierto()) {
      return;
    }
    this.abierto.set(false);
    if (devolverFoco) {
      this.botonOtros().nativeElement.focus();
    }
  }

  protected bajar(formatos: FormatoFlyer[]): void {
    this.abierto.set(false);
    if (!this.desactivada()) {
      this.descargar.emit(formatos);
    }
  }

  /** Un clic fuera de la descarga cierra el menú. */
  protected fuera(e: MouseEvent): void {
    const descarga = this.botonOtros().nativeElement.closest('.descarga');
    if (this.abierto() && descarga && !descarga.contains(e.target as Node)) {
      this.abierto.set(false);
    }
  }
}
