/**
 * Maqueta del flyer en SVG (specs/003, T015). Copiada de `RenaserUHGO/src/lib/flyer/plantilla.ts`,
 * sin cambios desde el commit `892abe3`, SIN CAMBIAR LA LÓGICA. Solo cambian dos cosas: los colores
 * pasan al parámetro `paleta` (por defecto, los de RENASER) y las familias son las que carga la
 * consola, Instrument Serif y Geist Variable. Lo de abajo es el comentario original de UHGO.
 *
 * Desde T059, `armarFlyer` elige el diseño (FR-038): el editorial es `armarEditorial`, esta maqueta,
 * y los otros tres viven en `diseno-dorado.ts`, `diseno-claro.ts` y `diseno-retrato.ts`. Las piezas
 * que comparten (repartir el texto, escapar, la tabla de formatos) pasaron a `svg-flyer.ts`.
 *
 * Maqueta del flyer en SVG. El modelo escribe el CONTENIDO; esto lo compone.
 *
 * Por qué SVG y no un modelo de imágenes. Dos razones, y la segunda pesa más:
 *
 * 1. Un flyer de evento es casi todo texto —qué es, cuándo, dónde, qué hacer—
 *    y los modelos de imagen escriben letras deformes.
 * 2. Un modelo de imagen no devuelve la cara de la dueña: devuelve a otra
 *    persona con su peinado. Para una marca personal eso es mentir en la
 *    primera impresión. Aquí la foto es SUYA, tomada por ella, incrustada tal
 *    cual; lo que Uhgo aporta es la DIRECCIÓN de esa foto, no la cara.
 *
 * La composición (2026-09-18) sustituye a la anterior, que era un cartel de
 * texto sobre papel claro. Esta es la que se usa en las piezas que funcionan:
 * foto a sangre, velo oscuro para que el texto lea, titular gigante en serif
 * partido en dos colores, y los datos en rieles pequeños en los márgenes. La
 * jerarquía manda sobre el adorno: se lee el titular a un metro de distancia.
 *
 * Los colores van literales porque un SVG descargado y abierto fuera del
 * navegador no alcanza las variables CSS de la app. Son los mismos tokens de
 * `globals.css`, en su versión oscura.
 *
 * 1080x1350 es el formato de Instagram que más pantalla ocupa en el feed.
 */

import { armarClaro, programaClaro } from './diseno-claro';
import { armarDorado, programaDorado } from './diseno-dorado';
import { armarRetrato, programaRetrato } from './diseno-retrato';
import {
  Maquetador,
  unirCajas,
  type Caja,
  type FlyerConBloques,
  type MaquetacionFormato,
} from './maquetacion';
import { PALETA_RENASER, type Paleta } from './paleta';
import {
  cajaDeRaya,
  cajaDeTexto,
  EM,
  encuadre,
  equilibrar,
  escapar,
  FORMATOS,
  recortado,
  repartir,
  SANS,
  SERIF,
  type FocoFoto,
  type FormatoFlyer,
} from './svg-flyer';

export { DIMENSIONES, type FocoFoto, type FormatoFlyer } from './svg-flyer';

/** Los diseños de FR-038: el editorial de siempre y los de los tres ejemplos del dueño (R14, R20). */
export type DisenoFlyer = 'editorial' | 'dorado' | 'claro' | 'retrato';

export type ContenidoFlyer = {
  antetitulo: string;
  /** Primera parte del titular, en color tinta. */
  titular: string;
  /** Segunda parte del titular, en color acento. El corte es del modelo. */
  titular_acento?: string;
  bajada: string;
  /** Pregunta en itálica bajo la bajada. Opcional. */
  pregunta?: string | null;
  /** Palabras sueltas del riel derecho: MENTE, EMOCIÓN, RESULTADOS… */
  etiquetas?: string[] | null;
  datos: { etiqueta: string; valor: string }[];
  puntos: string[];
  accion: string;
  /** Condición o dato práctico al pie. Opcional. */
  pie?: string | null;
  /** Micro-texto del margen inferior izquierdo. Opcional. */
  nota_margen?: string | null;
};

export type MarcaFlyer = {
  nombre: string;
  firma?: string | null;
  /** Bajo el nombre de marca: ciudad, sede o modalidad. */
  lugar?: string | null;
  /** Nombre de quien da la sesión, si lo hay. */
  ponente?: string | null;
  /** El nombre del programa, que es el del evento en el CRM (R14). Lo pintan dorado, claro y retrato. */
  programa?: string | null;
  /** Los datos de FR-039: los escribe el equipo, la IA nunca. Vacíos, no salen. */
  rol?: string | null;
  cupos?: number | null;
  modalidad?: 'PRESENCIAL' | 'VIRTUAL' | null;
};

/** Texto en versalitas espaciadas, el recurso de los rieles. */
function riel(
  p: Paleta,
  x: number,
  y: number,
  texto: string,
  opciones: {
    color?: string;
    tamano?: number;
    anclaje?: string;
    sombra?: boolean;
    familia?: string;
  } = {},
) {
  const {
    color = p.tinta2,
    tamano = 17,
    anclaje = 'start',
    sombra = false,
    familia = SANS,
  } = opciones;
  /* Sobre una zona clara de la foto, un texto pequeño y gris desaparece. El
     halo oscuro (trazo debajo del relleno) lo mantiene legible sin oscurecer
     más la foto. Sólo donde el velo no llega: el riel derecho. */
  const halo = sombra
    ? ` stroke="${p.fondo}" stroke-width="3" stroke-opacity="0.8" paint-order="stroke" stroke-linejoin="round"`
    : '';
  return `<text x="${x}" y="${y}" font-family="${familia}" font-size="${tamano}" fill="${color}" letter-spacing="3.2" text-anchor="${anclaje}"${halo}>${escapar(
    texto.toUpperCase(),
  )}</text>`;
}

/** La caja estimada de un riel (specs/005, research R2): Geist en mayúsculas con su espaciado. */
function cajaRiel(x: number, y: number, texto: string, tamano = 17, anclaje = 'start'): Caja {
  return cajaDeTexto(x, y, texto.toUpperCase(), {
    talla: tamano,
    em: EM.sansMayus,
    espaciado: 3.2,
    anclaje: anclaje as 'start' | 'middle' | 'end',
  });
}

/**
 * El flyer en el diseño de su versión (FR-038). Cambiar de diseño o de formato no llama a nadie:
 * compone en el navegador (SC-007).
 *
 * @param foto  Fondo a sangre (URL o data URI). Sin ella, el flyer se maqueta igual.
 * @param foco  De qué lado de la foto está la persona: el recorte conserva ese lado.
 */
export function armarFlyer(
  c: ContenidoFlyer,
  marca: MarcaFlyer,
  foto?: string | null,
  foco: FocoFoto = 'centro',
  formato: FormatoFlyer = 'vertical',
  diseno: DisenoFlyer = 'editorial',
): string {
  return armarFlyerConBloques(c, marca, foto, foco, formato, diseno, null).svg;
}

/**
 * El flyer con la maquetación de su formato (specs/005, T021, research R2), y sus bloques: la caja de
 * partida y la final de cada uno, si su texto se cortó, y los bloques opcionales que el diseño quitó.
 *
 * - **Sin maquetación** (`maq` nulo), el SVG es exactamente el de `armarFlyer`, byte a byte (T002).
 * - **Con maquetación, aunque esté vacía**, cada bloque va en su `<g data-bloque="…">`, movido y
 *   escalado si se cambió, con sus colores y su letra; la foto cambia su marco.
 *
 * El lienzo y el PNG usan este mismo texto (FR-122, SC-103).
 */
export function armarFlyerConBloques(
  c: ContenidoFlyer,
  marca: MarcaFlyer,
  foto?: string | null,
  foco: FocoFoto = 'centro',
  formato: FormatoFlyer = 'vertical',
  diseno: DisenoFlyer = 'editorial',
  maq: MaquetacionFormato | null = null,
): FlyerConBloques {
  const m = new Maquetador(maq);
  let svg: string;
  switch (diseno) {
    case 'dorado':
      svg = armarDorado(c, marca, foto ?? null, foco, formato, m);
      break;
    case 'claro':
      svg = armarClaro(c, marca, foto ?? null, foco, formato, m);
      break;
    case 'retrato':
      svg = armarRetrato(c, marca, foto ?? null, foco, formato, m);
      break;
    default:
      svg = armarEditorial(c, marca, foto, foco, formato, PALETA_RENASER, m);
  }
  return { svg: conIdsPropios(svg), bloques: m.bloques, quitados: m.quitados };
}

/**
 * Si el nombre del programa no cabe en el diseño y sale cortado con «…» (R14): la pantalla lo avisa,
 * pero deja descargar. El editorial no lo pinta.
 */
export function programaRecortado(
  programa: string | null | undefined,
  diseno: DisenoFlyer,
  conFoto: boolean,
): boolean {
  switch (diseno) {
    case 'dorado':
      return recortado(programaDorado(programa));
    case 'claro': {
      const { primera, segunda } = programaClaro(programa, conFoto);
      return recortado([...primera, ...segunda]);
    }
    case 'retrato': {
      const { primera, segunda } = programaRetrato(programa, conFoto);
      return recortado([...primera, ...segunda]);
    }
    default:
      return false;
  }
}

let piezas = 0;

/**
 * Cada SVG con sus propios `id`: con varias piezas en la misma página, como las miniaturas (T060),
 * un `url(#velo)` repetido apunta al de la primera, y si esa está oculta el navegador no pinta el
 * degradado en ninguna.
 */
function conIdsPropios(svg: string): string {
  const sufijo = `-${(++piezas).toString(36)}`;
  const ids = [...svg.matchAll(/ id="([^"]+)"/g)].map((m) => m[1]);
  return ids.reduce(
    (s, id) =>
      s
        .split(` id="${id}"`)
        .join(` id="${id}${sufijo}"`)
        .split(`url(#${id})`)
        .join(`url(#${id}${sufijo})`),
    svg,
  );
}

/**
 * El editorial: la maqueta de UHGO.
 *
 * @param foto  Fondo a sangre (URL o data URI). Sin ella, el flyer se maqueta igual.
 * @param foco  De qué lado de la foto está la persona: el recorte 1080x1350
 *              conserva ese lado. El texto vive a la izquierda sobre el velo,
 *              así que "derecha" es lo que pide una foto real bien compuesta.
 */
export function armarEditorial(
  c: ContenidoFlyer,
  marca: MarcaFlyer,
  foto?: string | null,
  foco: FocoFoto = 'centro',
  formato: FormatoFlyer = 'vertical',
  paleta: Paleta = PALETA_RENASER,
  m: Maquetador = new Maquetador(),
): string {
  /* El fondo de la maquetación (specs/005) cambia el fondo y el velo, que son el mismo color. */
  const FONDO = m.fondo(paleta.fondo);
  const p = FONDO === paleta.fondo ? paleta : { ...paleta, fondo: FONDO };
  const TINTA = paleta.tinta;
  const TINTA2 = paleta.tinta2;
  const ACENTO = paleta.acento;
  const A = 1080;
  const L = FORMATOS[formato];
  const ALTO = L.alto;
  const M = 76; // margen
  const conFoto = Boolean(foto);

  /* La foto va a sangre con un velo: sin él, el texto es ilegible en cuanto la
     foto tiene una zona clara, y eso depende de la foto que suba cada quien. */
  /* Con maquetación, el marco de la foto puede cambiar; el recorte la sigue (specs/005). */
  const marco = m.marcoFoto({ x: 0, y: 0, ancho: A, alto: ALTO });
  const bloqueFoto = conFoto
    ? `${m.bloque(
        'foto',
        `<image href="${foto}" x="${marco.x}" y="${marco.y}" width="${marco.ancho}" height="${marco.alto}" preserveAspectRatio="${encuadre(foco)} slice" clip-path="url(#lienzo)"/>`,
        { x: 0, y: 0, ancho: A, alto: ALTO },
      )}
  <rect width="${A}" height="${ALTO}" fill="url(#veloLateral)"/>
  <rect width="${A}" height="${ALTO}" fill="url(#veloInferior)"/>`
    : '';

  /* Los colores y la letra de cada bloque (specs/005): los cambiados o los del diseño. */
  const estTitular = m.estilo('titular', [TINTA, ACENTO]);
  const estBajada = m.estilo('bajada', [TINTA]);
  const estPregunta = m.estilo('pregunta', [TINTA2, TINTA2]);

  /* Presupuesto vertical. El bloque izquierdo (titular, bajada, pregunta)
     fluye desde arriba y el bloque de datos está clavado abajo: si el titular
     sale en cuatro líneas grandes, la pregunta cae encima de la fecha. Se
     compone de mayor a menor talla y se toma la primera que cabe; si ni la
     menor cabe, se suelta la pregunta antes que romper la pieza. Un flyer con
     menos texto es un flyer; uno con texto encimado es basura, y eso lo ve la
     gente antes que nadie. */
  const yDatos = ALTO + L.yDatos;
  const techo = yDatos - 56;
  const anchoTexto = conFoto ? A - M * 2 - 180 : A - M * 2;
  const largo = `${c.titular} ${c.titular_acento ?? ''}`.trim().length;
  const tallaIdeal = Math.min(
    L.tallaMax,
    largo > 110 ? 76 : largo > 80 ? 88 : largo > 50 ? 104 : 118,
  );
  const tallas = [118, 104, 88, 76, 68, 60].filter((t) => t <= tallaIdeal);

  const componerIzquierda = (cuerpo: number, conPregunta: boolean) => {
    /* 0,42 em por carácter: Instrument Serif en mayúsculas mide ~0,37 em
       (medido sobre el PNG); el margen evita que una línea toque el borde. */
    const porLinea = Math.max(8, Math.floor(anchoTexto / (cuerpo * 0.42)));
    const interlinea = cuerpo * 0.92;
    /* Cuatro líneas en total. Sin segunda mitad (flyers anteriores a esta
       composición), la primera se queda con las cuatro. */
    const lineasA = equilibrar(c.titular, porLinea, c.titular_acento ? 3 : 4);
    const lineasB = c.titular_acento
      ? equilibrar(c.titular_acento, porLinea, 4 - lineasA.length)
      : [];
    const titularRecortado = [...lineasA, ...lineasB].some((l) => l.endsWith('…'));

    /* Arranca bajo el antetítulo (baseline 250) dejando aire proporcional a la
       talla: a 118 px las mayúsculas suben 85 px y a 68 sólo 50. */
    let y = L.yAnte + 20 + Math.round(cuerpo * 0.75);
    const titular: string[] = [];
    const cajasTitular: Caja[] = [];
    for (const [lineas, color] of [
      [lineasA, estTitular.colores[0]],
      [lineasB, estTitular.colores[1]],
    ] as const) {
      for (const l of lineas) {
        titular.push(
          `<text x="${M}" y="${y}" font-family="${estTitular.familia(SERIF)}" font-size="${cuerpo}" fill="${color}" letter-spacing="-1">${escapar(
            l.toUpperCase(),
          )}</text>`,
        );
        cajasTitular.push(
          cajaDeTexto(M, y, l.toUpperCase(), { talla: cuerpo, em: 0.42, espaciado: -1 }),
        );
        y += interlinea;
      }
    }

    y += 26;
    const bajada = repartir(c.bajada, conFoto ? 58 : 70, 2);
    const partesBajada = bajada.map(
      (l, i) =>
        `<text x="${M}" y="${y + i * 40}" font-family="${estBajada.familia(SANS)}" font-size="29" fill="${estBajada.colores[0]}">${escapar(l)}</text>`,
    );
    const cajaBajada = unirCajas(
      bajada.map((l, i) => cajaDeTexto(M, y + i * 40, l, { talla: 29, em: EM.sans })),
    );
    y += bajada.length * 40;

    /* La pregunta en itálica es lo que convierte un cartel en una
       interpelación: va después de la afirmación, no antes, con una regla. */
    const partesPregunta: string[] = [];
    let preg: string[] = [];
    let cajaPregunta: Caja | null = null;
    if (conPregunta && c.pregunta) {
      y += 24;
      preg = repartir(c.pregunta, conFoto ? 58 : 70, 2);
      partesPregunta.push(
        `<line x1="${M}" y1="${y}" x2="${M + 64}" y2="${y}" stroke="${estPregunta.colores[1]}" stroke-width="1"/>`,
      );
      const yRaya = y;
      preg.forEach((l, i) =>
        partesPregunta.push(
          `<text x="${M}" y="${y + 38 + i * 36}" font-family="${estPregunta.familia(SERIF)}" font-size="27" font-style="italic" fill="${estPregunta.colores[0]}" letter-spacing="0.6">${escapar(
            l,
          )}</text>`,
        ),
      );
      cajaPregunta = unirCajas([
        cajaDeRaya(M, yRaya, M + 64, yRaya, 1),
        ...preg.map((l, i) =>
          cajaDeTexto(M, yRaya + 38 + i * 36, l, { talla: 27, em: EM.serifMayus, espaciado: 0.6 }),
        ),
      ]);
      y += 38 + preg.length * 36;
    }
    return {
      titular: {
        svg: titular.join(''),
        caja: unirCajas(cajasTitular),
        cortado: titularRecortado,
        talla: cuerpo,
      },
      bajada: { svg: partesBajada.join(''), caja: cajaBajada, cortado: recortado(bajada) },
      pregunta: { svg: partesPregunta.join(''), caja: cajaPregunta, cortado: recortado(preg) },
      conPregunta,
      fin: y,
      recortado: titularRecortado,
    };
  };

  /* Una talla en la que el titular se recorta no vale mientras exista una
     menor que lo muestre entero: un titular con "…" es un flyer roto. Si
     ninguna lo muestra entero, se toma la menor con recorte. */
  let izquierda = componerIzquierda(tallas[tallas.length - 1], false);
  bucle: for (const conPregunta of [true, false]) {
    for (const talla of tallas) {
      const intento = componerIzquierda(talla, conPregunta);
      if (intento.fin <= techo && !intento.recortado) {
        izquierda = intento;
        break bucle;
      }
    }
  }
  /* Arriba a la izquierda, la marca y el lugar en riel, y el antetítulo debajo: en la maquetación son
     un solo bloque, la cabecera (specs/005). */
  const estAnte = m.estilo('antetitulo', [TINTA2, TINTA]);
  const marcaArriba = riel(p, M, L.yMarcaArriba, marca.nombre, {
    color: estAnte.colores[1],
    tamano: 22,
    familia: estAnte.familia(SANS),
  });
  const lugarArriba = marca.lugar
    ? riel(p, M, L.yMarcaArriba + 30, marca.lugar, {
        tamano: 18,
        color: estAnte.colores[0],
        familia: estAnte.familia(SANS),
      })
    : '';
  const antetitulo = riel(p, M, L.yAnte, c.antetitulo, {
    tamano: 19,
    color: estAnte.colores[0],
    familia: estAnte.familia(SANS),
  });
  const cajaAnte = unirCajas([
    cajaRiel(M, L.yMarcaArriba, marca.nombre, 22),
    marca.lugar ? cajaRiel(M, L.yMarcaArriba + 30, marca.lugar, 18) : null,
    cajaRiel(M, L.yAnte, c.antetitulo, 19),
  ]);

  /* Riel derecho: palabras sueltas, apiladas. Dan aire y dicen de qué va sin
     gastar una línea del titular. */
  /* Tallas mínimas pensadas para un teléfono: 1080 px se ven a ~390 px, así
     que 18 px aquí son ~6,5 px allí, el límite de lo que se lee sin zoom. */
  const etiquetas = (c.etiquetas ?? []).slice(0, 4);
  const estEtiquetas = m.estilo('etiquetas', [TINTA]);
  const bloqueEtiquetas = etiquetas
    .map((e, i) =>
      riel(p, A - M, L.yEtiquetas + i * 32, e, {
        anclaje: 'end',
        tamano: 19,
        color: estEtiquetas.colores[0],
        sombra: conFoto,
        familia: estEtiquetas.familia(SANS),
      }),
    )
    .join('');
  const cajaEtiquetas = unirCajas(
    etiquetas.map((e, i) => cajaRiel(A - M, L.yEtiquetas + i * 32, e, 19, 'end')),
  );

  /* Con maquetación, la cabecera va junta en su bloque; sin ella, en el orden de la 003. */
  const grupoAnte = m.bloque('antetitulo', marcaArriba + lugarArriba + antetitulo, cajaAnte, {
    talla: 19,
  });
  const grupoEtiquetas = m.bloque('etiquetas', bloqueEtiquetas, cajaEtiquetas, { talla: 19 });
  const arriba = m.activa
    ? `${grupoAnte}
  ${grupoEtiquetas}`
    : `${marcaArriba}
  ${lugarArriba}
  ${bloqueEtiquetas}

  ${antetitulo}`;

  if (c.pregunta && !izquierda.conPregunta) {
    m.quitar('pregunta');
  }
  const bloqueIzquierdo =
    m.bloque('titular', izquierda.titular.svg, izquierda.titular.caja, izquierda.titular) +
    m.bloque('bajada', izquierda.bajada.svg, izquierda.bajada.caja, {
      cortado: izquierda.bajada.cortado,
      talla: 29,
    }) +
    m.bloque('pregunta', izquierda.pregunta.svg, izquierda.pregunta.caja, {
      cortado: izquierda.pregunta.cortado,
      talla: 27,
    });

  /* Datos duros: van pegados al bloque de cierre, que es lo último que se lee
     antes de decidir y lo primero que se busca al volver. */
  const datos = (c.datos ?? []).slice(0, 3);
  const estDatos = m.estilo('datos', [TINTA, TINTA2]);
  /* Cada columna mide lo que ocupa su texto más largo (Geist 27 px semibold
     ≈ 0,56 em por carácter) más un hueco fijo: repartir el ancho en partes
     iguales monta "20:00" sobre "En línea" en cuanto la fecha es larga. */
  /* Si la fila entera no cabe entre márgenes (un lugar largo más una fecha
     con hora), baja la talla del valor hasta que quepa, con un mínimo legible. */
  const anchoFila = (talla: number) =>
    datos.reduce(
      (acc, d) => acc + Math.max(d.valor.length * talla * 0.56, d.etiqueta.length * 18 * 0.85) + 56,
      0,
    ) - 56;
  let tallaValor = 30;
  while (tallaValor > 22 && anchoFila(tallaValor) > A - M * 2) tallaValor -= 2;
  let xDato = M;
  const cajasDatos: Caja[] = [];
  const bloqueDatos = datos
    .map((d) => {
      const x = xDato;
      xDato += Math.max(d.valor.length * tallaValor * 0.56, d.etiqueta.length * 18 * 0.85) + 56;
      cajasDatos.push(
        cajaRiel(x, yDatos, d.etiqueta, 18),
        cajaDeTexto(x, yDatos + 36, d.valor, { talla: tallaValor, em: 0.56 }),
      );
      return (
        riel(p, x, yDatos, d.etiqueta, {
          tamano: 18,
          color: estDatos.colores[1],
          familia: estDatos.familia(SANS),
        }) +
        `<text x="${x}" y="${yDatos + 36}" font-family="${estDatos.familia(SANS)}" font-size="${tallaValor}" font-weight="600" fill="${estDatos.colores[0]}">${escapar(
          d.valor,
        )}</text>`
      );
    })
    .join('');

  const grupoDatos = m.bloque('datos', bloqueDatos, unirCajas(cajasDatos), { talla: tallaValor });

  /* Cierre centrado: marca, lugar, ponente y una línea de apoyo. Va con
     posiciones fijas medidas contra el botón (borde superior en ALTO - 192):
     con todo puesto termina en ALTO - 228, así que nunca se le monta encima.
     El antetítulo no se repite aquí: ya está arriba, sobre el titular. */
  /* En la maquetación son tres bloques: la marca (con el lugar), quien da la sesión y la línea de
     apoyo, que es el primer punto (specs/005). */
  const centro = A / 2;
  const yMarca = ALTO + L.yMarca;
  const estMarca = m.estilo('marca', [TINTA, TINTA2]);
  const firma = (marca.firma?.trim() || marca.nombre).toUpperCase();
  const partesMarca: string[] = [
    `<text x="${centro}" y="${yMarca}" font-family="${estMarca.familia(SERIF)}" font-size="52" fill="${estMarca.colores[0]}" letter-spacing="10" text-anchor="middle">${escapar(
      firma,
    )}</text>`,
  ];
  const cajasMarca: Caja[] = [
    cajaDeTexto(centro, yMarca, firma, {
      talla: 52,
      em: EM.serifMayus,
      espaciado: 10,
      anclaje: 'middle',
    }),
  ];
  let yCierre = yMarca + 34;
  if (marca.lugar) {
    partesMarca.push(
      riel(p, centro, yCierre, marca.lugar, {
        anclaje: 'middle',
        tamano: 18,
        color: estMarca.colores[1],
        familia: estMarca.familia(SANS),
      }),
    );
    cajasMarca.push(cajaRiel(centro, yCierre, marca.lugar, 18, 'middle'));
    yCierre += 34;
  }
  const estPonente = m.estilo('ponente', [TINTA, TINTA2]);
  const partesPonente: string[] = [];
  let cajaPonente: Caja | null = null;
  if (marca.ponente) {
    partesPonente.push(
      `<line x1="${centro - 26}" y1="${yCierre - 12}" x2="${centro + 26}" y2="${yCierre - 12}" stroke="${estPonente.colores[1]}" stroke-width="1"/>`,
    );
    const yRaya = yCierre - 12;
    yCierre += 12;
    partesPonente.push(
      riel(p, centro, yCierre, marca.ponente, {
        anclaje: 'middle',
        tamano: 19,
        color: estPonente.colores[0],
        familia: estPonente.familia(SANS),
      }),
    );
    cajaPonente = unirCajas([
      cajaDeRaya(centro - 26, yRaya, centro + 26, yRaya, 1),
      cajaRiel(centro, yCierre, marca.ponente, 19, 'middle'),
    ]);
    yCierre += 32;
  }
  const primerPunto = (c.puntos ?? [])[0];
  const estPuntos = m.estilo('puntos', [TINTA2]);
  let partePunto = '';
  let cajaPunto: Caja | null = null;
  let puntoCortado = false;
  if (primerPunto) {
    const linea = repartir(primerPunto, 56, 1)[0] ?? '';
    partePunto = `<text x="${centro}" y="${yCierre}" font-family="${estPuntos.familia(SANS)}" font-size="22" fill="${estPuntos.colores[0]}" text-anchor="middle">${escapar(
      linea,
    )}</text>`;
    cajaPunto = cajaDeTexto(centro, yCierre, linea, { talla: 22, em: EM.sans, anclaje: 'middle' });
    puntoCortado = linea.endsWith('…');
  }
  const cierre =
    m.bloque('marca', partesMarca.join(''), unirCajas(cajasMarca), { talla: 52 }) +
    m.bloque('ponente', partesPonente.join(''), cajaPonente, { talla: 19 }) +
    m.bloque('puntos', partePunto, cajaPunto, { cortado: puntoCortado, talla: 22 });

  /* Botón de contorno, no relleno: en una pieza oscura el bloque sólido pesa
     más que el titular y se lleva la mirada al sitio equivocado. */
  /* El botón crece con su texto y la flecha se coloca después del texto, no
     en un punto fijo: "RESERVAR MI TEST DRIVE" se montaba sobre la flecha. */
  const estBoton = m.estilo('boton', [TINTA, TINTA]);
  const textoBoton = (repartir(c.accion, 30, 1)[0] ?? c.accion).toUpperCase();
  const anchoTextoBoton = textoBoton.length * (23 * 0.66 + 3); // Geist mayúsculas + tracking
  const anchoBoton = Math.max(520, Math.round(anchoTextoBoton + 200));
  const xTexto = centro - 22;
  const xFlecha = Math.round(xTexto + anchoTextoBoton / 2 + 22);
  const yBoton = ALTO + L.yBoton;
  const boton = m.bloque(
    'boton',
    `<rect x="${centro - anchoBoton / 2}" y="${yBoton - 42}" width="${anchoBoton}" height="76" rx="38" fill="none" stroke="${estBoton.colores[0]}" stroke-width="1.5"/>` +
      `<text x="${xTexto}" y="${yBoton + 6}" font-family="${estBoton.familia(SANS)}" font-size="23" fill="${estBoton.colores[1]}" letter-spacing="3" text-anchor="middle">${escapar(
        textoBoton,
      )}</text>` +
      `<path d="M ${xFlecha} ${yBoton - 2} h 26 m -9 -9 l 9 9 l -9 9" fill="none" stroke="${estBoton.colores[1]}" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/>`,
    { x: centro - anchoBoton / 2, y: yBoton - 42, ancho: anchoBoton, alto: 76 },
    { cortado: textoBoton.endsWith('…'), talla: 23 },
  );

  /* Micro-textos de los márgenes inferiores: el detalle que separa una pieza
     compuesta de un cartel con los datos puestos. */
  const nota = c.nota_margen ? repartir(c.nota_margen, 14, 4) : [];
  const estNota = m.estilo('nota', [TINTA2]);
  const bloqueNota = m.bloque(
    'nota',
    nota
      .map((l, i) =>
        riel(p, M - 30, ALTO + L.yNotas + i * 28, l, {
          tamano: 18,
          color: estNota.colores[0],
          familia: estNota.familia(SANS),
        }),
      )
      .join(''),
    unirCajas(nota.map((l, i) => cajaRiel(M - 30, ALTO + L.yNotas + i * 28, l, 18))),
    { cortado: recortado(nota), talla: 18 },
  );
  const pie = c.pie ? repartir(c.pie, 14, 4) : [];
  const estPie = m.estilo('pie', [TINTA2]);
  const bloquePie = m.bloque(
    'pie',
    pie
      .map((l, i) =>
        riel(p, A - M + 30, ALTO + L.yNotas + i * 28, l, {
          anclaje: 'end',
          tamano: 18,
          color: estPie.colores[0],
          familia: estPie.familia(SANS),
        }),
      )
      .join(''),
    unirCajas(pie.map((l, i) => cajaRiel(A - M + 30, ALTO + L.yNotas + i * 28, l, 18, 'end'))),
    { cortado: recortado(pie), talla: 18 },
  );

  return `<svg xmlns="http://www.w3.org/2000/svg" width="${A}" height="${ALTO}" viewBox="0 0 ${A} ${ALTO}">
  <defs>
    <clipPath id="lienzo"><rect x="${marco.x}" y="${marco.y}" width="${marco.ancho}" height="${marco.alto}"/></clipPath>
    <linearGradient id="veloLateral" x1="0" y1="0" x2="1" y2="0">
      <stop offset="0" stop-color="${FONDO}" stop-opacity="0.94"/>
      <stop offset="0.55" stop-color="${FONDO}" stop-opacity="0.55"/>
      <stop offset="1" stop-color="${FONDO}" stop-opacity="0.15"/>
    </linearGradient>
    <linearGradient id="veloInferior" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0.35" stop-color="${FONDO}" stop-opacity="0"/>
      <stop offset="0.72" stop-color="${FONDO}" stop-opacity="0.72"/>
      <stop offset="1" stop-color="${FONDO}" stop-opacity="0.97"/>
    </linearGradient>
  </defs>

  <rect width="${A}" height="${ALTO}" fill="${FONDO}"/>
  ${bloqueFoto}

  ${arriba}
  ${bloqueIzquierdo}

  ${grupoDatos}
  ${cierre}
  ${boton}
  ${bloqueNota}
  ${bloquePie}
</svg>`;
}
