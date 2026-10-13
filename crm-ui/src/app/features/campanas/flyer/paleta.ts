/**
 * Los colores del flyer (specs/003, T015 y T059). Van literales, no como variables CSS: el SVG
 * descargado se abre fuera de la consola, donde las variables no existen.
 */
export interface Paleta {
  /** El fondo y el velo sobre la foto. */
  fondo: string;
  /** El texto principal y la primera mitad del titular. */
  tinta: string;
  /** El texto secundario: rieles, pregunta y línea de apoyo. */
  tinta2: string;
  /** La segunda mitad del titular. */
  acento: string;
  /** El otro extremo del degradado del acento, en los diseños con oro. */
  acento2?: string;
  /** Las líneas finas y el borde de la tarjeta, si no son del acento. */
  detalle?: string;
  /** La letra sobre el botón relleno. */
  sobreAcento?: string;
}

/** La de RENASER: negro, blanco verdoso y el verde lima de la marca. */
export const PALETA_RENASER: Paleta = {
  fondo: '#0a0a0a',
  tinta: '#f3f7f1',
  tinta2: '#b1bcb5',
  acento: '#b5f78c',
};

/**
 * La de cada diseño (FR-038, R14, R20), tomada de los ejemplos del dueño: el dorado, azul noche con
 * marfil y oro; el claro, crema con marrón y terracota; el retrato, casi negro con marfil, oro y
 * verde azulado.
 */
export const PALETAS = {
  editorial: PALETA_RENASER,
  dorado: {
    fondo: '#070b16',
    tinta: '#f7f2e6',
    tinta2: '#d9d2c2',
    acento: '#f0d9a6',
    acento2: '#b98a48',
    detalle: '#c9a066',
    sobreAcento: '#17120a',
  },
  claro: {
    fondo: '#f6e8d6',
    tinta: '#2a0d04',
    tinta2: '#3b2418',
    acento: '#a02c16',
    detalle: '#a02c16',
    sobreAcento: '#fbf1e4',
  },
  retrato: {
    fondo: '#080909',
    tinta: '#f7f4ec',
    tinta2: '#c4c2bc',
    acento: '#f2dcb0',
    acento2: '#c49c62',
    detalle: '#6fa3a2',
    sobreAcento: '#140e08',
  },
} satisfies Record<string, Paleta>;
