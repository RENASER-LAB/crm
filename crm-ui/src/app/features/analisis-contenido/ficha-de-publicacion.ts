import { Publicacion as PublicacionAnalisis, Red } from '../../core/analisis-contenido/modelos';
import { Publicacion as PublicacionInstagram, PublicacionFacebook } from '../../core/redes/redes-api';

/**
 * Lo que necesita la ficha que ya existe en «Redes sociales» para abrirse con una publicación del análisis: su id, el
 * tipo en el vocabulario de cada red, la fecha y el texto. La ficha pide el resto (cifras, imágenes) por su cuenta.
 */
export function publicacionParaFicha(red: Red, p: PublicacionAnalisis): PublicacionInstagram | PublicacionFacebook {
  if (red === 'FACEBOOK') {
    return {
      id: p.id,
      tipo: p.tipo === 'REEL' ? 'REEL' : p.tipo === 'VIDEO' ? 'VIDEO' : 'FOTO',
      publicadaEn: p.publicadaEn,
      enlace: p.enlace ?? undefined,
      texto: p.primeraLinea,
      compartida: false,
    };
  }
  return {
    id: p.id,
    tipo: p.tipo === 'IMAGEN' ? 'POST' : p.tipo,
    publicadaEn: p.publicadaEn,
    enlace: p.enlace ?? undefined,
    texto: p.primeraLinea,
  };
}
