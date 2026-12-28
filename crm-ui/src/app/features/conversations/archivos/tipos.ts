import type { ClaseDeArchivo } from '../../../core/conversaciones/archivos-api';
import { VIDEO_NO_SIRVE } from '../presentacion';

/** Lo que se adjunta. Un sticker se manda desde su panel (spec 055). */
type ClaseAdjunta = Exclude<ClaseDeArchivo, 'sticker'>;

/**
 * Qué acepta WhatsApp y qué es de verdad cada archivo (spec 053). Se mira por sus bytes, como el servidor, para decirlo antes de subirlo y con
 * palabras de quien solo conoce WhatsApp. El servidor lo vuelve a comprobar todo.
 */
const MB = 1024 * 1024;
export const TOPE: Record<ClaseAdjunta, number> = { image: 5 * MB, video: 16 * MB, audio: 16 * MB, document: 100 * MB };
/** Una foto más grande que esto no se achica en el navegador: no cabría en la memoria de un celular. */
export const FOTO_IMPOSIBLE = 60 * MB;
export const MAX_ARCHIVOS = 10;
/** Letras del texto que acompaña a un archivo. */
export const MAX_PIE = 1024;
/** Puntos por lado de una foto. */
export const LADO_MAXIMO = 4096;

export type Reconocido =
  | { clase: ClaseAdjunta; tipo: string; /** Hay que rehacerla en JPEG para que WhatsApp la acepte. */ rehacer?: boolean }
  | { motivo: string };

const OFFICE: Record<string, string> = {
  docx: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
  xlsx: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
  pptx: 'application/vnd.openxmlformats-officedocument.presentationml.presentation',
};
const OFFICE_VIEJO: Record<string, string> = { doc: 'application/msword', xls: 'application/vnd.ms-excel', ppt: 'application/vnd.ms-powerpoint' };

const NO_ACEPTA = 'WhatsApp no acepta ese tipo de archivo. Puedes mandar fotos, videos MP4, audios, PDF, Word, Excel, PowerPoint o texto.';

export function extensionDe(nombre: string): string {
  return nombre.match(/\.([a-z0-9]{1,5})$/i)?.[1].toLowerCase() ?? '';
}

/** «830 KB», «4,2 MB». */
export function pesoLegible(bytes: number): string {
  if (bytes < 1000) return `${bytes} B`;
  if (bytes < MB) return `${Math.max(1, Math.round(bytes / 1024))} KB`;
  return `${(bytes / MB).toLocaleString('es-PE', { maximumFractionDigits: bytes < 10 * MB ? 1 : 0 })} MB`;
}

const ascii = (b: Uint8Array, desde: number, largo: number) => String.fromCharCode(...b.subarray(desde, desde + largo));

export async function reconocer(archivo: File): Promise<Reconocido> {
  if (!archivo.size) return { motivo: 'Está vacío.' };
  let b: Uint8Array;
  try {
    b = new Uint8Array(await archivo.slice(0, 4096).arrayBuffer());
  } catch {
    return { motivo: 'No se pudo abrir. Vuelve a elegirlo.' };
  }
  const r = await porBytes(archivo, b);
  if ('motivo' in r) return r;
  const tope = r.clase === 'image' ? FOTO_IMPOSIBLE : TOPE[r.clase];
  if (archivo.size <= tope) return r;
  const que = { image: 'fotos', video: 'videos', audio: 'audios', document: 'documentos' }[r.clase];
  return { motivo: `Pesa ${pesoLegible(archivo.size)} y WhatsApp acepta ${que} de hasta ${TOPE[r.clase] / MB} MB.${r.clase === 'video' ? ' Recórtalo o bájale la calidad.' : ''}` };
}

async function porBytes(archivo: File, b: Uint8Array): Promise<Reconocido> {
  const ext = extensionDe(archivo.name);
  if (b[0] === 0xff && b[1] === 0xd8 && b[2] === 0xff) return { clase: 'image', tipo: 'image/jpeg' };
  // WhatsApp solo acepta los PNG de 8 bits, RGB o RGBA; los demás se rehacen.
  if (ascii(b, 1, 3) === 'PNG') return { clase: 'image', tipo: 'image/png', rehacer: b[24] !== 8 || (b[25] !== 2 && b[25] !== 6) };
  if (ascii(b, 0, 4) === 'GIF8') return { motivo: 'WhatsApp no acepta GIF desde aquí. Elige una foto o un video.' };
  if (ascii(b, 4, 4) === 'ftyp') return cajas(archivo, ascii(b, 8, 4));
  if (ascii(b, 4, 4) === 'moov' || ascii(b, 4, 4) === 'wide') return { motivo: VIDEO_NO_SIRVE };
  if (ascii(b, 0, 4) === 'OggS') {
    return ascii(b, 27 + b[26], 8) === 'OpusHead' ? { clase: 'audio', tipo: 'audio/ogg' } : { motivo: 'WhatsApp solo acepta los audios OGG grabados con Opus. Guárdalo como MP3.' };
  }
  if (ascii(b, 0, 5) === '#!AMR') return { clase: 'audio', tipo: 'audio/amr' };
  if (b[0] === 0xff && (b[1] & 0xf6) === 0xf0) return { clase: 'audio', tipo: 'audio/aac' };
  if (ascii(b, 0, 3) === 'ID3' || (b[0] === 0xff && (b[1] & 0xe0) === 0xe0 && (b[1] & 0x06) === 0x02)) return { clase: 'audio', tipo: 'audio/mpeg' };
  if (ascii(b, 0, 1024).includes('%PDF-')) return { clase: 'document', tipo: 'application/pdf' };
  if (b[0] === 0x50 && b[1] === 0x4b && OFFICE[ext]) return { clase: 'document', tipo: OFFICE[ext] };
  if (b[0] === 0xd0 && b[1] === 0xcf && OFFICE_VIEJO[ext]) return { clase: 'document', tipo: OFFICE_VIEJO[ext] };
  if (ext === 'txt') {
    return b.every((c) => c >= 0x20 || c === 9 || c === 10 || c === 12 || c === 13) ? { clase: 'document', tipo: 'text/plain' } : { motivo: 'No parece un archivo de texto. Ábrelo y vuelve a guardarlo.' };
  }
  if (ascii(b, 0, 4) === 'RIFF' && ascii(b, 8, 4) === 'WAVE') return { motivo: 'WhatsApp no acepta audios WAV. Guárdalo como MP3.' };
  if (/^(webm|mkv|avi|mov|wmv|m4v|mpe?g)$/.test(ext) || archivo.type.startsWith('video/')) return { motivo: VIDEO_NO_SIRVE };
  // Una foto de otro tipo (WebP, BMP…) se rehace en JPEG. Un SVG no: puede llevar código dentro.
  if (archivo.type.startsWith('image/') && !archivo.type.includes('svg') && ext !== 'svg') return { clase: 'image', tipo: 'image/jpeg', rehacer: true };
  return { motivo: NO_ACEPTA };
}

/** MP4, 3GP, M4A, MOV, HEIC y AVIF son la misma caja: lo dicen su marca y los códecs de dentro. */
async function cajas(archivo: File, marca: string): Promise<Reconocido> {
  if (/^(heic|heix|hevc|heim|heis|mif1|msf1|avif|avis)$/.test(marca)) return { clase: 'image', tipo: 'image/jpeg', rehacer: true };
  if (marca.startsWith('qt')) return { motivo: VIDEO_NO_SIRVE };
  const { video, audio } = await pistas(archivo);
  if (!video.length) return audio.length && audio.every((c) => c === 'mp4a') ? { clase: 'audio', tipo: 'audio/mp4' } : { motivo: 'No se pudo leer. Puede estar dañado: vuelve a guardarlo.' };
  if (!video.every((c) => c.startsWith('avc')) || !audio.every((c) => c === 'mp4a')) return { motivo: VIDEO_NO_SIRVE };
  return { clase: 'video', tipo: marca.startsWith('3g') ? 'video/3gpp' : 'video/mp4' };
}

const DENTRO = new Set(['moov', 'trak', 'mdia', 'minf', 'stbl']);

/** El códec de cada pista, saltando de caja en caja: solo se lee el índice, no el video. */
async function pistas(archivo: Blob): Promise<{ video: string[]; audio: string[] }> {
  const r = { video: [] as string[], audio: [] as string[] };
  let clase = '', vistas = 0;
  const leer = async (en: number, largo: number) => new DataView(await archivo.slice(en, en + largo).arrayBuffer());
  const cuatro = (v: DataView, en: number) => (v.byteLength >= en + 4 ? String.fromCharCode(v.getUint8(en), v.getUint8(en + 1), v.getUint8(en + 2), v.getUint8(en + 3)) : '');
  const recorrer = async (desde: number, hasta: number, hondo: number): Promise<void> => {
    for (let pos = desde; pos + 8 <= hasta && ++vistas < 2000; ) {
      const v = await leer(pos, 32);
      let largo = v.getUint32(0), cabecera = 8;
      const tipo = cuatro(v, 4);
      if (largo === 1 && v.byteLength >= 16) {
        largo = Number(v.getBigUint64(8));
        cabecera = 16;
      } else if (largo === 0) largo = hasta - pos;
      if (largo < cabecera || largo > hasta - pos) return;
      if (DENTRO.has(tipo) && hondo < 6) await recorrer(pos + cabecera, pos + largo, hondo + 1);
      // Solo la de la pista: hay otras más adentro que nombran otra cosa.
      else if (tipo === 'hdlr' && hondo === 3) clase = cuatro(v, cabecera + 8);
      else if (tipo === 'stsd') (clase === 'vide' ? r.video : clase === 'soun' ? r.audio : []).push(cuatro(v, cabecera + 12));
      pos += largo;
    }
  };
  await recorrer(0, archivo.size, 0);
  return r;
}
