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
  effect,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import type { SafeHtml } from '@angular/platform-browser';
import type { Contenido, FlyerVista, VersionFlyer } from '../../../core/api/models';
import { formatoFechaHora } from '../../../shared/fechas';
import { NOMBRES_BLOQUE, TITULOS_AVISO, type AvisoMaquetacion } from './avisos-maquetacion';
import { FORMATOS } from './descarga';
import {
  avisosDelBorrador,
  caracteres,
  desdeVersion,
  enElFormulario,
  limiteDeCampo,
  limpio,
  palabras,
  paraEnviar,
  type Borrador,
} from './editor-contenido';
import { EditorMaquetacion } from './editor-maquetacion';
import { nuevaPeticion } from './flyer.service';
import { enfocable, rescatarFoco } from './foco';
import { HallazgosFlyer } from './hallazgos-flyer';
import {
  LETRAS,
  LIMITES,
  PAPELES,
  cajaFinal,
  estiloDe,
  transformDe,
  type AjusteBloque,
  type BloquePintado,
  type Caja,
  type IdBloque,
  type Letra,
} from './maquetacion';
import { PALETAS } from './paleta';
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
  /** Y en píxeles de la pantalla. */
  cliente: { clientX: number; clientY: number };
  /**
   * Cuánto se movió el lienzo bajo el puntero entre el toque y el primer movimiento, en píxeles del
   * lienzo; null hasta ese primer movimiento.
   */
  desfase: Punto | null;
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
const restar = (a: Punto, b: Punto): Punto => ({ x: a.x - b.x, y: a.y - b.y });

/** «Titular», «Datos del evento», «Quien da la sesión»: el nombre del bloque, sin artículo. */
export function nombreDeBloque(id: IdBloque): string {
  const nombre = NOMBRES_BLOQUE[id].nombre.replace(/^(el|la|los|las) /, '');
  return nombre.charAt(0).toUpperCase() + nombre.slice(1);
}

// ---- Colores, letras y fondo (T033)

const HEX = /^#[0-9a-f]{6}$/i;

/**
 * Lo que escribe la persona en el campo de un color: `#1a2b3c`, `1A2B3C` o `#abc`, en minúsculas y
 * con sus 6 cifras. Null si no es un color.
 */
export function leerColor(texto: string): string | null {
  const t = texto.trim().replace(/^#/, '').toLowerCase();
  if (/^[0-9a-f]{6}$/.test(t)) {
    return `#${t}`;
  }
  if (/^[0-9a-f]{3}$/.test(t)) {
    return `#${[...t].map((c) => c + c).join('')}`;
  }
  return null;
}

/**
 * Los colores del bloque con el papel `indice` cambiado (FR-115). `colores[i]` es el papel `i`
 * (`PAPELES`), así que no puede quedar un hueco antes del cambiado: los papeles de antes llevan el
 * color con que se pintan ahora y los de después que ya estaban cambiados se conservan. Un papel de
 * antes con degradado (el oro) no cabe en `#rrggbb` y pasa a liso con `liso` (research R2).
 *
 * @param actuales los colores con que se pinta ahora el bloque, uno por papel
 * @param cambiados cuántos colores tenía ya cambiados el bloque
 */
export function coloresConCambio(
  actuales: readonly string[],
  cambiados: number,
  indice: number,
  color: string,
  liso: string,
): string[] {
  const largo = Math.min(LIMITES.colores, Math.max(indice + 1, cambiados));
  return Array.from({ length: largo }, (_, i) => {
    if (i === indice) {
      return color.toLowerCase();
    }
    const c = actuales[i];
    return typeof c === 'string' && HEX.test(c) ? c.toLowerCase() : liso;
  });
}

/** Un papel de color del bloque elegido, como lo muestra la barra. */
interface PapelColor {
  indice: number;
  nombre: string;
  /** El color en `#rrggbb`, o null si lleva el degradado del diseño. */
  hex: string | null;
  /** Lo que enseña el cuadro de color: el color, o el del acento si es un degradado. */
  muestra: string;
}

/** Lo que se dice si el color escrito no se entiende. */
const COLOR_MAL =
  'Ese color no se entiende y no se cambió. Escríbelo como #1a2b3c, o elígelo en el cuadro.';

/** Las letras del selector, en el orden de `LETRAS` (research R10). */
const OPCIONES_LETRA = (Object.keys(LETRAS) as Letra[]).map((id) => ({
  id,
  nombre: LETRAS[id].soloNegrita ? `${LETRAS[id].nombre} (solo en negrita)` : LETRAS[id].nombre,
}));

// ---- Escribir en el lienzo (T032)

/** Un texto del contenido que se escribe sobre el lienzo: su campo en el borrador y su nombre. */
interface DefTexto {
  /** El campo del borrador de `editor-contenido.ts`: `titular`, `puntos[1]`, `etiquetas[0]`… */
  clave: string;
  nombre: string;
  /** Va en un área de dos líneas (la bajada). */
  largo?: boolean;
}

/**
 * Los bloques del contenido (FR-002 de la 003) y sus textos: son los únicos que se escriben en el
 * lienzo (FR-120). El titular lleva sus dos mitades; las etiquetas y los puntos, todas sus casillas.
 */
export const TEXTOS_DEL_BLOQUE: Partial<Record<IdBloque, readonly DefTexto[]>> = {
  antetitulo: [{ clave: 'antetitulo', nombre: 'Antetítulo' }],
  titular: [
    { clave: 'titular', nombre: 'Primera mitad del titular' },
    { clave: 'titularAcento', nombre: 'Segunda mitad del titular' },
  ],
  bajada: [{ clave: 'bajada', nombre: 'Bajada', largo: true }],
  pregunta: [{ clave: 'pregunta', nombre: 'Pregunta' }],
  etiquetas: [0, 1, 2, 3].map((i) => ({ clave: `etiquetas[${i}]`, nombre: `Etiqueta ${i + 1}` })),
  puntos: [
    { clave: 'puntos[0]', nombre: 'Punto 1' },
    { clave: 'puntos[1]', nombre: 'Punto 2' },
  ],
  boton: [{ clave: 'accion', nombre: 'Botón' }],
  pie: [{ clave: 'pie', nombre: 'Pie' }],
  nota: [{ clave: 'notaMargen', nombre: 'Nota al margen' }],
};

/** Adónde lleva el aviso de un bloque que no se escribe: la pestaña Datos, la Foto o el evento. */
export type DestinoTexto = 'datos' | 'foto' | 'evento';

/**
 * De dónde sale lo que pinta un bloque que no es contenido (FR-121): no se escribe en el lienzo, y el
 * aviso lleva a donde se cambia.
 */
export const ORIGEN_DEL_BLOQUE: Partial<
  Record<IdBloque, { texto: string; destino: DestinoTexto; boton: string }>
> = {
  datos: {
    texto:
      'Los días, la hora y la sede salen del evento, y los días que anuncia se eligen en la pestaña Datos: no se escriben en el flyer.',
    destino: 'datos',
    boton: 'Abrir la pestaña Datos',
  },
  programa: {
    texto: 'El nombre del programa sale del evento: se cambia en el evento, no en el flyer.',
    destino: 'evento',
    boton: 'Abrir el evento',
  },
  marca: {
    texto:
      'La marca es la de la campaña y no se escribe en el flyer. Quien da la sesión se cambia en la pestaña Datos.',
    destino: 'datos',
    boton: 'Abrir la pestaña Datos',
  },
  ponente: {
    texto: 'Quien da la sesión y su rol se escriben en la pestaña Datos, no en el flyer.',
    destino: 'datos',
    boton: 'Abrir la pestaña Datos',
  },
  tarjeta: {
    texto:
      'La tarjeta sale de los días, el rol, los cupos y la modalidad, que se cambian en la pestaña Datos.',
    destino: 'datos',
    boton: 'Abrir la pestaña Datos',
  },
  foto: {
    texto: 'La foto no lleva texto: se cambia en la pestaña Foto.',
    destino: 'foto',
    boton: 'Abrir la pestaña Foto',
  },
};

/** Lo que el lienzo pide guardar al confirmar el campo: el contenido entero de la base, cambiado. */
export interface TextoEscrito {
  /** La versión abierta: la nueva nace de ella, con su ángulo y su maquetación (FR-118). */
  base: VersionFlyer;
  bloque: IdBloque;
  contenido: Contenido;
  /** El mismo si se reintenta sin cambiar nada; uno nuevo con cada cambio. */
  idPeticion: string;
}

/** Por qué no se guardó: el aviso general y las `fallas` del 422, campo por campo. */
export interface FallaTexto {
  texto: string;
  fallas: { campo: string; mensaje: string }[];
}

/** El ancho mínimo del campo en pantalla: un bloque estrecho (el botón) no deja escribir cómodo. */
const CAMPO_MIN_PX = 288;

interface TextoAbierto extends DefTexto {
  valor: string;
  original: string;
}

/** El campo abierto sobre un bloque: sus textos, dónde va en la pantalla y cómo va el guardado. */
interface Escritura {
  id: IdBloque;
  textos: TextoAbierto[];
  /** En píxeles de la pantalla, desde la esquina de la hoja. */
  sitio: { izquierda: number; arriba: number; ancho: number };
  guardando: boolean;
  /** Lo que se dice si no se guardó: un texto que pasa del límite, o lo que dijo el servidor. */
  error: string | null;
  /** Las `fallas` del último 422 en los textos de este bloque; se borra la de un texto al tocarlo. */
  fallas: Record<string, string>;
  peticion: string | null;
}

const enLista = (clave: string) => /^(puntos|etiquetas)\[(\d+)\]$/.exec(clave);

/** El valor de un campo del borrador: `titular` o `puntos[1]`. */
function valorDe(b: Borrador, clave: string): string {
  const m = enLista(clave);
  if (m) {
    return b[m[1] as 'puntos' | 'etiquetas'][Number(m[2])] ?? '';
  }
  return (b as unknown as Record<string, string>)[clave] ?? '';
}

function conValor(b: Borrador, clave: string, valor: string): Borrador {
  const m = enLista(clave);
  if (m) {
    const lista = m[1] as 'puntos' | 'etiquetas';
    return { ...b, [lista]: b[lista].map((x, i) => (i === Number(m[2]) ? valor : x)) };
  }
  return { ...b, [clave]: valor };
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
 *   deshace y Ctrl+Mayús+Z o Ctrl+Y rehacen; Espacio elige el bloque, Intro escribe su texto (ver
 *   abajo) y Esc lo suelta. Cada paso se anuncia con `LiveAnnouncer`. Supr y Retroceso no borran
 *   nada (FR-117).
 * - **La barra del bloque** ocupa, mientras hay un bloque elegido, el sitio de la cabecera de la
 *   versión en la columna de la derecha: así no le quita alto al flyer en 1366 × 768 (una barra
 *   encima del lienzo sí se lo quitaba). Por debajo de 1280 × 640 px, con la pantalla apilada, esa
 *   columna va debajo del flyer. Tiene la posición, la escala (o el ancho y el alto de la foto), los
 *   avisos del bloque, «Traer al centro», «Restablecer bloque» y «Restablecer formato»; no ofrece
 *   borrar.
 *
 * **Colores, letras y fondo** (specs/005, T033; FR-115; research R10 y R6):
 *
 * - **En la barra del bloque** (todos menos la foto): un cuadro de color (`<input type="color">`) y su
 *   valor escrito `#rrggbb` por cada papel que pinta su diseño (`PAPELES`): el titular, uno por mitad
 *   y su raya; el botón, el relleno y el texto. Un papel con degradado (el oro) lo dice, y al cambiarlo
 *   pasa a liso. La letra, entre las tres de `LETRAS` o «La del diseño» (Playfair, solo en negrita).
 *   El tamaño de la letra es el «Tamaño (%)», la escala del bloque (R1). «Restablecer colores y
 *   letra» vuelve a los del diseño sin mover el bloque.
 * - **Con el lienzo sin selección**, «Color del fondo» del formato que se ve, con «Restablecer fondo».
 * - **Cada color elegido es un paso** de deshacer: mientras el cuadro está abierto el lienzo cambia al
 *   momento, y lo elegido hasta cerrarlo se junta en un paso (`grupo` de `EditorMaquetacion.cambiar`).
 *   Se guarda por formato como lo demás (T027) y el aviso de contraste (T026) sale en el bloque.
 * - **Los colores del diseño** van como atajo en el cuadro de color (`<datalist>`), donde el navegador
 *   los muestre.
 *
 * **Escribir en el lienzo** (specs/005, T032; FR-120 y FR-121):
 *
 * - **Abrir**: doble clic o Intro sobre un bloque del contenido (`TEXTOS_DEL_BLOQUE`: antetítulo,
 *   titular con sus dos mitades, bajada, pregunta, etiquetas, puntos, botón, pie y nota), o
 *   «Escribir el texto» de su barra. Se abre encima un campo HTML con la caja final del bloque,
 *   pasada a la pantalla con `getScreenCTM()`, con un contador por texto con el límite de FR-002 de
 *   la 003 (los de `editor-contenido.ts`).
 * - **Guardar**: Intro, «Guardar» o salir del campo. Si nada cambió, solo se cierra (y el foco vuelve
 *   a lo que lo abrió: el bloque o «Escribir el texto»); si un texto
 *   pasa de su límite, no se guarda y se dice. Si no, el lienzo pide al panel (`escribirTexto`)
 *   **una** versión nueva con el contenido entero de la base y todo lo cambiado; el panel guarda
 *   antes la maquetación pendiente, la copia de la maquetación la hace el servidor (FR-118), y al
 *   abrirse la versión nueva el campo se cierra. Un 422 deja el campo abierto con cada falla en su
 *   texto. **Esc** o «Descartar» lo cierran sin crear versión.
 * - **Los bloques que no son contenido** (datos, programa, marca, ponente, tarjeta y foto) no se
 *   escriben: doble clic o Intro los eligen y dicen de dónde sale su texto (`ORIGEN_DEL_BLOQUE`), y
 *   su barra lleva a la pestaña Datos, a la Foto o al evento (`irA`).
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
              @if (seEscribe(b.id)) {
                Doble clic o Intro para escribir su texto.
              }
            </p>
            @if (seEscribe(b.id)) {
              <button
                type="button"
                class="escribir-texto"
                [disabled]="!!escritura()?.guardando"
                (click)="abrirEscritura(b)"
              >
                Escribir el texto
              </button>
            } @else if (origenDe(b.id); as o) {
              <div class="caja origen-texto">
                <p>{{ o.texto }}</p>
                <button type="button" (click)="irA.emit(o.destino)">{{ o.boton }}</button>
              </div>
            }
            @if (estiloElegido(); as est) {
              <!-- Colores, letra y tamaño de letra del bloque (T033, FR-115). -->
              <fieldset class="estilo">
                <legend>Colores y letra</legend>
                @if (est.papeles.length) {
                  <p class="nota" [id]="idAyudaColor">
                    Elige cada color en el cuadro o escríbelo como #1a2b3c.
                  </p>
                }
                @for (p of est.papeles; track p.indice) {
                  <div class="color campo">
                    <label [for]="idColor(p.indice)">{{ p.nombre }}</label>
                    <div class="fila-color">
                      <input
                        type="color"
                        [id]="idColor(p.indice)"
                        [attr.name]="'color-' + p.indice"
                        [attr.list]="idMuestras"
                        [value]="p.muestra"
                        (input)="elegirColor(p, $event, false)"
                        (change)="elegirColor(p, $event, true)"
                      />
                      <input
                        type="text"
                        class="hex"
                        [attr.name]="'hex-' + p.indice"
                        autocomplete="off"
                        spellcheck="false"
                        maxlength="7"
                        [attr.aria-label]="p.nombre + ', escrito'"
                        [attr.aria-describedby]="idAyudaColor"
                        [attr.aria-invalid]="
                          colorMal()?.clave === 'papel-' + p.indice ? true : null
                        "
                        [value]="p.hex ?? ''"
                        (change)="escribirColor(p, $event)"
                      />
                    </div>
                    @if (!p.hex) {
                      <small class="nota">Ahora lleva el degradado del diseño.</small>
                    }
                    @if (colorMal(); as mal) {
                      @if (mal.clave === 'papel-' + p.indice) {
                        <small class="mensaje" role="alert"
                          ><span class="error">{{ mal.texto }}</span></small
                        >
                      }
                    }
                  </div>
                }
                <label class="campo letra">
                  <span>Letra</span>
                  <select name="letra" (change)="elegirLetra($event)">
                    <option value="" [selected]="!est.letra">La del diseño</option>
                    @for (l of opcionesLetra; track l.id) {
                      <option [value]="l.id" [selected]="est.letra === l.id">{{ l.nombre }}</option>
                    }
                  </select>
                </label>
                <p class="nota">El tamaño de la letra es el «Tamaño (%)» de arriba.</p>
                <button
                  type="button"
                  [attr.aria-disabled]="!est.cambiado || null"
                  (click)="restablecerEstilo()"
                >
                  Restablecer colores y letra
                </button>
              </fieldset>
            }
            <div class="avisos-bloque" aria-live="polite">
              @for (a of avisosDe(b.id); track $index) {
                <p class="caja aviso">{{ a.texto }}</p>
              }
            </div>
            <div class="botones">
              <button type="button" (click)="alCentro()">Traer al centro</button>
              <!-- aria-disabled: tras restablecer, el foco se queda en el botón (T035). -->
              <button
                type="button"
                [attr.aria-disabled]="!bloqueCambiado() || null"
                (click)="restablecerBloque()"
              >
                Restablecer bloque
              </button>
              <button
                type="button"
                [attr.aria-disabled]="!formatoCambiado() || null"
                (click)="restablecerFormato()"
              >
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
                  #botonEnUso
                  type="button"
                  class="primary"
                  (click)="pedirEnUso(m)"
                  [disabled]="!!bloqueo()"
                  [attr.aria-disabled]="ocupado() || null"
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
                <button
                  type="button"
                  (click)="recuperar(m)"
                  [attr.aria-disabled]="ocupado() || null"
                >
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

            @if (fondoFormato(); as fo) {
              <!-- El color del fondo del formato, con el lienzo sin selección (T033, FR-115). -->
              <fieldset class="estilo fondo-formato">
                <legend>Fondo</legend>
                <div class="color campo">
                  <label [for]="idFondo">Color del fondo</label>
                  <div class="fila-color">
                    <input
                      type="color"
                      name="fondo"
                      [id]="idFondo"
                      [attr.list]="idMuestras"
                      [value]="fo.hex"
                      (input)="elegirFondo($event, false)"
                      (change)="elegirFondo($event, true)"
                    />
                    <input
                      type="text"
                      class="hex"
                      name="hex-fondo"
                      autocomplete="off"
                      spellcheck="false"
                      maxlength="7"
                      aria-label="Color del fondo, escrito"
                      [attr.aria-describedby]="idAyudaFondo"
                      [attr.aria-invalid]="colorMal()?.clave === 'fondo' ? true : null"
                      [value]="fo.hex"
                      (change)="escribirFondo($event)"
                    />
                  </div>
                  @if (colorMal(); as mal) {
                    @if (mal.clave === 'fondo') {
                      <small class="mensaje" role="alert"
                        ><span class="error">{{ mal.texto }}</span></small
                      >
                    }
                  }
                </div>
                <p class="nota" [id]="idAyudaFondo">
                  Solo cambia el formato {{ fo.formato }}. Elige el color en el cuadro o escríbelo
                  como #1a2b3c.
                </p>
                <button
                  type="button"
                  [attr.aria-disabled]="!fo.cambiado || null"
                  (click)="restablecerFondo()"
                >
                  Restablecer fondo
                </button>
              </fieldset>
            }
          </div>
        }
      }
      <!-- Los colores del diseño, como atajo en el cuadro de color (donde el navegador los muestre). -->
      <datalist [id]="idMuestras">
        @for (c of muestras(); track c) {
          <option [value]="c"></option>
        }
      </datalist>

      <div class="avisos">
        @if (version(); as m) {
          <app-hallazgos-flyer
            [campanaId]="campanaId()"
            [version]="m"
            [archivada]="archivada()"
            (cambio)="trasDescartar($event)"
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
                  (dblclick)="pedirTexto(b)"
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
                  <!-- Mientras se escribe, el campo tapa el bloque: sin asas que asomen. -->
                  @for (a of escritura() ? [] : asas; track a) {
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
              Espacio elige el bloque. Intro escribe su texto o, si el texto sale de otro sitio,
              dice de dónde. Las flechas lo mueven 5 píxeles; con Mayús, 40. Alt y flecha arriba o
              abajo cambian su tamaño. Control Z deshace. Escape lo suelta. Con un bloque elegido,
              su barra, con la posición exacta, los colores y la letra, va antes del lienzo.
            </p>
            @if (escritura(); as e) {
              <!--
                El campo para escribir en un bloque (T032, FR-120): encima de su caja final. Intro o
                salir del campo guardan una versión nueva; Esc descarta.
              -->
              <form
                #campoTexto
                class="escribir"
                role="group"
                novalidate
                [attr.aria-labelledby]="idEscribir"
                [attr.aria-busy]="e.guardando"
                [style.left.px]="e.sitio.izquierda"
                [style.top.px]="e.sitio.arriba"
                [style.width.px]="e.sitio.ancho"
                (submit)="$event.preventDefault(); confirmar()"
                (keydown)="teclasCampo($event)"
                (focusout)="alSalir($event)"
              >
                <p class="titulo-campo" [id]="idEscribir">Escribir {{ nombreEscrito(e.id) }}</p>
                <div class="textos" [class.rejilla]="e.textos.length > 2">
                  @for (t of e.textos; track t.clave) {
                    @let mal = mensajeDe(t.clave);
                    <div class="texto">
                      <span class="cabeza">
                        <label [for]="idTexto(t.clave)">{{ t.nombre }}</label>
                        <small
                          class="contador"
                          [id]="idTexto(t.clave) + '-c'"
                          [class.pasa]="!!mal"
                          >{{ contador(t) }}</small
                        >
                      </span>
                      @if (t.largo) {
                        <textarea
                          rows="2"
                          [id]="idTexto(t.clave)"
                          [attr.name]="t.clave"
                          [value]="t.valor"
                          [readOnly]="e.guardando"
                          [attr.aria-invalid]="mal ? true : null"
                          [attr.aria-describedby]="
                            idTexto(t.clave) + '-c ' + idTexto(t.clave) + '-m'
                          "
                          (input)="cambiarTexto(t.clave, $any($event.target).value)"
                        ></textarea>
                      } @else {
                        <input
                          type="text"
                          autocomplete="off"
                          [id]="idTexto(t.clave)"
                          [attr.name]="t.clave"
                          [value]="t.valor"
                          [readOnly]="e.guardando"
                          [attr.aria-invalid]="mal ? true : null"
                          [attr.aria-describedby]="
                            idTexto(t.clave) + '-c ' + idTexto(t.clave) + '-m'
                          "
                          (input)="cambiarTexto(t.clave, $any($event.target).value)"
                        />
                      }
                      <small class="mensaje" [id]="idTexto(t.clave) + '-m'">{{ mal }}</small>
                    </div>
                  }
                </div>
                @if (e.error) {
                  <p class="caja mal" role="alert">{{ e.error }}</p>
                }
                <p class="nota">Intro guarda una versión nueva; Esc descarta lo escrito.</p>
                <!-- Sin quitarle el foco al texto: si no, salir del campo guardaba antes del clic. -->
                <span class="acciones">
                  <button
                    type="submit"
                    class="primary"
                    [attr.aria-disabled]="e.guardando || null"
                    (pointerdown)="$event.preventDefault()"
                  >
                    {{ e.guardando ? 'Guardando…' : 'Guardar' }}
                  </button>
                  <button
                    type="button"
                    [attr.aria-disabled]="e.guardando || null"
                    (pointerdown)="$event.preventDefault()"
                    (click)="descartar()"
                  >
                    Descartar
                  </button>
                </span>
              </form>
            }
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
     * Desde 1280 × 640 px (la consulta de panel-flyer.ts) el flyer se queda con todo el alto (FR-101):
     * la cabecera de la versión, sus acciones y los avisos van en una columna a su derecha, que se
     * desplaza sola. En el DOM van antes, para que el lector de pantalla lea la versión y sus hallazgos
     * antes que la imagen.
     *
     * Por debajo, apilado, el flyer va primero y la columna debajo (order: -1 en .marco).
     */
    @media (min-width: 80rem) and (min-height: 40rem) {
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
    /*
     * Colores, letra y fondo (T033): letra de 14 px o más, el cuadro de color de 44 px con su valor
     * escrito al lado, y botones a todo el ancho de la columna.
     */
    .estilo {
      margin: 0;
      padding: 0;
      border: 0;
      min-width: 0;
      display: flex;
      flex-direction: column;
      gap: var(--e-2);
      legend {
        padding: 0 0 var(--e-2);
        font-size: var(--fs-sm);
        font-weight: 650;
      }
      .nota {
        margin: 0;
        color: var(--texto-sec);
      }
    }
    .color label,
    .letra span {
      font-size: var(--fs-xs);
      font-weight: 550;
      color: var(--texto-sec);
    }
    .fila-color {
      display: flex;
      gap: var(--e-2);
      input[type='color'] {
        flex: none;
        width: 2.75rem;
        height: 2.75rem;
        padding: 0.2rem;
      }
      .hex {
        min-width: 0;
        flex: 1;
      }
    }
    .avisos-bloque:empty {
      display: none;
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
     * por debajo de 1280 × 640 px), el marco toma un alto mínimo que deja ver el flyer entero: 70 % del
     * alto de la ventana, hasta 32rem (en 1024 × 625, unos 437 px con el flyer de 324 × 405). Desde
     * ahí la rejilla del panel le da un alto acotado (FR-102): el mínimo baja para que quepa en
     * 1366 × 768.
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
      /*
       * Apilado, antes que la columna de la versión (decisión del dueño, 12/10: el flyer arriba y
       * grande). Así elegir un bloque no mueve el lienzo: la barra del bloque, más alta que la
       * cabecera de la versión, crece debajo y no encima del flyer mientras se arrastra (T037).
       */
      order: -1;
      flex: 1 1 0;
      min-height: min(32rem, 70dvh);
      container-type: size;
      display: grid;
      place-items: center;
    }
    @media (min-width: 80rem) and (min-height: 40rem) {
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
    .escribir-texto {
      width: 100%;
    }
    .origen-texto {
      display: flex;
      flex-direction: column;
      align-items: flex-start;
      gap: var(--e-2);
      p {
        margin: 0;
      }
    }
    /*
     * El campo para escribir (T032): encima del bloque, con la letra de la consola (16 px, y 14 en el
     * contador) y controles de 44 px. No pasa del alto de la hoja: si no cabe, se desplaza por dentro
     * y la página no (1366 × 768).
     */
    .escribir {
      position: absolute;
      z-index: 2;
      box-sizing: border-box;
      max-width: 100%;
      max-height: 100%;
      overflow-y: auto;
      display: flex;
      flex-direction: column;
      gap: var(--e-2);
      margin: 0;
      padding: var(--e-3);
      font-size: 1rem;
      background: var(--superficie);
      border: 2px solid var(--azul);
      border-radius: var(--r-md);
      box-shadow: var(--sombra-2);
      .titulo-campo {
        margin: 0;
        font-weight: 650;
      }
      .textos {
        display: flex;
        flex-direction: column;
        gap: var(--e-2);
      }
      .textos.rejilla {
        display: grid;
        grid-template-columns: repeat(auto-fit, minmax(8rem, 1fr));
      }
      .texto {
        display: flex;
        flex-direction: column;
        gap: var(--e-1);
        min-width: 0;
      }
      .cabeza {
        display: flex;
        justify-content: space-between;
        align-items: baseline;
        gap: var(--e-2);
      }
      label {
        font-weight: 550;
      }
      input,
      textarea {
        width: 100%;
        min-width: 0;
        min-height: 44px;
        box-sizing: border-box;
        font-size: 1rem;
      }
      input:focus-visible,
      textarea:focus-visible {
        outline: 3px solid var(--azul);
        outline-offset: 1px;
      }
      [aria-invalid='true'] {
        border-color: var(--mal-texto);
      }
      .contador {
        font-size: 0.875rem;
        color: var(--texto-sec);
        font-variant-numeric: tabular-nums;
        white-space: nowrap;
      }
      .contador.pasa,
      .mensaje {
        color: var(--mal-texto);
        font-weight: 600;
      }
      .mensaje {
        font-size: 0.875rem;
      }
      .mensaje:empty {
        display: none;
      }
      .nota {
        margin: 0;
        color: var(--texto-sec);
      }
      .caja {
        margin: 0;
      }
      button {
        min-height: 44px;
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
  /**
   * Guarda lo escrito en un bloque como versión nueva (T032): lo hace el panel, que llama al servicio
   * y abre la nueva. Devuelve null si se guardó, o por qué no. Sin ella, no se escribe en el lienzo.
   */
  readonly escribirTexto = input<((t: TextoEscrito) => Promise<FallaTexto | null>) | null>(null);

  /** Poner en uso la versión con este id. */
  readonly ponerEnUso = output<string>();
  /** Valorar la versión abierta: solo «Recuperarla», que la vuelve a marcar «sirve». */
  readonly valorar = output<Valoracion>();

  /** «Corregir a mano»: el panel abre la pestaña Texto con esta versión. */
  readonly corregir = output<VersionFlyer>();
  /** La versión tal como queda tras descartar un hallazgo. */
  readonly cambio = output<VersionFlyer>();
  /** El aviso de un bloque que no se escribe lleva a donde se cambia su texto (FR-121). */
  readonly irA = output<DestinoTexto>();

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
  protected readonly idEscribir = `escribir-${this.id}`;
  protected readonly idMuestras = `muestras-${this.id}`;
  protected readonly idAyudaColor = `ayuda-color-${this.id}`;
  protected readonly idFondo = `fondo-${this.id}`;
  protected readonly idAyudaFondo = `ayuda-fondo-${this.id}`;
  protected readonly opcionesLetra = OPCIONES_LETRA;
  protected readonly asas = ASAS;
  protected readonly limites = LIMITES;
  protected readonly escalaMinima = Math.round(LIMITES.escala.min * 100);
  protected readonly escalaMaxima = Math.round(LIMITES.escala.max * 100);

  /** Qué botón se pulsó, para decir «Poniendo en uso…» o «Recuperando…» en el suyo. */
  protected readonly pedido = signal<'enUso' | 'recuperar' | null>(null);

  private readonly titulo = viewChild<ElementRef<HTMLElement>>('titulo');
  private readonly botonEnUso = viewChild<ElementRef<HTMLButtonElement>>('botonEnUso');
  private readonly lienzo = viewChild<ElementRef<HTMLElement>>('lienzo');
  private readonly capa = viewChild<ElementRef<SVGSVGElement>>('capa');
  private readonly campoTexto = viewChild<ElementRef<HTMLFormElement>>('campoTexto');
  private readonly documento = inject(DOCUMENT);
  private readonly anfitrion = inject<ElementRef<HTMLElement>>(ElementRef);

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
  /** Lo que abrió el campo de escribir (el bloque o «Escribir el texto»): ahí vuelve el foco. */
  private abridorEscritura: Element | null = null;
  /**
   * El campo abierto para escribir en un bloque (T032). Se cierra al cambiar de versión o de
   * formato: así se cierra solo cuando el panel abre la versión que nació de lo escrito.
   */
  protected readonly escritura = linkedSignal<string, Escritura | null>({
    source: () => `${this.version()?.id ?? ''}|${this.formato()}`,
    computation: () => null,
  });

  /** Los textos del bloque que pasan su límite de FR-002 (los de `editor-contenido.ts`). */
  private readonly avisosEscritura = computed<Record<string, string>>(() => {
    const e = this.escritura();
    const m = this.version();
    if (!e || !m) {
      return {};
    }
    const avisos = avisosDelBorrador(this.borradorCon(m, e));
    return Object.fromEntries(
      e.textos.filter((t) => avisos[t.clave]).map((t) => [t.clave, avisos[t.clave]]),
    );
  });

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

  /** La paleta del diseño de la versión abierta: el fondo, el acento y las muestras (T033). */
  private readonly paleta = computed(() => PALETAS[disenoParaPlantilla(this.version()?.diseno)]);

  /** Los colores de la paleta del diseño, sin repetir: el atajo del cuadro de color. */
  protected readonly muestras = computed(() => [
    ...new Set(
      Object.values(this.paleta())
        .filter((c): c is string => typeof c === 'string' && HEX.test(c))
        .map((c) => c.toLowerCase()),
    ),
  ]);

  /**
   * Los colores y la letra del bloque elegido (T033): un papel por color que pinta su diseño
   * (`PAPELES`, tantos como trae `BloquePintado.colores`), con el cambiado o el del diseño. La foto
   * no tiene ni colores ni letra.
   */
  protected readonly estiloElegido = computed(() => {
    const b = this.bloqueElegido();
    if (!b || b.id === 'foto') {
      return null;
    }
    const ajuste = this.ajusteElegido();
    const nombres = PAPELES[b.id];
    const acento = this.paleta().acento;
    const papeles: PapelColor[] = estiloDe(this.editor?.maquetacion(), b.id, b.colores)
      .colores.slice(0, nombres.length)
      .map((c, indice) => {
        const hex = HEX.test(c) ? c.toLowerCase() : null;
        return { indice, nombre: nombres[indice], hex, muestra: hex ?? acento };
      });
    return {
      papeles,
      letra: ajuste.letra ?? null,
      cambiado: !!ajuste.colores?.length || !!ajuste.letra,
    };
  });

  /** El color del fondo del formato que se ve, con el lienzo sin selección (T033). */
  protected readonly fondoFormato = computed(() => {
    if (!this.capaActiva() || this.bloqueElegido()) {
      return null;
    }
    const propio = this.editor?.maquetacion().fondo ?? null;
    return {
      hex: (propio ?? this.paleta().fondo).toLowerCase(),
      cambiado: propio !== null,
      formato: FORMATOS.find((x) => x.id === this.formato())?.nombre.toLowerCase() ?? '',
    };
  });

  /** El color que se escribió mal y por qué; se olvida al elegir otro bloque. */
  protected readonly colorMal = linkedSignal<
    IdBloque | null,
    { clave: string; texto: string } | null
  >({ source: () => this.elegido(), computation: () => null });
  /** Cada vez que se cierra el cuadro de color empieza otro gesto: otro paso de deshacer. */
  private gestoColor = 0;

  constructor() {
    const ventana = inject(DOCUMENT).defaultView;
    const consulta =
      typeof ventana?.matchMedia === 'function' ? ventana.matchMedia('(min-width: 64rem)') : null;
    this.ancha.set(!!consulta?.matches);
    const alCambiar = (e: MediaQueryListEvent) => this.ancha.set(e.matches);
    consulta?.addEventListener?.('change', alCambiar);
    inject(DestroyRef).onDestroy(() => consulta?.removeEventListener?.('change', alCambiar));

    // Al acabar «Poner en uso» o «Recuperarla», su botón puede irse con la versión que cambió: si el
    // foco se perdió, va a «Poner en uso» o al título de la versión (T035).
    effect(() => {
      if (this.ocupado() || !untracked(this.pedido)) {
        return;
      }
      untracked(() => this.pedido.set(null));
      afterNextRender(
        () =>
          rescatarFoco(
            this.documento,
            this.botonEnUso()?.nativeElement,
            this.titulo()?.nativeElement,
          ),
        { injector: this.injector },
      );
    });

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
        // El campo de texto abierto sigue a su bloque si la hoja cambia de tamaño.
        this.recolocarEscritura();
      };
      medir();
      if (typeof ResizeObserver !== 'undefined') {
        const observador = new ResizeObserver(medir);
        observador.observe(capa);
        alLimpiar(() => observador.disconnect());
      }
    });
  }

  /**
   * Lleva el foco al título de la versión, para quien la acaba de abrir desde la tira (SC-007). Con un
   * bloque elegido no hay título: va a su rectángulo.
   */
  enfocar(): void {
    const id = this.elegido();
    (this.titulo()?.nativeElement ?? (id ? this.rectDe(id) : null))?.focus();
  }

  /**
   * Se descartó un hallazgo: la versión que queda sale al panel. Si el foco se perdió con el hallazgo,
   * va al «Descartar» del siguiente o al título de la versión (T035).
   */
  protected trasDescartar(v: VersionFlyer): void {
    this.cambio.emit(v);
    afterNextRender(
      () =>
        rescatarFoco(
          this.documento,
          this.anfitrion.nativeElement.querySelector('app-hallazgos-flyer .hallazgos button'),
          this.titulo()?.nativeElement,
        ),
      { injector: this.injector },
    );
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
  private punto(e: { clientX: number; clientY: number }): Punto {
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
      cliente: { clientX: e.clientX, clientY: e.clientY },
      desfase: null,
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
    // Elegir el bloque vuelve a pintar la pantalla. Si eso movió el lienzo antes del primer
    // movimiento (algo que crece encima de él), el punto de partida se mide otra vez y la diferencia
    // se descuenta: el bloque no salta (T037). Después, el bloque sigue al puntero aunque la página
    // se desplace.
    g.desfase ??= restar(this.punto(g.cliente), g.origen);
    const crudo = this.punto(e);
    const p = { x: crudo.x - g.desfase.x, y: crudo.y - g.desfase.y };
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
    // Intro escribe el texto del bloque, o dice de dónde sale (T032); Espacio lo elige, como antes.
    if (tecla === 'Enter') {
      e.preventDefault();
      this.pedirTexto(b);
      return;
    }
    if (tecla === ' ') {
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

  /**
   * «Titular: 120 desde la izquierda, 340 desde arriba, tamaño 110 %» (research R3), con las palabras
   * de los campos de la barra y no «x» e «y» (T035); la foto dice su ancho y su alto.
   */
  private anunciar(id: IdBloque, inicial: Caja, ajuste: AjusteBloque): void {
    const c = cajaFinal(inicial, ajuste);
    const tamano =
      id === 'foto'
        ? `${Math.round(c.ancho)} de ancho y ${Math.round(c.alto)} de alto`
        : `tamaño ${Math.round((ajuste.escala ?? 1) * 100)} %`;
    this.anunciador.announce(
      `${nombreDeBloque(id)}: ${Math.round(c.x)} desde la izquierda, ${Math.round(c.y)} desde arriba, ${tamano}`,
    );
  }

  /** Deshace un paso de la maquetación y lo dice: lo usan Ctrl+Z y «Deshacer» de la barra (T035). */
  deshacer(): void {
    const hecho = !!this.editor?.deshacer();
    this.anunciador.announce(hecho ? 'Se deshizo el último cambio.' : 'No hay nada que deshacer.');
  }

  rehacer(): void {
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

  // ---- Colores, letras y fondo (T033)

  protected idColor(indice: number): string {
    return `color-${this.id}-${indice}`;
  }

  /**
   * El cuadro de color de un papel: mientras se elige (`input`) el lienzo cambia al momento, y todo lo
   * elegido hasta cerrarlo (`change`) es un solo paso de deshacer. Al cerrarlo se anuncia.
   */
  protected elegirColor(p: PapelColor, e: Event, fin: boolean): void {
    const b = this.bloqueElegido();
    const color = leerColor((e.target as HTMLInputElement).value);
    if (!b || !color) {
      return;
    }
    this.colorMal.set(null);
    this.ponerColor(b, p.indice, color, `color:${b.id}:${p.indice}:${this.gestoColor}`);
    if (fin) {
      this.gestoColor++;
      this.anunciarColor(`${nombreDeBloque(b.id)}, ${p.nombre.toLowerCase()}`, color);
    }
  }

  /** El campo escrito de un papel: un color válido es un paso; lo demás vuelve a lo que había. */
  protected escribirColor(p: PapelColor, e: Event): void {
    const b = this.bloqueElegido();
    const campo = e.target as HTMLInputElement;
    if (!b) {
      return;
    }
    const escrito = campo.value.trim();
    const color = leerColor(escrito);
    if (color) {
      this.colorMal.set(null);
      this.gestoColor++;
      this.ponerColor(b, p.indice, color);
      this.anunciarColor(`${nombreDeBloque(b.id)}, ${p.nombre.toLowerCase()}`, color);
    } else if (escrito) {
      this.colorMal.set({ clave: `papel-${p.indice}`, texto: COLOR_MAL });
    }
    campo.value = this.estiloElegido()?.papeles[p.indice]?.hex ?? '';
  }

  private ponerColor(b: BloquePintado, indice: number, color: string, grupo?: string): boolean {
    const editor = this.editor;
    if (!editor) {
      return false;
    }
    const maq = editor.maquetacion();
    const actuales = estiloDe(maq, b.id, b.colores).colores;
    const cambiados = maq.bloques[b.id]?.colores?.length ?? 0;
    const colores = coloresConCambio(actuales, cambiados, indice, color, this.paleta().acento);
    return editor.ajustar(b.id, { colores }, grupo);
  }

  /** La letra del bloque: una de `LETRAS` o, con «La del diseño», la suya. */
  protected elegirLetra(e: Event): void {
    const b = this.bloqueElegido();
    const valor = (e.target as HTMLSelectElement).value;
    if (!b) {
      return;
    }
    const letra = valor in LETRAS ? (valor as Letra) : undefined;
    if (this.editor?.ajustar(b.id, { letra })) {
      this.anunciador.announce(
        letra
          ? `${nombreDeBloque(b.id)}: letra ${LETRAS[letra].nombre}${LETRAS[letra].soloNegrita ? ', solo en negrita' : ''}.`
          : `${nombreDeBloque(b.id)}: la letra del diseño.`,
      );
    }
  }

  /** «Restablecer colores y letra»: el bloque vuelve a los de su diseño; su sitio y tamaño, no. */
  protected restablecerEstilo(): void {
    const b = this.bloqueElegido();
    if (b && this.editor?.ajustar(b.id, { colores: undefined, letra: undefined })) {
      this.colorMal.set(null);
      this.anunciador.announce(
        `${nombreDeBloque(b.id)} volvió a los colores y la letra del diseño. Ctrl + Z lo deshace.`,
      );
    }
  }

  /** El cuadro del color del fondo, como el de un papel (`elegirColor`). */
  protected elegirFondo(e: Event, fin: boolean): void {
    const color = leerColor((e.target as HTMLInputElement).value);
    if (!color || !this.editor) {
      return;
    }
    this.colorMal.set(null);
    this.editor.cambiarFondo(color, `fondo:${this.gestoColor}`);
    if (fin) {
      this.gestoColor++;
      this.anunciarColor('Fondo', color);
    }
  }

  protected escribirFondo(e: Event): void {
    const campo = e.target as HTMLInputElement;
    const escrito = campo.value.trim();
    const color = leerColor(escrito);
    if (color && this.editor) {
      this.colorMal.set(null);
      this.gestoColor++;
      this.editor.cambiarFondo(color);
      this.anunciarColor('Fondo', color);
    } else if (escrito) {
      this.colorMal.set({ clave: 'fondo', texto: COLOR_MAL });
    }
    campo.value = this.fondoFormato()?.hex ?? '';
  }

  /** «Restablecer fondo»: el del diseño. Se puede deshacer. */
  protected restablecerFondo(): void {
    if (this.editor?.cambiarFondo(null)) {
      this.colorMal.set(null);
      this.anunciador.announce('El fondo volvió al del diseño. Ctrl + Z lo deshace.');
    }
  }

  private anunciarColor(que: string, color: string): void {
    this.anunciador.announce(`${que}: ${color}.`);
  }

  // ---- Escribir en el lienzo (T032)

  /** Si el bloque es del contenido y se escribe aquí (FR-120). */
  protected seEscribe(id: IdBloque): boolean {
    return !!TEXTOS_DEL_BLOQUE[id] && !!this.escribirTexto();
  }

  protected origenDe(id: IdBloque) {
    return ORIGEN_DEL_BLOQUE[id] ?? null;
  }

  /** «el titular», «los puntos»: para «Escribir el titular». */
  protected nombreEscrito(id: IdBloque): string {
    return NOMBRES_BLOQUE[id].nombre;
  }

  protected idTexto(clave: string): string {
    return `${this.idEscribir}-${clave.replace(/\W+/g, '-')}`;
  }

  /** Lo que se dice bajo un texto: lo que dijo el servidor o, si no, el límite que pasa. */
  protected mensajeDe(clave: string): string {
    return this.escritura()?.fallas[clave] ?? this.avisosEscritura()[clave] ?? '';
  }

  /** «12/45», o en palabras: «2 palabras, de 2 a 3», «1 de 1 palabra». */
  protected contador(t: TextoAbierto): string {
    const l = limiteDeCampo(t.clave);
    if (l?.palabras) {
      const n = palabras(t.valor);
      const [min, max] = l.palabras;
      return min === max
        ? `${n} de ${max} ${max === 1 ? 'palabra' : 'palabras'}`
        : `${n} ${n === 1 ? 'palabra' : 'palabras'}, de ${min} a ${max}`;
    }
    return l?.max ? `${caracteres(t.valor)}/${l.max}` : `${caracteres(t.valor)}`;
  }

  /**
   * Doble clic o Intro sobre un bloque: si es del contenido, abre el campo para escribir; si no, lo
   * elige y dice de dónde sale su texto, con el botón que lleva ahí (FR-121).
   */
  protected pedirTexto(b: BloquePintado): void {
    if (TEXTOS_DEL_BLOQUE[b.id]) {
      this.abrirEscritura(b);
      return;
    }
    this.elegir(b.id);
    const o = ORIGEN_DEL_BLOQUE[b.id];
    if (o) {
      this.anunciador.announce(`${nombreDeBloque(b.id)}: ${o.texto}`);
    }
  }

  /** Abre el campo encima del bloque, con sus textos de la versión abierta, y le da el foco. */
  protected abrirEscritura(b: BloquePintado): void {
    const defs = TEXTOS_DEL_BLOQUE[b.id];
    const m = this.version();
    const actual = this.escritura();
    if (!defs || !m || !this.escribirTexto() || actual?.guardando) {
      return;
    }
    this.elegir(b.id);
    if (actual?.id !== b.id) {
      this.abridorEscritura = this.documento.activeElement;
      const borrador = desdeVersion(m);
      this.escritura.set({
        id: b.id,
        textos: defs.map((d) => {
          const valor = valorDe(borrador, d.clave);
          return { ...d, valor, original: valor };
        }),
        sitio: this.sitioDe(this.cajaActual(b)),
        guardando: false,
        error: null,
        fallas: {},
        peticion: null,
      });
    }
    afterNextRender(
      () => {
        this.recolocarEscritura();
        const primero = this.campoTexto()?.nativeElement.querySelector<
          HTMLInputElement | HTMLTextAreaElement
        >('input, textarea');
        primero?.focus();
        primero?.select();
      },
      { injector: this.injector },
    );
  }

  protected cambiarTexto(clave: string, valor: string): void {
    this.escritura.update((e) => {
      if (!e) {
        return e;
      }
      const fallas = { ...e.fallas };
      delete fallas[clave];
      return {
        ...e,
        textos: e.textos.map((t) => (t.clave === clave ? { ...t, valor } : t)),
        fallas,
        error: null,
        peticion: null,
      };
    });
  }

  /** Intro guarda y Esc descarta. Intro en un botón del campo sigue siendo pulsarlo. */
  protected teclasCampo(e: KeyboardEvent): void {
    const objetivo = e.target as HTMLElement | null;
    if (e.key === 'Escape') {
      e.preventDefault();
      e.stopPropagation();
      this.descartar();
      return;
    }
    if (e.key === 'Enter' && (objetivo?.tagName === 'INPUT' || objetivo?.tagName === 'TEXTAREA')) {
      e.preventDefault();
      void this.confirmar();
    }
  }

  /**
   * Salir del campo guarda, como Intro. Pasar de un texto a otro del mismo campo no es salir, y
   * cambiar de ventana tampoco: el campo sigue abierto al volver.
   */
  protected alSalir(e: FocusEvent): void {
    const destino = e.relatedTarget as Node | null;
    if (destino && this.campoTexto()?.nativeElement.contains(destino)) {
      return;
    }
    // Sin destino: un clic fuera de todo, o la ventana que pierde el foco (y entonces no se guarda).
    if (!destino && typeof this.documento.hasFocus === 'function' && !this.documento.hasFocus()) {
      return;
    }
    void this.confirmar(false);
  }

  /** Esc o «Descartar»: se cierra sin crear versión y el foco vuelve al bloque. */
  protected descartar(): void {
    const e = this.escritura();
    if (!e || e.guardando) {
      return;
    }
    this.escritura.set(null);
    this.anunciador.announce('Se descartó lo escrito: el texto sigue como estaba.');
    this.volverDelCampo(e.id);
  }

  /** Al cerrar el campo, el foco vuelve a lo que lo abrió (T035); si ya no está, al bloque. */
  private volverDelCampo(id: IdBloque): void {
    const abridor = this.abridorEscritura;
    this.abridorEscritura = null;
    afterNextRender(() => [abridor, this.rectDe(id)].find((x) => enfocable(x))?.focus(), {
      injector: this.injector,
    });
  }

  /**
   * Intro, «Guardar» o salir del campo (FR-120): si nada cambió, solo se cierra. Si un texto pasa de
   * su límite, no se guarda y se dice. Si no, el panel crea **una** versión con todo lo cambiado; al
   * abrirse la nueva, el campo se cierra solo. Si no se guardó, sigue abierto con el motivo.
   *
   * @param conFoco si el foco está en el campo (Intro o «Guardar»): al cerrar vuelve al bloque
   */
  protected async confirmar(conFoco = true): Promise<void> {
    const e = this.escritura();
    const m = this.version();
    const guardar = this.escribirTexto();
    if (!e || !m || !guardar || e.guardando) {
      return;
    }
    if (e.textos.every((t) => limpio(t.valor) === limpio(t.original))) {
      this.escritura.set(null);
      if (conFoco) {
        this.volverDelCampo(e.id);
      }
      return;
    }
    if (Object.keys(this.avisosEscritura()).length) {
      this.escritura.set({
        ...e,
        error:
          'No se guardó: un texto pasa de su límite. Acórtalo, o pulsa Esc para dejarlo como estaba.',
      });
      return;
    }
    const { contenido, puntos, etiquetas } = paraEnviar(this.borradorCon(m, e));
    const peticion = e.peticion ?? nuevaPeticion();
    this.escritura.set({ ...e, guardando: true, error: null, fallas: {}, peticion });
    const falla = await guardar({ base: m, bloque: e.id, contenido, idPeticion: peticion }).catch(
      (): FallaTexto => ({
        texto: 'No se pudo guardar el texto. Vuelve a intentarlo.',
        fallas: [],
      }),
    );
    const ahora = this.escritura();
    // Ya se cerró: se abrió la versión nueva, o se cambió de formato.
    if (!ahora || ahora.peticion !== peticion) {
      return;
    }
    if (!falla) {
      this.escritura.set(null);
      return;
    }
    const fallas: Record<string, string> = {};
    const otras: string[] = [];
    for (const f of falla.fallas) {
      const clave = enElFormulario(f.campo, puntos, etiquetas);
      if (ahora.textos.some((t) => t.clave === clave)) {
        fallas[clave] = f.mensaje;
      } else {
        otras.push(f.mensaje);
      }
    }
    this.escritura.set({
      ...ahora,
      guardando: false,
      fallas,
      error: [falla.texto, ...otras].join(' '),
    });
    // Con Intro o «Guardar», el foco va al primer texto que hay que corregir; si no hay ninguno
    // marcado y el foco se perdió, al primero.
    if (conFoco) {
      afterNextRender(
        () => {
          const form = this.campoTexto()?.nativeElement;
          const mal = form?.querySelector<HTMLElement>('[aria-invalid="true"]');
          if (mal) {
            mal.focus();
          } else {
            rescatarFoco(this.documento, form?.querySelector('input, textarea'));
          }
        },
        { injector: this.injector },
      );
    }
  }

  /** El borrador de la versión con lo escrito en el campo. */
  private borradorCon(m: VersionFlyer, e: Escritura): Borrador {
    return e.textos.reduce((b, t) => conValor(b, t.clave, t.valor), desdeVersion(m));
  }

  /**
   * Dónde va el campo: la caja final del bloque pasada del lienzo a la pantalla con
   * `getScreenCTM()` de la capa (research R3), desde la esquina de la hoja. Tiene un ancho mínimo y
   * no se sale de la hoja por los lados.
   */
  private sitioDe(c: Caja): Escritura['sitio'] {
    const capa = this.capa()?.nativeElement;
    const marco = capa?.parentElement?.getBoundingClientRect();
    const ctm = capa?.getScreenCTM?.();
    const u = this.unidad();
    let x = c.x / u;
    let y = c.y / u;
    let ancho = c.ancho / u;
    if (ctm && typeof ctm.a === 'number') {
      x = ctm.a * c.x + ctm.c * c.y + ctm.e - (marco?.left ?? 0);
      y = ctm.b * c.x + ctm.d * c.y + ctm.f - (marco?.top ?? 0);
      ancho = Math.abs(ctm.a) * c.ancho;
    }
    const anchoHoja = marco?.width || this.dims().ancho / u;
    const w = Math.min(Math.max(ancho, CAMPO_MIN_PX), anchoHoja);
    return {
      izquierda: Math.round(acotar(x, { min: 0, max: Math.max(0, anchoHoja - w) })),
      arriba: Math.round(Math.max(0, y)),
      ancho: Math.round(w),
    };
  }

  /**
   * Sitúa el campo sobre su bloque (al abrirlo y si la hoja cambia de tamaño) y lo sube lo justo
   * para que no se salga de la hoja por abajo.
   */
  private recolocarEscritura(): void {
    untracked(() => {
      const e = this.escritura();
      const b = e && this.bloquesCapa().find((x) => x.id === e.id);
      if (!e || !b) {
        return;
      }
      const sitio = this.sitioDe(this.cajaActual(b));
      const campo = this.campoTexto()?.nativeElement;
      const altoHoja =
        campo?.parentElement?.getBoundingClientRect().height || this.dims().alto / this.unidad();
      const alto = campo?.offsetHeight ?? 0;
      if (alto > 0) {
        sitio.arriba = Math.round(
          acotar(sitio.arriba, { min: 0, max: Math.max(0, altoHoja - alto) }),
        );
      }
      const s = e.sitio;
      if (s.izquierda !== sitio.izquierda || s.arriba !== sitio.arriba || s.ancho !== sitio.ancho) {
        this.escritura.set({ ...e, sitio });
      }
    });
  }
}

/** «a, b y c». */
function lista(partes: string[]): string {
  return partes.length <= 1
    ? (partes[0] ?? '')
    : `${partes.slice(0, -1).join(', ')} y ${partes[partes.length - 1]}`;
}
