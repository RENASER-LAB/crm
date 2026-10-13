/**
 * Piezas comunes a los diseños del flyer (specs/003, T059, R14 y R20): escapar, repartir el texto en
 * líneas, estimar anchos, las letras y la tabla de posiciones de cada formato. `escapar`, `repartir`,
 * `equilibrar` y `FORMATOS` son los de la plantilla de UHGO, movidos aquí sin cambiar la lógica para
 * que los compartan el dorado, el claro y el retrato.
 */

import type { Caja } from './maquetacion';

export type FormatoFlyer = 'vertical' | 'cuadrado' | 'historia';
export type FocoFoto = 'izquierda' | 'centro' | 'derecha';

export const escapar = (s: string) =>
  String(s ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');

/**
 * Parte un texto en líneas que quepan a lo ancho.
 *
 * SVG no ajusta texto solo: sin esto, un titular largo se sale del lienzo y
 * el flyer sale roto justo cuando el titular es bueno. El ancho de carácter
 * se estima con un factor sobre el cuerpo de letra; no es exacto, pero
 * equivocarse por poco corta una palabra antes y no rompe la pieza.
 */
export function repartir(texto: string, porLinea: number, maxLineas: number): string[] {
  const palabras = String(texto ?? '')
    .trim()
    .split(/\s+/)
    .filter(Boolean);
  const lineas: string[] = [];
  let actual = '';
  for (const p of palabras) {
    if (!actual) actual = p;
    else if ((actual + ' ' + p).length <= porLinea) actual += ' ' + p;
    else {
      lineas.push(actual);
      actual = p;
    }
    if (lineas.length === maxLineas) break;
  }
  if (actual && lineas.length < maxLineas) lineas.push(actual);
  /* Si sobró texto, la última línea lo dice con puntos suspensivos. Cortar a
     media frase en silencio —"...en Lima que gastan"— no parece un texto
     recortado: parece un flyer roto, y eso lo ve la gente antes que nadie. */
  const cabeTodo = lineas.join(' ').length >= palabras.join(' ').length;
  if (!cabeTodo && lineas.length > 0) {
    const ultima = lineas[lineas.length - 1].replace(/[,;:.\s]+$/, '');
    lineas[lineas.length - 1] = ultima + '…';
  }
  return lineas;
}

/**
 * Reparte y luego equilibra: con el mismo número de líneas, busca el ancho
 * más corto que aún las produce, para que no quede una palabra huérfana al
 * final ("TUS ANUNCIOS ATRAEN / CLICS," → "TUS ANUNCIOS / ATRAEN CLICS,").
 * Sólo para el titular: en un texto corrido la huérfana no se nota.
 */
export function equilibrar(texto: string, porLinea: number, maxLineas: number): string[] {
  const base = repartir(texto, porLinea, maxLineas);
  if (base.length < 2 || base[base.length - 1].endsWith('…')) return base;
  let mejor = base;
  for (let ancho = porLinea - 1; ancho >= Math.ceil(porLinea / 2); ancho--) {
    const intento = repartir(texto, ancho, maxLineas);
    if (intento.length !== base.length || intento[intento.length - 1].endsWith('…')) break;
    mejor = intento;
  }
  return mejor;
}

/** Si alguna línea salió cortada con «…». */
export const recortado = (lineas: string[]) => lineas.some((l) => l.endsWith('…'));

export const SERIF = "'Instrument Serif', Georgia, 'Times New Roman', serif";
export const SANS =
  "'Geist Variable', Geist, -apple-system, 'Segoe UI', Helvetica, Arial, sans-serif";
/** La serif negrita del dorado, el claro y el retrato (R14, T058). */
export const PLAYFAIR = "'Playfair Display', Georgia, 'Times New Roman', serif";

/**
 * Ancho medio de un carácter, en em, medido en el navegador con las letras de la consola (T059) y
 * con un margen: Playfair Display 700 da 0,60 en mayúsculas y 0,47 en minúsculas; Geist, 0,46 en
 * minúsculas, 0,55 en mayúsculas y 0,57 en mayúsculas seminegritas. Pasarse un poco corta una
 * palabra antes; quedarse corto saca el texto del lienzo.
 */
export const EM = {
  playfairMayus: 0.62,
  playfairMinus: 0.52,
  sans: 0.5,
  sansMayus: 0.56,
  serifMayus: 0.5,
} as const;

/** Cuántos caracteres caben en `ancho` con esa letra, ese cuerpo y ese espaciado. */
export function porLinea(ancho: number, talla: number, em: number, espaciado = 0): number {
  return Math.max(6, Math.floor(ancho / (talla * em + espaciado)));
}

/** El ancho estimado de una línea. */
export function anchoDe(texto: string, talla: number, em: number, espaciado = 0): number {
  return texto.length * (talla * em + espaciado);
}

/**
 * Lo que sube una letra sobre su línea base y lo que baja por debajo, en em, para la caja estimada de
 * un texto (specs/005, research R2). Son las mismas cifras con las que las pruebas de la 003 miden
 * las franjas de la historia.
 */
export const SUBE = 0.8;
export const BAJA = 0.25;

/**
 * La caja estimada de una línea de texto (specs/005, research R2): el ancho de `anchoDe` y el alto de
 * `SUBE` y `BAJA`, colocada según su anclaje. Es la misma estimación con la que los diseños deciden
 * si algo cabe; no se mide en el navegador.
 */
export function cajaDeTexto(
  x: number,
  y: number,
  contenido: string,
  a: { talla: number; em: number; espaciado?: number; anclaje?: 'start' | 'middle' | 'end' },
): Caja {
  const ancho = Math.max(0, anchoDe(contenido, a.talla, a.em, a.espaciado ?? 0));
  const x0 = a.anclaje === 'middle' ? x - ancho / 2 : a.anclaje === 'end' ? x - ancho : x;
  return { x: x0, y: y - a.talla * SUBE, ancho, alto: a.talla * (SUBE + BAJA) };
}

/** La caja de una raya recta, con su grosor. */
export function cajaDeRaya(x1: number, y1: number, x2: number, y2: number, grosor = 2): Caja {
  return {
    x: Math.min(x1, x2) - (y1 === y2 ? 0 : grosor / 2),
    y: Math.min(y1, y2) - (x1 === x2 ? 0 : grosor / 2),
    ancho: Math.abs(x2 - x1) + (y1 === y2 ? 0 : grosor),
    alto: Math.abs(y2 - y1) + (x1 === x2 ? 0 : grosor),
  };
}

/**
 * Un formato = el mismo sistema visual recompuesto, nunca estirado. Las
 * coordenadas del bloque de cierre van desde abajo; las del arranque, desde
 * arriba. La historia (9:16) respeta las franjas que Instagram tapa con su
 * interfaz (~250 px arriba y abajo); el cuadrado aprieta todo y limita la
 * talla del titular para que quepa con la bajada.
 */
export const FORMATOS: Record<
  FormatoFlyer,
  {
    alto: number;
    yMarcaArriba: number;
    yEtiquetas: number;
    yAnte: number;
    yDatos: number;
    yMarca: number;
    yBoton: number;
    yNotas: number;
    tallaMax: number;
  }
> = {
  vertical: {
    alto: 1350,
    yMarcaArriba: 92,
    yEtiquetas: 150,
    yAnte: 250,
    yDatos: -450,
    yMarca: -340,
    yBoton: -150,
    yNotas: -214,
    tallaMax: 118,
  },
  cuadrado: {
    alto: 1080,
    yMarcaArriba: 84,
    yEtiquetas: 140,
    yAnte: 200,
    yDatos: -360,
    yMarca: -262,
    yBoton: -110,
    yNotas: -176,
    tallaMax: 88,
  },
  historia: {
    alto: 1920,
    yMarcaArriba: 270,
    yEtiquetas: 330,
    yAnte: 440,
    yDatos: -640,
    yMarca: -530,
    yBoton: -340,
    yNotas: -404,
    tallaMax: 118,
  },
};

export const DIMENSIONES: Record<FormatoFlyer, { ancho: number; alto: number }> = {
  vertical: { ancho: 1080, alto: 1350 },
  cuadrado: { ancho: 1080, alto: 1080 },
  historia: { ancho: 1080, alto: 1920 },
};

/** El encuadre de la foto: de qué lado está la persona. */
export function encuadre(foco: FocoFoto): string {
  return foco === 'izquierda' ? 'xMinYMid' : foco === 'derecha' ? 'xMaxYMid' : 'xMidYMid';
}

/** Un `<text>` con lo que se le pase; el texto se escapa. */
export function texto(
  x: number,
  y: number,
  contenido: string,
  a: {
    familia: string;
    talla: number;
    color: string;
    peso?: number;
    espaciado?: number;
    anclaje?: 'start' | 'middle' | 'end';
    cursiva?: boolean;
  },
): string {
  const peso = a.peso ? ` font-weight="${a.peso}"` : '';
  const espaciado = a.espaciado ? ` letter-spacing="${a.espaciado}"` : '';
  const anclaje = a.anclaje && a.anclaje !== 'start' ? ` text-anchor="${a.anclaje}"` : '';
  const cursiva = a.cursiva ? ' font-style="italic"' : '';
  return `<text x="${r(x)}" y="${r(y)}" font-family="${a.familia}" font-size="${a.talla}" fill="${a.color}"${peso}${espaciado}${anclaje}${cursiva}>${escapar(contenido)}</text>`;
}

/** Una línea recta fina. */
export function raya(x1: number, y1: number, x2: number, y2: number, color: string, grosor = 2) {
  return `<line x1="${r(x1)}" y1="${r(y1)}" x2="${r(x2)}" y2="${r(y2)}" stroke="${color}" stroke-width="${grosor}"/>`;
}

/**
 * Un botón relleno con su texto en mayúsculas y la flecha detrás. Crece con el texto, como el de la
 * plantilla editorial, y se centra en `centro`, o arranca en `x` si se pasa `izquierda`. `familia`
 * es la letra de su texto: la de la maquetación (specs/005) o, por defecto, Geist.
 */
export function botonRelleno(
  accion: string,
  y: number,
  a: {
    relleno: string;
    letra: string;
    centro?: number;
    izquierda?: number;
    anchoMin?: number;
    anchoMax?: number;
    talla?: number;
    familia?: string;
  },
): string {
  const { talla, espaciado, textoBoton, anchoTexto, caja } = medidasBoton(accion, y, a);
  const centro = caja.x + caja.ancho / 2;
  const xTexto = centro - 22;
  const xFlecha = Math.round(xTexto + anchoTexto / 2 + 20);
  return (
    `<rect x="${r(caja.x)}" y="${r(y - 42)}" width="${r(caja.ancho)}" height="84" rx="42" fill="${a.relleno}"/>` +
    texto(xTexto, y + 9, textoBoton, {
      familia: a.familia ?? SANS,
      talla,
      color: a.letra,
      peso: 600,
      espaciado,
      anclaje: 'middle',
    }) +
    `<path d="M ${xFlecha} ${y} h 28 m -10 -10 l 10 10 l -10 10" fill="none" stroke="${a.letra}" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"/>`
  );
}

/**
 * Lo que mide el botón relleno: su texto, si salió cortado con «…», y su caja, que es la del
 * rectángulo (specs/005, research R2).
 */
export function medidasBoton(
  accion: string,
  y: number,
  a: { centro?: number; izquierda?: number; anchoMin?: number; anchoMax?: number; talla?: number },
) {
  const talla = a.talla ?? 26;
  const espaciado = 1.5;
  const textoBoton = (repartir(accion, 28, 1)[0] ?? accion).toUpperCase();
  const anchoTexto = anchoDe(textoBoton, talla, EM.sansMayus, espaciado);
  const ancho = Math.min(
    a.anchoMax ?? 1000,
    Math.max(a.anchoMin ?? 460, Math.round(anchoTexto + 190)),
  );
  const x = a.izquierda ?? (a.centro ?? 540) - ancho / 2;
  const caja: Caja = { x, y: y - 42, ancho, alto: 84 };
  return { talla, espaciado, textoBoton, anchoTexto, cortado: textoBoton.endsWith('…'), caja };
}

/** Redondea a un decimal: el SVG pesa menos y se lee mejor en las pruebas. */
export const r = (n: number) => Math.round(n * 10) / 10;

/** Las tres filas que manda el servidor, por su etiqueta; nunca las escribe la IA (R4). */
export function datosDelEvento(datos: { etiqueta: string; valor: string }[] | null | undefined): {
  fecha: string | null;
  hora: string | null;
  sede: string | null;
} {
  const de = (etiqueta: string) =>
    (datos ?? []).find((d) => d.etiqueta?.toUpperCase() === etiqueta)?.valor?.trim() || null;
  return { fecha: de('FECHA'), hora: de('HORA'), sede: de('SEDE') };
}

/** «Presencial» o «Virtual» (FR-039); sin dato, nada. */
export function modalidadLegible(modalidad: string | null | undefined): string | null {
  return modalidad === 'VIRTUAL' ? 'Virtual' : modalidad === 'PRESENCIAL' ? 'Presencial' : null;
}

/** «30 cupos», «1 cupo»; sin dato, nada. Solo el número: la plantilla no añade «solo» ni «últimos». */
export function cuposLegible(cupos: number | null | undefined): string | null {
  return cupos && cupos > 0 ? `${cupos} ${cupos === 1 ? 'cupo' : 'cupos'}` : null;
}

/**
 * Reparte una línea de datos sin partir «a. m.» ni «p. m.», ni separar el número de la hora de su
 * «a. m.»: «9:00 a. / m.» no se lee.
 */
export function repartirDato(texto: string, caben: number, maxLineas: number): string[] {
  const pegado = texto.replace(
    /(\d) ([ap])\. ?(m)\./gi,
    (_, n, l, m) => `${n}\u0001${l}.\u0002${m}.`,
  );
  return repartir(pegado, caben, maxLineas).map((l) =>
    l.replace(/\u0001/g, ' ').replace(/\u0002/g, ' '),
  );
}

/**
 * Las líneas de datos, cortando entre dato y dato («Sede · Presencial · 30 cupos» / «Ana Torres») y
 * no a media palabra. Un dato que no cabe solo en una línea se reparte con `repartirDato`.
 */
export function lineasDeDatos(
  datos: (string | null | undefined)[],
  caben: number,
  maxLineas: number,
): string[] {
  const lineas: string[] = [];
  let actual = '';
  for (const d of datos.map((x) => x?.trim()).filter((x): x is string => !!x)) {
    const junto = actual ? `${actual} · ${d}` : d;
    if (junto.length <= caben) {
      actual = junto;
      continue;
    }
    if (actual) {
      lineas.push(actual);
    }
    const partes = repartirDato(d, caben, maxLineas);
    actual = partes.pop() ?? '';
    lineas.push(...partes);
  }
  if (actual) {
    lineas.push(actual);
  }
  if (lineas.length <= maxLineas) {
    return lineas;
  }
  const visibles = lineas.slice(0, maxLineas);
  visibles[maxLineas - 1] = visibles[maxLineas - 1].replace(/[,;:.\s·]+$/, '') + '…';
  return visibles;
}

/** Une lo que haya con « · ». */
export function conPuntos(partes: (string | null | undefined)[]): string {
  return partes
    .map((p) => p?.trim())
    .filter(Boolean)
    .join(' · ');
}

/** Iconos de trazo para las filas de la tarjeta, dibujados aquí: el SVG no carga nada de fuera. */
export type Icono = 'programa' | 'fecha' | 'sede' | 'cupos';

export function icono(tipo: Icono, x: number, y: number, color: string, lado = 38): string {
  const escala = r(lado / 36);
  const dibujo: Record<Icono, string> = {
    programa:
      `<path d="M4 33V22M14 33V16M24 33V10" stroke-width="5"/>` +
      `<path d="M3 15 L13 8 L19 11 L31 3 M25 3 h6 v6"/>`,
    fecha:
      `<rect x="3" y="6" width="30" height="27" rx="3"/><path d="M3 13h30M10 3v6M26 3v6"/>` +
      `<path d="M10 20h2M17 20h2M24 20h2M10 26h2M17 26h2M24 26h2" stroke-width="2.6"/>`,
    sede: `<path d="M18 33s-11-10-11-19a11 11 0 0 1 22 0c0 9-11 19-11 19z"/><circle cx="18" cy="14" r="4"/>`,
    cupos:
      `<circle cx="18" cy="11" r="5"/><path d="M8 32c0-6 4-10 10-10s10 4 10 10"/>` +
      `<circle cx="6.5" cy="15" r="3.5"/><path d="M1 30c0-4 2-7 5.5-7"/>` +
      `<circle cx="29.5" cy="15" r="3.5"/><path d="M35 30c0-4-2-7-5.5-7"/>`,
  };
  return `<g transform="translate(${r(x)} ${r(y)}) scale(${escala})" fill="none" stroke="${color}" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">${dibujo[tipo]}</g>`;
}

/**
 * El nombre del programa en dos mitades, por palabras: la primera en la tinta y la segunda en el
 * acento («Sistema de alto» / «Rendimiento Renaser»), cada una en las líneas que necesite y entre
 * las dos hasta `maxLineas`. Con una sola palabra no hay segunda mitad. La última línea lleva «…» si
 * no cupo (R14, R20).
 */
export function mitadesDelPrograma(
  programa: string | null | undefined,
  caben: number,
  maxLineas: number,
): { primera: string[]; segunda: string[] } {
  const palabras = String(programa ?? '')
    .trim()
    .toUpperCase()
    .split(/\s+/)
    .filter(Boolean);
  if (palabras.length < 2) {
    return { primera: repartir(palabras.join(' '), caben, maxLineas), segunda: [] };
  }
  const corte = Math.ceil(palabras.length / 2);
  const primera = repartir(palabras.slice(0, corte).join(' '), caben, maxLineas - 1);
  const segunda = recortado(primera)
    ? []
    : repartir(palabras.slice(corte).join(' '), caben, maxLineas - primera.length);
  return { primera, segunda };
}
