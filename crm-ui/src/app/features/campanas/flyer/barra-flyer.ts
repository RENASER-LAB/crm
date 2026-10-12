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
import type { EstadoGuardado } from './editor-maquetacion';
import type { FormatoFlyer } from './plantilla';

let siguienteId = 0;

/** Lo que dice la barra del guardado, sin jerga (FR-113). */
const TEXTOS_GUARDADO: Record<EstadoGuardado, string> = {
  GUARDADO: 'Guardado',
  GUARDANDO: 'Guardando…',
  SIN_GUARDAR: 'Sin guardar',
  CONFLICTO: 'Otra persona la cambió',
};

/**
 * La barra de arriba de la pantalla del flyer (specs/005, T005; FR-101, FR-104 y FR-105), tipo Canva
 * desde la revisión del dueño del 12/10: a la izquierda el nombre de la campaña con su costo de IA, y a
 * la derecha el formato y «Descargar», que es el botón más visible de la pantalla.
 *
 * - **El formato** es un `<select>` nativo con su etiqueta: el teclado y el lector de pantalla ya
 *   saben usarlo, y ocupa poco.
 * - **«Descargar»** baja el formato que se ve. La flecha de al lado despliega los otros dos y «Los
 *   tres formatos». Escape lo cierra y devuelve el foco a la flecha, también al elegir una opción;
 *   salir con Tab lo cierra. Mientras descarga, los dos botones siguen enfocables (`aria-disabled`).
 * - **Desactivada**, el motivo se lee a la vista junto al botón, no solo en un `title` (FR-105). Una
 *   campaña archivada sí se descarga: solo se avisa de que no se puede cambiar.
 *
 * - **La maquetación** (specs/005, T029; FR-113 y FR-114): el estado del guardado («Guardado»,
 *   «Guardando…», «Sin guardar» con «Reintentar», o que otra persona la cambió) y «Deshacer» y
 *   «Rehacer». Solo se ven con una versión abierta que se puede cambiar.
 * - **El recordatorio de la descarga**: con avisos de maquetación, «Descargar» recuerda que el flyer
 *   sale tal como se ve, una vez por descarga y sin pedir confirmación (FR-116).
 *
 * No sabe nada de versiones ni de la API: el panel le pasa lo que pinta y escucha `descargar`,
 * `deshacer`, `rehacer` y `reintentar`.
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

      @if (guardado(); as g) {
        <div class="edicion" role="group" aria-label="Maquetación">
          <!--
            Mientras guarda, el estado no se anuncia (aria-busy): así cada cambio no dice «Guardando…»
            y «Guardado», solo «Guardado» al final (T035).
          -->
          <span
            class="guardado"
            role="status"
            [attr.data-estado]="g"
            [attr.aria-busy]="g === 'GUARDANDO' || null"
          >
            <span class="punto" aria-hidden="true"></span>{{ textoGuardado() }}
          </span>
          @if (g === 'SIN_GUARDAR') {
            <button type="button" class="reintentar" (click)="reintentar.emit()">Reintentar</button>
          }
          <button
            type="button"
            class="paso"
            data-paso="deshacer"
            [attr.aria-disabled]="!puedeDeshacer() || null"
            aria-keyshortcuts="Control+Z"
            title="Deshacer (Ctrl + Z)"
            (click)="puedeDeshacer() && deshacer.emit()"
          >
            <span class="sr-only">Deshacer</span>
          </button>
          <button
            type="button"
            class="paso"
            data-paso="rehacer"
            [attr.aria-disabled]="!puedeRehacer() || null"
            aria-keyshortcuts="Control+Shift+Z Control+Y"
            title="Rehacer (Ctrl + Mayús + Z)"
            (click)="puedeRehacer() && rehacer.emit()"
          >
            <span class="sr-only">Rehacer</span>
          </button>
        </div>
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

      <div class="descarga" (keydown.escape)="cerrar(true)" (focusout)="salir($event)">
        <div class="grupo">
          <button
            type="button"
            class="primary bajar"
            [disabled]="!!bloqueo()"
            [attr.aria-disabled]="ocupada() || null"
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
            [disabled]="!!bloqueo()"
            [attr.aria-disabled]="ocupada() || null"
            [attr.aria-expanded]="abierto()"
            [attr.aria-controls]="idMenu"
            (click)="alternar()"
          >
            <span aria-hidden="true">▾</span>
          </button>
        </div>
        @if (abierto()) {
          <div class="menu" [id]="idMenu" role="group" aria-label="Otros formatos">
            @for (f of otros(); track f.id) {
              <button type="button" (click)="bajar([f.id], true)">
                {{ f.nombre }} <small>{{ f.medidas }}</small>
              </button>
            }
            <button type="button" (click)="bajar(todos, true)">Los tres formatos</button>
          </div>
        }
      </div>

      @if (recordatorio(); as r) {
        <p class="recordatorio" role="status">{{ r }}</p>
      }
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
      gap: var(--e-2) var(--e-4);
    }
    /* Base 0: el nombre toma lo que sobra y nunca empuja a la línea de abajo lo de la derecha. */
    .titulo {
      display: flex;
      flex-direction: column;
      flex: 1 1 0;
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
    .edicion {
      display: inline-flex;
      align-items: center;
      gap: var(--e-2);
      flex: none;
    }
    .guardado {
      display: inline-flex;
      align-items: center;
      gap: var(--e-2);
      min-width: 7.5rem;
      font-size: var(--fs-xs);
      font-weight: 600;
      color: var(--texto-sec);
      white-space: nowrap;
    }
    .punto {
      width: 0.625rem;
      height: 0.625rem;
      flex: none;
      border-radius: var(--r-full);
      background: var(--c-400);
    }
    .guardado[data-estado='GUARDADO'] .punto {
      background: var(--puerta-ok);
    }
    .guardado[data-estado='GUARDANDO'] .punto {
      background: var(--puerta-warn);
    }
    .guardado[data-estado='SIN_GUARDAR'],
    .guardado[data-estado='CONFLICTO'] {
      color: var(--mal-texto);
      .punto {
        background: var(--puerta-bad);
      }
    }
    /*
     * Deshacer y rehacer, solo con su flecha (tipo Canva): así la barra cabe en una línea en
     * 1366 × 768. El nombre lo lee el lector de pantalla, y con el ratón sale en el «title».
     */
    .paso {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      min-width: 2.5rem;
      padding-inline: var(--e-2);
    }
    /* La flecha es decoración: con «/ ''» el lector de pantalla no la lee dos veces. */
    .paso::before {
      font-size: var(--fs-xl);
      line-height: 1;
    }
    .sr-only {
      position: absolute;
      width: 1px;
      height: 1px;
      overflow: hidden;
      clip-path: inset(50%);
      white-space: nowrap;
    }
    .paso[data-paso='deshacer']::before {
      content: '↶' / '';
    }
    .paso[data-paso='rehacer']::before {
      content: '↷' / '';
    }
    .recordatorio {
      flex: 1 1 100%;
      margin: 0;
      padding: var(--e-2) var(--e-3);
      border-radius: var(--r-sm);
      font-size: var(--fs-xs);
      background: var(--aviso-fondo);
      color: var(--aviso-texto);
      text-align: right;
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
    /*
     * Ocupados con aria-disabled y no disabled (T035): el foco se queda en el botón mientras dura la
     * descarga, o tras deshacer el último paso, en vez de perderse. Se ven como desactivados.
     */
    button[aria-disabled='true'] {
      opacity: 0.45;
      cursor: default;
      pointer-events: none;
    }
    @media (pointer: coarse), (max-width: 40rem) {
      .formato select,
      .mas,
      .paso,
      .reintentar {
        min-height: 2.75rem;
        min-width: 2.75rem;
      }
    }
    /* Por debajo de 64rem la barra se parte: primero el nombre, debajo el formato y «Descargar». */
    @media (max-width: 64rem) {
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
  /** El estado del guardado de la maquetación (FR-113), o null si no hay nada que cambiar. */
  readonly guardado = input<EstadoGuardado | null>(null);
  readonly puedeDeshacer = input(false);
  readonly puedeRehacer = input(false);
  /** «Sale tal como se ve, con 2 avisos de maquetación.»: lo dice el panel al descargar. */
  readonly recordatorio = input<string | null>(null);

  /** Los formatos que se piden; el panel compone y guarda cada PNG. */
  readonly descargar = output<FormatoFlyer[]>();
  /** Deshacer o rehacer un paso de la maquetación (FR-114). */
  readonly deshacer = output<void>();
  readonly rehacer = output<void>();
  /** Volver a intentar el guardado que falló. */
  readonly reintentar = output<void>();

  protected readonly formatos = FORMATOS;
  protected readonly todos: FormatoFlyer[] = FORMATOS.map((f) => f.id);
  private readonly id = ++siguienteId;
  protected readonly idMenu = `descargas-flyer-${this.id}`;
  protected readonly idMotivo = `motivo-descarga-${this.id}`;

  protected readonly abierto = signal(false);
  protected readonly desactivada = computed(() => !!this.bloqueo() || this.ocupada());
  protected readonly otros = computed(() => FORMATOS.filter((f) => f.id !== this.formato()));
  protected readonly textoGuardado = computed(() => TEXTOS_GUARDADO[this.guardado() ?? 'GUARDADO']);

  private readonly botonOtros = viewChild.required<ElementRef<HTMLElement>>('abrir');

  protected elegir(e: Event): void {
    this.formato.set((e.target as HTMLSelectElement).value as FormatoFlyer);
  }

  protected alternar(): void {
    if (!this.desactivada()) {
      this.abierto.update((a) => !a);
    }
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

  /**
   * Pide los formatos. Desde el menú, el menú se cierra y el foco vuelve a la flecha, que sigue en la
   * página (desactivada con `aria-disabled` mientras descarga): no se pierde con la opción que se va.
   */
  protected bajar(formatos: FormatoFlyer[], desdeMenu = false): void {
    if (desdeMenu) {
      this.cerrar(true);
    } else {
      this.abierto.set(false);
    }
    if (!this.desactivada()) {
      this.descargar.emit(formatos);
    }
  }

  /** Si el foco sale de la descarga con Tab, el menú se cierra: no se queda abierto tapando nada. */
  protected salir(e: FocusEvent): void {
    const destino = e.relatedTarget as Node | null;
    const descarga = e.currentTarget as HTMLElement;
    if (destino && !descarga.contains(destino)) {
      this.abierto.set(false);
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
