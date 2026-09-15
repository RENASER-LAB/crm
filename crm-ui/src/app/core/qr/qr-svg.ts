import qrcode from 'qrcode-generator';

/**
 * Token → SVG. Se dibuja como SVG y no como PNG por tres razones concretas de
 * este proyecto:
 *
 * - La entrada se mira en el móvil del asistente y se escanea desde una tablet
 *   a medio metro. Un SVG queda nítido a cualquier zoom; un PNG a tamaño fijo
 *   se pixela justo cuando la persona lo agranda para que se lo lean.
 * - La captura de pantalla que va a hacer el asistente reescala la imagen. Los
 *   bordes vectoriales aguantan ese reescalado; los de un canvas no siempre.
 * - No necesita canvas, así que se puede renderizar en el servidor o meter en
 *   un correo sin depender del navegador.
 */

/**
 * Nivel de corrección de errores.
 *
 * Por defecto `L`, y la razón es de puerta, no de teoría. Con un token de 289
 * caracteres: `L` da 61×61 módulos y `M` da 69×69. Ese 13 % de más se paga en
 * píxeles de cámara por módulo, que es justo lo que decide si el lector engancha
 * al primer intento o la cola se detiene.
 *
 * La corrección alta protege del daño físico —papel doblado, tinta corrida— y
 * esta entrada casi nunca se imprime: se mira en la pantalla del móvil, que es
 * una fuente de luz limpia. Lo que sí la degrada es el reescalado de una captura
 * de pantalla, y ahí menos módulos ayuda en vez de estorbar.
 *
 * Para una imagen que sí vaya a imprimirse conviene pedir `'M'` explícitamente:
 * ahí el código se ve grande y los módulos de más no cuestan resolución.
 */
export type NivelCorreccion = 'L' | 'M' | 'Q' | 'H';

/** Zona muda mínima que exige la norma. Sin ella muchos lectores no enganchan. */
const MARGEN_MODULOS = 4;

export interface Matriz {
  /** Módulos por lado, sin contar el margen. */
  readonly lado: number;
  /** `true` = módulo oscuro. Indexado `[fila][columna]`. */
  readonly oscuro: readonly (readonly boolean[])[];
}

/** Codifica el texto y devuelve la matriz de módulos ya calculada. */
export function matrizDe(texto: string, nivel: NivelCorreccion = 'L'): Matriz {
  if (!texto) throw new Error('No se puede generar un QR de un texto vacío.');

  // El 0 deja que la librería elija la versión más pequeña en la que quepa.
  const qr = qrcode(0, nivel);
  qr.addData(texto);
  qr.make();

  const lado = qr.getModuleCount();
  const oscuro = Array.from({ length: lado }, (_, fila) =>
    Array.from({ length: lado }, (_, columna) => qr.isDark(fila, columna)),
  );

  return { lado, oscuro };
}

export interface OpcionesSvg {
  nivel?: NivelCorreccion;
  /** Color de los módulos oscuros. */
  tinta?: string;
  /** Color del fondo. `null` deja el SVG transparente. */
  fondo?: string | null;
  /** Texto alternativo. Si se omite, el SVG queda marcado como decorativo. */
  titulo?: string;
}

/**
 * Devuelve el SVG completo como cadena.
 *
 * El `viewBox` va en módulos, no en píxeles: quien lo inserte decide el tamaño
 * con CSS y el código nunca queda a medio módulo, que es lo que produce los
 * bordes borrosos que hacen fallar la lectura.
 */
export function svgDe(texto: string, opciones: OpcionesSvg = {}): string {
  const { nivel = 'L', tinta = '#000000', fondo = '#ffffff', titulo } = opciones;
  const { lado, oscuro } = matrizDe(texto, nivel);
  const total = lado + MARGEN_MODULOS * 2;

  const rectangulos = oscuro
    .flatMap((fila, y) => tramos(fila).map(({ desde, ancho }) => rect(desde, y, ancho)))
    .join('');

  const cuerpo =
    (fondo ? `<rect width="${total}" height="${total}" fill="${fondo}"/>` : '') +
    `<g fill="${tinta}" transform="translate(${MARGEN_MODULOS},${MARGEN_MODULOS})">${rectangulos}</g>`;

  const accesibilidad = titulo
    ? `role="img" aria-label="${escapar(titulo)}"`
    : 'role="presentation" aria-hidden="true"';

  return (
    `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${total} ${total}" ` +
    `shape-rendering="crispEdges" ${accesibilidad}>${cuerpo}</svg>`
  );
}

/**
 * Agrupa módulos oscuros contiguos de una fila en un solo rectángulo.
 *
 * Un QR de este token ronda los 3 000 módulos oscuros. Un `<rect>` por módulo
 * genera un SVG de ~200 kB que el móvil tarda en pintar; por tramos baja a unos
 * 25 kB. Importa porque esta página la abre alguien en la cola de la puerta.
 */
function tramos(fila: readonly boolean[]): Array<{ desde: number; ancho: number }> {
  const salida: Array<{ desde: number; ancho: number }> = [];
  let desde = -1;

  for (let x = 0; x <= fila.length; x++) {
    const oscuro = x < fila.length && fila[x];
    if (oscuro && desde === -1) desde = x;
    else if (!oscuro && desde !== -1) {
      salida.push({ desde, ancho: x - desde });
      desde = -1;
    }
  }
  return salida;
}

function rect(x: number, y: number, ancho: number): string {
  return `<rect x="${x}" y="${y}" width="${ancho}" height="1"/>`;
}

function escapar(texto: string): string {
  return texto.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/"/g, '&quot;');
}
