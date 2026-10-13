/**
 * El diseño claro (specs/003, FR-038, R14, T059), como el segundo ejemplo del dueño: crema, marrón
 * muy oscuro y terracota. Todo va a la izquierda, sobre un velo claro si hay foto:
 *
 * - la marca en versalitas terracota, con una raya corta debajo;
 * - el titular en Playfair Display negrita, marrón, con la segunda mitad en terracota;
 * - una raya terracota y la pregunta, o la bajada si no hay pregunta;
 * - el programa en serif negrita, con su segunda mitad en terracota («Sistema de alto» /
 *   «Rendimiento Renaser»); una raya, y la bajada, o el primer punto si la bajada ya salió arriba;
 * - las líneas de datos en versalitas terracota: la fecha y la hora; la sede, la modalidad, los cupos
 *   y quien da la sesión. Lo vacío no sale; la fecha, la hora y la sede siempre (FR-029, FR-039);
 * - el botón relleno en terracota, con letras crema y su flecha.
 *
 * Compone de mayor a menor talla y toma la primera en la que todo cabe sin recortar el titular; si no,
 * suelta primero lo de bajo el programa y después acorta la pregunta. El aire que sobra se reparte
 * entre los bloques, como en el ejemplo.
 */

import { PALETAS } from './paleta';
import type { ContenidoFlyer, MarcaFlyer } from './plantilla';
import {
  botonRelleno,
  cuposLegible,
  datosDelEvento,
  EM,
  encuadre,
  equilibrar,
  FORMATOS,
  lineasDeDatos,
  mitadesDelPrograma,
  modalidadLegible,
  PLAYFAIR,
  porLinea,
  raya,
  recortado,
  SANS,
  SERIF,
  texto,
  type FocoFoto,
  type FormatoFlyer,
} from './svg-flyer';

const P = PALETAS.claro;
const A = 1080;
const M = 72;
const TALLA_PROGRAMA = 46;
/** El programa: hasta tres líneas (R14). */
export const LINEAS_PROGRAMA_CLARO = 3;

const anchoDelTexto = (conFoto: boolean) => (conFoto ? 560 : A - M * 2);

/** Las dos mitades del programa en sus líneas; la última lleva «…» si no cupo. */
export function programaClaro(programa: string | null | undefined, conFoto: boolean) {
  return mitadesDelPrograma(
    programa,
    porLinea(anchoDelTexto(conFoto), TALLA_PROGRAMA, EM.playfairMayus),
    LINEAS_PROGRAMA_CLARO,
  );
}

export function armarClaro(
  c: ContenidoFlyer,
  marca: MarcaFlyer,
  foto: string | null,
  foco: FocoFoto,
  formato: FormatoFlyer,
): string {
  const L = FORMATOS[formato];
  const ALTO = L.alto;
  const conFoto = Boolean(foto);
  const ancho = anchoDelTexto(conFoto);
  const datos = datosDelEvento(c.datos);
  const yBoton = ALTO + L.yBoton;

  // Unos píxeles más abajo que en el editorial: la marca es más grande y en historia tocaría la franja.
  const yMarca = L.yMarcaArriba + 8;
  const cabecera =
    texto(M, yMarca, (marca.firma?.trim() || marca.nombre).toUpperCase(), {
      familia: SERIF,
      talla: 32,
      color: P.acento,
      espaciado: 10,
    }) + raya(M, yMarca + 26, M + 96, yMarca + 26, P.acento, 2);

  /* Abajo, de abajo arriba: el botón y, encima, las líneas de datos. */
  const caben = porLinea(ancho, 19, EM.sansMayus, 3.2);
  const lineasDatos = [
    ...lineasDeDatos([datos.fecha?.toUpperCase(), datos.hora?.toUpperCase()], caben, 2),
    ...lineasDeDatos(
      [datos.sede, modalidadLegible(marca.modalidad), cuposLegible(marca.cupos), marca.ponente].map(
        (d) => d?.toUpperCase(),
      ),
      caben,
      2,
    ),
  ];
  let yDato = yBoton - 42 - 44 - (lineasDatos.length - 1) * 34;
  const finFlujo = yDato - 19 - 44;
  const bloqueDatos = lineasDatos
    .map((l) => {
      const t = texto(M, yDato, l, {
        familia: SANS,
        talla: 19,
        color: P.acento,
        peso: 600,
        espaciado: 3.2,
      });
      yDato += 34;
      return t;
    })
    .join('');

  const programa = programaClaro(marca.programa, conFoto);
  const primerPunto = (c.puntos ?? [])[0];

  /* El flujo de arriba: titular, pregunta, programa y lo de debajo. `aire` se suma a cada hueco. */
  const componer = (talla: number, lineasPregunta: number, conDebajo: boolean, aire = 0) => {
    const partes: string[] = [];
    const cabenTitular = porLinea(ancho, talla, EM.playfairMayus, -1.5);
    const lineasA = equilibrar(c.titular.toUpperCase(), cabenTitular, c.titular_acento ? 3 : 5);
    const lineasB = c.titular_acento
      ? equilibrar(c.titular_acento.toUpperCase(), cabenTitular, 5 - lineasA.length)
      : [];
    let y = yMarca + 62 + Math.round(talla * 0.74);
    for (const [lineas, color] of [
      [lineasA, P.tinta],
      [lineasB, P.acento],
    ] as const) {
      for (const l of lineas) {
        partes.push(
          texto(M, y, l, { familia: PLAYFAIR, talla, color, peso: 700, espaciado: -1.5 }),
        );
        y += talla * 0.94;
      }
    }

    /* La pregunta, o la bajada si no hay pregunta. */
    const arriba = c.pregunta?.trim() || c.bajada;
    const bajadaArriba = !c.pregunta?.trim();
    if (arriba && lineasPregunta > 0) {
      y += 10 + aire;
      partes.push(raya(M, y, M + 96, y, P.acento, 2));
      y += 10;
      equilibrar(arriba, porLinea(ancho, 34, EM.sans), lineasPregunta).forEach((l) => {
        y += 42;
        partes.push(texto(M, y, l, { familia: SANS, talla: 34, color: P.tinta2 }));
      });
    }

    /* El programa, con su segunda mitad en terracota. */
    const lineasPrograma = [
      ...programa.primera.map((l) => [l, P.tinta] as const),
      ...programa.segunda.map((l) => [l, P.acento] as const),
    ];
    if (lineasPrograma.length) {
      y += 36 + aire;
      lineasPrograma.forEach(([l, color]) => {
        y += TALLA_PROGRAMA * 0.8;
        partes.push(
          texto(M, y, l, {
            familia: PLAYFAIR,
            talla: TALLA_PROGRAMA,
            color,
            peso: 700,
            espaciado: -0.5,
          }),
        );
        y += 8;
      });
    }
    const debajo = bajadaArriba ? primerPunto : c.bajada;
    if (conDebajo && debajo) {
      y += 16;
      partes.push(raya(M, y, M + 96, y, P.acento, 2));
      y += 6;
      equilibrar(debajo, porLinea(ancho, 30, EM.sans), 2).forEach((l) => {
        y += 38;
        partes.push(texto(M, y, l, { familia: SANS, talla: 30, color: P.tinta2 }));
      });
    }
    return { svg: partes.join(''), fin: y, recortado: recortado([...lineasA, ...lineasB]) };
  };

  const tallaMax = Math.min(L.tallaMax + 12, 128);
  const tallas = [128, 116, 104, 92, 84, 76, 68, 60].filter((t) => t <= tallaMax);
  let flujo: ReturnType<typeof componer> | null = null;
  bucle: for (const [lineasPregunta, conDebajo] of [
    [4, true],
    [4, false],
    [3, false],
    [2, false],
    [0, false],
  ] as const) {
    for (const talla of tallas) {
      const intento = componer(talla, lineasPregunta, conDebajo);
      if (!intento.recortado && intento.fin <= finFlujo) {
        const aire = Math.min(Math.floor((finFlujo - intento.fin) / 3), 48);
        flujo = componer(talla, lineasPregunta, conDebajo, aire);
        break bucle;
      }
    }
  }
  flujo ??= componer(tallas[tallas.length - 1], 0, false);

  const boton = botonRelleno(c.accion, yBoton, {
    relleno: P.acento,
    letra: P.sobreAcento,
    izquierda: M,
    anchoMin: 520,
    anchoMax: conFoto ? 620 : A - M * 2,
  });

  /* La foto a sangre con un velo claro a la izquierda, para que el texto lea, como en el ejemplo. */
  const bloqueFoto = conFoto
    ? `<image href="${foto}" x="0" y="0" width="${A}" height="${ALTO}" preserveAspectRatio="${encuadre(foco)} slice" clip-path="url(#claro-lienzo)"/>
  <rect width="${A}" height="${ALTO}" fill="url(#claro-velo)"/>`
    : '';

  return `<svg xmlns="http://www.w3.org/2000/svg" width="${A}" height="${ALTO}" viewBox="0 0 ${A} ${ALTO}">
  <defs>
    <clipPath id="claro-lienzo"><rect x="0" y="0" width="${A}" height="${ALTO}"/></clipPath>
    <linearGradient id="claro-velo" x1="0" y1="0" x2="1" y2="0">
      <stop offset="0" stop-color="${P.fondo}" stop-opacity="0.96"/>
      <stop offset="0.45" stop-color="${P.fondo}" stop-opacity="0.86"/>
      <stop offset="0.68" stop-color="${P.fondo}" stop-opacity="0.3"/>
      <stop offset="1" stop-color="${P.fondo}" stop-opacity="0"/>
    </linearGradient>
  </defs>

  <rect width="${A}" height="${ALTO}" fill="${P.fondo}"/>
  ${bloqueFoto}
  ${cabecera}
  ${flujo.svg}
  ${bloqueDatos}
  ${boton}
</svg>`;
}
