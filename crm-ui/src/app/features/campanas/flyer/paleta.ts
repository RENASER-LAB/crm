/**
 * Los colores del flyer (specs/003, T015). Van literales, no como variables CSS: el SVG descargado
 * se abre fuera de la consola, donde las variables no existen.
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
}

/** La de RENASER: negro, blanco verdoso y el verde lima de la marca. */
export const PALETA_RENASER: Paleta = {
  fondo: '#0a0a0a',
  tinta: '#f3f7f1',
  tinta2: '#b1bcb5',
  acento: '#b5f78c',
};
