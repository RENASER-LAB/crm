import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  afterRenderEffect,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { DomSanitizer, type SafeHtml } from '@angular/platform-browser';
import type { FlyerVista, VersionFlyer } from '../../../core/api/models';
import { Icono } from '../../../shared/icono';
import { rescatarFoco } from './foco';
import { maquetacionDelFormato, type MaquetacionFormato } from './maquetacion';
import { componerVersion } from './para-plantilla';
import type { FormatoFlyer } from './plantilla';
import { PIEZAS, faltaLegible, nombreDeAngulo, nombreDeDiseno, type Aviso } from './textos-flyer';

let siguienteId = 0;

/** Lo que pinta cada miniatura de la tira. */
interface Miniatura {
  id: string;
  numero: number | undefined;
  angulo: string;
  diseno: string;
  enUso: boolean;
  bloqueada: boolean;
  veredicto: 'SIRVE' | 'NO_SIRVE' | null;
  /** El titular, para la miniatura sin texto con que componerla (último recurso). */
  titular: string;
  svg: SafeHtml | null;
}

/**
 * La tira de versiones, abajo de la pantalla del flyer (specs/005, T006; FR-103 y FR-106). Junta lo
 * que hacían `miniaturas-flyer.ts` y `historial-flyer.ts` de la 003, retirados en T011:
 *
 * - **Todas las versiones**, de la más nueva a la más vieja, cada una compuesta en el formato elegido
 *   y sin red (SC-007), con su número, su ángulo, su diseño, «En uso», su valoración y «Con
 *   hallazgos». Las marcas salen del resumen del flyer, que se recarga tras cada cambio.
 * - **Tocar una** pide abrirla en el lienzo; la abierta lleva `aria-current`.
 * - **«Generar»**, al final y fuera del desplazamiento: antes de empezar dice que son cuatro llamadas
 *   a la IA y pide confirmación en la misma tira. Nada de `confirm()`, como en el resto de la consola.
 * - **Lo de la última generación**: el aviso de la que faltó, con «Reintentar», y el de dos titulares
 *   iguales. El texto lo arma el panel (`avisoDeTanda`, `avisoDeError`); la tira lo pinta.
 * - **Desplazamiento por dentro**, con flechas a izquierda y derecha cuando la tira no cabe.
 * - **Campaña archivada**: se ven y se abren, pero no hay «Generar».
 *
 * No llama a la API: el panel le pasa el flyer y las versiones que ya trajo enteras, y escucha
 * `abrir`, `generar`, `reintentar` y `escribir`. Cada miniatura se compone con el texto de la versión
 * entera, si el panel la pasó en `completas`, o con el `contenido` de su resumen (decisión del dueño,
 * 12/10): no se pide versión por versión. Solo si el resumen no trae `contenido` se pinta su titular.
 * Poner en uso y valorar van en el lienzo (T007).
 *
 * **Cada miniatura con su maquetación** (specs/005, T029): la del formato elegido en
 * `VersionResumen.maquetaciones`; si la versión ya se abrió en esta visita, la que se ve en el editor
 * (`maquetacionDe`), que lleva lo último aunque el resumen aún no se haya recargado. Sin ninguna, la
 * del diseño, con el SVG de la 003.
 */
@Component({
  selector: 'app-tira-versiones',
  imports: [Icono],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="tira" [attr.aria-labelledby]="idTitulo">
      <!-- Un título a la vista: sin él no se entendía para qué era la tira (revisión T013, 12/10). -->
      <div class="encabezado">
        <h2 class="titulo" [id]="idTitulo">
          Versiones de este flyer
          @if (piezas().length) {
            <span class="cuantas">({{ piezas().length }})</span>
          }
        </h2>
        @if (piezas().length) {
          <span class="ayuda">Toca una para verla en grande.</span>
        }
      </div>

      @if (!archivada()) {
        @if (aviso(); as a) {
          <div class="aviso-tanda">
            <p
              class="caja"
              [class.aviso]="a.tono === 'aviso'"
              [class.mal]="a.tono === 'mal'"
              [class.ok]="a.tono === 'ok'"
              role="alert"
            >
              {{ a.texto }}
            </p>
            @if (a.sinIa) {
              <span class="acciones">
                @if (faltaron(); as n) {
                  <button
                    type="button"
                    class="primary"
                    [attr.aria-disabled]="generando() || null"
                    (click)="!generando() && reintentar.emit()"
                  >
                    {{ n === 1 ? 'Reintentar la que faltó' : 'Reintentar las que faltaron' }}
                  </button>
                }
                <button
                  type="button"
                  [class.primary]="!faltaron()"
                  [attr.aria-disabled]="generando() || null"
                  (click)="!generando() && escribir.emit()"
                >
                  Escribir a mano
                </button>
              </span>
            }
          </div>
        }
      }

      <div class="fila">
        @if (noCabe()) {
          <button
            type="button"
            class="flecha"
            aria-label="Ver las versiones de la izquierda"
            [attr.aria-controls]="idPista"
            [attr.aria-disabled]="alInicio() || null"
            (click)="mover(-1)"
          >
            <span aria-hidden="true">‹</span>
          </button>
        }

        <ol
          #pista
          class="pista"
          [id]="idPista"
          aria-label="Versiones, de la más nueva a la más vieja"
          (scroll)="medir()"
        >
          @for (m of piezas(); track m.id) {
            <li>
              <button
                type="button"
                class="miniatura"
                [class.abierta]="m.id === abierta()"
                [attr.aria-current]="m.id === abierta() ? 'true' : null"
                (click)="abrir.emit(m.id)"
              >
                <span class="lienzo" [attr.data-formato]="formato()" aria-hidden="true">
                  @if (m.svg) {
                    <span class="svg" [innerHTML]="m.svg"></span>
                  } @else {
                    <span class="sin-texto">{{ m.titular }}</span>
                  }
                </span>
                <span class="texto">
                  <strong>v{{ m.numero }} · {{ m.angulo }}</strong>
                  <span class="diseno">{{ m.diseno }}</span>
                  <!-- Sin «sirve» ni «no sirve»: la valoración ya no se ve (FR-129). -->
                  @if (m.enUso || m.bloqueada) {
                    <span class="marcas">
                      @if (m.enUso) {
                        <span class="estado" data-tono="ok">En uso</span>
                      }
                      @if (m.bloqueada) {
                        <span class="estado" data-tono="mal">Con hallazgos</span>
                      }
                    </span>
                  }
                </span>
              </button>
            </li>
          } @empty {
            <li class="vacia">Todavía no hay versiones.</li>
          }
        </ol>

        @if (noCabe()) {
          <button
            type="button"
            class="flecha"
            aria-label="Ver las versiones de la derecha"
            [attr.aria-controls]="idPista"
            [attr.aria-disabled]="alFinal() || null"
            (click)="mover(1)"
          >
            <span aria-hidden="true">›</span>
          </button>
        }

        @if (!archivada()) {
          <div class="generar">
            @if (confirmando()) {
              <div
                class="confirmar"
                role="group"
                [attr.aria-labelledby]="idConfirmar"
                (keydown.escape)="cancelar()"
              >
                <p [id]="idConfirmar">
                  Son <strong>cuatro llamadas a la IA</strong>: {{ piezasGenerar }}. Puede tardar un
                  minuto.
                </p>
                <span class="acciones">
                  <button #confirmar type="button" class="primary" (click)="confirmarGenerar()">
                    Generar las cuatro
                  </button>
                  <button type="button" (click)="cancelar()">Cancelar</button>
                </span>
              </div>
            } @else {
              <button
                #generarBoton
                type="button"
                class="primary con-icono"
                [disabled]="!!falta()"
                [attr.aria-disabled]="generando() || null"
                [attr.aria-describedby]="falta() ? idFalta : null"
                (click)="pedirGenerar()"
              >
                <app-icono nombre="chispas" />
                {{ generando() ? 'Generando… puede tardar un minuto' : 'Generar 4 nuevas con IA' }}
              </button>
              @if (falta(); as f) {
                <p class="nota" [id]="idFalta">Para generar falta {{ f }} en la campaña.</p>
              }
            }
          </div>
        }
      </div>
    </section>
  `,
  styleUrl: '../campanas.css',
  styles: `
    :host {
      display: block;
      min-width: 0;
    }
    .tira {
      display: flex;
      flex-direction: column;
      gap: var(--e-2);
      min-width: 0;
    }
    .aviso-tanda {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--e-2) var(--e-3);
    }
    .aviso-tanda .caja {
      flex: 1 1 20rem;
    }
    /* Una sola línea: flechas, versiones y «Generar». La .fila de campanas.css se parte. */
    .fila {
      display: flex;
      flex-wrap: nowrap;
      align-items: stretch;
      gap: var(--e-2);
      min-width: 0;
    }
    .pista {
      flex: 1 1 auto;
      min-width: 0;
      list-style: none;
      margin: 0;
      padding: var(--e-1);
      display: flex;
      gap: var(--e-3);
      overflow-x: auto;
      overscroll-behavior-x: contain;
      scroll-snap-type: x proximity;
      /* Sin barra a la vista: para moverse están las flechas (y la rueda o el dedo). */
      scrollbar-width: none;
      &::-webkit-scrollbar {
        display: none;
      }
    }
    .con-icono {
      display: inline-flex;
      align-items: center;
      gap: var(--e-2);
      app-icono {
        width: 1.15rem;
        height: 1.15rem;
      }
    }
    .encabezado {
      display: flex;
      flex-wrap: wrap;
      align-items: baseline;
      gap: 0 var(--e-3);
    }
    .titulo {
      margin: 0;
      font-size: var(--fs-sm);
      font-weight: 650;
    }
    .cuantas {
      font-weight: 400;
      color: var(--texto-sec);
    }
    .ayuda {
      font-size: var(--fs-xs);
      color: var(--texto-sec);
    }
    .pista > li {
      flex: 0 0 auto;
      scroll-snap-align: start;
    }
    .vacia {
      align-self: center;
      font-size: var(--fs-sm);
      color: var(--texto-sec);
    }
    /*
     * Una tarjeta horizontal: la miniatura a la izquierda y el texto a la derecha. Así la tira es baja y
     * le deja el alto al lienzo en 1366 × 768 (FR-102).
     */
    /*
     * Tipo Canva (revisión del 12/10): una miniatura pequeña con su número debajo, como la tira de
     * páginas; «En uso» y «Con hallazgos» van encima de la imagen. El ángulo y el diseño se leen con el
     * lector de pantalla y en el lienzo al abrirla.
     */
    .miniatura {
      position: relative;
      width: 7.5rem;
      height: auto;
      min-height: 2.75rem;
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: var(--e-1);
      padding: var(--e-2) var(--e-1) var(--e-1);
      text-align: center;
      background: var(--superficie);
      border: 2px solid var(--borde);
      border-radius: var(--r-md);
      color: var(--texto);
    }
    .miniatura.abierta {
      border-color: var(--acento);
      background: var(--acento-suave);
    }
    .miniatura:focus-visible,
    .flecha:focus-visible,
    .generar button:focus-visible {
      outline: 3px solid var(--acento);
      outline-offset: 2px;
    }
    .lienzo {
      display: flex;
      align-self: center;
      justify-content: center;
      /* El panel la baja en la pantalla de una sola vista, para que quepa en 1366 × 768 (FR-102). */
      height: var(--tira-alto-miniatura, 7rem);
      aspect-ratio: 1080 / 1350;
      border-radius: var(--r-sm);
      overflow: hidden;
      background: var(--superficie-2);
    }
    .lienzo[data-formato='cuadrado'] {
      aspect-ratio: 1;
    }
    .lienzo[data-formato='historia'] {
      aspect-ratio: 1080 / 1920;
    }
    .svg {
      display: block;
      width: 100%;
      height: 100%;
    }
    .svg ::ng-deep svg {
      display: block;
      width: 100%;
      height: 100%;
    }
    .sin-texto {
      padding: var(--e-1);
      font-size: var(--fs-xs);
      line-height: 1.25;
      color: var(--texto-sec);
      overflow: hidden;
    }
    .texto {
      display: flex;
      flex-direction: column;
      align-items: center;
      width: 100%;
      min-width: 0;
    }
    /* Una línea: «v26 · El espejo», cortada con «…» si no cabe. */
    .miniatura strong {
      max-width: 100%;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
      font-size: var(--fs-xs);
      line-height: 1.3;
    }
    /* El diseño se lee con el lector de pantalla; a la vista ya se ve en la miniatura. */
    .diseno {
      position: absolute;
      width: 1px;
      height: 1px;
      overflow: hidden;
      clip-path: inset(50%);
      white-space: nowrap;
    }
    /* Las marcas, encima de la miniatura: «En uso» arriba a la izquierda. */
    .marcas {
      position: absolute;
      top: var(--e-1);
      left: var(--e-1);
      right: var(--e-1);
      display: flex;
      flex-wrap: wrap;
      gap: 2px;
      pointer-events: none;
    }
    .marcas .estado {
      box-shadow: var(--sombra-1);
    }
    .flecha {
      flex: 0 0 auto;
      align-self: center;
      min-width: 2.5rem;
      min-height: 2.5rem;
      padding: 0;
      font-size: var(--fs-xl);
      line-height: 1;
    }
    .generar {
      flex: 0 0 auto;
      display: flex;
      flex-direction: column;
      justify-content: center;
      gap: var(--e-2);
      max-width: 18rem;
      padding-left: var(--e-3);
      border-left: 1px solid var(--borde);
    }
    .generar .nota {
      max-width: 14rem;
    }
    .confirmar {
      display: flex;
      flex-direction: column;
      gap: var(--e-2);
      font-size: var(--fs-sm);
    }
    @media (pointer: coarse), (max-width: 40rem) {
      .flecha {
        min-width: 2.75rem;
        min-height: 2.75rem;
      }
    }
    @media (prefers-reduced-motion: reduce) {
      .pista {
        scroll-behavior: auto;
      }
    }
  `,
})
export class TiraVersiones {
  /** El flyer: sus versiones (el resumen, con sus marcas), sus datos para componer y si está archivada. */
  readonly vista = input.required<FlyerVista>();
  /**
   * Las versiones que el panel ya trajo enteras, con su texto: la de la última generación, la abierta…
   * La que está en uso ya viene en el flyer. Las demás se componen con el `contenido` del resumen.
   */
  readonly completas = input<readonly VersionFlyer[]>([]);
  /** El formato que se ve en el lienzo: las miniaturas salen en el mismo. */
  readonly formato = input<FormatoFlyer>('vertical');
  /** La foto y el fondo ya leídos, como `data:`: la tira no pide nada. */
  readonly foto = input<string | null>(null);
  readonly fondo = input<string | null>(null);
  /** La que se ve en el lienzo. */
  readonly abierta = input<string | null>(null);
  /** Mientras espera la generación. */
  readonly generando = input(false);
  /** Lo que dijo la última generación (`avisoDeTanda`) o su error (`avisoDeError`), o null. */
  readonly aviso = input<Aviso | null>(null);
  /** Cuántas faltaron en la última generación; 0 si ninguna. */
  readonly faltaron = input(0);
  /**
   * La maquetación que se ve de una versión ya abierta, o null: la da el editor del panel. Las demás
   * miniaturas usan la de su resumen.
   */
  readonly maquetacionDe = input<
    ((versionId: string, formato: FormatoFlyer) => MaquetacionFormato | null) | null
  >(null);

  /** Pide abrir en el lienzo la versión con este id. */
  readonly abrir = output<string>();
  /** Confirmado: generar las cuatro, con un `idPeticion` nuevo. */
  readonly generar = output<void>();
  /** Repetir la última generación con el mismo `idPeticion`: solo se piden las que faltaron. */
  readonly reintentar = output<void>();
  /** La IA no respondió: escribir la versión a mano. */
  readonly escribir = output<void>();

  private readonly sanitizer = inject(DomSanitizer);
  private readonly injector = inject(Injector);
  private readonly documento = inject(DOCUMENT);
  private readonly pista = viewChild<ElementRef<HTMLElement>>('pista');
  private readonly botonGenerar = viewChild<ElementRef<HTMLButtonElement>>('generarBoton');
  private readonly botonConfirmar = viewChild<ElementRef<HTMLButtonElement>>('confirmar');

  private readonly id = ++siguienteId;
  protected readonly idTitulo = `tira-versiones-${this.id}`;
  protected readonly idPista = `pista-versiones-${this.id}`;
  protected readonly idConfirmar = `confirmar-generar-${this.id}`;
  protected readonly idFalta = `falta-generar-${this.id}`;

  /** Lo que sale al generar, en el orden del servidor: «El espejo · editorial, …». */
  protected readonly piezasGenerar = lista(
    PIEZAS.map((p) => `${nombreDeAngulo(p.angulo)} · ${nombreDeDiseno(p.diseno)}`),
  );

  protected readonly confirmando = signal(false);
  /** La tira no cabe: hay flechas. */
  protected readonly noCabe = signal(false);
  protected readonly alInicio = signal(true);
  protected readonly alFinal = signal(false);

  protected readonly archivada = computed(() => !!this.vista().archivada);
  protected readonly falta = computed(() => faltaLegible(this.vista().faltan));

  protected readonly piezas = computed<Miniatura[]>(() => {
    const vista = this.vista();
    const formato = this.formato();
    const imagen = { foto: this.foto(), fondo: this.fondo() };
    const enteras = new Map<string, VersionFlyer>();
    for (const v of [vista.versionEnUso, ...this.completas()]) {
      if (v?.id && v.contenido) {
        enteras.set(v.id, v);
      }
    }
    return (vista.versiones ?? [])
      .filter((r) => !!r.id)
      .sort((a, b) => (b.numero ?? 0) - (a.numero ?? 0))
      .map((r) => {
        const entera = enteras.get(r.id!);
        const diseno = r.diseno ?? entera?.diseno;
        const contenido = entera?.contenido ?? r.contenido;
        const maquetacion =
          this.maquetacionDe()?.(r.id!, formato) ??
          maquetacionDelFormato(r.maquetaciones ?? entera?.maquetaciones, formato);
        return {
          id: r.id!,
          numero: r.numero ?? entera?.numero,
          angulo: nombreDeAngulo(r.angulo ?? entera?.angulo),
          diseno: nombreDeDiseno(diseno),
          enUso: !!r.enUso || r.id === vista.versionEnUso?.id,
          bloqueada: !!r.bloqueada,
          veredicto: r.veredicto ?? null,
          titular: [r.titular, r.titularAcento].filter(Boolean).join(' '),
          svg: contenido
            ? this.sanitizer.bypassSecurityTrustHtml(
                componerVersion(vista, contenido, imagen, formato, diseno, maquetacion),
              )
            : null,
        };
      });
  });

  constructor() {
    // Con versiones nuevas o de otro formato, el ancho cambia: se vuelve a medir.
    afterRenderEffect(() => {
      this.piezas();
      this.medir();
    });
    // Al acabar de generar, el aviso con «Reintentar» puede irse: si el foco se perdió con él, va a
    // «Generar» (T035).
    let antes = false;
    effect(() => {
      const ahora = this.generando();
      if (antes && !ahora) {
        afterNextRender(
          () => rescatarFoco(this.documento, untracked(this.botonGenerar)?.nativeElement),
          { injector: this.injector },
        );
      }
      antes = ahora;
    });
    const destruir = inject(DestroyRef);
    afterNextRender(() => {
      const pista = this.pista()?.nativeElement;
      if (!pista || typeof ResizeObserver === 'undefined') {
        return;
      }
      const observador = new ResizeObserver(() => this.medir());
      observador.observe(pista);
      destruir.onDestroy(() => observador.disconnect());
    });
  }

  /** Si la tira cabe y, si no, si está al principio o al final. */
  protected medir(): void {
    const pista = this.pista()?.nativeElement;
    if (!pista) {
      return;
    }
    const sobra = pista.scrollWidth - pista.clientWidth;
    this.noCabe.set(sobra > 1);
    this.alInicio.set(pista.scrollLeft <= 1);
    this.alFinal.set(pista.scrollLeft >= sobra - 1);
  }

  /** Mueve la tira casi un ancho entero, hacia la izquierda (-1) o la derecha (1). */
  protected mover(sentido: -1 | 1): void {
    const pista = this.pista()?.nativeElement;
    // En la punta, la flecha no hace nada: sigue enfocable (aria-disabled) para no perder el foco.
    if (!pista || (sentido < 0 ? this.alInicio() : this.alFinal())) {
      return;
    }
    const quieto =
      typeof matchMedia === 'function' && matchMedia('(prefers-reduced-motion: reduce)').matches;
    pista.scrollBy?.({
      left: sentido * Math.round(pista.clientWidth * 0.8),
      behavior: quieto ? 'auto' : 'smooth',
    });
  }

  /** «Generar» no empieza: primero dice que son cuatro llamadas a la IA (FR-106). */
  protected pedirGenerar(): void {
    if (this.generando() || this.falta() || this.archivada()) {
      return;
    }
    this.confirmando.set(true);
    afterNextRender(() => this.botonConfirmar()?.nativeElement.focus(), {
      injector: this.injector,
    });
  }

  /**
   * Confirmado: la pregunta se va y el foco vuelve a «Generar», que mientras genera dice «Generando…»
   * y sigue enfocable (`aria-disabled`, T035).
   */
  protected confirmarGenerar(): void {
    this.confirmando.set(false);
    if (!this.generando() && !this.archivada()) {
      this.generar.emit();
    }
    afterNextRender(() => this.botonGenerar()?.nativeElement.focus(), {
      injector: this.injector,
    });
  }

  /** Cancelar (o Escape) cierra la pregunta y devuelve el foco a «Generar». */
  protected cancelar(): void {
    this.confirmando.set(false);
    afterNextRender(() => this.botonGenerar()?.nativeElement.focus(), {
      injector: this.injector,
    });
  }
}

/** «a, b y c». */
function lista(partes: string[]): string {
  return partes.length <= 1
    ? (partes[0] ?? '')
    : `${partes.slice(0, -1).join(', ')} y ${partes[partes.length - 1]}`;
}
