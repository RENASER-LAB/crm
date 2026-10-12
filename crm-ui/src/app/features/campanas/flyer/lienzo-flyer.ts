import { LiveAnnouncer } from '@angular/cdk/a11y';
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
  inject,
  input,
  linkedSignal,
  output,
  signal,
  viewChild,
} from '@angular/core';
import type { SafeHtml } from '@angular/platform-browser';
import type { FlyerVista, VersionFlyer } from '../../../core/api/models';
import { formatoFechaHora } from '../../../shared/fechas';
import { NOMBRES_BLOQUE, TITULOS_AVISO, type AvisoMaquetacion } from './avisos-maquetacion';
import { FORMATOS } from './descarga';
import { EditorMaquetacion } from './editor-maquetacion';
import { HallazgosFlyer } from './hallazgos-flyer';
import {
  LIMITES,
  cajaFinal,
  transformDe,
  type AjusteBloque,
  type BloquePintado,
  type Caja,
  type IdBloque,
} from './maquetacion';
import { disenoParaPlantilla } from './para-plantilla';
import { DIMENSIONES, programaRecortado, type FormatoFlyer } from './plantilla';
import { costoDeVersionLegible, nombreDeAngulo, nombreDeDiseno, type Aviso } from './textos-flyer';

let siguienteId = 0;

/** Lo que pide el lienzo al valorar la versión abierta; el panel llama a `FlyerService.valorar`. */
export interface Valoracion {
  versionId: string;
  veredicto: 'SIRVE' | 'NO_SIRVE';
  /** Solo con «no sirve», y opcional (hasta 300): es lo que aprende el redactor. */
  motivo: string | null;
}

/** El imán pega el bloque a una guía que quede a menos de 8 px del lienzo (research R3, FR-111). */
export const IMAN_PX = 8;
/** Las flechas mueven 5 px y, con Mayús, 40 (research R3). */
export const PASO_TECLADO = 5;
export const PASO_GRANDE = 40;
/** Alt+↑ y Alt+↓ cambian la escala un 5 %. */
export const PASO_ESCALA = 0.05;

/** Las cuatro asas del bloque elegido: arriba a la izquierda, arriba a la derecha… */
export type Asa = 'nw' | 'ne' | 'sw' | 'se';
const ASAS: readonly Asa[] = ['nw', 'ne', 'sw', 'se'];

/** Las líneas de las guías, en píxeles del lienzo: verticales (`x`) y horizontales (`y`). */
export interface Guias {
  x: number[];
  y: number[];
}

interface Punto {
  x: number;
  y: number;
}

/** Lo que va quedando de un arrastre: el ajuste que se guardará al soltar y su caja. */
interface Paso {
  ajuste: AjusteBloque;
  caja: Caja;
  guias: Guias;
}

/** Un arrastre en curso, de `pointerdown` a `pointerup`. */
interface Gesto {
  id: IdBloque;
  modo: 'mover' | Asa;
  pointerId: number;
  /** Dónde estaba el puntero al empezar, en píxeles del lienzo. */
  origen: Punto;
  /** La caja final del bloque al empezar. */
  inicio: Caja;
  /** Su caja en el diseño. */
  inicial: Caja;
  /** Su ajuste al empezar. */
  ajuste: AjusteBloque;
  /** Su `<g data-bloque>` en el SVG del flyer, y el `transform` que tenía. */
  grupo: Element | null;
  original: string | null;
  ultimo: Paso | null;
}

const acotar = (n: number, l: { min: number; max: number }) => Math.min(l.max, Math.max(l.min, n));
const dos = (n: number) => Math.round(n * 100) / 100;
const iguales = (a: Caja, b: Caja) =>
  a.x === b.x && a.y === b.y && a.ancho === b.ancho && a.alto === b.alto;
const sinGuias = (): Guias => ({ x: [], y: [] });

/** «Titular», «Datos del evento», «Quien da la sesión»: el nombre del bloque, sin artículo. */
export function nombreDeBloque(id: IdBloque): string {
  const nombre = NOMBRES_BLOQUE[id].nombre.replace(/^(el|la|los|las) /, '');
  return nombre.charAt(0).toUpperCase() + nombre.slice(1);
}

/**
 * El imán (research R3, FR-111): si un borde o el centro de la caja queda a menos de 8 px de un borde
 * o del centro del lienzo o de otro bloque, la caja se pega ahí. Sin imán (Alt) no se mueve. Las guías
 * son las líneas con las que la caja queda alineada. Nunca impide soltar.
 */
export function imantar(
  caja: Caja,
  otras: readonly Caja[],
  lienzo: { ancho: number; alto: number },
  conIman = true,
): { caja: Caja; guias: Guias } {
  const lineas = (inicio: number, lado: number, todas: readonly Caja[], eje: 'x' | 'y') => {
    const largo = eje === 'x' ? lienzo.ancho : lienzo.alto;
    const objetivos = [0, largo / 2, largo];
    for (const c of todas) {
      const p = eje === 'x' ? c.x : c.y;
      const l = eje === 'x' ? c.ancho : c.alto;
      objetivos.push(p, p + l / 2, p + l);
    }
    const propias = [inicio, inicio + lado / 2, inicio + lado];
    return { objetivos, propias };
  };
  const pegar = (inicio: number, lado: number, eje: 'x' | 'y') => {
    const { objetivos } = lineas(inicio, lado, otras, eje);
    let mejor = 0;
    let distancia = Infinity;
    if (conIman) {
      for (const p of [inicio, inicio + lado / 2, inicio + lado]) {
        for (const o of objetivos) {
          const d = o - p;
          if (Math.abs(d) < IMAN_PX && Math.abs(d) < distancia) {
            distancia = Math.abs(d);
            mejor = d;
          }
        }
      }
    }
    const nuevo = inicio + mejor;
    const propias = [nuevo, nuevo + lado / 2, nuevo + lado];
    const guias = [...new Set(objetivos.filter((o) => propias.some((p) => Math.abs(o - p) < 0.5)))];
    return { nuevo, guias };
  };
  const x = pegar(caja.x, caja.ancho, 'x');
  const y = pegar(caja.y, caja.alto, 'y');
  return { caja: { ...caja, x: x.nuevo, y: y.nuevo }, guias: { x: x.guias, y: y.guias } };
}

/**
 * Lo que deja un asa en la caja `inicio` con el puntero en `p`: la esquina opuesta se queda quieta.
 * En un texto cambia la escala, la misma en los dos ejes; en la foto, su ancho y su alto (research R3).
 */
export function redimensionar(
  id: IdBloque,
  inicial: Caja,
  inicio: Caja,
  asa: Asa,
  p: Punto,
): { ajuste: AjusteBloque; caja: Caja } {
  const oeste = asa.endsWith('w');
  const norte = asa.startsWith('n');
  const fijoX = oeste ? inicio.x + inicio.ancho : inicio.x;
  const fijoY = norte ? inicio.y + inicio.alto : inicio.y;
  const ancho = Math.max(0, oeste ? fijoX - p.x : p.x - fijoX);
  const alto = Math.max(0, norte ? fijoY - p.y : p.y - fijoY);
  if (id === 'foto') {
    const w = Math.round(acotar(ancho, LIMITES.lado));
    const h = Math.round(acotar(alto, LIMITES.lado));
    const x = Math.round(oeste ? fijoX - w : fijoX);
    const y = Math.round(norte ? fijoY - h : fijoY);
    return { ajuste: { x, y, ancho: w, alto: h }, caja: { x, y, ancho: w, alto: h } };
  }
  const escala = dos(
    acotar(
      (ancho / Math.max(1, inicial.ancho) + alto / Math.max(1, inicial.alto)) / 2,
      LIMITES.escala,
    ),
  );
  const tamano = cajaFinal(inicial, { escala });
  const x = Math.round(oeste ? fijoX - tamano.ancho : fijoX);
  const y = Math.round(norte ? fijoY - tamano.alto : fijoY);
  const ajuste = { x, y, escala };
  return { ajuste, caja: cajaFinal(inicial, ajuste) };
}

/**
 * El centro de la pantalla del flyer (specs/005, T007; FR-101, FR-104 y FR-105): la versión abierta,
 * grande, con lo que se hace sobre ella.
 *
 * - **La barra de la versión**: su número, su ángulo, su diseño, si está en uso, su origen, su fecha y
 *   su costo, y «Poner en uso» con la regla de FR-013 de la 003: con hallazgos no se pone en uso, y el
 *   motivo se lee junto al botón. «Descargar» está arriba, en la barra (tipo Canva). En una campaña
 *   archivada solo se ve.
 * - **Sin valoración** (decisión del dueño del 12/10, FR-129): «Sirve» y «No sirve» no se ven. Una
 *   versión que ya estaba «no sirve» ofrece «Recuperarla», para no quedar bloqueada sin explicación.
 * - **Los avisos**: los hallazgos (`app-hallazgos-flyer`, que descarta con su motivo) con «Corregir a
 *   mano», los datos cambiados desde la última descarga (FR-028 de la 003), la maquetación cambiada
 *   desde la última descarga (FR-123) o en la versión en uso (historia 3, escenario 9), el nombre del
 *   evento que sale cortado (R14 de la 003), la campaña pasada, «El caso» sin caso, el titular que
 *   sobra y los avisos de la maquetación (T026, FR-116), que nunca bloquean.
 * - **El SVG**, en línea y del tamaño que quepa en el alto y el ancho que quedan: la historia
 *   (1080 × 1920) se ve entera sin desplazar.
 *
 * **La capa de edición** (specs/005, T028; research R3; FR-110, FR-111, FR-114 y FR-117): un segundo
 * `<svg>` con el mismo `viewBox`, encima del flyer y solo desde 1024 px. Lleva un rectángulo por bloque,
 * que se enfoca con Tab en orden de lectura, y el marco con cuatro asas del elegido. El flyer de
 * debajo nunca la lleva, así que no llega al PNG.
 *
 * - **Arrastrar y las asas**: eventos de puntero con captura; el puntero pasa al lienzo con
 *   `getScreenCTM().inverse()`. Mientras se arrastra solo cambia el `transform` del `<g data-bloque>`
 *   del flyer, en `requestAnimationFrame` (SC-106); al soltar hay **un** cambio en el editor y el SVG
 *   se recompone una vez. Las asas cambian la escala; en la foto, su ancho y su alto.
 * - **Guías e imán**: los bordes y centros del lienzo y de los otros bloques, a menos de 8 px. Alt
 *   desactiva el imán.
 * - **Teclado**: las flechas mueven 5 px (Mayús, 40); Alt+↑ y Alt+↓ cambian la escala un 5 %; Ctrl+Z
 *   deshace y Ctrl+Mayús+Z o Ctrl+Y rehacen; Intro o Espacio eligen el bloque y Esc lo suelta. Cada
 *   paso se anuncia con `LiveAnnouncer`. Supr y Retroceso no borran nada (FR-117).
 * - **La barra del bloque** ocupa, mientras hay un bloque elegido, el sitio de la cabecera de la
 *   versión en la columna de la derecha: así no le quita alto al flyer en 1366 × 768 (una barra
 *   encima del lienzo sí se lo quitaba). Tiene la posición, la escala (o el ancho y el alto de la
 *   foto), los avisos del bloque, «Traer al centro», «Restablecer bloque» y «Restablecer formato»; no
 *   ofrece borrar.
 *
 * No guarda estado de la pantalla ni llama a la API (R8): el panel le pasa lo que pinta, escucha
 * `ponerEnUso` y `valorar` (solo para recuperar), y le devuelve si está ocupado y el aviso
 * de la última acción. Solo descartar un hallazgo lo hace `app-hallazgos-flyer` por dentro, como hoy, y el
 * lienzo reenvía la versión que queda en `cambio`. La maquetación la cambia en el `EditorMaquetacion`
 * que provee el panel.
 *
 * El SVG llega ya compuesto y marcado como seguro por el panel (`bypassSecurityTrustHtml` sobre la
 * salida de la plantilla, que escapa todo el texto que mete): el lienzo no lo vuelve a tocar, salvo el
 * `transform` de un bloque mientras se arrastra.
 */
@Component({
  selector: 'app-lienzo-flyer',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [HallazgosFlyer],
  template: `
    <div class="lado">
      @if (version(); as m) {
        @if (bloqueElegido(); as b) {
          <section
            class="barra-bloque"
            [attr.aria-labelledby]="idBarraBloque"
            (keydown.escape)="soltar(true)"
          >
            <div class="cabecera">
              <h2 class="titulo" [id]="idBarraBloque">{{ nombre(b.id) }}</h2>
              <button type="button" class="listo" (click)="soltar(true)">Listo</button>
            </div>
            @if (cajaElegida(); as c) {
              <div class="campos">
                <label class="campo">
                  <span>Desde la izquierda (px)</span>
                  <input
                    type="number"
                    name="x"
                    inputmode="numeric"
                    step="1"
                    [min]="limites.posicion.min"
                    [max]="limites.posicion.max"
                    [value]="redondo(c.x)"
                    (change)="escribir('x', $event)"
                  />
                </label>
                <label class="campo">
                  <span>Desde arriba (px)</span>
                  <input
                    type="number"
                    name="y"
                    inputmode="numeric"
                    step="1"
                    [min]="limites.posicion.min"
                    [max]="limites.posicion.max"
                    [value]="redondo(c.y)"
                    (change)="escribir('y', $event)"
                  />
                </label>
                @if (b.id === 'foto') {
                  <label class="campo">
                    <span>Ancho (px)</span>
                    <input
                      type="number"
                      name="ancho"
                      inputmode="numeric"
                      step="1"
                      [min]="limites.lado.min"
                      [max]="limites.lado.max"
                      [value]="redondo(c.ancho)"
                      (change)="escribir('ancho', $event)"
                    />
                  </label>
                  <label class="campo">
                    <span>Alto (px)</span>
                    <input
                      type="number"
                      name="alto"
                      inputmode="numeric"
                      step="1"
                      [min]="limites.lado.min"
                      [max]="limites.lado.max"
                      [value]="redondo(c.alto)"
                      (change)="escribir('alto', $event)"
                    />
                  </label>
                } @else {
                  <label class="campo">
                    <span>Tamaño (%)</span>
                    <input
                      type="number"
                      name="escala"
                      inputmode="numeric"
                      step="5"
                      [min]="escalaMinima"
                      [max]="escalaMaxima"
                      [value]="porcentaje()"
                      (change)="escribir('escala', $event)"
                    />
                  </label>
                }
              </div>
            }
            <p class="nota" [id]="idAyuda">
              Arrástralo o tira de sus esquinas. Con el teclado: flechas para moverlo (con Mayús,
              más lejos) y Alt + ↑ o Alt + ↓ para el tamaño. Ctrl + Z deshace.
            </p>
            @for (a of avisosDe(b.id); track $index) {
              <p class="caja aviso">{{ a.texto }}</p>
            }
            <div class="botones">
              <button type="button" (click)="alCentro()">Traer al centro</button>
              <button type="button" [disabled]="!bloqueCambiado()" (click)="restablecerBloque()">
                Restablecer bloque
              </button>
              <button type="button" [disabled]="!formatoCambiado()" (click)="restablecerFormato()">
                Restablecer formato
              </button>
            </div>
          </section>
        } @else {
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

            @if (!archivada() && !enUso() && m.veredicto !== 'NO_SIRVE') {
              <span class="acciones">
                <button
                  type="button"
                  class="primary"
                  (click)="pedirEnUso(m)"
                  [disabled]="!!bloqueo() || ocupado()"
                  [attr.aria-describedby]="bloqueo() ? idBloqueo : null"
                >
                  {{ ocupado() && pedido() === 'enUso' ? 'Poniendo en uso…' : 'Poner en uso' }}
                </button>
              </span>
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
        @if (maquetacionCambiada(); as formatos) {
          <p class="caja aviso" role="status">
            La maquetación {{ formatos }} cambió desde la última descarga: el flyer que circula ya
            no coincide. Descárgalo otra vez.
          </p>
        }
        @if (enUsoCambiada() && enUso()) {
          <p class="caja aviso en-uso-cambiada" role="status">
            Cambiaste la maquetación de la versión en uso. Sigue en uso; si ya la compartiste,
            descárgala otra vez.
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
        @if (version() && avisosMaquetacion().length) {
          <section class="avisos-maq" [attr.aria-labelledby]="idAvisos">
            <h3 [id]="idAvisos">Avisos de la maquetación ({{ avisosMaquetacion().length }})</h3>
            <p class="nota">No impiden guardar ni descargar: el flyer sale tal como se ve.</p>
            <ul>
              @for (a of avisosMaquetacion(); track $index) {
                <li class="caja aviso">
                  @if (capaActiva()) {
                    <button type="button" class="ir" (click)="irAlBloque(a.bloque)">
                      <strong>{{ tituloAviso(a) }}.</strong> {{ a.texto }}
                    </button>
                  } @else {
                    <strong>{{ tituloAviso(a) }}.</strong> {{ a.texto }}
                  }
                </li>
              }
            </ul>
          </section>
        }
      </div>
    </div>

    <div class="marco">
      @if (svg(); as s) {
        <div class="hoja" [attr.data-formato]="formato()">
          <div
            #lienzo
            class="lienzo"
            [attr.data-formato]="formato()"
            role="img"
            [attr.aria-label]="descripcion()"
            [innerHTML]="s"
          ></div>
          @if (capaActiva()) {
            <svg
              #capa
              class="capa"
              [attr.viewBox]="'0 0 ' + dims().ancho + ' ' + dims().alto"
              role="group"
              aria-label="Bloques del flyer"
              (pointerdown)="tocarFondo($event)"
              (pointermove)="mover($event)"
              (pointerup)="terminar($event)"
              (pointercancel)="cancelar()"
            >
              @for (b of bloquesCapa(); track b.id) {
                @let c = cajaDe(b);
                <rect
                  class="bloque"
                  [class.elegido]="b.id === elegido()"
                  [class.con-aviso]="avisosPorBloque().has(b.id)"
                  [attr.data-id]="b.id"
                  [attr.x]="c.x"
                  [attr.y]="c.y"
                  [attr.width]="c.ancho"
                  [attr.height]="c.alto"
                  vector-effect="non-scaling-stroke"
                  role="button"
                  tabindex="0"
                  [attr.aria-label]="etiqueta(b.id)"
                  [attr.aria-pressed]="b.id === elegido()"
                  [attr.aria-describedby]="idAyudaCapa"
                  (pointerdown)="empezar($event, b, 'mover')"
                  (keydown)="teclas($event, b)"
                />
              }
              @for (b of bloquesConAviso(); track b.id) {
                @let c = cajaDe(b);
                <g class="marca-aviso" aria-hidden="true">
                  <circle [attr.cx]="c.x + c.ancho" [attr.cy]="c.y" [attr.r]="11 * unidad()" />
                  <text
                    [attr.x]="c.x + c.ancho"
                    [attr.y]="c.y"
                    [attr.font-size]="15 * unidad()"
                    text-anchor="middle"
                    dominant-baseline="central"
                  >
                    !
                  </text>
                </g>
              }
              @if (guias(); as g) {
                @for (x of g.x; track x) {
                  <line
                    class="guia"
                    [attr.x1]="x"
                    [attr.x2]="x"
                    y1="0"
                    [attr.y2]="dims().alto"
                    vector-effect="non-scaling-stroke"
                  />
                }
                @for (y of g.y; track y) {
                  <line
                    class="guia"
                    x1="0"
                    [attr.x2]="dims().ancho"
                    [attr.y1]="y"
                    [attr.y2]="y"
                    vector-effect="non-scaling-stroke"
                  />
                }
              }
              @if (bloqueElegido(); as b) {
                @if (cajaElegida(); as c) {
                  <rect
                    class="marco-elegido"
                    [attr.x]="c.x"
                    [attr.y]="c.y"
                    [attr.width]="c.ancho"
                    [attr.height]="c.alto"
                    vector-effect="non-scaling-stroke"
                    aria-hidden="true"
                  />
                  @for (a of asas; track a) {
                    @let p = esquina(c, a);
                    <g
                      class="asa"
                      [attr.data-asa]="a"
                      aria-hidden="true"
                      (pointerdown)="empezar($event, b, a)"
                    >
                      <rect
                        class="toque"
                        [attr.x]="p.x - 22 * unidad()"
                        [attr.y]="p.y - 22 * unidad()"
                        [attr.width]="44 * unidad()"
                        [attr.height]="44 * unidad()"
                      />
                      <rect
                        class="punto"
                        [attr.x]="p.x - 7 * unidad()"
                        [attr.y]="p.y - 7 * unidad()"
                        [attr.width]="14 * unidad()"
                        [attr.height]="14 * unidad()"
                        vector-effect="non-scaling-stroke"
                      />
                    </g>
                  }
                }
              }
            </svg>
            <p class="sr-only" [id]="idAyudaCapa">
              Intro elige el bloque. Las flechas lo mueven 5 píxeles; con Mayús, 40. Alt y flecha
              arriba o abajo cambian su tamaño. Control Z deshace. Escape lo suelta.
            </p>
          }
        </div>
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
        grid-template-columns: minmax(0, 1fr) minmax(12rem, 15rem);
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
    /* La barra del bloque elegido (T028): ocupa el sitio de la cabecera de la versión. */
    .barra-bloque {
      flex: none;
      display: flex;
      flex-direction: column;
      gap: var(--e-3);
      .cabecera {
        justify-content: space-between;
        flex-wrap: nowrap;
      }
      .listo {
        flex: none;
      }
    }
    .campos {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(6rem, 1fr));
      gap: var(--e-2);
      .campo span {
        font-size: var(--fs-xs);
        font-weight: 550;
        color: var(--texto-sec);
      }
      input {
        width: 100%;
        min-width: 0;
        font-variant-numeric: tabular-nums;
      }
    }
    .botones {
      display: flex;
      flex-direction: column;
      gap: var(--e-2);
      button {
        width: 100%;
      }
    }
    .avisos-maq {
      display: flex;
      flex-direction: column;
      gap: var(--e-2);
      h3 {
        font-size: var(--fs-sm);
        font-weight: 650;
      }
      ul {
        list-style: none;
        margin: 0;
        padding: 0;
        display: flex;
        flex-direction: column;
        gap: var(--e-2);
      }
      li {
        overflow-wrap: anywhere;
      }
      .ir {
        display: block;
        width: 100%;
        min-height: 2.5rem;
        padding: 0;
        border: 0;
        background: none;
        color: inherit;
        font: inherit;
        font-weight: 400;
        text-align: left;
        cursor: pointer;
        &:hover:not(:disabled) {
          background: none;
          text-decoration: underline;
        }
      }
    }
    @media (pointer: coarse) {
      .avisos-maq .ir {
        min-height: 2.75rem;
      }
    }
    /*
     * El lienzo ocupa lo que queda y el SVG se ajusta al lado que limite, con su proporción: ancho =
     * min(ancho disponible, alto disponible × proporción). Sin alto definido (la página se desplaza,
     * por debajo de 1024 px), el marco toma un alto mínimo que deja ver el flyer entero. Desde 1024 px
     * la rejilla del panel le da un alto acotado (FR-102): el mínimo baja para que quepa en 1366 × 768.
     */
    /* La mesa de trabajo: un fondo neutro con puntos, y el flyer encima con sombra (tipo Canva). */
    .marco {
      padding: var(--e-4);
      border-radius: var(--r-md);
      background-color: var(--superficie-2);
      background-image: radial-gradient(
        color-mix(in srgb, var(--texto) 12%, transparent) 1px,
        transparent 1px
      );
      background-size: 1.25rem 1.25rem;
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
    /* La hoja lleva el flyer y, encima, la capa de edición con el mismo tamaño. */
    .hoja {
      --ancho: 4;
      --alto: 5;
      position: relative;
      aspect-ratio: var(--ancho) / var(--alto);
      width: min(100cqw, 100cqh * var(--ancho) / var(--alto));
    }
    .hoja[data-formato='cuadrado'] {
      --ancho: 1;
      --alto: 1;
    }
    .hoja[data-formato='historia'] {
      --ancho: 9;
      --alto: 16;
    }
    .lienzo {
      width: 100%;
      height: 100%;
    }
    .lienzo ::ng-deep svg {
      display: block;
      width: 100%;
      height: 100%;
      border-radius: var(--r-sm);
      box-shadow: var(--sombra-2);
    }
    /*
     * La capa de edición: transparente, encima del flyer y del mismo tamaño. Deja ver lo que sale de
     * la hoja (overflow visible) para poder agarrar un bloque que quedó fuera.
     */
    .capa {
      position: absolute;
      inset: 0;
      width: 100%;
      height: 100%;
      overflow: visible;
      touch-action: none;
      user-select: none;
    }
    .bloque {
      fill: transparent;
      stroke: transparent;
      stroke-width: 2px;
      pointer-events: all;
      cursor: move;
      outline: none;
    }
    .bloque:hover {
      stroke: var(--azul);
      stroke-dasharray: 6 4;
    }
    .bloque.con-aviso {
      stroke: var(--puerta-warn);
      stroke-width: 2px;
      stroke-dasharray: 8 5;
    }
    /* El foco se ve siempre, también sobre una foto oscura: un borde ancho, doble y de color. */
    .bloque:focus-visible {
      stroke: var(--azul);
      stroke-width: 4px;
      stroke-dasharray: none;
      filter: drop-shadow(0 0 2px #fff);
    }
    .marco-elegido {
      fill: none;
      stroke: var(--azul);
      stroke-width: 2px;
      pointer-events: none;
      filter: drop-shadow(0 0 1px #fff);
    }
    .asa {
      cursor: nwse-resize;
    }
    .asa[data-asa='ne'],
    .asa[data-asa='sw'] {
      cursor: nesw-resize;
    }
    .asa .toque {
      fill: transparent;
      pointer-events: all;
    }
    .asa .punto {
      fill: #fff;
      stroke: var(--azul);
      stroke-width: 2px;
      pointer-events: none;
    }
    .guia {
      stroke: var(--azul);
      stroke-width: 1.5px;
      stroke-dasharray: 6 4;
      pointer-events: none;
    }
    .marca-aviso {
      pointer-events: none;
      circle {
        fill: var(--puerta-warn);
        stroke: #fff;
        stroke-width: 2px;
        vector-effect: non-scaling-stroke;
      }
      text {
        fill: var(--puerta-warn-texto);
        font-family: var(--fuente);
        font-weight: 800;
      }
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
  /** Los bloques que pintó la plantilla en el SVG que se ve (T021), para la capa de edición. */
  readonly bloques = input<readonly BloquePintado[]>([]);
  /** Los avisos de la maquetación del formato que se ve (T026): en el bloque y en una lista. */
  readonly avisosMaquetacion = input<readonly AvisoMaquetacion[]>([]);
  /** La maquetación de la versión abierta cambió en esta visita (historia 3, escenario 9). */
  readonly enUsoCambiada = input(false);

  /** Poner en uso la versión con este id. */
  readonly ponerEnUso = output<string>();
  /** Valorar la versión abierta: solo «Recuperarla», que la vuelve a marcar «sirve». */
  readonly valorar = output<Valoracion>();

  /** «Corregir a mano»: el panel abre la pestaña Texto con esta versión. */
  readonly corregir = output<VersionFlyer>();
  /** La versión tal como queda tras descartar un hallazgo. */
  readonly cambio = output<VersionFlyer>();

  /** El estado de la maquetación: lo provee el panel. Sin él, la capa de edición no se monta. */
  private readonly editor = inject(EditorMaquetacion, { optional: true });
  private readonly anunciador = inject(LiveAnnouncer);
  private readonly injector = inject(Injector);

  private readonly id = ++siguienteId;
  protected readonly idBloqueo = `bloqueo-en-uso-${this.id}`;
  protected readonly idBarraBloque = `barra-bloque-${this.id}`;
  protected readonly idAyuda = `ayuda-bloque-${this.id}`;
  protected readonly idAyudaCapa = `ayuda-capa-${this.id}`;
  protected readonly idAvisos = `avisos-maquetacion-${this.id}`;
  protected readonly asas = ASAS;
  protected readonly limites = LIMITES;
  protected readonly escalaMinima = Math.round(LIMITES.escala.min * 100);
  protected readonly escalaMaxima = Math.round(LIMITES.escala.max * 100);

  /** Qué botón se pulsó, para decir «Poniendo en uso…» o «Recuperando…» en el suyo. */
  protected readonly pedido = signal<'enUso' | 'recuperar' | null>(null);

  private readonly titulo = viewChild<ElementRef<HTMLElement>>('titulo');
  private readonly lienzo = viewChild<ElementRef<HTMLElement>>('lienzo');
  private readonly capa = viewChild<ElementRef<SVGSVGElement>>('capa');

  /** Desde 1024 px (`64rem`) se edita; por debajo, la capa no se monta (research R9). */
  private readonly ancha = signal(false);
  /** Cuántas unidades del lienzo mide un píxel de la pantalla: las asas miden 44 px en pantalla. */
  protected readonly unidad = signal(2.5);

  /** El bloque elegido; se suelta al cambiar de versión o de formato. */
  protected readonly elegido = linkedSignal<string, IdBloque | null>({
    source: () => `${this.version()?.id ?? ''}|${this.formato()}`,
    computation: () => null,
  });
  /** Mientras se arrastra: la caja que va quedando del bloque y las guías con que se alinea. */
  private readonly provisional = signal<{ id: IdBloque; caja: Caja; guias: Guias } | null>(null);
  private gesto: Gesto | null = null;
  private cuadroPedido = false;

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

  /**
   * «del formato historia» o «de los formatos vertical y historia»: los formatos con la maquetación
   * cambiada después de su última descarga (FR-123), o null.
   */
  protected readonly maquetacionCambiada = computed(() => {
    const cambiados: readonly string[] = this.version()?.maquetacionCambiada ?? [];
    const nombres = FORMATOS.filter((f) => cambiados.includes(f.id.toUpperCase())).map((f) =>
      f.nombre.toLowerCase(),
    );
    if (!nombres.length) {
      return null;
    }
    return nombres.length === 1 ? `del formato ${nombres[0]}` : `de los formatos ${lista(nombres)}`;
  });

  protected readonly dims = computed(() => DIMENSIONES[this.formato()]);

  /**
   * La capa se monta desde 1024 px, con el editor abierto en esta versión y este formato, en una
   * campaña que se puede cambiar y con bloques que mover.
   */
  protected readonly capaActiva = computed(() => {
    const e = this.editor;
    const m = this.version();
    return (
      this.ancha() &&
      !!e &&
      !!m?.id &&
      !!this.svg() &&
      this.bloques().length > 0 &&
      e.editable() &&
      e.versionId() === m.id &&
      e.formato() === this.formato()
    );
  });

  /**
   * Los bloques de la capa, en el orden de lectura del diseño (de arriba abajo y de izquierda a
   * derecha), que es el de Tab. Es el de su caja en el diseño y no el de dónde quedan: si no, mover
   * un bloque lo cambiaba de sitio en el DOM y perdía el foco. La foto va primero: queda debajo de
   * todo y no tapa a los demás.
   */
  protected readonly bloquesCapa = computed(() => {
    const vistos = new Set<IdBloque>();
    return this.bloques()
      .filter((b) => !vistos.has(b.id) && !!vistos.add(b.id))
      .sort((a, b) => {
        if ((a.id === 'foto') !== (b.id === 'foto')) {
          return a.id === 'foto' ? -1 : 1;
        }
        return a.inicial.y - b.inicial.y || a.inicial.x - b.inicial.x;
      });
  });

  protected readonly avisosPorBloque = computed(() => {
    const mapa = new Map<IdBloque, AvisoMaquetacion[]>();
    for (const a of this.avisosMaquetacion()) {
      mapa.set(a.bloque, [...(mapa.get(a.bloque) ?? []), a]);
    }
    return mapa;
  });

  protected readonly bloquesConAviso = computed(() =>
    this.bloquesCapa().filter((b) => this.avisosPorBloque().has(b.id)),
  );

  /** El bloque elegido, si la capa está montada y el diseño lo pintó. */
  protected readonly bloqueElegido = computed(() => {
    const id = this.elegido();
    return (this.capaActiva() && this.bloquesCapa().find((b) => b.id === id)) || null;
  });

  /** El ajuste del bloque elegido en la maquetación que se ve. */
  private readonly ajusteElegido = computed<AjusteBloque>(() => {
    const id = this.elegido();
    return (id && this.editor?.maquetacion().bloques[id]) || {};
  });

  protected readonly cajaElegida = computed(() => {
    const b = this.bloqueElegido();
    return b ? this.cajaDe(b) : null;
  });

  protected readonly porcentaje = computed(() =>
    Math.round((this.ajusteElegido().escala ?? 1) * 100),
  );
  protected readonly bloqueCambiado = computed(() => Object.keys(this.ajusteElegido()).length > 0);
  protected readonly formatoCambiado = computed(() => {
    const m = this.editor?.maquetacion();
    return !!m && (Object.keys(m.bloques).length > 0 || m.fondo !== null);
  });

  protected readonly guias = computed(() => this.provisional()?.guias ?? null);

  constructor() {
    const ventana = inject(DOCUMENT).defaultView;
    const consulta =
      typeof ventana?.matchMedia === 'function' ? ventana.matchMedia('(min-width: 64rem)') : null;
    this.ancha.set(!!consulta?.matches);
    const alCambiar = (e: MediaQueryListEvent) => this.ancha.set(e.matches);
    consulta?.addEventListener?.('change', alCambiar);
    inject(DestroyRef).onDestroy(() => consulta?.removeEventListener?.('change', alCambiar));

    // Cuánto mide en pantalla una unidad del lienzo: con eso, las asas miden siempre 44 px.
    afterRenderEffect((alLimpiar) => {
      const capa = this.capa()?.nativeElement;
      const ancho = this.dims().ancho;
      if (!capa) {
        return;
      }
      const medir = () => {
        const w = capa.getBoundingClientRect().width;
        if (w > 0) {
          this.unidad.set(ancho / w);
        }
      };
      medir();
      if (typeof ResizeObserver !== 'undefined') {
        const observador = new ResizeObserver(medir);
        observador.observe(capa);
        alLimpiar(() => observador.disconnect());
      }
    });
  }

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

  // ---- La capa de edición (T028)

  protected nombre(id: IdBloque): string {
    return nombreDeBloque(id);
  }

  /** Los campos de la barra, en píxeles enteros: la caja del diseño puede traer décimas. */
  protected redondo(n: number): number {
    return Math.round(n);
  }

  /** «Titular» o «Titular, con 1 aviso». */
  protected etiqueta(id: IdBloque): string {
    const n = this.avisosPorBloque().get(id)?.length ?? 0;
    return n
      ? `${nombreDeBloque(id)}, con ${n} ${n === 1 ? 'aviso' : 'avisos'}`
      : nombreDeBloque(id);
  }

  protected tituloAviso(a: AvisoMaquetacion): string {
    return TITULOS_AVISO[a.tipo];
  }

  protected avisosDe(id: IdBloque): readonly AvisoMaquetacion[] {
    return this.avisosPorBloque().get(id) ?? [];
  }

  /** La caja que se ve de un bloque: la del arrastre en curso, o la de la maquetación. */
  protected cajaDe(b: BloquePintado): Caja {
    const p = this.provisional();
    return p?.id === b.id ? p.caja : this.cajaActual(b);
  }

  protected esquina(c: Caja, a: Asa): Punto {
    return {
      x: a.endsWith('w') ? c.x : c.x + c.ancho,
      y: a.startsWith('n') ? c.y : c.y + c.alto,
    };
  }

  /**
   * La caja de un bloque con la maquetación que tiene ahora el editor: no espera a que el panel
   * recomponga, así dos flechas seguidas suman aunque el SVG aún no se haya vuelto a pintar.
   */
  private cajaActual(b: BloquePintado): Caja {
    return cajaFinal(b.inicial, this.ajusteDe(b.id));
  }

  private ajusteDe(id: IdBloque): AjusteBloque | undefined {
    return this.editor?.maquetacion().bloques[id];
  }

  private elegir(id: IdBloque): void {
    this.elegido.set(id);
  }

  /** «Listo» o Esc: suelta el bloque y, si se pide, devuelve el foco a su rectángulo. */
  protected soltar(devolverFoco = false): void {
    const id = this.elegido();
    this.elegido.set(null);
    if (devolverFoco && id) {
      afterNextRender(() => this.rectDe(id)?.focus(), { injector: this.injector });
    }
  }

  /** Un aviso de la lista lleva a su bloque: lo elige y lo enfoca. */
  protected irAlBloque(id: IdBloque): void {
    this.elegir(id);
    afterNextRender(() => this.rectDe(id)?.focus(), { injector: this.injector });
  }

  private rectDe(id: IdBloque): SVGElement | null {
    return (
      this.capa()?.nativeElement.querySelector<SVGElement>(`rect.bloque[data-id="${id}"]`) ?? null
    );
  }

  /** El `<g data-bloque>` del bloque en el SVG del flyer (T021): hijo directo del `<svg>`. */
  private grupoDe(id: IdBloque): Element | null {
    return this.lienzo()?.nativeElement.querySelector(`svg > g[data-bloque="${id}"]`) ?? null;
  }

  /** Del puntero al lienzo, con la matriz inversa de la capa (research R3). */
  private punto(e: PointerEvent): Punto {
    const ctm = this.capa()?.nativeElement.getScreenCTM?.();
    if (!ctm) {
      return { x: e.clientX, y: e.clientY };
    }
    const m = ctm.inverse();
    return {
      x: m.a * e.clientX + m.c * e.clientY + m.e,
      y: m.b * e.clientX + m.d * e.clientY + m.f,
    };
  }

  /** Un toque en la capa fuera de los bloques suelta el elegido. */
  protected tocarFondo(e: PointerEvent): void {
    if (e.target === this.capa()?.nativeElement) {
      this.elegido.set(null);
    }
  }

  /** Empieza a mover el bloque (`mover`) o a cambiar su tamaño desde un asa. */
  protected empezar(e: PointerEvent, b: BloquePintado, modo: 'mover' | Asa): void {
    if (e.button > 0 || !this.editor) {
      return;
    }
    e.preventDefault();
    e.stopPropagation();
    this.elegir(b.id);
    this.rectDe(b.id)?.focus({ preventScroll: true });
    const capa = this.capa()?.nativeElement;
    try {
      capa?.setPointerCapture?.(e.pointerId);
    } catch {
      // Un puntero que ya no existe: el arrastre sigue igual mientras la capa reciba los eventos.
    }
    const grupo = this.grupoDe(b.id);
    this.gesto = {
      id: b.id,
      modo,
      pointerId: e.pointerId,
      origen: this.punto(e),
      inicio: this.cajaActual(b),
      inicial: b.inicial,
      ajuste: { ...this.ajusteDe(b.id) },
      grupo,
      original: grupo?.getAttribute('transform') ?? null,
      ultimo: null,
    };
  }

  /**
   * Mientras se arrastra: calcula la caja con el imán y, en el siguiente cuadro, cambia solo el
   * `transform` del bloque en el flyer y el marco de la capa. El editor no se entera hasta soltar.
   */
  protected mover(e: PointerEvent): void {
    const g = this.gesto;
    if (!g || e.pointerId !== g.pointerId) {
      return;
    }
    const p = this.punto(e);
    if (g.modo === 'mover') {
      const otras = this.bloquesCapa()
        .filter((b) => b.id !== g.id)
        .map((b) => this.cajaActual(b));
      const movida = {
        ...g.inicio,
        x: g.inicio.x + p.x - g.origen.x,
        y: g.inicio.y + p.y - g.origen.y,
      };
      const { caja, guias } = imantar(movida, otras, this.dims(), !e.altKey);
      const x = Math.round(acotar(caja.x, LIMITES.posicion));
      const y = Math.round(acotar(caja.y, LIMITES.posicion));
      g.ultimo = { ajuste: { x, y }, caja: { ...caja, x, y }, guias };
    } else {
      g.ultimo = { ...redimensionar(g.id, g.inicial, g.inicio, g.modo, p), guias: sinGuias() };
    }
    this.pedirCuadro();
  }

  private pedirCuadro(): void {
    if (this.cuadroPedido) {
      return;
    }
    this.cuadroPedido = true;
    const pintar = () => {
      this.cuadroPedido = false;
      const g = this.gesto;
      if (!g?.ultimo) {
        return;
      }
      g.grupo?.setAttribute('transform', this.transformProvisional(g, g.ultimo));
      this.provisional.set({ id: g.id, caja: g.ultimo.caja, guias: g.ultimo.guias });
    };
    if (typeof requestAnimationFrame === 'function') {
      requestAnimationFrame(pintar);
    } else {
      setTimeout(pintar, 16);
    }
  }

  /**
   * El `transform` del bloque mientras se arrastra: el mismo que pondrá la plantilla al soltar. La
   * foto no se transforma en la plantilla (cambia su marco): aquí se traslada y se estira para que
   * siga al puntero, y al soltar se pinta bien encuadrada.
   */
  private transformProvisional(g: Gesto, u: Paso): string {
    if (g.id === 'foto') {
      const i = g.inicio;
      const sx = dos(u.caja.ancho / Math.max(1, i.ancho));
      const sy = dos(u.caja.alto / Math.max(1, i.alto));
      return `translate(${dos(u.caja.x)} ${dos(u.caja.y)}) scale(${sx} ${sy}) translate(${dos(-i.x)} ${dos(-i.y)})`;
    }
    return transformDe(g.inicial, { ...g.ajuste, ...u.ajuste }) ?? '';
  }

  /** Al soltar: un solo cambio en el editor, y se anuncia dónde quedó. */
  protected terminar(e: PointerEvent): void {
    const g = this.gesto;
    if (!g || e.pointerId !== g.pointerId) {
      return;
    }
    this.acabarGesto(e.pointerId);
    const u = g.ultimo;
    if (!u || iguales(u.caja, g.inicio)) {
      this.restaurar(g);
      return;
    }
    const ajuste = { ...g.ajuste, ...u.ajuste };
    if (this.editor?.ajustar(g.id, u.ajuste)) {
      this.anunciar(g.id, g.inicial, ajuste);
    } else {
      this.restaurar(g);
    }
  }

  /** El navegador canceló el arrastre: el bloque vuelve a donde estaba, sin cambios. */
  protected cancelar(): void {
    const g = this.gesto;
    if (!g) {
      return;
    }
    this.acabarGesto(g.pointerId);
    this.restaurar(g);
  }

  private acabarGesto(pointerId: number): void {
    this.gesto = null;
    this.provisional.set(null);
    try {
      this.capa()?.nativeElement.releasePointerCapture?.(pointerId);
    } catch {
      // Ya estaba suelto.
    }
  }

  private restaurar(g: Gesto): void {
    if (!g.grupo) {
      return;
    }
    if (g.original === null) {
      g.grupo.removeAttribute('transform');
    } else {
      g.grupo.setAttribute('transform', g.original);
    }
  }

  /**
   * El teclado sobre un bloque (FR-110, SC-105). Supr y Retroceso no borran nada (FR-117): solo
   * recuerdan cómo se quita un texto opcional.
   */
  protected teclas(e: KeyboardEvent, b: BloquePintado): void {
    const ctrl = e.ctrlKey || e.metaKey;
    const tecla = e.key.length === 1 ? e.key.toLowerCase() : e.key;
    if (ctrl && tecla === 'z') {
      e.preventDefault();
      if (e.shiftKey) {
        this.rehacer();
      } else {
        this.deshacer();
      }
      return;
    }
    if (ctrl && tecla === 'y') {
      e.preventDefault();
      this.rehacer();
      return;
    }
    if (tecla === 'Delete' || tecla === 'Backspace') {
      e.preventDefault();
      this.anunciador.announce(
        'Los bloques no se borran desde el lienzo. Para quitar un texto opcional, corrígelo en la pestaña Texto.',
      );
      return;
    }
    if (tecla === 'Escape') {
      if (this.elegido()) {
        e.preventDefault();
        this.elegido.set(null);
      }
      return;
    }
    if (tecla === 'Enter' || tecla === ' ') {
      e.preventDefault();
      this.elegir(b.id);
      this.anunciar(b.id, b.inicial, this.ajusteDe(b.id) ?? {});
      return;
    }
    const flechas: Record<string, [number, number]> = {
      ArrowLeft: [-1, 0],
      ArrowRight: [1, 0],
      ArrowUp: [0, -1],
      ArrowDown: [0, 1],
    };
    const flecha = flechas[tecla];
    if (!flecha || ctrl) {
      return;
    }
    // También Alt+← y Alt+→, que no hacen nada aquí: así no llevan a la página anterior.
    e.preventDefault();
    this.elegir(b.id);
    if (e.altKey) {
      if (flecha[1] !== 0) {
        this.escalar(b, flecha[1] < 0 ? 1 : -1);
      }
      return;
    }
    const paso = e.shiftKey ? PASO_GRANDE : PASO_TECLADO;
    const c = this.cajaActual(b);
    this.cambiar(b, {
      x: acotar(c.x + flecha[0] * paso, LIMITES.posicion),
      y: acotar(c.y + flecha[1] * paso, LIMITES.posicion),
    });
  }

  /** Agranda (1) o achica (-1) un 5 %. La foto cambia su marco en la misma proporción. */
  private escalar(b: BloquePintado, sentido: 1 | -1): void {
    if (b.id === 'foto') {
      const c = this.cajaActual(b);
      const f = 1 + sentido * PASO_ESCALA;
      this.cambiar(b, {
        ancho: Math.round(acotar(c.ancho * f, LIMITES.lado)),
        alto: Math.round(acotar(c.alto * f, LIMITES.lado)),
      });
      return;
    }
    const escala = this.ajusteDe(b.id)?.escala ?? 1;
    this.cambiar(b, { escala: dos(acotar(escala + sentido * PASO_ESCALA, LIMITES.escala)) });
  }

  /** Un cambio del teclado o de la barra: un paso de deshacer, y se anuncia. */
  private cambiar(b: BloquePintado, cambios: AjusteBloque): boolean {
    const hecho = !!this.editor?.ajustar(b.id, cambios);
    if (hecho) {
      this.anunciar(b.id, b.inicial, this.ajusteDe(b.id) ?? {});
    }
    return hecho;
  }

  /** «Titular: x 120, y 340, 110 %» (research R3); la foto dice su ancho y su alto. */
  private anunciar(id: IdBloque, inicial: Caja, ajuste: AjusteBloque): void {
    const c = cajaFinal(inicial, ajuste);
    const tamano =
      id === 'foto'
        ? `${Math.round(c.ancho)} × ${Math.round(c.alto)}`
        : `${Math.round((ajuste.escala ?? 1) * 100)} %`;
    this.anunciador.announce(
      `${nombreDeBloque(id)}: x ${Math.round(c.x)}, y ${Math.round(c.y)}, ${tamano}`,
    );
  }

  private deshacer(): void {
    const hecho = !!this.editor?.deshacer();
    this.anunciador.announce(hecho ? 'Se deshizo el último cambio.' : 'No hay nada que deshacer.');
  }

  private rehacer(): void {
    const hecho = !!this.editor?.rehacer();
    this.anunciador.announce(hecho ? 'Se rehízo el cambio.' : 'No hay nada que rehacer.');
  }

  /** Un campo de la barra del bloque. Lo que no es un número vuelve a lo que había. */
  protected escribir(campo: 'x' | 'y' | 'escala' | 'ancho' | 'alto', e: Event): void {
    const b = this.bloqueElegido();
    const campoHtml = e.target as HTMLInputElement;
    if (!b) {
      return;
    }
    const n = Number(campoHtml.value.trim().replace(',', '.'));
    if (campoHtml.value.trim() !== '' && Number.isFinite(n)) {
      const valor =
        campo === 'escala'
          ? dos(acotar(n / 100, LIMITES.escala))
          : Math.round(acotar(n, campo === 'x' || campo === 'y' ? LIMITES.posicion : LIMITES.lado));
      this.cambiar(b, { [campo]: valor } as AjusteBloque);
    }
    // Lo que quedó, aunque se haya acotado o no haya cambiado nada.
    const c = this.cajaActual(b);
    campoHtml.value = String(
      Math.round(campo === 'escala' ? (this.ajusteDe(b.id)?.escala ?? 1) * 100 : c[campo]),
    );
  }

  /** «Traer al centro»: el bloque queda centrado en el lienzo, con su tamaño. */
  protected alCentro(): void {
    const b = this.bloqueElegido();
    if (!b) {
      return;
    }
    const c = this.cajaActual(b);
    const { ancho, alto } = this.dims();
    this.cambiar(b, {
      x: Math.round((ancho - c.ancho) / 2),
      y: Math.round((alto - c.alto) / 2),
    });
  }

  /** «Restablecer bloque» (FR-114): vuelve a la maquetación del diseño. */
  protected restablecerBloque(): void {
    const b = this.bloqueElegido();
    if (b && this.editor?.restablecerBloque(b.id)) {
      this.anunciador.announce(`${nombreDeBloque(b.id)} volvió a como está en el diseño.`);
    }
  }

  /** «Restablecer formato» (FR-114): todo el formato vuelve al diseño. Se puede deshacer. */
  protected restablecerFormato(): void {
    if (this.editor?.restablecerFormato()) {
      const f = FORMATOS.find((x) => x.id === this.formato())?.nombre.toLowerCase();
      this.anunciador.announce(
        `El formato ${f} volvió a como está en el diseño. Ctrl + Z lo deshace.`,
      );
    }
  }
}

/** «a, b y c». */
function lista(partes: string[]): string {
  return partes.length <= 1
    ? (partes[0] ?? '')
    : `${partes.slice(0, -1).join(', ')} y ${partes[partes.length - 1]}`;
}
