import { DOCUMENT } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import type {
  Angulo,
  Contenido,
  FlyerVista,
  Maquetacion,
  VersionFlyer,
  VersionResumen,
} from '../../../core/api/models';
import { Campana, CampanasApi } from '../../../core/campanas/campanas-api';
import { SettingsStore } from '../../../core/settings/settings-store';
import { formatoFechaHora } from '../../../shared/fechas';
import { AjustesFlyer } from './ajustes-flyer';
import { avisosDeMaquetacion, fondoDelFlyer, type AvisoMaquetacion } from './avisos-maquetacion';
import { BarraFlyer } from './barra-flyer';
import { ChatFlyer } from './chat-flyer';
import { EXPORTAR_PNG, FORMATOS, GUARDAR_ARCHIVO, formatoDeApi, nombreDeArchivo } from './descarga';
import { DisenosFlyer } from './disenos-flyer';
import { EditorContenido, fallasDe } from './editor-contenido';
import { EditorMaquetacion } from './editor-maquetacion';
import { SinLetras } from './exportar-png';
import { FlyerService, nuevaPeticion } from './flyer.service';
import { atajoDeshacer, enfocable, primerEnfocable, rescatarFoco, seEscribeEn } from './foco';
import { FondoFlyer } from './fondo-flyer';
import { FotoFlyer } from './foto-flyer';
import { ImagenFlyer } from './imagen-flyer';
import {
  LienzoFlyer,
  type DestinoTexto,
  type FallaTexto,
  type TextoEscrito,
  type Valoracion,
} from './lienzo-flyer';
import {
  SIN_CAMBIOS,
  maquetacionDelFormato,
  type FlyerConBloques,
  type MaquetacionFormato,
} from './maquetacion';
import {
  componerVersion,
  componerVersionConBloques,
  disenoParaPlantilla,
  imagenDelFlyer,
} from './para-plantilla';
import { PestanasFlyer, type PestanaFlyer } from './pestanas-flyer';
import type { FormatoFlyer } from './plantilla';
import { TiraVersiones } from './tira-versiones';
import {
  avisoDeError,
  avisoDeTanda,
  costoLegible,
  disenoDeAngulo,
  type Aviso,
} from './textos-flyer';

/**
 * `/campanas/:id/flyer`: el flyer de una campaña (specs/003, T017 y T029), en una sola vista
 * (specs/005, T011, research R8). Este componente sigue siendo el dueño del estado: la versión
 * abierta, el formato, la vista, la generación, la descarga y el editor. Las piezas de la pantalla
 * solo pintan y avisan:
 *
 * - **Arriba**, `app-barra-flyer`: el nombre de la campaña, el formato, «Descargar» y el costo de IA
 *   (FR-032 de la 003, que nunca dice «0» si no se sabe).
 * - **A la izquierda**, `app-pestanas-flyer`: Diseños (`app-disenos-flyer`), Texto (el editor a mano,
 *   T041), Foto («El flyer usa», `app-imagen-flyer`, para elegir entre la foto subida y la imagen con
 *   IA, FR-130; la foto, T035, y el fondo con IA, T044, que se genera aunque haya foto), Datos (los
 *   días y el ponente) y Chat (T066).
 * - **Al centro**, `app-lienzo-flyer`: la versión abierta, grande, sobre una mesa de trabajo, con
 *   «Poner en uso» a su lado (FR-013 de la 003; sin «sirve» ni «no sirve», FR-129), los hallazgos y
 *   los avisos. «Descargar» está arriba, en la barra (tipo Canva, revisión del 12/10). Mientras se
 *   escribe en Texto, el lienzo pinta el borrador (FR-107).
 * - **Abajo**, `app-tira-versiones`: todas las versiones y «Generar», con su aviso de la última
 *   generación y «Reintentar» lo que faltó (T060, R18).
 *
 * Qué versión se abre (US1, escenarios 1 y 6): la que está en uso; si no hay ninguna, la última; y
 * tras «Generar», la primera de las nuevas. «Corregir a mano» (del lienzo, del chat o «Escribir a
 * mano» de la tira) abre la pestaña Texto.
 *
 * - Generar: cuatro versiones, cada una con su ángulo y su diseño (T056, T069), con un `idPeticion`
 *   por clic. Reintentar repite el mismo `idPeticion`: el servidor solo vuelve a llamar por las que
 *   faltaron.
 * - Descargar (T036): cada formato se compone primero en memoria (ahí se comprueban las letras), se
 *   registra con su `idPeticion` y solo con el 204 se guarda: nunca hay archivo sin registro ni
 *   registro de un PNG que no salió.
 * - Mientras se escribe, la tira, Diseños y el chat quedan en pausa (`inert`), y no se descarga: el
 *   lienzo enseña el borrador, no la versión.
 *
 * El alto: desde 1280 × 640 px la pantalla ocupa el alto de la ventana menos la cabecera de la
 * consola, y solo se desplazan por dentro una pestaña, el lienzo y la tira (FR-102). Por debajo se
 * apila, con el flyer arriba en grande: entre 1024 y 1280 px, con el menú lateral, las tres columnas
 * dejaban el lienzo en unos 80 px (e2e del 12/10). La capa de edición sigue desde 1024 px.
 *
 * El SVG se pinta en línea y no como `<img>`: dentro de una imagen, el SVG no alcanza las fuentes
 * de la página y el titular saldría con otra letra. Es seguro porque la plantilla escapa todo el
 * texto que mete.
 *
 * **La maquetación** (specs/005, T029; FR-113, FR-114, FR-116, FR-122 y FR-123): la pantalla provee
 * el `EditorMaquetacion` y lo expone como `editorMaquetacion`, que es lo que busca el `canDeactivate`
 * de la ruta. Al abrir una versión o cambiar de formato le pide `abrir(...)`; el lienzo, la tira y la
 * descarga componen con la maquetación de esa versión y ese formato, así el PNG sale igual que el
 * lienzo. Antes de descargar se guarda lo pendiente (`vaciar()`). La barra dice si está guardado y
 * ofrece deshacer y rehacer; el conflicto con otra persona y la pregunta al salir se responden en la
 * propia pantalla, debajo de la barra. Las versiones nuevas de Texto y del chat llegan con la
 * maquetación de su base, copiada por el servidor (FR-118): solo se cargan.
 *
 * **Escribir en el lienzo** (specs/005, T032): el lienzo abre el campo sobre el bloque y, al
 * confirmar, llama a `escribirEnLienzo`, que guarda lo pendiente de la maquetación, crea la versión
 * nueva y la abre, igual que «Guardar como versión nueva» de Texto. El aviso de un bloque que no se
 * escribe llega por `irA` y abre la pestaña Datos o la Foto, o el evento.
 *
 * **Teclado y foco** (specs/005, T035; SC-105): Ctrl+Z, y Ctrl+Mayús+Z o Ctrl+Y, valen en toda la
 * pantalla, salvo en un campo donde se escribe. Al abrir una versión el foco va a su título; al abrir
 * una pestaña desde fuera, a su primer control; cuando una pregunta o un botón se va, a donde siga
 * teniendo sentido (`foco.ts`). Los botones que esperan (descargar, generar, guardar…) se marcan con
 * `aria-disabled`, no con `disabled`, para que el foco no se pierda mientras dura.
 */
@Component({
  selector: 'app-panel-flyer',
  providers: [EditorMaquetacion],
  imports: [
    RouterLink,
    BarraFlyer,
    PestanasFlyer,
    DisenosFlyer,
    EditorContenido,
    FotoFlyer,
    FondoFlyer,
    ImagenFlyer,
    AjustesFlyer,
    ChatFlyer,
    LienzoFlyer,
    TiraVersiones,
  ],
  template: `
    @if (cargando()) {
      <p class="card vacio">Cargando el flyer…</p>
    } @else if (error()) {
      <p class="card vacio error" role="alert">{{ error() }}</p>
    } @else if (vista(); as v) {
      <div class="pantalla" (keydown)="atajos($event)">
        <header class="arriba">
          <div class="encabezado">
            @if (campana(); as c) {
              <a
                class="volver"
                [routerLink]="['/eventos', c.eventoId, 'campanas']"
                aria-label="Volver a las campañas"
                >‹</a
              >
            }
            <!-- El nombre de la campaña ya va en la barra: el título se lee, sin gastar una fila. -->
            <h1 class="sr-only">Flyer</h1>
            <app-barra-flyer
              class="barra"
              [campana]="campana()?.nombre ?? 'Campaña'"
              [(formato)]="formato"
              [bloqueo]="bloqueoBarra()"
              [costo]="costo()"
              [ocupada]="descargando()"
              [archivada]="!!v.archivada"
              [guardado]="guardado()"
              [puedeDeshacer]="editorMaquetacion.puedeDeshacer()"
              [puedeRehacer]="editorMaquetacion.puedeRehacer()"
              [recordatorio]="recordatorio()"
              (descargar)="descargar($event)"
              (deshacer)="deshacer()"
              (rehacer)="rehacer()"
              (reintentar)="editorMaquetacion.reintentar()"
            />
          </div>
          @if (avisoDescarga(); as a) {
            <p
              class="caja"
              [class.aviso]="a.tono === 'aviso'"
              [class.mal]="a.tono === 'mal'"
              role="alert"
            >
              {{ a.texto }}
            </p>
          }
          <!-- Salir con la maquetación sin guardar: se pregunta aquí, sin confirm() (FR-113). -->
          @if (editorMaquetacion.preguntaSalida()) {
            <div
              class="caja mal pregunta salida"
              role="alertdialog"
              aria-labelledby="t-salida"
              aria-describedby="d-salida"
            >
              <p id="t-salida"><strong>La maquetación no se pudo guardar.</strong></p>
              <p id="d-salida">
                Si sales ahora, se pierden los últimos cambios de la maquetación de este flyer.
              </p>
              <span class="acciones">
                <button #quedarse type="button" class="primary" (click)="responderSalida(false)">
                  Quedarme y seguir
                </button>
                <button type="button" (click)="responderSalida(true)">Salir sin guardar</button>
              </span>
            </div>
          }
          <!-- Otra persona guardó en medio (R4): se elige aquí, y hasta entonces no se guarda nada. -->
          @if (editorMaquetacion.conflicto(); as c) {
            <div class="caja aviso pregunta conflicto" role="alert">
              <p>{{ textoConflicto(c) }}</p>
              <span class="acciones">
                <button type="button" (click)="cargarLaSuya()">Cargar la suya</button>
                <button type="button" class="primary" (click)="quedarmeConLaMia()">
                  Quedarme con la mía
                </button>
              </span>
            </div>
          }
          @if (editorMaquetacion.aviso(); as a) {
            <p
              class="caja aviso-maquetacion"
              [class.aviso]="a.tono === 'aviso'"
              [class.mal]="a.tono === 'mal'"
              role="alert"
            >
              {{ a.texto }}
            </p>
          }
        </header>

        <app-pestanas-flyer class="zona herramientas" [(abierta)]="pestana">
          <div
            pestana="disenos"
            [attr.inert]="editando() ? '' : null"
            [class.en-pausa]="!!editando()"
          >
            @if (mostrada(); as m) {
              <app-disenos-flyer
                [campanaId]="campanaId"
                [vista]="v"
                [version]="m"
                [formato]="formato()"
                [foto]="foto()"
                [fondo]="fondo()"
                (creada)="trasDiseno($event)"
              />
            } @else {
              <p class="nota">{{ sinVersion() }}</p>
            }
          </div>

          <div pestana="texto" class="herramienta">
            @if (editando(); as e) {
              <h2 id="t-editor" tabindex="-1" #tituloEditor>
                {{ e.base ? 'Corregir la v' + e.base.numero : 'Escribir a mano' }}
              </h2>
              <p class="nota">
                {{
                  e.base
                    ? 'Se guarda como versión nueva: la v' + e.base.numero + ' no cambia.'
                    : 'Se guarda como versión nueva, con las mismas comprobaciones que el texto de la IA.'
                }}
              </p>
              <!-- Uno por apertura: el editor toma su base al nacer. -->
              @for (x of [e]; track x) {
                <app-editor-contenido
                  [campanaId]="campanaId"
                  [base]="x.base"
                  (borrador)="borrador.set($event)"
                  (anguloElegido)="anguloEditor.set($event)"
                  (guardada)="trasEscribir($event)"
                  (cancelado)="cerrarEditor()"
                />
              }
            } @else if (v.archivada) {
              <p class="nota">
                Campaña archivada: su flyer se puede ver y descargar, pero no cambiar.
              </p>
            } @else {
              <p class="nota">
                Cada corrección se guarda como versión nueva, con las mismas comprobaciones que el
                texto de la IA: la de partida no cambia.
              </p>
              <span class="acciones">
                @if (mostrada(); as m) {
                  <button type="button" class="primary" (click)="escribir(m)">
                    Corregir a mano
                  </button>
                }
                <button type="button" (click)="escribir(null)" [disabled]="generando()">
                  Escribir a mano
                </button>
              </span>
            }
          </div>

          <div pestana="foto" class="herramienta">
            <!-- Arriba, cuál usa el flyer (FR-130): las miniaturas son las mismas que se componen. -->
            <app-imagen-flyer
              [campanaId]="campanaId"
              [elegida]="imagenEnUso()"
              [hayFoto]="!!v.foto"
              [hayFondo]="!!v.fondo"
              [foto]="foto()"
              [fondo]="fondo()"
              [archivada]="!!v.archivada"
              (cambio)="vista.set($event)"
            />
            <app-foto-flyer
              [campanaId]="campanaId"
              [foto]="v.foto ?? null"
              [archivada]="!!v.archivada"
              (cambio)="vista.set($event)"
              (imagen)="foto.set($event)"
            />
            <app-fondo-flyer
              [campanaId]="campanaId"
              [fondo]="v.fondo ?? null"
              [hayFoto]="!!v.foto"
              [disponible]="!!v.fondosDisponibles"
              [archivada]="!!v.archivada"
              [descripcion]="mostrada()?.fotoIdeal ?? null"
              [programa]="v.programa ?? null"
              (cambio)="vista.set($event)"
              (imagen)="fondo.set($event)"
            />
          </div>

          <app-ajustes-flyer
            pestana="datos"
            [campanaId]="campanaId"
            [vista]="v"
            [archivada]="!!v.archivada"
            (cambio)="trasAjustes($event)"
          />

          <div pestana="chat" [attr.inert]="editando() ? '' : null" [class.en-pausa]="!!editando()">
            @if (mostrada(); as m) {
              <!-- El chat sobre la versión abierta (T066): el cambio nace sobre lo que se ve. -->
              <app-chat-flyer
                [campanaId]="campanaId"
                [version]="m"
                [archivada]="!!v.archivada"
                [antesDePedir]="guardarMaquetacion"
                (cambio)="trasChat($event)"
                (abrir)="abrir($event)"
                (corregirAMano)="escribir(m)"
              />
            } @else {
              <p class="nota">{{ sinVersion() }}</p>
            }
          </div>
        </app-pestanas-flyer>

        <app-lienzo-flyer
          class="zona centro"
          [campanaId]="campanaId"
          [vista]="v"
          [version]="editando() ? null : mostrada()"
          [svg]="svg()"
          [bloques]="compuesto()?.bloques ?? []"
          [avisosMaquetacion]="avisosMaquetacion()"
          [enUsoCambiada]="enUsoCambiada()"
          [descripcion]="descripcion()"
          [formato]="formato()"
          [ocupado]="ocupado()"
          [aviso]="avisoVersion()"
          (ponerEnUso)="ponerEnUso()"
          (valorar)="valorar($event)"
          (corregir)="escribir($event)"
          (cambio)="trasDescartar($event)"
          [escribirTexto]="escribirEnLienzo"
          (irA)="irA($event)"
        />

        <div
          class="zona abajo"
          [attr.inert]="editando() ? '' : null"
          [class.en-pausa]="!!editando()"
        >
          @if (avisoAbrir(); as a) {
            <p class="caja mal" role="alert">{{ a.texto }}</p>
          }
          <app-tira-versiones
            [vista]="v"
            [completas]="completas()"
            [formato]="formato()"
            [foto]="foto()"
            [fondo]="fondo()"
            [abierta]="mostrada()?.id ?? null"
            [generando]="generando()"
            [aviso]="aviso()"
            [faltaron]="faltaron()"
            [maquetacionDe]="maquetacionDeTira"
            (abrir)="abrir($event)"
            (generar)="generar()"
            (reintentar)="generar(true)"
            (escribir)="escribir(null)"
          />
        </div>
      </div>
    }
  `,
  styleUrl: '../campanas.css',
  styles: `
    /*
     * La rejilla (FR-101): barra arriba, pestañas a la izquierda, lienzo al centro y tira abajo. Por
     * debajo de 1280 × 640 px se apila y la página se desplaza: primero lo que se ve y se descarga.
     * La misma consulta va en lienzo-flyer.ts.
     */
    .pantalla {
      display: grid;
      grid-template-columns: minmax(0, 1fr);
      gap: var(--e-3);
    }
    .arriba {
      display: flex;
      flex-direction: column;
      gap: var(--e-2);
      min-width: 0;
    }
    .encabezado {
      display: flex;
      align-items: center;
      gap: var(--e-2) var(--e-3);
      min-width: 0;
    }
    .barra {
      flex: 1 1 auto;
      min-width: 0;
    }
    /* Un área de 44 × 44 px: el «‹» solo medía 24 de alto (40+, T046). */
    .volver {
      display: inline-flex;
      flex: none;
      align-items: center;
      justify-content: center;
      min-width: 2.75rem;
      min-height: 2.75rem;
      border-radius: var(--r-sm);
      color: var(--texto-sec);
      text-decoration: none;
      font-size: 1.5rem;
      line-height: 1;
    }
    .volver:focus-visible {
      outline: 3px solid var(--acento);
      outline-offset: 2px;
    }
    .zona {
      min-width: 0;
      padding: var(--e-3);
      background: var(--superficie);
      border: 1px solid var(--borde);
      border-radius: var(--r-md);
    }
    /* La barra de iconos llega al borde de su zona: sin relleno y con las esquinas recortadas. */
    .herramientas {
      order: 3;
      min-height: 24rem;
      padding: 0;
      overflow: hidden;
    }
    .centro {
      order: 1;
    }
    .abajo {
      order: 2;
      display: flex;
      flex-direction: column;
      gap: var(--e-2);
    }
    .herramienta {
      display: flex;
      flex-direction: column;
      gap: var(--e-3);
    }
    .herramienta h2 {
      font-size: var(--fs-md);
    }
    .nota {
      font-size: var(--fs-xs);
    }
    .en-pausa {
      opacity: 0.55;
    }
    .pregunta {
      display: flex;
      flex-direction: column;
      gap: var(--e-2);
    }
    @media (min-width: 80rem) and (min-height: 40rem) {
      /*
       * 100dvh menos la cabecera de la consola (4rem y su borde): en 1366 × 768 la página no se
       * desplaza (FR-102, SC-102). La pantalla recupera casi todo el margen de arriba y de abajo de
       * <main> (var(--e-6)), que aquí es alto que le falta al lienzo; deja var(--e-3).
       */
      :host {
        height: calc(100dvh - 4rem - 1px - 2 * var(--e-3));
        min-height: 34rem;
        margin-block: calc(var(--e-3) - var(--e-6));
      }
      .pantalla {
        height: 100%;
        grid-template-columns: minmax(23rem, 26rem) minmax(0, 1fr);
        grid-template-rows: auto minmax(0, 1fr) auto;
        grid-template-areas:
          'arriba arriba'
          'herramientas centro'
          'abajo abajo';
      }
      .arriba {
        grid-area: arriba;
      }
      /* El orden visual es el del DOM y el de tabulación: barra, pestañas, lienzo y tira. */
      .herramientas {
        grid-area: herramientas;
        order: 0;
        min-height: 0;
      }
      .centro {
        grid-area: centro;
        order: 0;
        min-height: 0;
        overflow: auto;
      }
      .abajo {
        grid-area: abajo;
        order: 0;
        max-height: 26dvh;
        overflow: auto;
        padding-block: var(--e-2);
        --tira-alto-miniatura: 4.5rem;
      }
    }
  `,
})
export class PanelFlyer {
  private readonly flyer = inject(FlyerService);
  private readonly campanas = inject(CampanasApi);
  private readonly sanitizer = inject(DomSanitizer);
  private readonly exportar = inject(EXPORTAR_PNG);
  private readonly guardar = inject(GUARDAR_ARCHIVO);
  private readonly injector = inject(Injector);
  private readonly ajustes = inject(SettingsStore);
  private readonly router = inject(Router);
  private readonly anfitrion = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly documento = inject(DOCUMENT);
  /** El control que abrió el editor de Texto, para volver a él si al cerrarlo no hay versión. */
  private abridorEditor: Element | null = null;
  private readonly lienzo = viewChild(LienzoFlyer);
  private readonly tituloEditor = viewChild<ElementRef<HTMLElement>>('tituloEditor');
  private readonly botonQuedarse = viewChild<ElementRef<HTMLButtonElement>>('quedarse');
  protected readonly campanaId = inject(ActivatedRoute).snapshot.paramMap.get('id') ?? '';
  /**
   * La maquetación de la versión abierta (T027). Pública y con este nombre: el `canDeactivate` de la
   * ruta (`app.routes.ts`) la busca para guardar antes de salir.
   */
  readonly editorMaquetacion = inject(EditorMaquetacion);
  /** Lo que el chat hace antes de pedir un cambio: guardar la maquetación pendiente (FR-118). */
  protected readonly guardarMaquetacion = () =>
    this.editorMaquetacion.pendiente() ? this.editorMaquetacion.vaciar() : null;

  /**
   * Lo escrito en un bloque del lienzo (T032, FR-120): **una** versión nueva con
   * `POST …/versiones/manual`, como una corrección a mano, sobre la versión abierta y con su ángulo,
   * firmada con el nombre de Ajustes. Antes se guarda la maquetación pendiente, para que la copia
   * del servidor lleve lo último (FR-118); si no se puede guardar, no se crea la versión. La copia
   * la hace el servidor en la misma operación: aquí solo se abre la versión nueva, que llega con sus
   * maquetaciones. Devuelve null si se guardó, o por qué no, para que el lienzo lo diga en su campo.
   */
  protected readonly escribirEnLienzo = async (t: TextoEscrito): Promise<FallaTexto | null> => {
    const base = t.base;
    if (this.editorMaquetacion.pendiente() && !(await this.editorMaquetacion.vaciar())) {
      return {
        texto:
          'No se guardó: la maquetación todavía no está guardada y la versión nueva tiene que llevarla. Resuélvelo arriba y vuelve a intentarlo.',
        fallas: [],
      };
    }
    let v: VersionFlyer;
    try {
      v = await this.flyer.escribir(
        this.campanaId,
        {
          angulo: base.angulo ?? 'ESPEJO',
          contenido: t.contenido,
          versionBaseId: base.id ?? null,
          fotoIdeal: base.fotoIdeal ?? null,
          actor: this.ajustes.staffUsuario().trim() || null,
        },
        t.idPeticion,
      );
    } catch (e) {
      const fallas = fallasDe(e);
      return {
        texto: fallas.length
          ? 'No se guardó: hay que corregir lo marcado.'
          : avisoDeError(e, 'guardar el texto').texto,
        fallas,
      };
    }
    await this.trasEscribir(v, base).catch(() => undefined);
    if (!this.avisoVersion()) {
      this.avisoVersion.set({
        tono: 'ok',
        texto: `El texto se guardó como v${v.numero}; la v${base.numero} no cambia.`,
      });
    }
    return null;
  };

  /**
   * La pestaña abierta, de ida y vuelta con `app-pestanas-flyer`. `undefined`: la recordada de la
   * sesión, o Diseños. «Corregir a mano» la pone en Texto.
   */
  protected readonly pestana = signal<PestanaFlyer | undefined>(undefined);
  protected readonly formato = signal<FormatoFlyer>('vertical');
  /** La foto en `data:`, de `app-foto-flyer`. */
  protected readonly foto = signal<string | null>(null);
  /** El fondo en `data:`, de `app-fondo-flyer`; se usa si es la imagen elegida (FR-130). */
  protected readonly fondo = signal<string | null>(null);
  protected readonly descargando = signal(false);
  protected readonly avisoDescarga = signal<Aviso | null>(null);
  /** «Sale tal como se ve, con 2 avisos de maquetación.»: una vez por descarga, sin preguntar. */
  protected readonly recordatorio = signal<string | null>(null);
  /** Las versiones cuya maquetación se cambió en esta visita (historia 3, escenario 9). */
  private readonly tocadas = signal<ReadonlySet<string>>(new Set());
  protected readonly cargando = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly vista = signal<FlyerVista | null>(null);
  /** La imagen que usa el flyer, la misma con la que se compone (FR-130). */
  protected readonly imagenEnUso = computed(() => {
    const v = this.vista();
    return v ? imagenDelFlyer(v) : null;
  });
  protected readonly campana = signal<Campana | null>(null);
  /**
   * La versión abierta en el lienzo: al entrar, la que está en uso o, si no hay, la última; tras
   * generar, la primera de las nuevas; si no, la que se abrió de la tira, de Diseños o del chat.
   */
  protected readonly mostrada = signal<VersionFlyer | null>(null);
  protected readonly generando = signal(false);
  /**
   * La última generación de esta visita (T060): su `idPeticion`, para reintentar solo lo que faltó, y
   * sus versiones enteras, para la tira. No sobrevive a recargar la página: la tira compone las demás
   * con el texto del resumen.
   */
  protected readonly tanda = signal<{
    idPeticion: string;
    versiones: VersionFlyer[];
    faltaron: number;
  } | null>(null);
  /** Cuántas faltaron en la última generación; 0 si ninguna. */
  protected readonly faltaron = computed(() => this.tanda()?.faltaron ?? 0);
  /** Las versiones que ya están enteras aquí, para que la tira las componga con su texto. */
  protected readonly completas = computed(() => {
    const m = this.mostrada();
    const tanda = this.tanda()?.versiones ?? [];
    return m ? [...tanda, m] : tanda;
  });
  /** El ángulo del editor: escrita desde cero, la versión va en el diseño de su ángulo. */
  protected readonly anguloEditor = signal<Angulo>('ESPEJO');
  /** Mientras se pone en uso o se valora la versión abierta. */
  protected readonly ocupado = signal(false);
  /** Lo que dijo la última generación, o su error: va en la tira, junto a «Generar». */
  protected readonly aviso = signal<Aviso | null>(null);
  protected readonly avisoAbrir = signal<Aviso | null>(null);
  /**
   * Lo que pasó con la versión abierta: si la corrección o el chat la dejaron en uso, o el error al
   * ponerla en uso o al valorarla. Va en el lienzo, separado del de «Generar».
   */
  protected readonly avisoVersion = signal<Aviso | null>(null);
  /** Abierto el editor: con la versión que se corrige, o sin ella para escribir desde cero. */
  protected readonly editando = signal<{ base: VersionFlyer | null } | null>(null);
  /** El texto del editor, que el lienzo pinta en vivo (FR-107). */
  protected readonly borrador = signal<Contenido | null>(null);
  /** Lo que enseña el lienzo: lo que se escribe o la versión abierta. */
  private readonly contenidoVisible = computed(() =>
    this.editando() ? this.borrador() : (this.mostrada()?.contenido ?? null),
  );
  /**
   * El diseño de lo que se ve: el de la versión abierta; mientras se edita, el de la base o, si se
   * escribe desde cero, el de su ángulo, como lo guardará el servidor (T060).
   */
  private readonly disenoVisible = computed(() => {
    const e = this.editando();
    if (!e) {
      return this.mostrada()?.diseno;
    }
    return e.base ? e.base.diseno : disenoDeAngulo(this.anguloEditor());
  });

  protected readonly costo = computed(() => costoLegible(this.vista()?.costo));

  /** Por qué no se puede descargar la versión que se ve, o null. */
  protected readonly bloqueoDescarga = computed(() => {
    const m = this.mostrada();
    if (!m) {
      return null;
    }
    if (m.bloqueada) {
      return 'Con hallazgos abiertos no se descarga: corrígela o descártalos con un motivo.';
    }
    if (this.vista()?.diasNoCaben) {
      return 'Los días anunciados no caben en el flyer: limítalos en la pestaña Datos para poder descargar.';
    }
    return null;
  });

  /**
   * Lo que la barra dice junto a «Descargar» desactivado: mientras se escribe, el lienzo enseña el
   * borrador y no la versión; sin versión abierta, no hay nada que bajar.
   */
  protected readonly bloqueoBarra = computed(() => {
    if (this.editando()) {
      return 'Mientras se escribe, el lienzo enseña el borrador: guárdalo o cancélalo para descargar.';
    }
    return this.mostrada() ? this.bloqueoDescarga() : this.sinVersion();
  });

  /** Lo que dicen Diseños, el chat y la barra cuando no hay versión abierta. */
  protected readonly sinVersion = computed(() =>
    (this.vista()?.versiones?.length ?? 0) > 0
      ? 'Abre una versión de la tira.'
      : 'Todavía no hay versiones.',
  );

  /**
   * La versión mostrada, en el formato elegido, con la foto y su maquetación, y los bloques que pintó
   * (para la capa de edición); null si no hay ninguna.
   */
  protected readonly compuesto = computed(() => this.componer(this.formato()));

  protected readonly svg = computed<SafeHtml | null>(() => {
    const c = this.compuesto();
    return c ? this.sanitizer.bypassSecurityTrustHtml(c.svg) : null;
  });

  /** Los avisos de la maquetación del formato que se ve (T026): no bloquean nada (FR-116). */
  protected readonly avisosMaquetacion = computed(() =>
    this.avisosDe(this.compuesto(), this.formato(), this.maquetacionVisible(this.formato())),
  );

  /** Lo que dice la barra del guardado, o null si no hay nada que se pueda cambiar. */
  protected readonly guardado = computed(() =>
    this.mostrada() && !this.editando() && this.editorMaquetacion.editable()
      ? this.editorMaquetacion.estado()
      : null,
  );

  /** La versión en uso cambió su maquetación en esta visita: hay que volver a descargarla. */
  protected readonly enUsoCambiada = computed(() => {
    const id = this.mostrada()?.id;
    return !!id && id === this.vista()?.versionEnUso?.id && this.tocadas().has(id);
  });

  /** Para la tira: la maquetación que se ve de las versiones ya abiertas. */
  protected readonly maquetacionDeTira = (id: string, formato: FormatoFlyer) =>
    this.editorMaquetacion.maquetacionDe(id, formato);

  protected readonly descripcion = computed(() => {
    const c = this.contenidoVisible();
    return c ? `Flyer: ${c.titular} ${c.titularAcento ?? ''}`.trim() : 'Flyer';
  });

  constructor() {
    void this.cargar();
    // Abrir otra versión o cambiar de formato abre su maquetación; la anterior se guarda ya (FR-113).
    effect(() => {
      const m = this.mostrada();
      const formato = this.formato();
      const v = this.vista();
      if (m?.id && v) {
        this.editorMaquetacion.abrir(this.campanaId, m, formato, !!v.archivada);
      }
    });
    // Un cambio de maquetación en esta visita: si es la versión en uso, se avisa que hay que volver
    // a descargarla (historia 3, escenario 9).
    effect(() => {
      const id = this.editorMaquetacion.versionId();
      if (id && this.editorMaquetacion.puedeDeshacer()) {
        untracked(() => this.tocadas.update((s) => (s.has(id) ? s : new Set([...s, id]))));
      }
    });
    // La pregunta al salir se lleva el foco: quien usa el teclado la tiene delante.
    effect(() => {
      if (this.editorMaquetacion.preguntaSalida()) {
        afterNextRender(() => this.botonQuedarse()?.nativeElement.focus(), {
          injector: this.injector,
        });
      }
    });
  }

  /** «Ana guardó otra maquetación de este formato el …»: quién y cuándo, si se sabe. */
  protected textoConflicto(c: Maquetacion): string {
    const quien = c.actualizadoPor?.trim() || 'Otra persona';
    const cuando = c.actualizadoEn ? ` (${formatoFechaHora(c.actualizadoEn)})` : '';
    return (
      `${quien} guardó otra maquetación de este formato${cuando} mientras la cambiabas. ` +
      '«Cargar la suya» la pone en el lienzo (la tuya queda en Deshacer); «Quedarme con la mía» ' +
      'guarda la tuya encima de la suya.'
    );
  }

  protected quedarmeConLaMia(): void {
    void this.editorMaquetacion.quedarmeConLaMia();
    this.devolverFocoAlLienzo();
  }

  protected cargarLaSuya(): void {
    this.editorMaquetacion.cargarLaSuya();
    this.devolverFocoAlLienzo();
  }

  /** «Quedarme y seguir» o «Salir sin guardar»: la pregunta se va y el foco no se pierde con ella. */
  protected responderSalida(salir: boolean): void {
    this.editorMaquetacion.responderSalida(salir);
    if (!salir) {
      this.devolverFocoAlLienzo();
    }
  }

  /** «Deshacer» y «Rehacer» de la barra: los hace el lienzo, que dice lo que pasó (T035). */
  protected deshacer(): void {
    const lienzo = this.lienzo();
    if (lienzo) {
      lienzo.deshacer();
    } else {
      this.editorMaquetacion.deshacer();
    }
  }

  protected rehacer(): void {
    const lienzo = this.lienzo();
    if (lienzo) {
      lienzo.rehacer();
    } else {
      this.editorMaquetacion.rehacer();
    }
  }

  /**
   * Ctrl+Z, y Ctrl+Mayús+Z o Ctrl+Y, en toda la pantalla y no solo sobre un bloque (T035): también
   * con el foco en la barra del bloque, en «Restablecer…» o en «Deshacer». No en un campo donde se
   * escribe (ahí deshace lo escrito, como siempre), ni si ya lo atendió el bloque, ni mientras no hay
   * maquetación que cambiar.
   */
  protected atajos(e: KeyboardEvent): void {
    const paso = atajoDeshacer(e);
    if (!paso || e.defaultPrevented || seEscribeEn(e.target) || !this.guardado()) {
      return;
    }
    e.preventDefault();
    if (paso === 'deshacer') {
      this.deshacer();
    } else {
      this.rehacer();
    }
  }

  /** Tras una pregunta que se va, el foco vuelve al título de la versión si se había perdido. */
  private devolverFocoAlLienzo(): void {
    afterNextRender(
      () => {
        const titulo = this.anfitrion.nativeElement.querySelector('#t-version');
        rescatarFoco(this.documento, titulo);
      },
      { injector: this.injector },
    );
  }

  /**
   * Generar las cuatro (T056) o, con `reintentar`, repetir la última petición con el mismo
   * `idPeticion`: el servidor devuelve las que ya existen y solo vuelve a llamar por las que faltaron
   * (R15, R18).
   */
  protected async generar(reintentar = false): Promise<void> {
    if (this.generando()) {
      return;
    }
    const antes = this.tanda();
    const idPeticion = reintentar && antes ? antes.idPeticion : nuevaPeticion();
    this.generando.set(true);
    this.aviso.set(null);
    try {
      const g = await this.flyer.generar(this.campanaId, idPeticion);
      this.avisoVersion.set(null);
      await this.recargar();
      const todas = g.versiones ?? [];
      this.tanda.set({ idPeticion, versiones: todas, faltaron: g.fallidas?.length ?? 0 });
      const yaEstaban = new Set(
        (antes?.idPeticion === idPeticion ? antes.versiones : []).map((v) => v.id),
      );
      // Se abre la primera de las nuevas (FR-106, US1 escenario 6), esté o no en uso.
      const nuevas = todas.filter((v) => !yaEstaban.has(v.id));
      this.mostrada.set(nuevas[0] ?? this.mostrada());
      this.aviso.set(avisoDeTanda(g));
    } catch (e) {
      this.aviso.set(avisoDeError(e, 'generar'));
    } finally {
      this.generando.set(false);
    }
  }

  /** Pone en uso la versión abierta, desde el lienzo. */
  protected async ponerEnUso(): Promise<void> {
    const m = this.mostrada();
    if (!m?.id || this.ocupado()) {
      return;
    }
    this.ocupado.set(true);
    this.avisoVersion.set(null);
    try {
      const vista = await this.flyer.ponerEnUso(this.campanaId, m.id);
      this.vista.set(vista);
      this.mostrada.set(vista.versionEnUso ?? m);
    } catch (e) {
      this.avisoVersion.set(avisoDeError(e, 'poner en uso la versión'));
      // Un 409 puede traer hallazgos nuevos de la revisión con los días de hoy: en la tira y en la
      // versión abierta.
      if (e instanceof HttpErrorResponse && e.status === 409) {
        await this.recargar().catch(() => undefined);
      }
      this.mostrada.set(await this.flyer.version(this.campanaId, m.id).catch(() => m));
    } finally {
      this.ocupado.set(false);
    }
  }

  /**
   * La valoración desde el lienzo. Desde FR-129 (12/10) solo llega «Recuperarla», que vuelve a marcar
   * «sirve» una versión descartada; se recarga el flyer para que «Poner en uso» quede activo.
   */
  protected async valorar(e: Valoracion): Promise<void> {
    if (this.ocupado()) {
      return;
    }
    this.ocupado.set(true);
    this.avisoVersion.set(null);
    try {
      const nueva = await this.flyer.valorar(this.campanaId, e.versionId, e.veredicto, e.motivo);
      await this.trasValorar(nueva);
    } catch (err) {
      this.avisoVersion.set(avisoDeError(err, 'guardar la valoración'));
    } finally {
      this.ocupado.set(false);
    }
  }

  /**
   * Cada formato: compone el PNG en memoria (las letras se comprueban ahí), registra la descarga con
   * su `idPeticion` y solo con el 204 guarda el archivo. Ante un 409 recarga la versión y el flyer:
   * puede haber hallazgos nuevos de la revisión con los días de hoy, o días que no caben.
   */
  protected async descargar(formatos: FormatoFlyer[]): Promise<void> {
    const m = this.mostrada();
    if (!m?.id || this.descargando() || this.bloqueoDescarga() || this.editando()) {
      return;
    }
    this.descargando.set(true);
    this.avisoDescarga.set(null);
    this.recordatorio.set(null);
    try {
      // Cada PNG sale con la maquetación guardada de su formato (FR-122): primero se guarda lo
      // pendiente. Si no se puede guardar, no se descarga algo distinto de lo guardado.
      if (!(await this.editorMaquetacion.vaciar())) {
        this.avisoDescarga.set({
          tono: 'aviso',
          texto:
            'La maquetación todavía no está guardada: no se descarga, para que el PNG sea igual al flyer guardado. Resuélvelo arriba y vuelve a descargar.',
        });
        return;
      }
      const piezas: { formato: FormatoFlyer; svg: string; avisos: number }[] = [];
      for (const f of formatos) {
        const maq = this.maquetacionDe(m, f);
        const c = this.componer(f, m.contenido ?? null, maq);
        if (!c) {
          return;
        }
        piezas.push({ formato: f, svg: c.svg, avisos: this.avisosDe(c, f, maq).length });
      }
      // Con avisos, se recuerda que sale tal como se ve, sin pedir confirmación (FR-116).
      this.recordatorio.set(recordatorioDeDescarga(piezas));
      for (const p of piezas) {
        const png = await this.exportar(p.svg);
        await this.flyer.registrarDescarga(
          this.campanaId,
          m.id,
          formatoDeApi(p.formato),
          nuevaPeticion(),
        );
        this.guardar(png, nombreDeArchivo(this.campana()?.nombre, m.numero, p.formato));
      }
      // Lo descargado ya no está «cambiado después de descargar» (FR-123), y la versión en uso ya
      // se volvió a bajar.
      const bajados: string[] = formatos.map(formatoDeApi);
      this.mostrada.update((v) =>
        v && v.id === m.id && v.maquetacionCambiada?.length
          ? {
              ...v,
              maquetacionCambiada: v.maquetacionCambiada.filter((x) => !bajados.includes(x)),
            }
          : v,
      );
      this.tocadas.update((s) => new Set([...s].filter((id) => id !== m.id)));
      await this.recargar();
    } catch (e) {
      if (e instanceof SinLetras) {
        this.avisoDescarga.set({ tono: 'aviso', texto: e.message });
      } else {
        this.avisoDescarga.set(avisoDeError(e, 'descargar el flyer'));
        if (e instanceof HttpErrorResponse && e.status === 409) {
          await this.recargar();
          this.mostrada.set(await this.flyer.version(this.campanaId, m.id).catch(() => m));
        }
      }
    } finally {
      this.descargando.set(false);
    }
  }

  protected async trasAjustes(v: FlyerVista): Promise<void> {
    this.vista.set(v);
    // Con los días cambiados, las versiones se revisaron de nuevo: la que se ve puede tener hallazgos.
    const m = this.mostrada();
    if (m?.id) {
      this.mostrada.set(await this.flyer.version(this.campanaId, m.id).catch(() => m));
    }
  }

  /** Abre en el lienzo una versión de la tira o del chat y lleva el foco a su título (SC-007: sin IA). */
  protected async abrir(id: string): Promise<void> {
    this.avisoAbrir.set(null);
    try {
      this.mostrar(await this.flyer.version(this.campanaId, id));
    } catch (e) {
      this.avisoAbrir.set(avisoDeError(e, 'abrir la versión'));
    }
  }

  protected async trasValorar(v: VersionFlyer): Promise<void> {
    if (v.id === this.mostrada()?.id) {
      this.mostrada.set(v);
    }
    // «No sirve» en la versión en uso la saca de uso.
    await this.recargar();
  }

  /**
   * Abre el editor en la pestaña Texto: para corregir `base`, o vacío para escribir desde cero
   * (FR-015, FR-016). Llega de «Corregir a mano» del lienzo y del chat, y de «Escribir a mano».
   */
  protected escribir(base: VersionFlyer | null): void {
    // La versión nueva copia la maquetación guardada de su base (FR-118): se guarda ya lo pendiente.
    void this.editorMaquetacion.vaciar();
    this.aviso.set(null);
    this.avisoVersion.set(null);
    this.borrador.set(null);
    this.abridorEditor = this.documento.activeElement;
    this.editando.set({ base });
    this.pestana.set('texto');
    afterNextRender(() => this.tituloEditor()?.nativeElement.focus(), { injector: this.injector });
  }

  /**
   * Cancelar el editor: el foco va al título de la versión. Si no hay ninguna (se escribía desde cero
   * sin versiones), al control que lo abrió o a «Escribir a mano» de la pestaña Texto (T035).
   */
  protected cerrarEditor(): void {
    const abridor = this.abridorEditor;
    this.abridorEditor = null;
    this.editando.set(null);
    this.borrador.set(null);
    afterNextRender(
      () => {
        this.lienzo()?.enfocar();
        const texto = this.anfitrion.nativeElement.querySelector(
          'app-pestanas-flyer [role="tabpanel"]:not([inert]) .herramienta',
        );
        rescatarFoco(this.documento, abridor, primerEnfocable(texto));
      },
      { injector: this.injector },
    );
  }

  /** Nació una versión en otro diseño (FR-108): se abre en el lienzo y la tira la recibe. */
  protected async trasDiseno(v: VersionFlyer): Promise<void> {
    this.mostrar(v);
    await this.recargar();
  }

  /**
   * La versión nueva se enseña arriba. Si se corrigió la que estaba en uso, se dice si la corrección
   * la reemplazó o si la anterior sigue en uso porque la nueva salió con hallazgos (T040).
   */
  protected async trasEscribir(
    v: VersionFlyer,
    base: VersionFlyer | null = this.editando()?.base ?? null,
  ): Promise<void> {
    const baseEnUso = !!base?.id && base.id === this.vista()?.versionEnUso?.id;
    this.editando.set(null);
    this.borrador.set(null);
    this.mostrar(v);
    await this.recargar();
    if (this.vista()?.versionEnUso?.id === v.id) {
      this.avisoVersion.set({
        tono: 'ok',
        texto: baseEnUso
          ? `La corrección pasó a estar en uso en lugar de la v${base!.numero}.`
          : `La v${v.numero} está en uso.`,
      });
    } else if (baseEnUso) {
      this.avisoVersion.set({
        tono: 'aviso',
        texto: `La v${base!.numero} sigue en uso hasta que la v${v.numero} quede sin hallazgos.`,
      });
    }
  }

  /**
   * Nació una versión desde el chat (T066): se abre y se recarga el flyer. Si reemplazó a la que
   * estaba en uso, se dice (FR-040).
   */
  protected async trasChat(e: { version: VersionFlyer; enUso: boolean }): Promise<void> {
    const antes = this.vista()?.versionEnUso?.numero;
    this.mostrar(e.version);
    await this.recargar();
    if (e.enUso) {
      this.avisoVersion.set({
        tono: 'ok',
        texto: antes
          ? `La v${e.version.numero} pasó a estar en uso en lugar de la v${antes}.`
          : `La v${e.version.numero} está en uso.`,
      });
    }
  }

  /**
   * El aviso de un bloque que no se escribe en el lienzo (FR-121) lleva a donde se cambia su texto:
   * la pestaña Datos o la Foto, con el foco en su primer control (T035; si no tiene ninguno, en la
   * pestaña), o el evento.
   */
  protected irA(destino: DestinoTexto): void {
    if (destino === 'evento') {
      const eventoId = this.campana()?.eventoId;
      if (eventoId) {
        void this.router.navigate(['/eventos', eventoId]);
      }
      return;
    }
    this.pestana.set(destino);
    afterNextRender(
      () => {
        const raiz = this.anfitrion.nativeElement;
        const panel = raiz.querySelector('app-pestanas-flyer [role="tabpanel"]:not([inert])');
        const pestana = raiz.querySelector('app-pestanas-flyer [role="tab"][aria-selected="true"]');
        [primerEnfocable(panel), pestana].find(enfocable)?.focus();
      },
      { injector: this.injector },
    );
  }

  protected async trasDescartar(v: VersionFlyer): Promise<void> {
    this.mostrada.set(v);
    // La v1 puede haber entrado en uso al quedar libre (FR-013).
    await this.recargar();
  }

  /**
   * Compone en un formato con su maquetación: el lienzo y la descarga usan el mismo texto (FR-122).
   * Sin maquetación (escribir desde cero), el SVG de la 003 y sin bloques.
   */
  private componer(
    formato: FormatoFlyer,
    contenido: Contenido | null = this.contenidoVisible(),
    maq: MaquetacionFormato | null = this.maquetacionVisible(formato),
  ): FlyerConBloques | null {
    const v = this.vista();
    if (!v || !contenido) {
      return null;
    }
    const imagen = { foto: this.foto(), fondo: this.fondo() };
    const diseno = this.disenoVisible();
    return maq
      ? componerVersionConBloques(v, contenido, imagen, formato, diseno, maq)
      : { svg: componerVersion(v, contenido, imagen, formato, diseno), bloques: [], quitados: [] };
  }

  /**
   * La maquetación de una versión en un formato: la que se ve en el editor si ya se abrió; si no, la
   * de su fila, o la del diseño. Null sin versión.
   */
  private maquetacionDe(
    v: VersionFlyer | null | undefined,
    formato: FormatoFlyer,
  ): MaquetacionFormato | null {
    if (!v?.id) {
      return null;
    }
    return (
      this.editorMaquetacion.maquetacionDe(v.id, formato) ??
      maquetacionDelFormato(v.maquetaciones, formato) ??
      SIN_CAMBIOS
    );
  }

  /**
   * La de lo que se ve: la de la versión abierta o, mientras se corrige, la de la base, que es la que
   * copiará la versión nueva (FR-118). Escribiendo desde cero no hay.
   */
  private maquetacionVisible(formato: FormatoFlyer): MaquetacionFormato | null {
    const e = this.editando();
    return this.maquetacionDe(e ? e.base : this.mostrada(), formato);
  }

  private avisosDe(
    c: FlyerConBloques | null,
    formato: FormatoFlyer,
    maq: MaquetacionFormato | null,
  ): AvisoMaquetacion[] {
    if (!c || !maq || this.editando()) {
      return [];
    }
    const diseno = disenoParaPlantilla(this.disenoVisible());
    return avisosDeMaquetacion(c.bloques, c.quitados, formato, fondoDelFlyer(diseno, maq), {
      diseno,
      maq,
    });
  }

  private mostrar(v: VersionFlyer): void {
    this.avisoVersion.set(null);
    this.recordatorio.set(null);
    this.mostrada.set(v);
    afterNextRender(() => this.lienzo()?.enfocar(), { injector: this.injector });
  }

  private async recargar(): Promise<void> {
    this.vista.set(await this.flyer.ver(this.campanaId));
  }

  /** Sin versión en uso se abre la última (US1, escenario 1); si no se puede traer, ninguna. */
  private async ultima(vista: FlyerVista): Promise<VersionFlyer | null> {
    const ultima = (vista.versiones ?? [])
      .filter((r) => !!r.id)
      .reduce<VersionResumen | null>(
        (a, r) => (!a || (r.numero ?? 0) > (a.numero ?? 0) ? r : a),
        null,
      );
    return ultima?.id ? this.flyer.version(this.campanaId, ultima.id).catch(() => null) : null;
  }

  private async cargar(): Promise<void> {
    try {
      const [vista, campana] = await Promise.all([
        this.flyer.ver(this.campanaId),
        this.campanas.campana(this.campanaId).catch(() => null),
      ]);
      this.vista.set(vista);
      this.mostrada.set(vista.versionEnUso ?? (await this.ultima(vista)));
      this.campana.set(campana);
    } catch (e) {
      this.error.set(
        e instanceof HttpErrorResponse && e.status === 404
          ? 'Esta campaña no existe.'
          : 'No se pudo cargar el flyer. Vuelve a intentarlo.',
      );
    } finally {
      this.cargando.set(false);
    }
  }
}

/**
 * «Sale tal como se ve, con 2 avisos de maquetación.» o, con varios formatos, en cuáles. Null sin
 * avisos.
 */
function recordatorioDeDescarga(
  piezas: { formato: FormatoFlyer; avisos: number }[],
): string | null {
  const con = piezas.filter((p) => p.avisos > 0);
  if (!con.length) {
    return null;
  }
  if (piezas.length === 1) {
    const n = con[0].avisos;
    return `Sale tal como se ve, con ${n} ${n === 1 ? 'aviso' : 'avisos'} de maquetación.`;
  }
  const partes = con.map(
    (p) => `${FORMATOS.find((f) => f.id === p.formato)?.nombre.toLowerCase()} (${p.avisos})`,
  );
  const donde =
    partes.length === 1
      ? partes[0]
      : `${partes.slice(0, -1).join(', ')} y ${partes[partes.length - 1]}`;
  return `Sale tal como se ve, con avisos de maquetación en ${donde}.`;
}
