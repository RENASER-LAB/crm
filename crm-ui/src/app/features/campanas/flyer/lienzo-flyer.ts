import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import type { SafeHtml } from '@angular/platform-browser';
import type { FlyerVista, VersionFlyer } from '../../../core/api/models';
import { formatoFechaHora } from '../../../shared/fechas';
import { HallazgosFlyer } from './hallazgos-flyer';
import { disenoParaPlantilla } from './para-plantilla';
import { programaRecortado, type FormatoFlyer } from './plantilla';
import { costoDeVersionLegible, nombreDeAngulo, nombreDeDiseno, type Aviso } from './textos-flyer';

let siguienteId = 0;

/** Lo que pide el lienzo al valorar la versión abierta; el panel llama a `FlyerService.valorar`. */
export interface Valoracion {
  versionId: string;
  veredicto: 'SIRVE' | 'NO_SIRVE';
  /** Solo con «no sirve», y opcional (hasta 300): es lo que aprende el redactor. */
  motivo: string | null;
}

/**
 * El centro de la pantalla del flyer (specs/005, T007; FR-101, FR-104 y FR-105): la versión abierta,
 * grande, con lo que se hace sobre ella.
 *
 * - **La barra de la versión**: su número, su ángulo, su diseño, si está en uso, su origen, su fecha y
 *   su costo. «Descargar PNG» junto al flyer (el formato es el de la barra de arriba) y «Poner en uso»
 *   con la regla de FR-013 de la 003: con hallazgos no se pone en uso, y el motivo se lee junto al
 *   botón. En una campaña archivada solo se ve y se descarga.
 * - **Sin valoración** (decisión del dueño del 12/10, FR-129): «Sirve» y «No sirve» no se ven. Una
 *   versión que ya estaba «no sirve» ofrece «Recuperarla», para no quedar bloqueada sin explicación.
 * - **Los avisos**: los hallazgos (`app-hallazgos-flyer`, que descarta con su motivo) con «Corregir a
 *   mano», los datos cambiados desde la última descarga (FR-028 de la 003), el nombre del evento que
 *   sale cortado (R14 de la 003), la campaña pasada, «El caso» sin caso y el titular que sobra.
 * - **El SVG**, en línea y del tamaño que quepa en el alto y el ancho que quedan: la historia
 *   (1080 × 1920) se ve entera sin desplazar.
 *
 * No guarda estado de la pantalla ni llama a la API (R8): el panel le pasa lo que pinta, escucha
 * `ponerEnUso`, `valorar` (solo para recuperar) y `descargar`, y le devuelve si está ocupado y el aviso
 * de la última acción. Solo descartar un hallazgo lo hace `app-hallazgos-flyer` por dentro, como hoy, y el
 * lienzo reenvía la versión que queda en `cambio`.
 *
 * El SVG llega ya compuesto y marcado como seguro por el panel (`bypassSecurityTrustHtml` sobre la
 * salida de la plantilla, que escapa todo el texto que mete): el lienzo no lo vuelve a tocar.
 */
@Component({
  selector: 'app-lienzo-flyer',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [HallazgosFlyer],
  template: `
    <div class="lado">
      @if (version(); as m) {
        <div class="version">
          <div class="cabecera">
            <h2 class="titulo" id="t-version" tabindex="-1" #titulo>
              v{{ m.numero }} · {{ angulo(m) }} · {{ diseno(m) }}
            </h2>
            <span class="estado" [attr.data-tono]="enUso() ? 'ok' : null">{{
              enUso() ? 'En uso' : 'No está en uso'
            }}</span>
          </div>
          <p class="nota origen">{{ origen(m) }} · {{ fecha(m) }} · {{ costo(m) }}</p>

          <span class="acciones">
            <button
              type="button"
              class="primary descargar"
              (click)="descargar.emit()"
              [disabled]="!!bloqueoDescarga() || descargando()"
              [attr.aria-describedby]="bloqueoDescarga() ? idDescarga : null"
            >
              <svg viewBox="0 0 24 24" aria-hidden="true">
                <path d="M12 4v11m0 0-4.5-4.5M12 15l4.5-4.5M5 19.5h14" />
              </svg>
              {{ descargando() ? 'Descargando…' : 'Descargar PNG' }}
            </button>
            @if (!archivada() && !enUso() && m.veredicto !== 'NO_SIRVE') {
              <button
                type="button"
                (click)="pedirEnUso(m)"
                [disabled]="!!bloqueo() || ocupado()"
                [attr.aria-describedby]="bloqueo() ? idBloqueo : null"
              >
                {{ ocupado() && pedido() === 'enUso' ? 'Poniendo en uso…' : 'Poner en uso' }}
              </button>
            }
          </span>
          @if (bloqueoDescarga(); as b) {
            <p class="nota" [id]="idDescarga">{{ b }}</p>
          }
          @if (!archivada() && !enUso() && m.veredicto !== 'NO_SIRVE' && bloqueo(); as b) {
            <p class="nota" [id]="idBloqueo">{{ b }}</p>
          }

          <!--
            La valoración de la 003 ya no se ve ni se pide (decisión del dueño, 12/10; FR-129). Una
            versión que quedó marcada «no sirve» no se puede poner en uso (FR-014 de la 003): en vez de
            dejarla sin salida, se ofrece recuperarla, que la vuelve a marcar «sirve».
          -->
          @if (!archivada() && m.veredicto === 'NO_SIRVE') {
            <div class="caja aviso descartada">
              <p>Esta versión se descartó antes: no se puede poner en uso.</p>
              <button type="button" (click)="recuperar(m)" [disabled]="ocupado()">
                {{ ocupado() && pedido() === 'recuperar' ? 'Recuperando…' : 'Recuperarla' }}
              </button>
            </div>
          }

          @if (aviso(); as a) {
            <p
              class="caja"
              [class.ok]="a.tono === 'ok'"
              [class.aviso]="a.tono === 'aviso'"
              [class.mal]="a.tono === 'mal'"
              [attr.role]="a.tono === 'ok' ? 'status' : 'alert'"
            >
              {{ a.texto }}
            </p>
          }
        </div>
      }

      <div class="avisos">
        @if (version(); as m) {
          <app-hallazgos-flyer
            [campanaId]="campanaId()"
            [version]="m"
            [archivada]="archivada()"
            (cambio)="cambio.emit($event)"
          />
          @if (hayHallazgos() && !archivada()) {
            <span class="acciones">
              <button type="button" (click)="corregir.emit(m)">Corregir a mano</button>
            </span>
          }
        }
        @if (vista().datosCambiados) {
          <p class="caja aviso" role="status">
            Los datos de la campaña cambiaron desde la última descarga: el flyer que circula ya no
            coincide. Descárgalo otra vez.
          </p>
        }
        @if (vista().campanaPasada) {
          <p class="caja aviso" role="status">Todos los días que anuncia el flyer ya pasaron.</p>
        }
        @if (version(); as m) {
          @if (m.sinCaso) {
            <p class="caja aviso">
              «El caso» no encontró un caso verificable en la información del evento: el texto va
              por el mecanismo, sin testimonios.
            </p>
          }
          @if (programaLargo()) {
            <p class="caja aviso" role="status">
              El nombre del evento es largo para el diseño {{ diseno(m) }} y sale cortado con «…».
              Puedes acortarlo en el evento; el flyer se descarga igual.
            </p>
          }
          @if (m.titularSobra) {
            <p class="caja aviso">
              Al titular le
              {{
                m.titularSobra === 1 ? 'sobra 1 palabra' : 'sobran ' + m.titularSobra + ' palabras'
              }}
              para el formato cuadrado.
            </p>
          }
        }
      </div>
    </div>

    <div class="marco">
      @if (svg(); as s) {
        <div
          class="lienzo"
          [attr.data-formato]="formato()"
          role="img"
          [attr.aria-label]="descripcion()"
          [innerHTML]="s"
        ></div>
      } @else if (!version()) {
        <p class="vacio">
          {{
            (vista().versiones?.length ?? 0) > 0
              ? 'Ninguna versión está en uso: abre una de la tira para verla o ponerla en uso.'
              : 'Todavía no hay versiones.'
          }}
        </p>
      }
    </div>
  `,
  styleUrl: '../campanas.css',
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--e-3);
      height: 100%;
      min-height: 0;
    }
    .lado {
      display: flex;
      flex-direction: column;
      gap: var(--e-3);
      min-height: 0;
    }
    /*
     * Desde 1024 px el flyer se queda con todo el alto (FR-101): la cabecera de la versión, sus acciones
     * y los avisos van en una columna a su derecha, que se desplaza sola. En el DOM van antes, para que el
     * lector de pantalla lea la versión y sus hallazgos antes que la imagen.
     */
    @media (min-width: 64rem) {
      :host {
        display: grid;
        grid-template-columns: minmax(0, 1fr) minmax(15rem, 19rem);
        grid-template-rows: minmax(0, 1fr);
      }
      .lado {
        grid-column: 2;
        grid-row: 1;
        overflow-x: hidden;
        overflow-y: auto;
        overflow-wrap: anywhere;
        padding-right: var(--e-1);
      }
      .marco {
        grid-column: 1;
        grid-row: 1;
      }
      /* Al ancho de la columna: sin esto, el texto largo de un hallazgo la desbordaba y se cortaba. */
      .lado > * {
        width: 100%;
        min-width: 0;
      }
      .avisos {
        max-height: none;
        overflow: visible;
      }
    }
    .version {
      flex: none;
      display: flex;
      flex-direction: column;
      gap: var(--e-2);
    }
    .titulo {
      font-size: var(--fs-md);
      font-weight: 650;
    }
    .nota {
      font-size: var(--fs-xs);
    }
    .cabecera {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--e-2);
    }
    .descargar {
      display: inline-flex;
      align-items: center;
      gap: var(--e-2);
      svg {
        width: 1.15rem;
        height: 1.15rem;
        flex: none;
        fill: none;
        stroke: currentColor;
        stroke-width: 2;
        stroke-linecap: round;
        stroke-linejoin: round;
      }
    }
    .descartada {
      display: flex;
      flex-direction: column;
      align-items: flex-start;
      gap: var(--e-2);
      p {
        margin: 0;
      }
    }
    /*
     * Los avisos no se comen el lienzo: si son muchos, se desplazan ellos. Tampoco se encogen a cero
     * cuando falta alto (1366 × 768): los hallazgos se ven siempre sobre el lienzo (FR-105).
     */
    .avisos {
      flex: 0 0 auto;
      max-height: 40%;
      overflow-y: auto;
      display: flex;
      flex-direction: column;
      gap: var(--e-2);
      &:empty {
        display: none;
      }
    }
    /*
     * El lienzo ocupa lo que queda y el SVG se ajusta al lado que limite, con su proporción: ancho =
     * min(ancho disponible, alto disponible × proporción). Sin alto definido (la página se desplaza,
     * por debajo de 1024 px), el marco toma un alto mínimo que deja ver el flyer entero. Desde 1024 px
     * la rejilla del panel le da un alto acotado (FR-102): el mínimo baja para que quepa en 1366 × 768.
     */
    .marco {
      flex: 1 1 0;
      min-height: min(32rem, 70dvh);
      container-type: size;
      display: grid;
      place-items: center;
    }
    @media (min-width: 64rem) {
      .marco {
        min-height: 10rem;
      }
    }
    .lienzo {
      --ancho: 4;
      --alto: 5;
      aspect-ratio: var(--ancho) / var(--alto);
      width: min(100cqw, 100cqh * var(--ancho) / var(--alto));
    }
    .lienzo[data-formato='cuadrado'] {
      --ancho: 1;
      --alto: 1;
    }
    .lienzo[data-formato='historia'] {
      --ancho: 9;
      --alto: 16;
    }
    .lienzo ::ng-deep svg {
      display: block;
      width: 100%;
      height: 100%;
      border-radius: var(--r-sm);
    }
    .vacio {
      color: var(--texto-sec);
      text-align: center;
    }
  `,
})
export class LienzoFlyer {
  readonly campanaId = input.required<string>();
  /** El flyer: archivada, datos cambiados, la versión en uso y el nombre del programa. */
  readonly vista = input.required<FlyerVista>();
  /** La versión abierta, o null si no hay ninguna (mientras se escribe desde cero, por ejemplo). */
  readonly version = input<VersionFlyer | null>(null);
  /** El SVG que se ve, ya compuesto y marcado como seguro por el panel; null si no hay. */
  readonly svg = input<SafeHtml | null>(null);
  /** Lo que lee el lector de pantalla: «Flyer: titular». */
  readonly descripcion = input('Flyer');
  readonly formato = input<FormatoFlyer>('vertical');
  /** Mientras el panel pone en uso o guarda la valoración de la versión abierta. */
  readonly ocupado = input(false);
  /** Lo que pasó con la última acción sobre la versión abierta, o null. */
  readonly aviso = input<Aviso | null>(null);
  /** Por qué no se puede descargar, o null (FR-105). */
  readonly bloqueoDescarga = input<string | null>(null);
  /** Mientras baja una descarga. */
  readonly descargando = input(false);

  /** Poner en uso la versión con este id. */
  readonly ponerEnUso = output<string>();
  /** Valorar la versión abierta: solo «Recuperarla», que la vuelve a marcar «sirve». */
  readonly valorar = output<Valoracion>();
  /** Descargar la versión abierta en el formato que se ve. */
  readonly descargar = output<void>();
  /** «Corregir a mano»: el panel abre la pestaña Texto con esta versión. */
  readonly corregir = output<VersionFlyer>();
  /** La versión tal como queda tras descartar un hallazgo. */
  readonly cambio = output<VersionFlyer>();

  private readonly id = ++siguienteId;
  protected readonly idBloqueo = `bloqueo-en-uso-${this.id}`;
  protected readonly idDescarga = `bloqueo-descarga-${this.id}`;

  /** Qué botón se pulsó, para decir «Poniendo en uso…» o «Recuperando…» en el suyo. */
  protected readonly pedido = signal<'enUso' | 'recuperar' | null>(null);

  private readonly titulo = viewChild<ElementRef<HTMLElement>>('titulo');

  protected readonly archivada = computed(() => !!this.vista().archivada);
  protected readonly enUso = computed(() => {
    const id = this.version()?.id;
    return !!id && id === this.vista().versionEnUso?.id;
  });

  /** Por qué no se puede poner en uso (FR-013 de la 003), o null. «No sirve» se trata aparte. */
  protected readonly bloqueo = computed(() => {
    const m = this.version();
    if (m?.bloqueada) {
      return 'Tiene hallazgos abiertos: corrígela o descártalos con un motivo.';
    }
    return null;
  });

  protected readonly hayHallazgos = computed(() =>
    (this.version()?.hallazgos ?? []).some((h) => h.estado === 'ABIERTO'),
  );

  /** Si el nombre del programa sale cortado en el diseño de la versión abierta (R14 de la 003). */
  protected readonly programaLargo = computed(() => {
    const v = this.vista();
    const m = this.version();
    return (
      !!m && programaRecortado(v.programa, disenoParaPlantilla(m.diseno), !!(v.foto || v.fondo))
    );
  });

  /** Lleva el foco al título de la versión, para quien la acaba de abrir desde la tira (SC-007). */
  enfocar(): void {
    this.titulo()?.nativeElement.focus();
  }

  protected angulo(m: VersionFlyer): string {
    return nombreDeAngulo(m.angulo);
  }

  /** El diseño de la versión; las de antes de la ampliación son editoriales. */
  protected diseno(m: VersionFlyer): string {
    return nombreDeDiseno(m.diseno);
  }

  protected origen(m: VersionFlyer): string {
    return m.origen === 'PERSONA' ? 'A mano' : m.desdeChat ? 'IA · chat' : 'IA';
  }

  protected fecha(m: VersionFlyer): string {
    return formatoFechaHora(m.creadoEn);
  }

  protected costo(m: VersionFlyer): string {
    return costoDeVersionLegible(m);
  }

  protected pedirEnUso(m: VersionFlyer): void {
    if (!m.id || this.bloqueo() || this.ocupado()) {
      return;
    }
    this.pedido.set('enUso');
    this.ponerEnUso.emit(m.id);
  }

  /** Vuelve a marcar «sirve» una versión descartada, para que se pueda poner en uso (FR-129). */
  protected recuperar(m: VersionFlyer): void {
    if (!m.id || this.ocupado()) {
      return;
    }
    this.pedido.set('recuperar');
    this.valorar.emit({ versionId: m.id, veredicto: 'SIRVE', motivo: null });
  }
}
