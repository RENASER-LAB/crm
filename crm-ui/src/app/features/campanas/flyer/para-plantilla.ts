import type {
  Contenido,
  Diseno,
  FilaDato,
  FlyerVista,
  ImagenFlyer,
} from '../../../core/api/models';
import { focoDePlantilla } from './descarga';
import type { FlyerConBloques, MaquetacionFormato } from './maquetacion';
import {
  armarFlyer,
  armarFlyerConBloques,
  type ContenidoFlyer,
  type DisenoFlyer,
  type FormatoFlyer,
  type MarcaFlyer,
} from './plantilla';

/**
 * Lo que manda el servidor, con los nombres de la plantilla de UHGO (specs/003, T017). La plantilla
 * no se toca (T015): aquí se pasa de `titularAcento` a `titular_acento`, y las filas de fecha, hora y
 * sede las pone el servidor, nunca el texto de la versión (R4).
 */
export function contenidoParaPlantilla(
  c: Contenido,
  datos: FilaDato[] | undefined,
): ContenidoFlyer {
  return {
    antetitulo: c.antetitulo,
    titular: c.titular,
    titular_acento: c.titularAcento,
    bajada: c.bajada,
    pregunta: c.pregunta ?? null,
    etiquetas: c.etiquetas ?? null,
    datos: (datos ?? []).map((d) => ({ etiqueta: d.etiqueta ?? '', valor: d.valor ?? '' })),
    puntos: c.puntos ?? [],
    accion: c.accion,
    pie: c.pie ?? null,
    nota_margen: c.notaMargen ?? null,
  };
}

/**
 * El bloque de marca: el nombre, la firma y quien da la sesión. Sin `lugar`: la sede sale una sola
 * vez, en su fila de datos, y no también bajo la marca (entrevista de T017, FR-029). Desde T059 lleva
 * también el programa y los datos de FR-039, que pintan el dorado, el claro y el retrato.
 */
export function marcaParaPlantilla(vista: FlyerVista): MarcaFlyer {
  return {
    nombre: vista.marca?.nombre ?? 'RENASER',
    firma: vista.marca?.firma ?? null,
    lugar: null,
    ponente: vista.nombrePonente ?? null,
    programa: vista.programa ?? null,
    rol: vista.rolPonente ?? null,
    cupos: vista.cupos ?? null,
    modalidad: vista.modalidad ?? null,
  };
}

/** El diseño de la plantilla para el de una versión; las de antes de la ampliación, editorial. */
export function disenoParaPlantilla(diseno: Diseno | null | undefined): DisenoFlyer {
  return (diseno?.toLowerCase() as DisenoFlyer | undefined) ?? 'editorial';
}

/**
 * La imagen que usa el flyer (specs/005, FR-130): la que dice el servidor en `imagen`, la foto subida
 * o la imagen con IA. Si no viene (una API de antes de V25, o ninguna de las dos), la regla de antes
 * (FR-021 de la 003): la foto si la hay, si no el fondo. Una elegida que la vista no trae no se usa.
 */
export function imagenDelFlyer(vista: FlyerVista): ImagenFlyer | null {
  const elegida = vista.imagen;
  if ((elegida === 'FOTO' && vista.foto) || (elegida === 'FONDO' && vista.fondo)) {
    return elegida;
  }
  return vista.foto ? 'FOTO' : vista.fondo ? 'FONDO' : null;
}

/**
 * Una versión compuesta en su diseño, con la imagen que usa el flyer: la foto o el fondo con IA
 * ({@link imagenDelFlyer}, FR-130). La usan la vista grande, las miniaturas (T060) y la descarga: no
 * llama a nadie.
 *
 * Con `maquetacion` (specs/005, T025), la compone con la de ese formato, como el lienzo y el PNG; sin
 * ella, sigue siendo `armarFlyer`, el SVG de la 003.
 */
export function componerVersion(
  vista: FlyerVista,
  contenido: Contenido,
  imagen: { foto: string | null; fondo: string | null },
  formato: FormatoFlyer,
  diseno: Diseno | null | undefined,
  maquetacion?: MaquetacionFormato | null,
): string {
  if (maquetacion) {
    return componerVersionConBloques(vista, contenido, imagen, formato, diseno, maquetacion).svg;
  }
  return armarFlyer(...argumentos(vista, contenido, imagen, formato, diseno));
}

/**
 * Lo mismo que `componerVersion` con la maquetación del formato, y además los bloques pintados: sus
 * cajas, si se cortó su texto y los que el diseño quitó (specs/005, research R2). Es lo que necesitan
 * la capa de edición del lienzo y los avisos (T026, T028).
 */
export function componerVersionConBloques(
  vista: FlyerVista,
  contenido: Contenido,
  imagen: { foto: string | null; fondo: string | null },
  formato: FormatoFlyer,
  diseno: Diseno | null | undefined,
  maquetacion: MaquetacionFormato,
): FlyerConBloques {
  return armarFlyerConBloques(
    ...argumentos(vista, contenido, imagen, formato, diseno),
    maquetacion,
  );
}

function argumentos(
  vista: FlyerVista,
  contenido: Contenido,
  imagen: { foto: string | null; fondo: string | null },
  formato: FormatoFlyer,
  diseno: Diseno | null | undefined,
) {
  // La elegida entre la foto y el fondo con IA; sin elección, la foto manda (FR-130, FR-021).
  const usada = imagenDelFlyer(vista);
  return [
    contenidoParaPlantilla(contenido, vista.datos),
    marcaParaPlantilla(vista),
    usada === 'FOTO' ? imagen.foto : usada === 'FONDO' ? imagen.fondo : null,
    // El encuadre es de la foto: el fondo va siempre centrado.
    usada === 'FOTO' && vista.foto ? focoDePlantilla(vista.foto.foco) : 'centro',
    formato,
    disenoParaPlantilla(diseno),
  ] as const;
}
