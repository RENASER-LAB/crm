/**
 * El diseño dorado (specs/003, FR-038, R14, T059), como el primer ejemplo del dueño: azul noche,
 * marfil y oro. Lleva, de arriba abajo:
 *
 * - la marca arriba a la izquierda, con una raya dorada, y las etiquetas en columna a la derecha;
 * - el titular en Playfair Display negrita, con la segunda mitad en oro;
 * - una raya dorada corta y la bajada;
 * - la tarjeta de borde dorado con una fila por dato y su icono: el programa con el primer punto,
 *   la fecha y la hora, la sede y la modalidad, y los cupos. Una fila sin dato no sale; la fecha, la
 *   hora y la sede salen siempre (FR-029, FR-039);
 * - a la derecha, el nombre de quien da la sesión y su rol bajo una raya dorada;
 * - el botón relleno en oro, con su flecha, y la nota de margen al pie, entre dos rayas.
 *
 * Como la editorial, compone de mayor a menor talla y toma la primera en la que todo cabe sin
 * recortar el titular; si no, suelta primero el punto de la tarjeta y después la bajada.
 */

import { Maquetador, unirCajas, type Caja } from './maquetacion';
import { PALETAS } from './paleta';
import type { ContenidoFlyer, MarcaFlyer } from './plantilla';
import {
  anchoDe,
  botonRelleno,
  cajaDeRaya,
  cajaDeTexto,
  cuposLegible,
  datosDelEvento,
  EM,
  encuadre,
  equilibrar,
  FORMATOS,
  icono,
  modalidadLegible,
  PLAYFAIR,
  porLinea,
  raya,
  recortado,
  repartir,
  lineasDeDatos,
  medidasBoton,
  SANS,
  SERIF,
  texto,
  type FocoFoto,
  type FormatoFlyer,
  type Icono,
} from './svg-flyer';

const P = PALETAS.dorado;
const A = 1080;
const M = 72;
/** La tarjeta mide siempre lo mismo a lo ancho: a su derecha va quien da la sesión. */
const ANCHO_TARJETA = 590;
const TEXTO_TARJETA = ANCHO_TARJETA - 96 - 28;
const TALLA_PROGRAMA = 30;
/** El programa en la tarjeta: hasta dos líneas (R14). */
export const LINEAS_PROGRAMA_DORADO = 2;

/** Las líneas del programa en la tarjeta; la última lleva «…» si no cupo. */
export function programaDorado(programa: string | null | undefined): string[] {
  if (!programa?.trim()) {
    return [];
  }
  return repartir(
    programa.toUpperCase(),
    porLinea(TEXTO_TARJETA, TALLA_PROGRAMA, EM.playfairMayus, 0.5),
    LINEAS_PROGRAMA_DORADO,
  );
}

type Fila = { icono: Icono; titulo?: string[]; lineas: string[] };

export function armarDorado(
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
  const anchoTexto = conFoto ? 640 : A - M * 2;
  const datos = datosDelEvento(c.datos);
  const yBoton = ALTO + L.yBoton;
  /* El fondo de la maquetación (specs/005) cambia el fondo, el velo y el de la tarjeta. */
  const FONDO = m.fondo(P.fondo);

  /* Con maquetación, el marco de la foto puede cambiar; el recorte la sigue (specs/005). */
  const marco = m.marcoFoto({ x: 0, y: 0, ancho: A, alto: ALTO });
  const bloqueFoto = conFoto
    ? `${m.bloque(
        'foto',
        `<image href="${foto}" x="${marco.x}" y="${marco.y}" width="${marco.ancho}" height="${marco.alto}" preserveAspectRatio="${encuadre(foco)} slice" clip-path="url(#dorado-lienzo)"/>`,
        { x: 0, y: 0, ancho: A, alto: ALTO },
      )}
  <rect width="${A}" height="${ALTO}" fill="url(#dorado-velo-lateral)"/>
  <rect width="${A}" height="${ALTO}" fill="url(#dorado-velo-inferior)"/>`
    : '';

  /* Arriba: la marca a la izquierda y las etiquetas en columna a la derecha. */
  const yArriba = L.yMarcaArriba;
  const etiquetas = (c.etiquetas ?? []).slice(0, 4);
  const estMarca = m.estilo('marca', [P.tinta, P.detalle]);
  const firma = (marca.firma?.trim() || marca.nombre).toUpperCase();
  const bloqueMarca = m.bloque(
    'marca',
    texto(M, yArriba, firma, {
      familia: estMarca.familia(SANS),
      talla: 20,
      color: estMarca.colores[0],
      espaciado: 5,
      peso: 500,
    }) + raya(M, yArriba + 24, M + 64, yArriba + 24, estMarca.colores[1], 2),
    unirCajas([
      cajaDeTexto(M, yArriba, firma, { talla: 20, em: EM.sansMayus, espaciado: 5 }),
      cajaDeRaya(M, yArriba + 24, M + 64, yArriba + 24, 2),
    ]),
    { talla: 20 },
  );
  const estEtiquetas = m.estilo('etiquetas', [P.tinta, P.tinta]);
  const partesEtiquetas: string[] = [];
  const cajasEtiquetas: Caja[] = [];
  etiquetas.forEach((e, i) => {
    partesEtiquetas.push(
      texto(A - M, yArriba + i * 30, e.toUpperCase(), {
        familia: estEtiquetas.familia(SANS),
        talla: 18,
        color: estEtiquetas.colores[0],
        espaciado: 4,
        anclaje: 'end',
      }),
    );
    cajasEtiquetas.push(
      cajaDeTexto(A - M, yArriba + i * 30, e.toUpperCase(), {
        talla: 18,
        em: EM.sansMayus,
        espaciado: 4,
        anclaje: 'end',
      }),
    );
  });
  const finEtiquetas = etiquetas.length ? yArriba + (etiquetas.length - 1) * 30 + 22 : yArriba;
  if (etiquetas.length) {
    partesEtiquetas.push(
      raya(A - M - 44, finEtiquetas, A - M, finEtiquetas, estEtiquetas.colores[1], 1.5),
    );
    cajasEtiquetas.push(cajaDeRaya(A - M - 44, finEtiquetas, A - M, finEtiquetas, 1.5));
  }
  const arriba =
    bloqueMarca +
    m.bloque('etiquetas', partesEtiquetas.join(''), unirCajas(cajasEtiquetas), { talla: 18 });
  /* El titular arranca bajo la marca y, sin foto, también bajo las etiquetas, que entonces
     comparten el ancho con él. */
  const inicio = Math.max(yArriba + 72, conFoto ? 0 : finEtiquetas + 36);

  /* Abajo, de abajo arriba: la nota, el botón, la tarjeta y, a su derecha, quien da la sesión. */
  const finTarjeta = yBoton - 42 - 40;
  const programa = programaDorado(marca.programa);
  const primerPunto = (c.puntos ?? [])[0];

  const filasDe = (conPunto: boolean): Fila[] => {
    const filas: Fila[] = [];
    const punto =
      conPunto && primerPunto ? repartir(primerPunto, porLinea(TEXTO_TARJETA, 22, EM.sans), 2) : [];
    if (programa.length || punto.length) {
      filas.push({ icono: 'programa', titulo: programa, lineas: punto });
    }
    const enMayus = (d: (string | null)[]) =>
      lineasDeDatos(
        d.map((x) => x?.toUpperCase()),
        porLinea(TEXTO_TARJETA, 21, EM.sansMayus, 1.5),
        2,
      );
    if (datos.fecha || datos.hora) {
      filas.push({ icono: 'fecha', lineas: enMayus([datos.fecha, datos.hora]) });
    }
    if (datos.sede || marca.modalidad) {
      filas.push({
        icono: 'sede',
        lineas: enMayus([datos.sede, modalidadLegible(marca.modalidad)]),
      });
    }
    const cupos = cuposLegible(marca.cupos);
    if (cupos) {
      filas.push({ icono: 'cupos', lineas: enMayus([cupos]) });
    }
    return filas;
  };

  const altoFila = (f: Fila) => {
    const titulo = (f.titulo?.length ?? 0) * 36;
    const resto = f.titulo?.length
      ? f.lineas.length * 30 + (f.lineas.length ? 10 : 0)
      : Math.max(1, f.lineas.length) * 30;
    return Math.max(38, titulo + resto) + 44;
  };

  /* La tarjeta, con sus papeles (specs/005): el borde (y los iconos y las rayas), el texto de las
     filas, el acento del programa y el texto secundario del punto. */
  const estTarjeta = m.estilo('tarjeta', [P.detalle, P.tinta, 'url(#dorado-oro)', P.tinta2]);
  const tarjeta = (filas: Fila[], arriba: number) => {
    const alto = filas.reduce((s, f) => s + altoFila(f), 0) + 12;
    const partes: string[] = [
      `<rect x="${M}" y="${arriba}" width="${ANCHO_TARJETA}" height="${alto}" rx="18" fill="${FONDO}" fill-opacity="0.62" stroke="${estTarjeta.colores[0]}" stroke-width="1.6"/>`,
    ];
    let y = arriba + 6;
    filas.forEach((f, i) => {
      const alto = altoFila(f);
      const xTexto = M + 96;
      let base = y + 22;
      const bloque = alto - 44;
      partes.push(
        icono(
          f.icono,
          M + 30,
          y + 22 + Math.max(0, (Math.min(bloque, 80) - 38) / 2),
          estTarjeta.colores[0],
        ),
      );
      if (f.titulo?.length) {
        f.titulo.forEach((l) => {
          base += 30;
          partes.push(
            texto(xTexto, base, l, {
              familia: estTarjeta.familia(PLAYFAIR),
              talla: TALLA_PROGRAMA,
              color: estTarjeta.colores[2],
              peso: 700,
              espaciado: 0.5,
            }),
          );
          base += 6;
        });
        base += f.lineas.length ? 10 : 0;
        f.lineas.forEach((l) => {
          base += 26;
          partes.push(
            texto(xTexto, base, l, {
              familia: estTarjeta.familia(SANS),
              talla: 22,
              color: estTarjeta.colores[3],
            }),
          );
          base += 4;
        });
      } else {
        const dy = (bloque - f.lineas.length * 30) / 2;
        base += dy;
        f.lineas.forEach((l) => {
          base += 23;
          partes.push(
            texto(xTexto, base, l, {
              familia: estTarjeta.familia(SANS),
              talla: 21,
              color: estTarjeta.colores[1],
              peso: 500,
              espaciado: 1.5,
            }),
          );
          base += 7;
        });
      }
      y += alto;
      if (i < filas.length - 1) {
        partes.push(raya(M + 28, y, M + ANCHO_TARJETA - 28, y, estTarjeta.colores[0], 1));
      }
    });
    return {
      svg: partes.join(''),
      alto,
      caja: { x: M, y: arriba, ancho: ANCHO_TARJETA, alto } as Caja,
      cortado: recortado(filas.flatMap((f) => [...(f.titulo ?? []), ...f.lineas])),
    };
  };

  /* El bloque de arriba: titular, raya y bajada. El titular llega a cinco líneas, como en el
     ejemplo. `bajar` reparte el aire que sobre, para que no quede un hueco sobre la tarjeta. */
  const estTitular = m.estilo('titular', [P.tinta, 'url(#dorado-oro)', P.detalle]);
  const estBajada = m.estilo('bajada', [P.tinta]);
  const componerTitular = (talla: number, conBajada: boolean, bajar = 0) => {
    const caben = porLinea(anchoTexto, talla, EM.playfairMayus, -0.5);
    const lineasA = equilibrar(c.titular.toUpperCase(), caben, c.titular_acento ? 3 : 5);
    const lineasB = c.titular_acento
      ? equilibrar(c.titular_acento.toUpperCase(), caben, 5 - lineasA.length)
      : [];
    const interlinea = talla * 0.98;
    const partes: string[] = [];
    const cajas: Caja[] = [];
    let y = inicio + bajar + Math.round(talla * 0.74);
    for (const [lineas, color] of [
      [lineasA, estTitular.colores[0]],
      [lineasB, estTitular.colores[1]],
    ] as const) {
      for (const l of lineas) {
        partes.push(
          texto(M, y, l, {
            familia: estTitular.familia(PLAYFAIR),
            talla,
            color,
            peso: 700,
            espaciado: -0.5,
          }),
        );
        cajas.push(cajaDeTexto(M, y, l, { talla, em: EM.playfairMayus, espaciado: -0.5 }));
        y += interlinea;
      }
    }
    y += 4;
    partes.push(raya(M, y, M + 120, y, estTitular.colores[2], 3));
    cajas.push(cajaDeRaya(M, y, M + 120, y, 3));
    const partesBajada: string[] = [];
    let bajada: string[] = [];
    const cajasBajada: Caja[] = [];
    if (conBajada && c.bajada) {
      y += 22;
      bajada = repartir(c.bajada, porLinea(Math.min(anchoTexto, 640), 30, EM.sans), 2);
      bajada.forEach((l) => {
        y += 32;
        partesBajada.push(
          texto(M, y, l, {
            familia: estBajada.familia(SANS),
            talla: 30,
            color: estBajada.colores[0],
          }),
        );
        cajasBajada.push(cajaDeTexto(M, y, l, { talla: 30, em: EM.sans }));
        y += 9;
      });
    }
    const cortado = recortado([...lineasA, ...lineasB]);
    return {
      titular: { svg: partes.join(''), caja: unirCajas(cajas), cortado, talla },
      bajada: {
        svg: partesBajada.join(''),
        caja: unirCajas(cajasBajada),
        cortado: recortado(bajada),
        talla: 30,
      },
      fin: y,
      recortado: cortado,
    };
  };

  const tallaMax = Math.min(L.tallaMax, 104);
  const tallas = [104, 96, 88, 80, 72, 64, 56].filter((t) => t <= tallaMax);
  let elegido: {
    titular: ReturnType<typeof componerTitular>;
    tarjeta: ReturnType<typeof tarjeta>;
    conPunto: boolean;
    conBajada: boolean;
  } | null = null;
  bucle: for (const [conPunto, conBajada] of [
    [true, true],
    [false, true],
    [true, false],
    [false, false],
  ] as const) {
    const filas = filasDe(conPunto);
    const alto = filas.reduce((s, f) => s + altoFila(f), 0) + 12;
    for (const talla of tallas) {
      const titular = componerTitular(talla, conBajada);
      if (!titular.recortado && titular.fin + 40 <= finTarjeta - alto) {
        const sobra = finTarjeta - alto - 40 - titular.fin;
        elegido = {
          titular: componerTitular(talla, conBajada, Math.min(Math.round(sobra * 0.4), 90)),
          tarjeta: tarjeta(filas, finTarjeta - alto),
          conPunto,
          conBajada,
        };
        break bucle;
      }
    }
  }
  if (!elegido) {
    const filas = filasDe(false);
    const alto = filas.reduce((s, f) => s + altoFila(f), 0) + 12;
    elegido = {
      titular: componerTitular(tallas[tallas.length - 1], false),
      tarjeta: tarjeta(filas, finTarjeta - alto),
      conPunto: false,
      conBajada: false,
    };
  }
  /* Lo que el bucle soltó porque no cabía (specs/005): el punto de la tarjeta y la bajada. */
  if (primerPunto && !elegido.conPunto) {
    m.quitar('puntos');
  }
  if (c.bajada && !elegido.conBajada) {
    m.quitar('bajada');
  }

  /* Quien da la sesión, a la derecha de la tarjeta y alineado con su pie. */
  const estPonente = m.estilo('ponente', [P.tinta, P.detalle, P.tinta2]);
  const ponente: string[] = [];
  const cajasPonente: Caja[] = [];
  let ponenteCortado = false;
  if (marca.ponente?.trim()) {
    const xP = M + ANCHO_TARJETA + (A - M - (M + ANCHO_TARJETA)) / 2;
    const rol = marca.rol?.trim()
      ? repartir(marca.rol.toUpperCase(), porLinea(330, 16, EM.sansMayus, 3.5), 2)
      : [];
    let y = finTarjeta - rol.length * 28 - (rol.length ? 34 : 0);
    const nombre = repartir(marca.ponente, porLinea(360, 52, 0.42), 1)[0] ?? marca.ponente;
    ponenteCortado = recortado([nombre, ...rol]);
    ponente.push(
      texto(xP, y, nombre, {
        familia: estPonente.familia(SERIF),
        talla: 52,
        color: estPonente.colores[0],
        anclaje: 'middle',
      }),
    );
    cajasPonente.push(cajaDeTexto(xP, y, nombre, { talla: 52, em: 0.42, anclaje: 'middle' }));
    if (rol.length) {
      y += 24;
      ponente.push(raya(xP - 36, y, xP + 36, y, estPonente.colores[1], 2));
      cajasPonente.push(cajaDeRaya(xP - 36, y, xP + 36, y, 2));
      y += 12;
      rol.forEach((l) => {
        y += 26;
        ponente.push(
          texto(xP, y, l, {
            familia: estPonente.familia(SANS),
            talla: 16,
            color: estPonente.colores[2],
            espaciado: 3.5,
            anclaje: 'middle',
          }),
        );
        cajasPonente.push(
          cajaDeTexto(xP, y, l, { talla: 16, em: EM.sansMayus, espaciado: 3.5, anclaje: 'middle' }),
        );
        y += 2;
      });
    }
  }

  /* La nota de margen, centrada entre dos rayas, bajo el botón. */
  const estNota = m.estilo('nota', [P.tinta2, P.detalle]);
  const pie: string[] = [];
  let cajaNota: Caja | null = null;
  const nota = c.nota_margen?.trim();
  if (nota) {
    const y = yBoton + 84;
    const ancho = anchoDe(nota.toUpperCase(), 16, EM.sansMayus, 5);
    pie.push(
      texto(A / 2, y, nota.toUpperCase(), {
        familia: estNota.familia(SANS),
        talla: 16,
        color: estNota.colores[0],
        espaciado: 5,
        anclaje: 'middle',
      }),
      raya(M + 60, y - 6, A / 2 - ancho / 2 - 28, y - 6, estNota.colores[1], 1),
      raya(A / 2 + ancho / 2 + 28, y - 6, A - M - 60, y - 6, estNota.colores[1], 1),
    );
    cajaNota = unirCajas([
      cajaDeTexto(A / 2, y, nota.toUpperCase(), {
        talla: 16,
        em: EM.sansMayus,
        espaciado: 5,
        anclaje: 'middle',
      }),
      cajaDeRaya(M + 60, y - 6, A - M - 60, y - 6, 1),
    ]);
  }

  const estBoton = m.estilo('boton', ['url(#dorado-boton)', P.sobreAcento]);
  const formaBoton = { centro: A / 2, anchoMin: 560 };
  const medidas = medidasBoton(c.accion, yBoton, formaBoton);
  /* Los bloques se anotan en el orden en que se pintan (specs/005). */
  const boton = () =>
    m.bloque(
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
    <clipPath id="dorado-lienzo"><rect x="${marco.x}" y="${marco.y}" width="${marco.ancho}" height="${marco.alto}"/></clipPath>
    <linearGradient id="dorado-oro" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0" stop-color="${P.acento}"/>
      <stop offset="1" stop-color="${P.acento2}"/>
    </linearGradient>
    <linearGradient id="dorado-boton" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0" stop-color="${P.acento2}"/>
      <stop offset="0.45" stop-color="${P.acento}"/>
      <stop offset="1" stop-color="${P.acento2}"/>
    </linearGradient>
    <linearGradient id="dorado-velo-lateral" x1="0" y1="0" x2="1" y2="0">
      <stop offset="0" stop-color="${FONDO}" stop-opacity="0.94"/>
      <stop offset="0.55" stop-color="${FONDO}" stop-opacity="0.6"/>
      <stop offset="1" stop-color="${FONDO}" stop-opacity="0.1"/>
    </linearGradient>
    <linearGradient id="dorado-velo-inferior" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0.45" stop-color="${FONDO}" stop-opacity="0"/>
      <stop offset="0.78" stop-color="${FONDO}" stop-opacity="0.7"/>
      <stop offset="1" stop-color="${FONDO}" stop-opacity="0.96"/>
    </linearGradient>
  </defs>

  <rect width="${A}" height="${ALTO}" fill="${FONDO}"/>
  ${bloqueFoto}
  ${arriba}
  ${m.bloque('titular', elegido.titular.titular.svg, elegido.titular.titular.caja, elegido.titular.titular)}${m.bloque('bajada', elegido.titular.bajada.svg, elegido.titular.bajada.caja, elegido.titular.bajada)}
  ${m.bloque('tarjeta', elegido.tarjeta.svg, elegido.tarjeta.caja, { cortado: elegido.tarjeta.cortado, talla: 21 })}
  ${m.bloque('ponente', ponente.join(''), unirCajas(cajasPonente), { cortado: ponenteCortado, talla: 52 })}
  ${boton()}
  ${m.bloque('nota', pie.join(''), cajaNota, { talla: 16 })}
</svg>`;
}
