import type { Contenido, FilaDato, FlyerVista } from '../../../core/api/models';
import type { ContenidoFlyer, MarcaFlyer } from './plantilla';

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
 * vez, en su fila de datos, y no también bajo la marca (entrevista de T017, FR-029).
 */
export function marcaParaPlantilla(vista: FlyerVista): MarcaFlyer {
  return {
    nombre: vista.marca?.nombre ?? 'RENASER',
    firma: vista.marca?.firma ?? null,
    lugar: null,
    ponente: vista.nombrePonente ?? null,
  };
}
