/**
 * La maquetación de un flyer por formato (specs/005, T020, research R1, R2 y R10): solo lo que la
 * persona cambió respecto del diseño. Cada bloque guarda su sitio (`x`, `y`, la esquina superior
 * izquierda de su caja), su escala (que es también el tamaño de letra, FR-115), sus colores por papel
 * y su letra; la foto guarda su marco (`ancho` y `alto`) en vez de la escala. Lo que falta sale del
 * diseño, y un formato no toca los otros dos (FR-112).
 *
 * Los tipos siguen el contrato (`contracts/maquetacion-api.yaml`: `AjusteBloque`,
 * `BloquesMaquetacion`, `Color` y `Letra`). Se definen aquí y no se toman del cliente generado de
 * `core/api` porque esa ruta llega en T018: son estructuralmente iguales, así que una
 * `Maquetacion` del servidor se puede pasar tal cual a `maquetacionDelFormato`.
 */

import { PLAYFAIR, r, SANS, SERIF, type FormatoFlyer } from './svg-flyer';

/** Los ids estables de los bloques, iguales en los cuatro diseños (research R1). */
export const IDS_BLOQUE = [
  'antetitulo',
  'titular',
  'bajada',
  'pregunta',
  'etiquetas',
  'puntos',
  'boton',
  'pie',
  'nota',
  'datos',
  'marca',
  'ponente',
  'programa',
  'tarjeta',
  'foto',
] as const;

export type IdBloque = (typeof IDS_BLOQUE)[number];

/** Las letras que se pueden elegir: las que ya carga la consola (research R10). */
export type Letra = 'GEIST' | 'INSTRUMENT_SERIF' | 'PLAYFAIR';

/** Lo cambiado de un bloque. Lo que falta sale del diseño (esquema `AjusteBloque`). */
export interface AjusteBloque {
  x?: number;
  y?: number;
  /** De 0,2 a 5, la misma en los dos ejes. No en la foto. */
  escala?: number;
  /** Solo en la foto. */
  ancho?: number;
  /** Solo en la foto. */
  alto?: number;
  /** De 1 a 4 colores `#rrggbb`, uno por papel (ver `PAPELES`). */
  colores?: string[];
  letra?: Letra;
}

/** Una clave por bloque cambiado (esquema `BloquesMaquetacion`). */
export type BloquesMaquetacion = Partial<Record<IdBloque, AjusteBloque>>;

/** La maquetación de una versión en un formato. `fondo` nulo deja el del diseño. */
export interface MaquetacionFormato {
  bloques: BloquesMaquetacion;
  fondo: string | null;
}

/** Una caja en píxeles del lienzo del formato: la esquina superior izquierda y su tamaño. */
export interface Caja {
  x: number;
  y: number;
  ancho: number;
  alto: number;
}

/**
 * Un bloque tal como lo pintó la plantilla (research R2): la caja que tiene en el diseño, la que tiene
 * ya maquetado y si su texto se cortó con «…». Además lleva los colores con los que se pintó, uno por
 * papel (los cambiados o los del diseño; un degradado sale como `url(#…)`), y la talla de su texto
 * principal antes de la escala, para los avisos de contraste (T026). La foto no lleva talla.
 */
export interface BloquePintado {
  id: IdBloque;
  inicial: Caja;
  final: Caja;
  cortado: boolean;
  colores: string[];
  talla: number | null;
}

/** Lo que devuelve la plantilla con la maquetación (research R2). */
export interface FlyerConBloques {
  svg: string;
  bloques: BloquePintado[];
  /** Los bloques opcionales que el bucle de ajuste del diseño quitó porque no cabían. */
  quitados: IdBloque[];
}

/** Los límites del contrato (`AjusteBloque`). */
export const LIMITES = {
  posicion: { min: -2160, max: 3840 },
  escala: { min: 0.2, max: 5 },
  lado: { min: 40, max: 3840 },
  colores: 4,
} as const;

/**
 * Las tres letras (research R10), con su nombre visible y su `font-family` exacto, el mismo que usa
 * la plantilla. Playfair Display solo se carga en negrita 700.
 */
export const LETRAS: Record<Letra, { nombre: string; familia: string; soloNegrita: boolean }> = {
  GEIST: { nombre: 'Geist', familia: SANS, soloNegrita: false },
  INSTRUMENT_SERIF: { nombre: 'Instrument Serif', familia: SERIF, soloNegrita: false },
  PLAYFAIR: { nombre: 'Playfair Display', familia: PLAYFAIR, soloNegrita: true },
};

/**
 * Los papeles de color de cada bloque, en orden: `colores[i]` cambia el papel `i`. Cada diseño usa
 * los primeros que necesita (los que trae `BloquePintado.colores`); un color de más se ignora.
 */
export const PAPELES: Record<IdBloque, readonly string[]> = {
  antetitulo: ['Texto', 'Marca'],
  titular: ['Primera mitad', 'Segunda mitad', 'Raya'],
  bajada: ['Texto', 'Raya'],
  pregunta: ['Texto', 'Raya'],
  etiquetas: ['Texto', 'Raya'],
  puntos: ['Texto', 'Raya'],
  boton: ['Botón', 'Texto'],
  pie: ['Texto'],
  nota: ['Texto', 'Rayas'],
  datos: ['Texto', 'Etiquetas'],
  marca: ['Texto', 'Detalle'],
  ponente: ['Nombre', 'Raya', 'Rol'],
  programa: ['Primera mitad', 'Segunda mitad', 'Borde', 'Texto'],
  tarjeta: ['Borde', 'Texto', 'Acento', 'Secundario'],
  foto: [],
};

const COLOR = /^#[0-9a-fA-F]{6}$/;
const CAMPOS = ['x', 'y', 'escala', 'ancho', 'alto', 'colores', 'letra'] as const;

const esNumero = (n: unknown): n is number => typeof n === 'number' && Number.isFinite(n);
const acotar = (n: number, l: { min: number; max: number }) => Math.min(l.max, Math.max(l.min, n));
const esId = (id: string): id is IdBloque => (IDS_BLOQUE as readonly string[]).includes(id);
const esLetra = (l: unknown): l is Letra => typeof l === 'string' && l in LETRAS;

/** El estilo de un bloque: un color por papel y la letra, cambiados o los del diseño. */
export interface Estilo {
  colores: string[];
  /** La letra cambiada, o nulo si es la del diseño. */
  letra: Letra | null;
  /** La familia con la que se pinta un texto del bloque que en el diseño lleva `delDiseno`. */
  familia(delDiseno: string): string;
}

/**
 * El color y la letra de cada papel del bloque: los cambiados o los del diseño. Un color mal escrito
 * o una letra desconocida se ignoran (el SVG va a `innerHTML`: nunca se pinta lo que no se validó).
 */
export function estiloDe(
  maq: MaquetacionFormato | null | undefined,
  id: IdBloque,
  delDiseno: readonly string[],
): Estilo {
  const ajuste = maq?.bloques?.[id];
  const cambiados = Array.isArray(ajuste?.colores) ? ajuste.colores : [];
  const colores = delDiseno.map((propio, i) => {
    const otro = cambiados[i];
    return typeof otro === 'string' && COLOR.test(otro) ? otro.toLowerCase() : propio;
  });
  const letra = esLetra(ajuste?.letra) ? ajuste.letra : null;
  return {
    colores,
    letra,
    familia: (propia) => (letra ? LETRAS[letra].familia : propia),
  };
}

/** El fondo cambiado, si es un color válido, o el del diseño. */
export function fondoDe(maq: MaquetacionFormato | null | undefined, delDiseno: string): string {
  const fondo = maq?.fondo;
  return typeof fondo === 'string' && COLOR.test(fondo) ? fondo.toLowerCase() : delDiseno;
}

/** Si el ajuste mueve o escala el bloque. */
function movido(ajuste: AjusteBloque | null | undefined): ajuste is AjusteBloque {
  return !!ajuste && (esNumero(ajuste.x) || esNumero(ajuste.y) || esNumero(ajuste.escala));
}

/** La escala con dos decimales: un paso de teclado del 5 % no debe perderse al redondear. */
const r100 = (n: number) => Math.round(n * 100) / 100;

const escalaDe = (ajuste: AjusteBloque) =>
  esNumero(ajuste.escala) ? acotar(ajuste.escala, LIMITES.escala) : 1;
const posicion = (n: unknown, propia: number) =>
  esNumero(n) ? acotar(n, LIMITES.posicion) : propia;

/**
 * El `transform` del `<g data-bloque>` de un bloque movido: lleva la esquina de su caja de partida
 * (`x0`, `y0`) a la nueva y escala desde ahí. Nulo si el bloque no está movido. La escala se acota a
 * 0,2–5, como en el servidor. La foto no se transforma: cambia su marco (ver `cajaFinal`).
 */
export function transformDe(inicial: Caja, ajuste: AjusteBloque | null | undefined): string | null {
  if (!movido(ajuste)) {
    return null;
  }
  const x = posicion(ajuste.x, inicial.x);
  const y = posicion(ajuste.y, inicial.y);
  return `translate(${r(x)} ${r(y)}) scale(${r100(escalaDe(ajuste))}) translate(${r(-inicial.x)} ${r(-inicial.y)})`;
}

/**
 * La caja de un bloque ya maquetado. En la foto, `ancho` y `alto` son su marco; en un texto, la escala
 * multiplica el tamaño de la caja de partida.
 */
export function cajaFinal(inicial: Caja, ajuste: AjusteBloque | null | undefined): Caja {
  if (!ajuste) {
    return inicial;
  }
  const marco = esNumero(ajuste.ancho) || esNumero(ajuste.alto);
  const s = marco ? 1 : r100(escalaDe(ajuste));
  return {
    x: posicion(ajuste.x, inicial.x),
    y: posicion(ajuste.y, inicial.y),
    ancho: esNumero(ajuste.ancho) ? acotar(ajuste.ancho, LIMITES.lado) : r(inicial.ancho * s),
    alto: esNumero(ajuste.alto) ? acotar(ajuste.alto, LIMITES.lado) : r(inicial.alto * s),
  };
}

/**
 * Normaliza como el servidor (T015): quita los bloques sin ningún campo, ordena las claves y pasa los
 * colores a minúsculas. Además deja fuera lo que el servidor rechazaría con 422 en vez de mandarlo:
 * claves y campos desconocidos, la escala en la foto, el marco fuera de la foto, los colores mal
 * escritos o de más, y acota los números a sus límites.
 */
export function normalizar(maq: MaquetacionFormato | null | undefined): MaquetacionFormato {
  const bloques: BloquesMaquetacion = {};
  const entrada = (maq?.bloques ?? {}) as Record<string, AjusteBloque | null | undefined>;
  for (const id of Object.keys(entrada).sort()) {
    const ajuste = entrada[id];
    if (!esId(id) || !ajuste || typeof ajuste !== 'object') {
      continue;
    }
    const limpio: AjusteBloque = {};
    for (const campo of [...CAMPOS].sort()) {
      const valor = ajuste[campo];
      switch (campo) {
        case 'x':
        case 'y':
          if (esNumero(valor)) limpio[campo] = acotar(valor, LIMITES.posicion);
          break;
        case 'escala':
          if (esNumero(valor) && id !== 'foto') limpio.escala = acotar(valor, LIMITES.escala);
          break;
        case 'ancho':
        case 'alto':
          if (esNumero(valor) && id === 'foto') limpio[campo] = acotar(valor, LIMITES.lado);
          break;
        case 'colores': {
          const colores = Array.isArray(valor)
            ? valor
                .filter((c): c is string => typeof c === 'string' && COLOR.test(c))
                .slice(0, LIMITES.colores)
                .map((c) => c.toLowerCase())
            : [];
          if (colores.length) limpio.colores = colores;
          break;
        }
        case 'letra':
          if (esLetra(valor) && id !== 'foto') limpio.letra = valor;
          break;
      }
    }
    if (Object.keys(limpio).length) {
      bloques[id] = limpio;
    }
  }
  const fondo =
    typeof maq?.fondo === 'string' && COLOR.test(maq.fondo) ? maq.fondo.toLowerCase() : null;
  return { bloques, fondo };
}

/** La maquetación vacía: todo sale del diseño. */
export const SIN_CAMBIOS: MaquetacionFormato = Object.freeze({
  bloques: Object.freeze({}) as BloquesMaquetacion,
  fondo: null,
});

/**
 * La maquetación de un formato entre las filas de una versión (`VersionFlyer.maquetaciones`, T019),
 * o nula si ese formato no tiene fila. El servidor escribe el formato en mayúsculas.
 */
export function maquetacionDelFormato(
  filas:
    readonly { formato: string; bloques?: unknown; fondo?: string | null }[] | null | undefined,
  formato: FormatoFlyer,
): MaquetacionFormato | null {
  const fila = (filas ?? []).find((f) => f.formato?.toLowerCase() === formato);
  return fila
    ? normalizar({ bloques: (fila.bloques ?? {}) as BloquesMaquetacion, fondo: fila.fondo ?? null })
    : null;
}

/** La unión de varias cajas; nula si no hay ninguna. */
export function unirCajas(cajas: readonly (Caja | null | undefined)[]): Caja | null {
  const hay = cajas.filter((c): c is Caja => !!c);
  if (!hay.length) {
    return null;
  }
  const x0 = Math.min(...hay.map((c) => c.x));
  const y0 = Math.min(...hay.map((c) => c.y));
  const x1 = Math.max(...hay.map((c) => c.x + c.ancho));
  const y1 = Math.max(...hay.map((c) => c.y + c.alto));
  return { x: r(x0), y: r(y0), ancho: r(x1 - x0), alto: r(y1 - y0) };
}

/**
 * Lo que un diseño lleva de la maquetación mientras compone (research R2). Sin maquetación
 * (`maq` nulo) anota los bloques, pero devuelve cada trozo de SVG tal cual: así el SVG sale idéntico
 * byte a byte al de la 003 (T002). Con ella, aunque esté vacía, envuelve cada bloque en
 * `<g data-bloque="…">` (no `id`, que `conIdsPropios` cambiaría) con su `transform` si está movido.
 */
export class Maquetador {
  readonly bloques: BloquePintado[] = [];
  readonly quitados: IdBloque[] = [];
  private readonly estilos = new Map<IdBloque, Estilo>();

  constructor(readonly maq: MaquetacionFormato | null = null) {}

  /** Si hay maquetación, aunque esté vacía. */
  get activa(): boolean {
    return this.maq !== null;
  }

  ajuste(id: IdBloque): AjusteBloque | undefined {
    return this.maq?.bloques?.[id] ?? undefined;
  }

  /** El estilo del bloque (ver `estiloDe`); se recuerda para devolver sus colores en `bloques`. */
  estilo(id: IdBloque, delDiseno: readonly string[]): Estilo {
    const estilo = estiloDe(this.maq, id, delDiseno);
    this.estilos.set(id, estilo);
    return estilo;
  }

  fondo(delDiseno: string): string {
    return fondoDe(this.maq, delDiseno);
  }

  /** El marco de la foto: el cambiado o el del diseño. */
  marcoFoto(inicial: Caja): Caja {
    return cajaFinal(inicial, this.ajuste('foto'));
  }

  /**
   * Anota un bloque y, con maquetación, lo envuelve. Un bloque sin nada que pintar no se anota.
   * La foto no lleva `transform`: el diseño ya la pinta en su marco (`marcoFoto`).
   */
  bloque(
    id: IdBloque,
    svg: string,
    inicial: Caja | null,
    a: { cortado?: boolean; talla?: number | null } = {},
  ): string {
    if (!svg || !inicial) {
      return svg;
    }
    const ajuste = this.ajuste(id);
    this.bloques.push({
      id,
      inicial,
      final: cajaFinal(inicial, ajuste),
      cortado: a.cortado ?? false,
      colores: this.estilos.get(id)?.colores ?? [],
      talla: a.talla ?? null,
    });
    if (!this.activa) {
      return svg;
    }
    const transform = id === 'foto' ? null : transformDe(inicial, ajuste);
    return `<g data-bloque="${id}"${transform ? ` transform="${transform}"` : ''}>${svg}</g>`;
  }

  /** El bucle de ajuste del diseño quitó este bloque opcional porque no cabía. */
  quitar(id: IdBloque): void {
    if (!this.quitados.includes(id)) {
      this.quitados.push(id);
    }
  }
}
