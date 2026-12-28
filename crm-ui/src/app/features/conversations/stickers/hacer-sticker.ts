import { FOTO_IMPOSIBLE } from '../archivos/tipos';

/** Lo que pide WhatsApp de un sticker; el servidor lo vuelve a comprobar. */
export const LADO = 512;
const TOPE_FIJO = 100 * 1024;
const TOPE_ANIMADO = 500 * 1024;
/** De 512 × 512, hasta la foto más enredada cabe en la última. */
const CALIDADES = [0.9, 0.8, 0.7, 0.55, 0.4, 0.25, 0.1];

/** `completa`: la foto entera, con lo que sobra transparente. `recortada`: un cuadrado del centro. */
export type Forma = 'completa' | 'recortada';

/** No se puede hacer un sticker con ese archivo, y por qué. */
export class SinSticker extends Error {}

/** Lo que se eligió. `tal cual`: ya es un sticker, y se guarda sin tocarlo. */
export type Elegido = { readonly talCual: Blob; readonly animado: boolean } | { readonly foto: ImageBitmap; readonly gif: boolean };

export async function abrirParaSticker(archivo: File): Promise<Elegido> {
  if (archivo.size > FOTO_IMPOSIBLE) throw new SinSticker('Esa foto pesa demasiado. Elige una más ligera.');
  const inicio = new Uint8Array(await archivo.slice(0, 30).arrayBuffer().catch(() => { throw new SinSticker('No se pudo abrir. Vuelve a elegirla.'); }));
  const webp = letras(inicio, 0) === 'RIFF' && letras(inicio, 8) === 'WEBP';
  // Uno que se mueve no se puede rehacer aquí: o sirve como está, o no sirve.
  if (webp && letras(inicio, 12) === 'VP8X' && inicio[20] & 0x02) {
    if (archivo.size > TOPE_ANIMADO) throw new SinSticker('Ese sticker se mueve y pesa más de 500 KB: WhatsApp no lo acepta.');
    if (tres(inicio, 24) + 1 !== LADO || tres(inicio, 27) + 1 !== LADO) throw new SinSticker('Ese sticker se mueve y no mide 512 × 512: WhatsApp no lo acepta.');
    return { talCual: archivo, animado: true };
  }
  let foto: ImageBitmap;
  try {
    foto = await createImageBitmap(archivo, { imageOrientation: 'from-image' });
  } catch {
    throw new SinSticker('No se pudo abrir esa foto. Elige otra, en JPG o PNG.');
  }
  if (webp && foto.width === LADO && foto.height === LADO && archivo.size <= TOPE_FIJO) {
    foto.close();
    return { talCual: archivo, animado: false };
  }
  return { foto, gif: letras(inicio, 0) === 'GIF8' };
}

export async function hacerSticker(foto: ImageBitmap, forma: Forma): Promise<Blob> {
  const lienzo = document.createElement('canvas');
  lienzo.width = lienzo.height = LADO;
  const c = lienzo.getContext('2d');
  if (!c) throw new SinSticker('Este navegador no puede crear stickers.');
  const { width: w, height: h } = foto;
  const escala = LADO / (forma === 'completa' ? Math.max(w, h) : Math.min(w, h));
  c.imageSmoothingQuality = 'high';
  c.drawImage(foto, (LADO - w * escala) / 2, (LADO - h * escala) / 2, w * escala, h * escala);
  try {
    let codificar = (calidad: number) => new Promise<Blob | null>((r) => lienzo.toBlob(r, 'image/webp', calidad));
    // Safari no sabe hacer WebP: devuelve un PNG. Se hace con un codificador que se baja solo entonces.
    if ((await codificar(CALIDADES[0]))?.type !== 'image/webp') codificar = await codificadorPropio(c.getImageData(0, 0, LADO, LADO));
    for (const calidad of CALIDADES) {
      const b = await codificar(calidad);
      if (b?.size && b.size <= TOPE_FIJO) return b;
    }
  } catch {
    // Se dice abajo.
  } finally {
    lienzo.width = lienzo.height = 0;
  }
  throw new SinSticker('No se pudo convertir esa foto en sticker. Revisa el internet o prueba con otra.');
}

/** El de libwebp, servido por el propio CRM (`angular.json` lo copia): no pide nada a otros servidores. */
async function codificadorPropio(datos: ImageData): Promise<(calidad: number) => Promise<Blob>> {
  const [{ default: crear }, { defaultOptions }] = await Promise.all([import('@jsquash/webp/codec/enc/webp_enc.js'), import('@jsquash/webp/meta.js')]);
  const modulo = await crear({ noInitialRun: true, locateFile: () => '/wasm/webp_enc.wasm' });
  return async (calidad) => {
    const b = modulo.encode(datos.data, LADO, LADO, { ...defaultOptions, quality: calidad * 100 });
    if (!b) throw new Error('webp');
    return new Blob([b as Uint8Array<ArrayBuffer>], { type: 'image/webp' });
  };
}

const letras = (b: Uint8Array, en: number) => String.fromCharCode(...b.subarray(en, en + 4));
const tres = (b: Uint8Array, en: number) => b[en] | (b[en + 1] << 8) | (b[en + 2] << 16);
