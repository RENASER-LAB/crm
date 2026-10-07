/**
 * Maqueta del flyer en SVG (specs/003, T015). Copiada de `RenaserUHGO/src/lib/flyer/plantilla.ts`,
 * sin cambios desde el commit `892abe3`, SIN CAMBIAR LA LÓGICA. Solo cambian dos cosas: los colores
 * pasan al parámetro `paleta` (por defecto, los de RENASER) y las familias son las que carga la
 * consola, Instrument Serif y Geist Variable. Lo de abajo es el comentario original de UHGO.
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

import { PALETA_RENASER, type Paleta } from './paleta';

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
};

const escapar = (s: string) =>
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
function repartir(texto: string, porLinea: number, maxLineas: number): string[] {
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
function equilibrar(texto: string, porLinea: number, maxLineas: number): string[] {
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

/* La paleta llega como parámetro (`paleta.ts`); en UHGO eran constantes de su globals.css. */

const SERIF = "'Instrument Serif', Georgia, 'Times New Roman', serif";
const SANS = "'Geist Variable', Geist, -apple-system, 'Segoe UI', Helvetica, Arial, sans-serif";

/** Texto en versalitas espaciadas, el recurso de los rieles. */
function riel(
  p: Paleta,
  x: number,
  y: number,
  texto: string,
  opciones: { color?: string; tamano?: number; anclaje?: string; sombra?: boolean } = {},
) {
  const { color = p.tinta2, tamano = 17, anclaje = 'start', sombra = false } = opciones;
  /* Sobre una zona clara de la foto, un texto pequeño y gris desaparece. El
     halo oscuro (trazo debajo del relleno) lo mantiene legible sin oscurecer
     más la foto. Sólo donde el velo no llega: el riel derecho. */
  const halo = sombra
    ? ` stroke="${p.fondo}" stroke-width="3" stroke-opacity="0.8" paint-order="stroke" stroke-linejoin="round"`
    : '';
  return `<text x="${x}" y="${y}" font-family="${SANS}" font-size="${tamano}" fill="${color}" letter-spacing="3.2" text-anchor="${anclaje}"${halo}>${escapar(
    texto.toUpperCase(),
  )}</text>`;
}

export type FocoFoto = 'izquierda' | 'centro' | 'derecha';
export type FormatoFlyer = 'vertical' | 'cuadrado' | 'historia';

/**
 * Un formato = el mismo sistema visual recompuesto, nunca estirado. Las
 * coordenadas del bloque de cierre van desde abajo; las del arranque, desde
 * arriba. La historia (9:16) respeta las franjas que Instagram tapa con su
 * interfaz (~250 px arriba y abajo); el cuadrado aprieta todo y limita la
 * talla del titular para que quepa con la bajada.
 */
const FORMATOS: Record<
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

/**
 * @param foto  Fondo a sangre (URL o data URI). Sin ella, el flyer se maqueta igual.
 * @param foco  De qué lado de la foto está la persona: el recorte 1080x1350
 *              conserva ese lado. El texto vive a la izquierda sobre el velo,
 *              así que "derecha" es lo que pide una foto real bien compuesta.
 */
export function armarFlyer(
  c: ContenidoFlyer,
  marca: MarcaFlyer,
  foto?: string | null,
  foco: FocoFoto = 'centro',
  formato: FormatoFlyer = 'vertical',
  paleta: Paleta = PALETA_RENASER,
): string {
  const FONDO = paleta.fondo;
  const TINTA = paleta.tinta;
  const TINTA2 = paleta.tinta2;
  const ACENTO = paleta.acento;
  const A = 1080;
  const L = FORMATOS[formato];
  const ALTO = L.alto;
  const M = 76; // margen
  const conFoto = Boolean(foto);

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
    const recortado = [...lineasA, ...lineasB].some((l) => l.endsWith('…'));

    /* Arranca bajo el antetítulo (baseline 250) dejando aire proporcional a la
       talla: a 118 px las mayúsculas suben 85 px y a 68 sólo 50. */
    let y = L.yAnte + 20 + Math.round(cuerpo * 0.75);
    const partes: string[] = [];
    for (const [lineas, color] of [
      [lineasA, TINTA],
      [lineasB, ACENTO],
    ] as const) {
      for (const l of lineas) {
        partes.push(
          `<text x="${M}" y="${y}" font-family="${SERIF}" font-size="${cuerpo}" fill="${color}" letter-spacing="-1">${escapar(
            l.toUpperCase(),
          )}</text>`,
        );
        y += interlinea;
      }
    }

    y += 26;
    const bajada = repartir(c.bajada, conFoto ? 58 : 70, 2);
    bajada.forEach((l, i) =>
      partes.push(
        `<text x="${M}" y="${y + i * 40}" font-family="${SANS}" font-size="29" fill="${TINTA}">${escapar(l)}</text>`,
      ),
    );
    y += bajada.length * 40;

    /* La pregunta en itálica es lo que convierte un cartel en una
       interpelación: va después de la afirmación, no antes, con una regla. */
    if (conPregunta && c.pregunta) {
      y += 24;
      const preg = repartir(c.pregunta, conFoto ? 58 : 70, 2);
      partes.push(
        `<line x1="${M}" y1="${y}" x2="${M + 64}" y2="${y}" stroke="${TINTA2}" stroke-width="1"/>`,
      );
      preg.forEach((l, i) =>
        partes.push(
          `<text x="${M}" y="${y + 38 + i * 36}" font-family="${SERIF}" font-size="27" font-style="italic" fill="${TINTA2}" letter-spacing="0.6">${escapar(
            l,
          )}</text>`,
        ),
      );
      y += 38 + preg.length * 36;
    }
    return { svg: partes.join(''), fin: y, recortado };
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
  const bloqueIzquierdo = izquierda.svg;

  /* Riel derecho: palabras sueltas, apiladas. Dan aire y dicen de qué va sin
     gastar una línea del titular. */
  /* Tallas mínimas pensadas para un teléfono: 1080 px se ven a ~390 px, así
     que 18 px aquí son ~6,5 px allí, el límite de lo que se lee sin zoom. */
  const etiquetas = (c.etiquetas ?? []).slice(0, 4);
  const bloqueEtiquetas = etiquetas
    .map((e, i) =>
      riel(paleta, A - M, L.yEtiquetas + i * 32, e, {
        anclaje: 'end',
        tamano: 19,
        color: TINTA,
        sombra: conFoto,
      }),
    )
    .join('');

  /* Datos duros: van pegados al bloque de cierre, que es lo último que se lee
     antes de decidir y lo primero que se busca al volver. */
  const datos = (c.datos ?? []).slice(0, 3);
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
  const bloqueDatos = datos
    .map((d) => {
      const x = xDato;
      xDato += Math.max(d.valor.length * tallaValor * 0.56, d.etiqueta.length * 18 * 0.85) + 56;
      return (
        riel(paleta, x, yDatos, d.etiqueta, { tamano: 18 }) +
        `<text x="${x}" y="${yDatos + 36}" font-family="${SANS}" font-size="${tallaValor}" font-weight="600" fill="${TINTA}">${escapar(
          d.valor,
        )}</text>`
      );
    })
    .join('');

  /* Cierre centrado: marca, lugar, ponente y una línea de apoyo. Va con
     posiciones fijas medidas contra el botón (borde superior en ALTO - 192):
     con todo puesto termina en ALTO - 228, así que nunca se le monta encima.
     El antetítulo no se repite aquí: ya está arriba, sobre el titular. */
  const centro = A / 2;
  const yMarca = ALTO + L.yMarca;
  const partesCierre: string[] = [
    `<text x="${centro}" y="${yMarca}" font-family="${SERIF}" font-size="52" fill="${TINTA}" letter-spacing="10" text-anchor="middle">${escapar(
      (marca.firma?.trim() || marca.nombre).toUpperCase(),
    )}</text>`,
  ];
  let yCierre = yMarca + 34;
  if (marca.lugar) {
    partesCierre.push(
      riel(paleta, centro, yCierre, marca.lugar, { anclaje: 'middle', tamano: 18 }),
    );
    yCierre += 34;
  }
  if (marca.ponente) {
    partesCierre.push(
      `<line x1="${centro - 26}" y1="${yCierre - 12}" x2="${centro + 26}" y2="${yCierre - 12}" stroke="${TINTA2}" stroke-width="1"/>`,
    );
    yCierre += 12;
    partesCierre.push(
      riel(paleta, centro, yCierre, marca.ponente, { anclaje: 'middle', tamano: 19, color: TINTA }),
    );
    yCierre += 32;
  }
  const primerPunto = (c.puntos ?? [])[0];
  if (primerPunto) {
    partesCierre.push(
      `<text x="${centro}" y="${yCierre}" font-family="${SANS}" font-size="22" fill="${TINTA2}" text-anchor="middle">${escapar(
        repartir(primerPunto, 56, 1)[0] ?? '',
      )}</text>`,
    );
  }

  /* Botón de contorno, no relleno: en una pieza oscura el bloque sólido pesa
     más que el titular y se lleva la mirada al sitio equivocado. */
  /* El botón crece con su texto y la flecha se coloca después del texto, no
     en un punto fijo: "RESERVAR MI TEST DRIVE" se montaba sobre la flecha. */
  const textoBoton = (repartir(c.accion, 30, 1)[0] ?? c.accion).toUpperCase();
  const anchoTextoBoton = textoBoton.length * (23 * 0.66 + 3); // Geist mayúsculas + tracking
  const anchoBoton = Math.max(520, Math.round(anchoTextoBoton + 200));
  const xTexto = centro - 22;
  const xFlecha = Math.round(xTexto + anchoTextoBoton / 2 + 22);
  const yBoton = ALTO + L.yBoton;
  const boton =
    `<rect x="${centro - anchoBoton / 2}" y="${yBoton - 42}" width="${anchoBoton}" height="76" rx="38" fill="none" stroke="${TINTA}" stroke-width="1.5"/>` +
    `<text x="${xTexto}" y="${yBoton + 6}" font-family="${SANS}" font-size="23" fill="${TINTA}" letter-spacing="3" text-anchor="middle">${escapar(
      textoBoton,
    )}</text>` +
    `<path d="M ${xFlecha} ${yBoton - 2} h 26 m -9 -9 l 9 9 l -9 9" fill="none" stroke="${TINTA}" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/>`;

  /* Micro-textos de los márgenes inferiores: el detalle que separa una pieza
     compuesta de un cartel con los datos puestos. */
  const nota = c.nota_margen ? repartir(c.nota_margen, 14, 4) : [];
  const bloqueNota = nota
    .map((l, i) => riel(paleta, M - 30, ALTO + L.yNotas + i * 28, l, { tamano: 18 }))
    .join('');
  const pie = c.pie ? repartir(c.pie, 14, 4) : [];
  const bloquePie = pie
    .map((l, i) =>
      riel(paleta, A - M + 30, ALTO + L.yNotas + i * 28, l, { anclaje: 'end', tamano: 18 }),
    )
    .join('');

  /* La foto va a sangre con un velo: sin él, el texto es ilegible en cuanto la
     foto tiene una zona clara, y eso depende de la foto que suba cada quien. */
  const bloqueFoto = conFoto
    ? `<image href="${foto}" x="0" y="0" width="${A}" height="${ALTO}" preserveAspectRatio="${
        foco === 'izquierda' ? 'xMinYMid' : foco === 'derecha' ? 'xMaxYMid' : 'xMidYMid'
      } slice" clip-path="url(#lienzo)"/>
  <rect width="${A}" height="${ALTO}" fill="url(#veloLateral)"/>
  <rect width="${A}" height="${ALTO}" fill="url(#veloInferior)"/>`
    : '';

  return `<svg xmlns="http://www.w3.org/2000/svg" width="${A}" height="${ALTO}" viewBox="0 0 ${A} ${ALTO}">
  <defs>
    <clipPath id="lienzo"><rect x="0" y="0" width="${A}" height="${ALTO}"/></clipPath>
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

  ${riel(paleta, M, L.yMarcaArriba, marca.nombre, { color: TINTA, tamano: 22 })}
  ${marca.lugar ? riel(paleta, M, L.yMarcaArriba + 30, marca.lugar, { tamano: 18 }) : ''}
  ${bloqueEtiquetas}

  ${riel(paleta, M, L.yAnte, c.antetitulo, { tamano: 19 })}
  ${bloqueIzquierdo}

  ${bloqueDatos}
  ${partesCierre.join('')}
  ${boton}
  ${bloqueNota}
  ${bloquePie}
</svg>`;
}
