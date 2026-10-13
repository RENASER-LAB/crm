/**
 * El diseño retrato (specs/003, FR-038, R20, T059), como el tercer ejemplo del dueño: la foto en
 * color en una columna a la izquierda y, a la derecha, un panel casi negro con marfil, oro y verde
 * azulado. En el panel, de arriba abajo:
 *
 * - la marca centrada, con una raya verde azulada debajo;
 * - el titular en Playfair Display negrita, marfil, con la segunda mitad en oro;
 * - una raya verde azulada y la bajada;
 * - el programa en una tarjeta de borde verde azulado: su primera mitad en versalitas espaciadas y
 *   la segunda en oro, como «Sistema de alto» / «Rendimiento Renaser»; debajo, el primer punto;
 * - dos líneas de datos en versalitas: la fecha y la hora; la sede, la modalidad, los cupos y quien
 *   da la sesión. Lo vacío no sale; la fecha, la hora y la sede siempre (FR-029, FR-039);
 * - el botón relleno en oro, a lo ancho del panel, con su flecha.
 *
 * Sin foto, el panel ocupa todo el ancho. Compone de mayor a menor talla y toma la primera en la que
 * todo cabe sin recortar el titular; si no, acorta la bajada, la suelta y suelta el punto.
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
  modalidadLegible,
  PLAYFAIR,
  porLinea,
  raya,
  recortado,
  repartir,
  lineasDeDatos,
  medidasBoton,
  mitadesDelPrograma,
  SANS,
  SERIF,
  texto,
  type FocoFoto,
  type FormatoFlyer,
} from './svg-flyer';

const P = PALETAS.retrato;
const A = 1080;
/** La columna de la foto: un tercio del ancho, como en el ejemplo. */
const COLUMNA = 368;
const TALLA_PROGRAMA = 44;
/** El programa: hasta tres líneas, como en el claro (R20). */
export const LINEAS_PROGRAMA_RETRATO = 3;

function panel(conFoto: boolean) {
  const x0 = conFoto ? COLUMNA + 56 : 96;
  const x1 = A - (conFoto ? 56 : 96);
  return { x0, x1, ancho: x1 - x0, centro: (x0 + x1) / 2 };
}

/** Las dos mitades del programa en sus líneas; la última lleva «…» si no cupo. */
export function programaRetrato(programa: string | null | undefined, conFoto: boolean) {
  return mitadesDelPrograma(
    programa,
    porLinea(panel(conFoto).ancho - 80, TALLA_PROGRAMA, EM.playfairMayus),
    LINEAS_PROGRAMA_RETRATO,
  );
}

export function armarRetrato(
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
  const { x0, ancho, centro } = panel(conFoto);
  const datos = datosDelEvento(c.datos);
  const yBoton = ALTO + L.yBoton;
  /* El fondo de la maquetación (specs/005) cambia el fondo y el de la tarjeta. */
  const FONDO = m.fondo(P.fondo);

  /* La columna de la foto. Con maquetación, su marco puede cambiar y el recorte lo sigue; sin foto
     no se pinta, y su maquetación se queda guardada para cuando vuelva (specs/005). */
  const marco = m.marcoFoto({ x: 0, y: 0, ancho: COLUMNA, alto: ALTO });
  const bloqueFoto = conFoto
    ? m.bloque(
        'foto',
        `<image href="${foto}" x="${marco.x}" y="${marco.y}" width="${marco.ancho}" height="${marco.alto}" preserveAspectRatio="${encuadre(foco)} slice" clip-path="url(#retrato-columna)"/>`,
        { x: 0, y: 0, ancho: COLUMNA, alto: ALTO },
      )
    : '';

  // Unos píxeles más abajo que en el editorial: la marca es más grande y en historia tocaría la franja.
  const yMarca = L.yMarcaArriba + 8;
  const estMarca = m.estilo('marca', [P.tinta, P.detalle]);
  const firma = (marca.firma?.trim() || marca.nombre).toUpperCase();
  const cabecera = m.bloque(
    'marca',
    texto(centro, yMarca, firma, {
      familia: estMarca.familia(SERIF),
      talla: 30,
      color: estMarca.colores[0],
      espaciado: 12,
      anclaje: 'middle',
    }) + raya(centro - 50, yMarca + 28, centro + 50, yMarca + 28, estMarca.colores[1], 2),
    unirCajas([
      cajaDeTexto(centro, yMarca, firma, {
        talla: 30,
        em: EM.serifMayus,
        espaciado: 12,
        anclaje: 'middle',
      }),
      cajaDeRaya(centro - 50, yMarca + 28, centro + 50, yMarca + 28, 2),
    ]),
    { talla: 30 },
  );

  /* Abajo, de abajo arriba: el botón, las líneas de datos y la tarjeta del programa. */
  const caben = porLinea(ancho, 18, EM.sansMayus, 3.6);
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
  let yDato = yBoton - 42 - 46 - (lineasDatos.length - 1) * 32;
  const finTarjeta = yDato - 18 - 34;
  const estDatos = m.estilo('datos', [P.tinta2]);
  const cajasDatos: Caja[] = [];
  const partesDatos = lineasDatos
    .map((l) => {
      const t = texto(centro, yDato, l, {
        familia: estDatos.familia(SANS),
        talla: 18,
        color: estDatos.colores[0],
        peso: 500,
        espaciado: 3.6,
        anclaje: 'middle',
      });
      cajasDatos.push(
        cajaDeTexto(centro, yDato, l, {
          talla: 18,
          em: EM.sansMayus,
          espaciado: 3.6,
          anclaje: 'middle',
        }),
      );
      yDato += 32;
      return t;
    })
    .join('');

  const programa = programaRetrato(marca.programa, conFoto);
  const primerPunto = (c.puntos ?? [])[0];

  /* La tarjeta del programa, con sus papeles (specs/005): la primera mitad, la segunda (el oro), el
     borde y el texto del punto. */
  const estPrograma = m.estilo('programa', [P.tinta, 'url(#retrato-oro)', P.detalle, P.tinta2]);
  const tarjeta = (conPunto: boolean) => {
    const punto =
      conPunto && primerPunto ? repartir(primerPunto, porLinea(ancho - 80, 26, EM.sans, 1), 2) : [];
    if (!programa.primera.length && !punto.length) {
      return { svg: () => '', alto: 0, cortado: false };
    }
    /* La primera mitad en versalitas espaciadas y la segunda en oro; sin segunda mitad, en oro. */
    const enVersalitas = programa.segunda.length ? programa.primera : [];
    const enOro = programa.segunda.length ? programa.segunda : programa.primera;
    const alto =
      40 +
      enVersalitas.length * 44 +
      enOro.length * 50 +
      (punto.length ? 22 + punto.length * 36 : 0) +
      30;
    /* Cada línea con su altura dentro de la tarjeta; se pinta en absoluto cuando se sabe dónde va. */
    const piezas: ((arriba: number) => string)[] = [];
    let y = 40;
    enVersalitas.forEach((l) => {
      y += 30;
      const dy = y;
      piezas.push((arriba) =>
        texto(centro, arriba + dy, l, {
          familia: estPrograma.familia(SERIF),
          talla: 32,
          color: estPrograma.colores[0],
          espaciado: 7,
          anclaje: 'middle',
        }),
      );
      y += 14;
    });
    enOro.forEach((l) => {
      y += 38;
      const dy = y;
      piezas.push((arriba) =>
        texto(centro, arriba + dy, l, {
          familia: estPrograma.familia(PLAYFAIR),
          talla: TALLA_PROGRAMA,
          color: estPrograma.colores[1],
          peso: 700,
          anclaje: 'middle',
        }),
      );
      y += 12;
    });
    if (punto.length) {
      y += 22;
      punto.forEach((l) => {
        y += 28;
        const dy = y;
        piezas.push((arriba) =>
          texto(centro, arriba + dy, l, {
            familia: estPrograma.familia(SANS),
            talla: 26,
            color: estPrograma.colores[3],
            espaciado: 1,
            anclaje: 'middle',
          }),
        );
        y += 8;
      });
    }
    return {
      alto,
      cortado: recortado([...programa.primera, ...programa.segunda, ...punto]),
      svg: (arriba: number) =>
        `<rect x="${x0}" y="${arriba}" width="${ancho}" height="${alto}" rx="16" fill="${FONDO}" fill-opacity="0.7" stroke="${estPrograma.colores[2]}" stroke-width="1.6"/>` +
        piezas.map((p) => p(arriba)).join(''),
    };
  };

  /* El flujo de arriba: titular, raya y bajada. */
  /* `bajar` reparte el aire que sobre, para que no quede un hueco sobre la tarjeta. */
  const estTitular = m.estilo('titular', [P.tinta, 'url(#retrato-oro)', P.detalle]);
  const estBajada = m.estilo('bajada', [P.tinta]);
  const componer = (talla: number, lineasBajada: number, bajar = 0) => {
    const partes: string[] = [];
    const cajas: Caja[] = [];
    const caben = porLinea(ancho, talla, EM.playfairMayus, -1);
    const lineasA = equilibrar(c.titular.toUpperCase(), caben, c.titular_acento ? 3 : 5);
    const lineasB = c.titular_acento
      ? equilibrar(c.titular_acento.toUpperCase(), caben, 5 - lineasA.length)
      : [];
    let y = yMarca + 72 + bajar + Math.round(talla * 0.74);
    for (const [lineas, color] of [
      [lineasA, estTitular.colores[0]],
      [lineasB, estTitular.colores[1]],
    ] as const) {
      for (const l of lineas) {
        partes.push(
          texto(x0, y, l, {
            familia: estTitular.familia(PLAYFAIR),
            talla,
            color,
            peso: 700,
            espaciado: -1,
          }),
        );
        cajas.push(cajaDeTexto(x0, y, l, { talla, em: EM.playfairMayus, espaciado: -1 }));
        y += talla * 0.95;
      }
    }
    y += 6;
    partes.push(raya(x0, y, x0 + 150, y, estTitular.colores[2], 2));
    cajas.push(cajaDeRaya(x0, y, x0 + 150, y, 2));
    const partesBajada: string[] = [];
    const cajasBajada: Caja[] = [];
    let bajada: string[] = [];
    if (lineasBajada > 0 && c.bajada) {
      y += 8;
      bajada = repartir(c.bajada, porLinea(ancho, 36, EM.sans), lineasBajada);
      bajada.forEach((l) => {
        y += 46;
        partesBajada.push(
          texto(x0, y, l, {
            familia: estBajada.familia(SANS),
            talla: 36,
            color: estBajada.colores[0],
            espaciado: 0.5,
          }),
        );
        cajasBajada.push(cajaDeTexto(x0, y, l, { talla: 36, em: EM.sans, espaciado: 0.5 }));
      });
    }
    const cortado = recortado([...lineasA, ...lineasB]);
    return {
      svg: () =>
        m.bloque('titular', partes.join(''), unirCajas(cajas), { cortado, talla }) +
        m.bloque('bajada', partesBajada.join(''), unirCajas(cajasBajada), {
          cortado: recortado(bajada),
          talla: 36,
        }),
      fin: y,
      recortado: cortado,
      conBajada: lineasBajada > 0,
    };
  };

  const tallaMax = Math.min(L.tallaMax, conFoto ? 112 : 124);
  const tallas = [124, 112, 100, 92, 84, 76, 68, 60, 54].filter((t) => t <= tallaMax);
  let elegido: {
    flujo: ReturnType<typeof componer>;
    tarjeta: ReturnType<typeof tarjeta>;
    arriba: number;
    conPunto: boolean;
  } | null = null;
  bucle: for (const [lineasBajada, conPunto] of [
    [3, true],
    [2, true],
    [3, false],
    [2, false],
    [0, false],
  ] as const) {
    const t = tarjeta(conPunto);
    for (const talla of tallas) {
      const flujo = componer(talla, lineasBajada);
      if (!flujo.recortado && flujo.fin + 44 <= finTarjeta - t.alto) {
        const sobra = finTarjeta - t.alto - 44 - flujo.fin;
        elegido = {
          flujo: componer(talla, lineasBajada, Math.min(Math.round(sobra * 0.4), 90)),
          tarjeta: t,
          arriba: finTarjeta - t.alto,
          conPunto,
        };
        break bucle;
      }
    }
  }
  if (!elegido) {
    const t = tarjeta(false);
    elegido = {
      flujo: componer(tallas[tallas.length - 1], 0),
      tarjeta: t,
      arriba: finTarjeta - t.alto,
      conPunto: false,
    };
  }
  /* Lo que el bucle soltó porque no cabía (specs/005): la bajada y el punto de la tarjeta. */
  if (c.bajada && !elegido.flujo.conBajada) {
    m.quitar('bajada');
  }
  if (primerPunto && !elegido.conPunto) {
    m.quitar('puntos');
  }
  const estBoton = m.estilo('boton', ['url(#retrato-boton)', P.sobreAcento]);
  const formaBoton = { izquierda: x0, anchoMin: ancho, anchoMax: ancho };
  const medidas = medidasBoton(c.accion, yBoton, formaBoton);
  /* Los bloques se anotan en el orden en que se pintan (specs/005). */
  const flujoSvg = elegido.flujo.svg();
  const bloqueTarjeta = m.bloque(
    'programa',
    elegido.tarjeta.svg(elegido.arriba),
    { x: x0, y: elegido.arriba, ancho, alto: elegido.tarjeta.alto },
    { cortado: elegido.tarjeta.cortado, talla: TALLA_PROGRAMA },
  );

  const bloqueDatos = m.bloque('datos', partesDatos, unirCajas(cajasDatos), {
    cortado: recortado(lineasDatos),
    talla: 18,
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
    <clipPath id="retrato-columna"><rect x="${marco.x}" y="${marco.y}" width="${marco.ancho}" height="${marco.alto}"/></clipPath>
    <linearGradient id="retrato-oro" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0" stop-color="${P.acento}"/>
      <stop offset="1" stop-color="${P.acento2}"/>
    </linearGradient>
    <linearGradient id="retrato-boton" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0" stop-color="${P.acento2}"/>
      <stop offset="0.5" stop-color="${P.acento}"/>
      <stop offset="1" stop-color="${P.acento2}"/>
    </linearGradient>
    <radialGradient id="retrato-brillo" cx="0.9" cy="0.4" r="0.7">
      <stop offset="0" stop-color="${P.detalle}" stop-opacity="0.16"/>
      <stop offset="1" stop-color="${P.detalle}" stop-opacity="0"/>
    </radialGradient>
  </defs>

  <rect width="${A}" height="${ALTO}" fill="${FONDO}"/>
  <rect width="${A}" height="${ALTO}" fill="url(#retrato-brillo)"/>
  ${bloqueFoto}
  ${cabecera}
  ${flujoSvg}
  ${bloqueTarjeta}
  ${bloqueDatos}
  ${boton}
</svg>`;
}
