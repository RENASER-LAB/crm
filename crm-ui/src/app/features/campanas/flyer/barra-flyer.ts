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
import { Icono } from '../../../shared/icono';
import { FORMATOS } from './descarga';
import type { FormatoFlyer } from './plantilla';

let siguienteId = 0;

/**
 * La barra de arriba de la pantalla del flyer (specs/005, T005; FR-101, FR-104 y FR-105), tipo Canva
 * desde la revisión del dueño del 12/10: a la izquierda el nombre de la campaña con su costo de IA, y a
 * la derecha el formato y «Descargar», que es el botón más visible de la pantalla.
 *
 * - **El formato** es un `<select>` nativo con su etiqueta: el teclado y el lector de pantalla ya
 *   saben usarlo, y ocupa poco.
 * - **«Descargar»** baja el formato que se ve. La flecha de al lado despliega los otros dos y «Los
 *   tres formatos». Escape lo cierra y devuelve el foco a la flecha.
 * - **Desactivada**, el motivo se lee a la vista junto al botón, no solo en un `title` (FR-105). Una
 *   campaña archivada sí se descarga: solo se avisa de que no se puede cambiar.
 *
 * No sabe nada de versiones ni de la API: el panel le pasa lo que pinta y escucha `descargar`. El
 * estado del guardado y deshacer llegan en T029.
 */
@Component({
  selector: 'app-barra-flyer',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Icono],
  host: { '(document:click)': 'fuera($event)' },
  template: `
    <div class="barra">
      <div class="titulo">
        <span class="campana">{{ campana() }}</span>
        <span class="meta">
          @if (archivada()) {
            <span class="archivada">Archivada: se ve y se descarga, no se cambia</span>
          }
          <span class="costo">{{ costo() }}</span>
        </span>
      </div>

      @if (bloqueo(); as b) {
        <p class="motivo" [id]="idMotivo">{{ b }}</p>
      }

      <label class="formato">
        <span>Formato</span>
        <select [value]="formato()" (change)="elegir($event)">
          @for (f of formatos; track f.id) {
            <option [value]="f.id" [selected]="formato() === f.id">
              {{ f.nombre }} · {{ f.medidas }}
            </option>
          }
        </select>
      </label>

      <div class="descarga">
        <div class="grupo">
          <button
            type="button"
            class="primary bajar"
            [disabled]="desactivada()"
            [attr.aria-describedby]="bloqueo() ? idMotivo : null"
            (click)="bajar([formato()])"
          >
            <app-icono nombre="descargar" />
            {{ ocupada() ? 'Descargando…' : 'Descargar' }}
          </button>
          <button
            #abrir
            type="button"
            class="primary mas"
            aria-label="Otros formatos"
            [disabled]="desactivada()"
            [attr.aria-expanded]="abierto()"
            [attr.aria-controls]="idMenu"
            (click)="alternar()"
          >
            <span aria-hidden="true">▾</span>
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
            <button type="button" (click)="bajar(todos)">Los tres formatos</button>
          </div>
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
      align-items: center;
      gap: var(--e-2) var(--e-4);
    }
    .titulo {
      display: flex;
      flex-direction: column;
      flex: 1 1 auto;
      min-width: 0;
      > * {
        overflow: hidden;
        text-overflow: ellipsis;
        white-space: nowrap;
      }
    }
    .campana {
      font-size: var(--fs-md);
      font-weight: 650;
    }
    .meta {
      display: flex;
      gap: var(--e-3);
      font-size: var(--fs-xs);
      color: var(--texto-sec);
    }
    .motivo {
      flex: 0 1 20rem;
      margin: 0;
      font-size: var(--fs-xs);
      color: var(--texto-sec);
      text-align: right;
    }
    .formato {
      display: inline-flex;
      align-items: center;
      gap: var(--e-2);
      flex: none;
      font-size: var(--fs-sm);
      font-weight: 550;
      color: var(--texto-sec);
      select {
        min-height: 2.5rem;
        font-size: var(--fs-sm);
      }
    }
    .descarga {
      position: relative;
      flex: none;
    }
    .grupo {
      display: inline-flex;
    }
    .bajar {
      display: inline-flex;
      align-items: center;
      gap: var(--e-2);
      border-start-end-radius: 0;
      border-end-end-radius: 0;
      app-icono {
        width: 1.15rem;
        height: 1.15rem;
      }
    }
    .mas {
      min-width: 2.5rem;
      padding-inline: var(--e-2);
      border-start-start-radius: 0;
      border-end-start-radius: 0;
      border-left: 1px solid color-mix(in srgb, currentColor 30%, transparent);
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
    @media (pointer: coarse), (max-width: 40rem) {
      .formato select,
      .mas {
        min-height: 2.75rem;
      }
    }
    /* Por debajo de 64rem la barra se parte: primero el nombre, debajo el formato y «Descargar». */
    @media (max-width: 64rem) {
      .barra {
        flex-wrap: wrap;
      }
      .titulo {
        flex-basis: 100%;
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
  protected readonly idMenu = `descargas-flyer-${this.id}`;
  protected readonly idMotivo = `motivo-descarga-${this.id}`;

  protected readonly abierto = signal(false);
  protected readonly desactivada = computed(() => !!this.bloqueo() || this.ocupada());
  protected readonly otros = computed(() => FORMATOS.filter((f) => f.id !== this.formato()));

  private readonly botonOtros = viewChild.required<ElementRef<HTMLElement>>('abrir');

  protected elegir(e: Event): void {
    this.formato.set((e.target as HTMLSelectElement).value as FormatoFlyer);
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
