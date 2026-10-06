// Archivos del evento (src/eventos/<id>/medios/) y de la marca (marca/fotos/). Primero el evento.
import type { ImageMetadata } from 'astro';

const imgsEvento = import.meta.glob<{ default: ImageMetadata }>('@evento/medios/**/*.{jpg,jpeg,png,webp,avif,JPG,JPEG,PNG,WEBP}', { eager: true });
const vidsEvento = import.meta.glob<string>('@evento/medios/**/*.{mp4,webm,MP4}', { eager: true, query: '?url', import: 'default' });
const imgsMarca = import.meta.glob<{ default: ImageMetadata }>('@marca/fotos/**/*.{jpg,jpeg,png,webp,avif,JPG,JPEG,PNG,WEBP}', { eager: true });

const buscar = <T>(mapa: Record<string, T>, sufijo: string) => {
  const clave = Object.keys(mapa).find(k => k === sufijo || k.endsWith('/' + sufijo));
  return clave === undefined ? undefined : mapa[clave];
};

/** "kelin-1.webp" (del evento), "kelin/retrato.jpg" (de la marca) o "marca/fotos/kelin/retrato.jpg". */
export function medio(nombre: string): ImageMetadata | string {
  const limpio = nombre.replace(/^\.?\/?(medios\/)?/, '');
  const img = buscar(imgsEvento, `medios/${limpio}`);
  if (img) return img.default;
  const vid = buscar(vidsEvento, `medios/${limpio}`);
  if (vid) return vid;
  const deMarca = buscar(imgsMarca, `fotos/${limpio.replace(/^marca\/fotos\//, '')}`);
  if (deMarca) return deMarca.default;
  throw new Error(`\nNo existe el medio "${nombre}": no está en src/eventos/${__RN_EVENTO__}/medios/ ni en marca/fotos/.\n`);
}

export const existeMedio = (nombre: string) => { try { medio(nombre); return true; } catch { return false; } };

/** Nombres de las imágenes del evento que empiezan con un prefijo ("kelin-", "grupal-"), en orden. */
export function imagenesDelEvento(prefijo = ''): string[] {
  return Object.keys(imgsEvento).map(k => k.slice(k.lastIndexOf('/medios/') + 8)).filter(n => n.startsWith(prefijo)).sort((a, b) => a.localeCompare(b, 'es', { numeric: true }));
}

/** Nombres de los videos del evento, en orden. */
export function videosDelEvento(): string[] {
  return Object.keys(vidsEvento).map(k => k.slice(k.lastIndexOf('/medios/') + 8)).sort((a, b) => a.localeCompare(b, 'es', { numeric: true }));
}
