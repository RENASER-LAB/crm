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

import { Maquetador, unirCajas, type Caja } from './maquetacion';
import { PALETAS } from './paleta';
import type { ContenidoFlyer, MarcaFlyer } from './plantilla';
import {
  botonRelleno,
  cajaDeRaya,
  cajaDeTexto,
  cuposLegible,
  datosDelEvento,
  EM,
  encuadre,
  equilibrar,
  FORMATOS,
  lineasDeDatos,
  medidasBoton,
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
  m: Maquetador = new Maquetador(),
): string {
  const L = FORMATOS[formato];
  const ALTO = L.alto;
  const conFoto = Boolean(foto);
  const ancho = anchoDelTexto(conFoto);
  const datos = datosDelEvento(c.datos);
  const yBoton = ALTO + L.yBoton;
  /* El fondo de la maquetación (specs/005) cambia el fondo y el velo. */
  const FONDO = m.fondo(P.fondo);

  /* La foto a sangre con un velo claro a la izquierda, para que el texto lea, como en el ejemplo.
     Con maquetación, el marco de la foto puede cambiar; el recorte la sigue (specs/005). */
  const marco = m.marcoFoto({ x: 0, y: 0, ancho: A, alto: ALTO });
  const bloqueFoto = conFoto
    ? `${m.bloque(
        'foto',
        `<image href="${foto}" x="${marco.x}" y="${marco.y}" width="${marco.ancho}" height="${marco.alto}" preserveAspectRatio="${encuadre(foco)} slice" clip-path="url(#claro-lienzo)"/>`,
        { x: 0, y: 0, ancho: A, alto: ALTO },
      )}
  <rect width="${A}" height="${ALTO}" fill="url(#claro-velo)"/>`
    : '';

  // Unos píxeles más abajo que en el editorial: la marca es más grande y en historia tocaría la franja.
  const yMarca = L.yMarcaArriba + 8;
  const estMarca = m.estilo('marca', [P.acento, P.acento]);
  const firma = (marca.firma?.trim() || marca.nombre).toUpperCase();
  const cabecera = m.bloque(
    'marca',
    texto(M, yMarca, firma, {
      familia: estMarca.familia(SERIF),
      talla: 32,
      color: estMarca.colores[0],
      espaciado: 10,
    }) + raya(M, yMarca + 26, M + 96, yMarca + 26, estMarca.colores[1], 2),
    unirCajas([
      cajaDeTexto(M, yMarca, firma, { talla: 32, em: EM.serifMayus, espaciado: 10 }),
      cajaDeRaya(M, yMarca + 26, M + 96, yMarca + 26, 2),
    ]),
    { talla: 32 },
  );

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
  const estDatos = m.estilo('datos', [P.acento]);
  const cajasDatos: Caja[] = [];
  const partesDatos = lineasDatos
    .map((l) => {
      const t = texto(M, yDato, l, {
        familia: estDatos.familia(SANS),
        talla: 19,
        color: estDatos.colores[0],
        peso: 600,
        espaciado: 3.2,
      });
      cajasDatos.push(cajaDeTexto(M, yDato, l, { talla: 19, em: EM.sansMayus, espaciado: 3.2 }));
      yDato += 34;
      return t;
    })
    .join('');

  const programa = programaClaro(marca.programa, conFoto);
  const primerPunto = (c.puntos ?? [])[0];

  /* Los bloques del flujo por lo que pintan (specs/005): arriba va la pregunta o, si no hay, la
     bajada; bajo el programa, la bajada o, si ya salió arriba, el primer punto. */
  const arriba = c.pregunta?.trim() || c.bajada;
  const bajadaArriba = !c.pregunta?.trim();
  const debajo = bajadaArriba ? primerPunto : c.bajada;
  const idArriba = bajadaArriba ? 'bajada' : 'pregunta';
  const idDebajo = bajadaArriba ? 'puntos' : 'bajada';
  const estTitular = m.estilo('titular', [P.tinta, P.acento]);
  const estArriba = m.estilo(idArriba, [P.tinta2, P.acento]);
  const estPrograma = m.estilo('programa', [P.tinta, P.acento]);
  const estDebajo = m.estilo(idDebajo, [P.tinta2, P.acento]);

  /* El flujo de arriba: titular, pregunta, programa y lo de debajo. `aire` se suma a cada hueco. */
  const componer = (talla: number, lineasPregunta: number, conDebajo: boolean, aire = 0) => {
    const titular: string[] = [];
    const cajasTitular: Caja[] = [];
    const cabenTitular = porLinea(ancho, talla, EM.playfairMayus, -1.5);
    const lineasA = equilibrar(c.titular.toUpperCase(), cabenTitular, c.titular_acento ? 3 : 5);
    const lineasB = c.titular_acento
      ? equilibrar(c.titular_acento.toUpperCase(), cabenTitular, 5 - lineasA.length)
      : [];
    let y = yMarca + 62 + Math.round(talla * 0.74);
    for (const [lineas, color] of [
      [lineasA, estTitular.colores[0]],
      [lineasB, estTitular.colores[1]],
    ] as const) {
      for (const l of lineas) {
        titular.push(
          texto(M, y, l, {
            familia: estTitular.familia(PLAYFAIR),
            talla,
            color,
            peso: 700,
            espaciado: -1.5,
          }),
        );
        cajasTitular.push(cajaDeTexto(M, y, l, { talla, em: EM.playfairMayus, espaciado: -1.5 }));
        y += talla * 0.94;
      }
    }

    /* La pregunta, o la bajada si no hay pregunta. */
    const partesArriba: string[] = [];
    const cajasArriba: Caja[] = [];
    let lineasArriba: string[] = [];
    if (arriba && lineasPregunta > 0) {
      y += 10 + aire;
      partesArriba.push(raya(M, y, M + 96, y, estArriba.colores[1], 2));
      cajasArriba.push(cajaDeRaya(M, y, M + 96, y, 2));
      y += 10;
      lineasArriba = equilibrar(arriba, porLinea(ancho, 34, EM.sans), lineasPregunta);
      lineasArriba.forEach((l) => {
        y += 42;
        partesArriba.push(
          texto(M, y, l, {
            familia: estArriba.familia(SANS),
            talla: 34,
            color: estArriba.colores[0],
          }),
        );
        cajasArriba.push(cajaDeTexto(M, y, l, { talla: 34, em: EM.sans }));
      });
    }

    /* El programa, con su segunda mitad en terracota. */
    const lineasPrograma = [
      ...programa.primera.map((l) => [l, estPrograma.colores[0]] as const),
      ...programa.segunda.map((l) => [l, estPrograma.colores[1]] as const),
    ];
    const partesPrograma: string[] = [];
    const cajasPrograma: Caja[] = [];
    if (lineasPrograma.length) {
      y += 36 + aire;
      lineasPrograma.forEach(([l, color]) => {
        y += TALLA_PROGRAMA * 0.8;
        partesPrograma.push(
          texto(M, y, l, {
            familia: estPrograma.familia(PLAYFAIR),
            talla: TALLA_PROGRAMA,
            color,
            peso: 700,
            espaciado: -0.5,
          }),
        );
        cajasPrograma.push(
          cajaDeTexto(M, y, l, { talla: TALLA_PROGRAMA, em: EM.playfairMayus, espaciado: -0.5 }),
        );
        y += 8;
      });
    }
    const partesDebajo: string[] = [];
    const cajasDebajo: Caja[] = [];
    let lineasDebajo: string[] = [];
    if (conDebajo && debajo) {
      y += 16;
      partesDebajo.push(raya(M, y, M + 96, y, estDebajo.colores[1], 2));
      cajasDebajo.push(cajaDeRaya(M, y, M + 96, y, 2));
      y += 6;
      lineasDebajo = equilibrar(debajo, porLinea(ancho, 30, EM.sans), 2);
      lineasDebajo.forEach((l) => {
        y += 38;
        partesDebajo.push(
          texto(M, y, l, {
            familia: estDebajo.familia(SANS),
            talla: 30,
            color: estDebajo.colores[0],
          }),
        );
        cajasDebajo.push(cajaDeTexto(M, y, l, { talla: 30, em: EM.sans }));
      });
    }
    const cortado = recortado([...lineasA, ...lineasB]);
    return {
      svg: () =>
        m.bloque('titular', titular.join(''), unirCajas(cajasTitular), { cortado, talla }) +
        m.bloque(idArriba, partesArriba.join(''), unirCajas(cajasArriba), {
          cortado: recortado(lineasArriba),
          talla: 34,
        }) +
        m.bloque('programa', partesPrograma.join(''), unirCajas(cajasPrograma), {
          cortado: recortado([...programa.primera, ...programa.segunda]),
          talla: TALLA_PROGRAMA,
        }) +
        m.bloque(idDebajo, partesDebajo.join(''), unirCajas(cajasDebajo), {
          cortado: recortado(lineasDebajo),
          talla: 30,
        }),
      fin: y,
      recortado: cortado,
      conArriba: lineasPregunta > 0,
      conDebajo,
    };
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
  /* Lo que el bucle soltó porque no cabía (specs/005). */
  if (arriba && !flujo.conArriba) {
    m.quitar(idArriba);
  }
  if (debajo && !flujo.conDebajo) {
    m.quitar(idDebajo);
  }

  const estBoton = m.estilo('boton', [P.acento, P.sobreAcento]);
  const formaBoton = { izquierda: M, anchoMin: 520, anchoMax: conFoto ? 620 : A - M * 2 };
  const medidas = medidasBoton(c.accion, yBoton, formaBoton);
  /* Los bloques se anotan en el orden en que se pintan (specs/005). */
  const flujoSvg = flujo.svg();
  const bloqueDatos = m.bloque('datos', partesDatos, unirCajas(cajasDatos), {
    cortado: recortado(lineasDatos),
    talla: 19,
  });
  const boton = m.bloque(
    'boton',
    botonRelleno(c.accion, yBoton, {
      relleno: estBoton.colores[0],
      letra: estBoton.colores[1],
      familia: estBoton.familia(SANS),
      ...formaBoton,
    }),
    medidas.caja,
    { cortado: medidas.cortado, talla: medidas.talla },
  );

  return `<svg xmlns="http://www.w3.org/2000/svg" width="${A}" height="${ALTO}" viewBox="0 0 ${A} ${ALTO}">
  <defs>
    <clipPath id="claro-lienzo"><rect x="${marco.x}" y="${marco.y}" width="${marco.ancho}" height="${marco.alto}"/></clipPath>
    <linearGradient id="claro-velo" x1="0" y1="0" x2="1" y2="0">
      <stop offset="0" stop-color="${FONDO}" stop-opacity="0.96"/>
      <stop offset="0.45" stop-color="${FONDO}" stop-opacity="0.86"/>
      <stop offset="0.68" stop-color="${FONDO}" stop-opacity="0.3"/>
      <stop offset="1" stop-color="${FONDO}" stop-opacity="0"/>
    </linearGradient>
  </defs>

  <rect width="${A}" height="${ALTO}" fill="${FONDO}"/>
  ${bloqueFoto}
  ${cabecera}
  ${flujoSvg}
  ${bloqueDatos}
  ${boton}
</svg>`;
}
