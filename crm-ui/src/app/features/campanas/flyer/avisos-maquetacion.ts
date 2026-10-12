/**
 * Los avisos de maquetación (specs/005, T026, research R6, FR-116 y FR-119): lo que la pantalla
 * señala cuando, al mover, escalar o pintar los bloques, el flyer queda peor que su diseño. Es una
 * función pura sobre las cajas que devuelve la plantilla (`armarFlyerConBloques`), así que se puede
 * llamar mientras se arrastra.
 *
 * **Ningún aviso bloquea**: ni guardar ni descargar (FR-116). No son hallazgos de la 003.
 *
 * Cuentan los problemas nuevos, no los del diseño: el diseño ya está revisado, y la persona solo
 * necesita saber qué rompió ella (R6). Por eso, con la maquetación del diseño no sale ningún aviso,
 * salvo que el texto ya no quepa o el diseño haya quitado un bloque.
 *
 * Cada aviso lleva el bloque al que afecta, para pintarlo junto a él en el lienzo, y un texto
 * completo, sin jerga, para la lista junto al lienzo (T028).
 */

import { DIMENSIONES, type DisenoFlyer, type FormatoFlyer } from './plantilla';
import {
  fondoDe,
  LIMITES,
  type BloquePintado,
  type Caja,
  type IdBloque,
  type MaquetacionFormato,
} from './maquetacion';
import { PALETAS } from './paleta';

/** Los seis avisos de research R6, en el orden en que se listan. */
export type TipoAviso = 'fuera' | 'tapa' | 'franja' | 'no-cabe' | 'quitado' | 'contraste';

export interface AvisoMaquetacion {
  tipo: TipoAviso;
  /** El bloque al que afecta: junto a él se pinta el aviso. */
  bloque: IdBloque;
  /** En «tapa otro bloque», el otro bloque del cruce. */
  otro?: IdBloque;
  /** La frase completa, lista para la pantalla y para el lector de pantalla. */
  texto: string;
  /**
   * En «contraste bajo»: el contraste medido (el peor de los textos del bloque) y el mínimo que pide
   * WCAG para su tamaño. Nulo si el bloque está sobre la foto y no se mide.
   */
  contraste?: { medido: number; minimo: number } | null;
}

/**
 * Lo que la función necesita saber, además de las cajas, para medir el contraste y no avisar de lo
 * que ya trae el diseño.
 */
export interface EstilosAvisos {
  /** El diseño: dice si el botón va relleno (su texto se mide contra el relleno) o de contorno. */
  diseno: DisenoFlyer;
  /** La maquetación aplicada: de ella salen la escala y los colores y el fondo que cambió la persona. */
  maq: MaquetacionFormato | null | undefined;
}

/** El título de cada aviso, para agruparlos en la lista. */
export const TITULOS_AVISO: Record<TipoAviso, string> = {
  fuera: 'Fuera del lienzo',
  tapa: 'Tapa otro bloque',
  franja: 'En la franja que tapa Instagram',
  'no-cabe': 'El texto no cabe',
  quitado: 'El diseño quitó un bloque',
  contraste: 'Puede leerse mal',
};

/** El nombre de cada bloque en una frase, con su artículo, y si va en plural. */
export const NOMBRES_BLOQUE: Record<IdBloque, { nombre: string; plural: boolean }> = {
  antetitulo: { nombre: 'el antetítulo', plural: false },
  titular: { nombre: 'el titular', plural: false },
  bajada: { nombre: 'la bajada', plural: false },
  pregunta: { nombre: 'la pregunta', plural: false },
  etiquetas: { nombre: 'las etiquetas', plural: true },
  puntos: { nombre: 'los puntos', plural: true },
  boton: { nombre: 'el botón', plural: false },
  pie: { nombre: 'el pie', plural: false },
  nota: { nombre: 'la nota al margen', plural: false },
  datos: { nombre: 'los datos del evento', plural: true },
  marca: { nombre: 'la marca', plural: false },
  ponente: { nombre: 'quien da la sesión', plural: false },
  programa: { nombre: 'el programa', plural: false },
  tarjeta: { nombre: 'la tarjeta de datos', plural: false },
  foto: { nombre: 'la foto', plural: false },
};

/** Lo que tapa Instagram arriba y abajo de una historia (FR-024 de la 003 y FR-125). */
export const FRANJA_HISTORIA = 250;

/** El contraste mínimo de WCAG 2 (1.4.3): 4,5:1, o 3:1 en el texto grande. */
export const CONTRASTE_MINIMO = { normal: 4.5, grande: 3 } as const;

/**
 * Desde qué tamaño de letra, en píxeles del lienzo de 1080, cuenta como texto grande: unos 24 px en
 * un teléfono, el «texto grande» de WCAG (R6).
 */
export const TALLA_GRANDE = 72;

/**
 * Qué papeles de cada bloque (`PAPELES` de `maquetacion.ts`) son texto: los demás son rayas y
 * bordes, que no se miden. En el editorial, el segundo color de la marca es el del lugar; en los
 * otros diseños es una raya.
 */
const PAPELES_DE_TEXTO: Record<IdBloque, readonly number[]> = {
  antetitulo: [0, 1],
  titular: [0, 1],
  bajada: [0],
  pregunta: [0],
  etiquetas: [0],
  puntos: [0],
  boton: [1],
  pie: [0],
  nota: [0],
  datos: [0, 1],
  marca: [0],
  ponente: [0, 2],
  programa: [0, 1, 3],
  tarjeta: [1, 2, 3],
  foto: [],
};

const papelesDeTexto = (id: IdBloque, diseno: DisenoFlyer) =>
  id === 'marca' && diseno === 'editorial' ? [0, 1] : PAPELES_DE_TEXTO[id];

const HEX = /^#[0-9a-fA-F]{6}$/;

/** El color con el que se pinta el fondo: el cambiado o el del diseño. */
export function fondoDelFlyer(
  diseno: DisenoFlyer,
  maq: MaquetacionFormato | null | undefined,
): string {
  return fondoDe(maq, PALETAS[diseno].fondo);
}

/** La luminancia relativa de WCAG 2 de un color `#rrggbb`. */
function luminancia(hex: string): number {
  const canal = (i: number) => {
    const c = parseInt(hex.slice(i, i + 2), 16) / 255;
    return c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  };
  return 0.2126 * canal(1) + 0.7152 * canal(3) + 0.0722 * canal(5);
}

/**
 * El contraste de WCAG 2 entre dos colores `#rrggbb`, de 1 a 21. Nulo si alguno no es un color liso
 * (un degradado `url(#…)` no se puede medir).
 */
export function contrasteWcag(a: string, b: string): number | null {
  if (!HEX.test(a) || !HEX.test(b)) {
    return null;
  }
  const [claro, oscuro] = [luminancia(a), luminancia(b)].sort((x, y) => y - x);
  return (claro + 0.05) / (oscuro + 0.05);
}

/** Si dos cajas se cruzan con algo de área: tocarse por el borde no cuenta. */
function secruzan(a: Caja, b: Caja): boolean {
  return a.x < b.x + b.ancho && b.x < a.x + a.ancho && a.y < b.y + b.alto && b.y < a.y + a.alto;
}

/** Si la caja `a` cubre entera a la `b`. */
function cubre(a: Caja, b: Caja): boolean {
  return a.x <= b.x && a.y <= b.y && a.x + a.ancho >= b.x + b.ancho && a.y + a.alto >= b.y + b.alto;
}

/** De qué franjas de la historia toca la caja, solo con la parte que queda dentro del lienzo. */
function franjas(c: Caja, alto: number): { arriba: boolean; abajo: boolean } {
  return {
    arriba: c.y < FRANJA_HISTORIA && c.y + c.alto > 0,
    abajo: c.y + c.alto > alto - FRANJA_HISTORIA && c.y < alto,
  };
}

const mayuscula = (s: string) => s.charAt(0).toUpperCase() + s.slice(1);
/** «del titular», «de la bajada», «de quien da la sesión». */
const de = (nombre: string) =>
  nombre.startsWith('el ') ? `del ${nombre.slice(3)}` : `de ${nombre}`;
/** El verbo en singular o en plural según el bloque. */
const verbo = (id: IdBloque, singular: string, plural: string) =>
  NOMBRES_BLOQUE[id].plural ? plural : singular;
const nombre = (id: IdBloque) => NOMBRES_BLOQUE[id].nombre;
const sujeto = (id: IdBloque) => mayuscula(nombre(id));

/**
 * Los avisos de la maquetación de un formato (research R6). Van por tipo, en el orden de
 * `TipoAviso`, y dentro de cada tipo en el orden de `bloques`.
 *
 * @param bloques  Los bloques que pintó la plantilla (`armarFlyerConBloques(...).bloques`).
 * @param quitados Los bloques opcionales que el diseño quitó porque no cabían.
 * @param formato  El formato: da el alto del lienzo y si hay franjas de Instagram (solo historia).
 * @param fondo    El color con el que se pinta el fondo (`fondoDelFlyer(diseno, maq)`).
 * @param estilos  El diseño y la maquetación aplicada (ver `EstilosAvisos`).
 */
export function avisosDeMaquetacion(
  bloques: readonly BloquePintado[],
  quitados: readonly IdBloque[],
  formato: FormatoFlyer,
  fondo: string,
  estilos: EstilosAvisos,
): AvisoMaquetacion[] {
  const { ancho, alto } = DIMENSIONES[formato];
  const lienzo: Caja = { x: 0, y: 0, ancho, alto };
  const avisos: AvisoMaquetacion[] = [];

  // Fuera del lienzo: la caja final no está entera dentro de 0–ancho × 0–alto.
  for (const b of bloques) {
    if (cubre(lienzo, b.final)) {
      continue;
    }
    const texto = secruzan(lienzo, b.final)
      ? `${sujeto(b.id)} ${verbo(b.id, 'se sale', 'se salen')} del lienzo: la parte de fuera no se ve en el flyer.`
      : `${sujeto(b.id)} ${verbo(b.id, 'está', 'están')} fuera del lienzo y no ${verbo(b.id, 'se ve', 'se ven')} en el flyer.`;
    avisos.push({ tipo: 'fuera', bloque: b.id, texto });
  }

  // Tapa otro bloque: las cajas finales se cruzan y las del diseño no. La foto a sangre (editorial,
  // dorado y claro) está debajo de todo y no cuenta.
  const fotoDeFondo = (b: BloquePintado) => b.id === 'foto' && cubre(b.inicial, lienzo);
  const conCruce = bloques.filter((b) => !fotoDeFondo(b));
  for (let i = 0; i < conCruce.length; i++) {
    for (let j = i + 1; j < conCruce.length; j++) {
      const [a, b] = [conCruce[i], conCruce[j]];
      if (!secruzan(a.final, b.final) || secruzan(a.inicial, b.inicial)) {
        continue;
      }
      // El aviso va en el que se movió; si se movieron los dos, en el primero.
      const [uno, otro] = !movido(a) && movido(b) ? [b, a] : [a, b];
      avisos.push({
        tipo: 'tapa',
        bloque: uno.id,
        otro: otro.id,
        texto: `${sujeto(uno.id)} y ${nombre(otro.id)} se tapan entre sí.`,
      });
    }
  }

  // En la franja de Instagram: solo en la historia, la franja que la caja final toca y la del diseño no.
  if (formato === 'historia') {
    for (const b of bloques) {
      const ahora = franjas(b.final, alto);
      const antes = franjas(b.inicial, alto);
      const arriba = ahora.arriba && !antes.arriba;
      const abajo = ahora.abajo && !antes.abajo;
      if (!arriba && !abajo) {
        continue;
      }
      const donde =
        arriba && abajo
          ? 'en las franjas de arriba y de abajo'
          : `en la franja de ${arriba ? 'arriba' : 'abajo'}`;
      avisos.push({
        tipo: 'franja',
        bloque: b.id,
        texto: `${sujeto(b.id)} ${verbo(b.id, 'cae', 'caen')} ${donde} de la historia, que Instagram tapa con sus botones.`,
      });
    }
  }

  // El texto no cabe: la plantilla lo cortó con «…» (también si cambiaron los días o el ponente, FR-119).
  for (const b of bloques.filter((x) => x.cortado)) {
    avisos.push({
      tipo: 'no-cabe',
      bloque: b.id,
      texto: `El texto ${de(nombre(b.id))} no cabe y sale cortado con «…». Acórtalo para que se lea entero.`,
    });
  }

  // El diseño quitó un bloque opcional porque no cabía.
  for (const id of quitados) {
    avisos.push({
      tipo: 'quitado',
      bloque: id,
      texto: `El diseño quitó ${nombre(id)} porque no había sitio. Acorta los textos para que ${verbo(id, 'vuelva', 'vuelvan')} a salir.`,
    });
  }

  // Contraste bajo.
  const foto = bloques.find((b) => b.id === 'foto') ?? null;
  const fondoCambiado = fondo.toLowerCase() !== PALETAS[estilos.diseno].fondo.toLowerCase();
  for (const b of bloques) {
    const aviso = avisoDeContraste(b, foto, fondo, fondoCambiado, estilos);
    if (aviso) {
      avisos.push(aviso);
    }
  }
  return avisos;
}

/** Si la caja final del bloque no es la de su diseño. */
function movido(b: BloquePintado): boolean {
  const [i, f] = [b.inicial, b.final];
  return i.x !== f.x || i.y !== f.y || i.ancho !== f.ancho || i.alto !== f.alto;
}

/**
 * El aviso de contraste de un bloque, o nulo. Se mide cada color de texto contra lo que tiene detrás:
 * el fondo, o el relleno del botón en los diseños con botón relleno. Sobre la foto no se mide: se
 * avisa «compruébalo a ojo», pero solo si lo cambió la persona (sus colores, el fondo, que hace de
 * velo, o lo llevó sobre la foto), porque el diseño ya está revisado.
 */
function avisoDeContraste(
  b: BloquePintado,
  foto: BloquePintado | null,
  fondo: string,
  fondoCambiado: boolean,
  estilos: EstilosAvisos,
): AvisoMaquetacion | null {
  const papeles = papelesDeTexto(b.id, estilos.diseno).filter((i) => i < b.colores.length);
  if (!papeles.length || b.id === 'foto') {
    return null;
  }
  const ajuste = estilos.maq?.bloques?.[b.id];
  if (foto && secruzan(b.final, foto.final)) {
    const cambiados = Array.isArray(ajuste?.colores) ? ajuste.colores : [];
    const coloresCambiados = papeles.some(
      (i) => typeof cambiados[i] === 'string' && HEX.test(cambiados[i]),
    );
    const llegoALaFoto = !secruzan(b.inicial, foto.inicial);
    if (!coloresCambiados && !fondoCambiado && !llegoALaFoto) {
      return null;
    }
    return {
      tipo: 'contraste',
      bloque: b.id,
      contraste: null,
      texto: `${sujeto(b.id)} ${verbo(b.id, 'está', 'están')} sobre la foto: compruébalo a ojo. Si cuesta leer, prueba otro color u otro sitio.`,
    };
  }
  const detras =
    b.id === 'boton' && estilos.diseno !== 'editorial' ? (b.colores[0] ?? fondo) : fondo;
  const medidos = papeles
    .map((i) => contrasteWcag(b.colores[i], detras))
    .filter((c): c is number => c !== null);
  if (!medidos.length) {
    return null;
  }
  const medido = Math.min(...medidos);
  // La escala, acotada y con dos decimales, como la pinta `transformDe`.
  const escala =
    typeof ajuste?.escala === 'number' && Number.isFinite(ajuste.escala)
      ? Math.round(
          Math.min(LIMITES.escala.max, Math.max(LIMITES.escala.min, ajuste.escala)) * 100,
        ) / 100
      : 1;
  const grande = (b.talla ?? 0) * escala >= TALLA_GRANDE;
  const minimo = grande ? CONTRASTE_MINIMO.grande : CONTRASTE_MINIMO.normal;
  if (medido >= minimo) {
    return null;
  }
  return {
    tipo: 'contraste',
    bloque: b.id,
    contraste: { medido, minimo },
    texto: `El texto ${de(nombre(b.id))} se distingue poco de lo que tiene detrás y cuesta leerlo. Prueba un color más claro o más oscuro.`,
  };
}
