import { LADO_MAXIMO, TOPE } from './tipos';

/** Una foto lista para WhatsApp: su contenido y sus medidas. */
export interface FotoLista {
  readonly contenido: Blob;
  readonly tipo: string;
  readonly ancho: number;
  readonly alto: number;
}

/** El navegador no sabe abrirla (un HEIC del iPhone, por ejemplo). */
export class FotoIlegible extends Error {}

/** Cuánto se achica en cada intento, hasta que pese lo que acepta WhatsApp. */
const INTENTOS: readonly [lado: number, calidad: number][] = [[LADO_MAXIMO, 0.9], [LADO_MAXIMO, 0.8], [3072, 0.8], [2048, 0.8], [1600, 0.7]];

/**
 * La misma foto si WhatsApp la acepta como está. Si pesa más de 5 MB, pasa de 4096 puntos por lado o es de otro tipo, se rehace en JPEG, derecha
 * (como la enseña el celular) y con fondo blanco donde era transparente.
 */
export async function prepararFoto(archivo: File, tipo: string, rehacer: boolean): Promise<FotoLista> {
  let mapa: ImageBitmap;
  try {
    mapa = await createImageBitmap(archivo, { imageOrientation: 'from-image' });
  } catch {
    throw new FotoIlegible();
  }
  try {
    const { width: ancho, height: alto } = mapa;
    if (!rehacer && archivo.size <= TOPE.image && Math.max(ancho, alto) <= LADO_MAXIMO && !(tipo === 'image/jpeg' && (await esDeImprenta(archivo)))) {
      return { contenido: archivo, tipo, ancho, alto };
    }
    for (const [lado, calidad] of INTENTOS) {
      const escala = Math.min(1, lado / Math.max(ancho, alto));
      const w = Math.max(1, Math.round(ancho * escala)), h = Math.max(1, Math.round(alto * escala));
      const lienzo = document.createElement('canvas');
      lienzo.width = w;
      lienzo.height = h;
      const c = lienzo.getContext('2d');
      if (!c) throw new FotoIlegible();
      c.fillStyle = '#fff';
      c.fillRect(0, 0, w, h);
      c.imageSmoothingQuality = 'high';
      c.drawImage(mapa, 0, 0, w, h);
      const contenido = await new Promise<Blob | null>((r) => lienzo.toBlob(r, 'image/jpeg', calidad));
      // Safari no suelta la memoria de un lienzo hasta que se vacía.
      lienzo.width = lienzo.height = 0;
      if (!contenido?.size) throw new FotoIlegible();
      if (contenido.size <= TOPE.image) return { contenido, tipo: 'image/jpeg', ancho: w, alto: h };
    }
    throw new FotoIlegible();
  } finally {
    mapa.close();
  }
}

/** Un JPEG con cuatro colores (CMYK) se ve en el navegador, pero WhatsApp no lo acepta. */
async function esDeImprenta(archivo: Blob): Promise<boolean> {
  for (let pos = 2, i = 0; i < 200; i++) {
    const b = new DataView(await archivo.slice(pos, pos + 12).arrayBuffer());
    if (b.byteLength < 12 || b.getUint8(0) !== 0xff) return false;
    const marca = b.getUint8(1);
    if (marca === 0xff) {
      pos++;
      continue;
    }
    if (marca >= 0xc0 && marca <= 0xcf && ![0xc4, 0xc8, 0xcc].includes(marca)) return b.getUint8(9) === 4;
    if (marca === 0xda) return false;
    pos += 2 + b.getUint16(2);
  }
  return false;
}
