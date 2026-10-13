import { describe, expect, it } from 'vitest';
import {
  armarFlyer,
  type ContenidoFlyer,
  type DisenoFlyer,
  type FormatoFlyer,
  type MarcaFlyer,
} from './plantilla';

/**
 * El SVG de hoy, congelado (specs/005, T002). Antes de que el editor toque la plantilla, se guarda lo
 * que sale de `armarFlyer` en los 4 diseños y los 3 formatos, con y sin foto: 24 archivos en
 * `__congelados__/`. Desde aquí, cualquier byte distinto en la salida sin maquetación hace fallar esta
 * prueba (research R2 de la 005). Si un cambio es a propósito, se regeneran con
 * `npx ng test --watch=false --update` y se revisa el diff de los SVG antes de subirlo.
 */

/** Todo lleno, para que cada diseño pinte todas sus piezas. Es un contenido de prueba, no real. */
const CONTENIDO: ContenidoFlyer = {
  antetitulo: 'Sesión privada',
  titular: 'Resuelves lo de todos',
  titular_acento: 'y lo tuyo sigue esperando',
  bajada: 'Una tarde para mirar tus prioridades con calma, pensada para quien siempre va primero.',
  pregunta: '¿Cuándo fue la última vez que pensaste en ti?',
  etiquetas: ['MENTE', 'EMOCIÓN', 'RUMBO', 'CALMA'],
  datos: [
    { etiqueta: 'FECHA', valor: 'sábado 17 de octubre' },
    { etiqueta: 'HORA', valor: '5:00 p. m.' },
    { etiqueta: 'SEDE', valor: 'Auditorio Umacollo' },
  ],
  puntos: ['Tus tres prioridades, claras y por escrito'],
  accion: 'Reserva tu lugar',
  pie: 'Escríbenos por WhatsApp',
  nota_margen: 'Lo que nadie te pregunta',
};

/** La marca con los datos de FR-039 y el programa (R14 de la 003), todos puestos. */
const MARCA: MarcaFlyer = {
  nombre: 'RENASER',
  lugar: 'Arequipa',
  ponente: 'Ana Torres',
  programa: 'Sistema de alto rendimiento',
  rol: 'Arquitecta de empresarios y creadores',
  cupos: 30,
  modalidad: 'PRESENCIAL',
};

/** Una foto fija en `data:`: la prueba no depende de la red ni de ninguna imagen real. */
const FOTO = 'data:image/png;base64,iVBORw0KGgo=';

const DISENOS: DisenoFlyer[] = ['editorial', 'dorado', 'claro', 'retrato'];
const FORMATOS: FormatoFlyer[] = ['vertical', 'cuadrado', 'historia'];

/** Los `id` llevan un sufijo que cambia en cada llamada (`conIdsPropios`): se quita, como en `plantilla.spec.ts`. */
const sinSufijos = (texto: string) =>
  texto.replace(/(id="|url\(#)([a-zA-Z-]+?)-[0-9a-z]+([")])/g, '$1$2$3');

const CASOS = DISENOS.flatMap((diseno) =>
  FORMATOS.flatMap((formato) => [
    { diseno, formato, foto: null, archivo: `${diseno}-${formato}.svg` },
    { diseno, formato, foto: FOTO, archivo: `${diseno}-${formato}-foto.svg` },
  ]),
);

describe('plantilla congelada: el SVG de la 003, byte a byte (specs/005, T002)', () => {
  it('son los 24 casos: 4 diseños × 3 formatos × con y sin foto', () => {
    expect(CASOS).toHaveLength(24);
  });

  it.each(CASOS)('$archivo no cambia', async ({ diseno, formato, foto, archivo }) => {
    const svg = sinSufijos(armarFlyer(CONTENIDO, MARCA, foto, 'centro', formato, diseno));
    await expect(svg).toMatchFileSnapshot(`./__congelados__/${archivo}`);
  });
});
