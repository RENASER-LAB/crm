/**
 * De lo que graba el navegador (WebM con Opus) a lo que WhatsApp enseña como nota de voz (OGG con Opus). El sonido no se toca: se cambian los mismos
 * paquetes de caja, así que no hace falta ninguna librería ni convertir nada en el servidor.
 */

/** Las cajas de WebM en las que se entra; el resto se salta. */
const ABRE = new Set([0x18538067, 0x1f43b675, 0x1654ae6b, 0xae, 0xa0]);
const CABECERA = 0x63a2, BLOQUE_SIMPLE = 0xa3, BLOQUE = 0xa1;
const FRECUENCIA = 48_000;

export interface AudioOpus {
  /** `OpusHead`: canales, retardo inicial… */
  readonly cabecera: Uint8Array;
  readonly paquetes: readonly Uint8Array[];
}

/** Los paquetes de sonido de un WebM con una sola pista Opus. */
export function abrirWebm(b: Uint8Array): AudioOpus {
  let cabecera: Uint8Array | null = null;
  const paquetes: Uint8Array[] = [];
  let pos = 0;
  /** Un número de largo variable: los ceros de delante dicen cuántos bytes ocupa. */
  const numero = (conMarca: boolean): number => {
    const largo = Math.clz32(b[pos] ?? 0) - 23;
    if (largo > 8 || pos + largo > b.length) return Number.NaN;
    let n = conMarca ? b[pos] : b[pos] & (0xff >> largo);
    let todos = !conMarca && n === 0xff >> largo;
    for (let i = 1; i < largo; i++) {
      n = n * 256 + b[pos + i];
      todos &&= b[pos + i] === 0xff;
    }
    pos += largo;
    // Todo unos: no se sabía cuánto iba a medir (se estaba grabando).
    return todos ? Infinity : n;
  };
  while (pos < b.length) {
    const id = numero(true);
    const largo = numero(false);
    if (Number.isNaN(id) || Number.isNaN(largo)) break;
    if (ABRE.has(id)) continue;
    const fin = pos + largo;
    if (fin > b.length) break;
    if (id === CABECERA) cabecera = b.slice(pos, fin);
    else if (id === BLOQUE_SIMPLE || id === BLOQUE) {
      numero(false);
      const modo = b[pos + 2];
      if (modo & 0x06) throw new Error('Bloques agrupados');
      paquetes.push(b.slice(pos + 3, fin));
    }
    pos = fin;
  }
  if (!cabecera || texto(cabecera, 0, 8) !== 'OpusHead' || !paquetes.length) throw new Error('No es WebM con Opus');
  return { cabecera, paquetes };
}

/** Cuántas muestras de 48 kHz suena un paquete, por su primer byte. */
export function muestrasDe(paquete: Uint8Array): number {
  const toc = paquete[0] ?? 0;
  const modo = toc >> 3;
  const ms = modo < 12 ? [10, 20, 40, 60][modo & 3] : modo < 16 ? [10, 20][modo & 1] : [2.5, 5, 10, 20][modo & 3];
  const cuantos = [1, 2, 2, (paquete[1] ?? 0) & 0x3f][toc & 3];
  return (ms * cuantos * FRECUENCIA) / 1000;
}

const TABLA = Uint32Array.from({ length: 256 }, (_, i) => {
  let r = i << 24;
  for (let k = 0; k < 8; k++) r = r & 0x80000000 ? (r << 1) ^ 0x04c11db7 : r << 1;
  return r >>> 0;
});

function pagina(partes: readonly Uint8Array[], marca: number, muestras: number, serie: number, orden: number): Uint8Array<ArrayBuffer> {
  const tramos = partes.flatMap((p) => [...Array<number>(Math.floor(p.length / 255)).fill(255), p.length % 255]);
  const r = new Uint8Array(27 + tramos.length + partes.reduce((n, p) => n + p.length, 0));
  const v = new DataView(r.buffer);
  r.set([0x4f, 0x67, 0x67, 0x53, 0, marca]);
  v.setBigUint64(6, BigInt(muestras), true);
  v.setUint32(14, serie, true);
  v.setUint32(18, orden, true);
  r[26] = tramos.length;
  r.set(tramos, 27);
  let en = 27 + tramos.length;
  for (const p of partes) {
    r.set(p, en);
    en += p.length;
  }
  let suma = 0;
  for (const x of r) suma = ((suma << 8) ^ TABLA[((suma >>> 24) ^ x) & 0xff]) >>> 0;
  v.setUint32(22, suma, true);
  return r;
}

/** Un OGG con esos paquetes, en páginas de un segundo como mucho. */
export function armarOgg({ cabecera, paquetes }: AudioOpus, serie = crypto.getRandomValues(new Uint32Array(1))[0]): Blob {
  const quien = new TextEncoder().encode('renaser');
  const notas = new Uint8Array(16 + quien.length);
  notas.set(new TextEncoder().encode('OpusTags'));
  notas[8] = quien.length;
  notas.set(quien, 12);
  let orden = 0;
  const paginas = [pagina([cabecera], 2, 0, serie, orden++), pagina([notas], 0, 0, serie, orden++)];
  let total = 0, grupo: Uint8Array[] = [], tramos = 0, muestras = 0;
  const cerrar = (ultima: boolean) => {
    paginas.push(pagina(grupo, ultima ? 4 : 0, total, serie, orden++));
    grupo = [];
    tramos = muestras = 0;
  };
  for (const p of paquetes) {
    const ocupa = Math.floor(p.length / 255) + 1;
    if (grupo.length && (tramos + ocupa > 255 || muestras >= FRECUENCIA)) cerrar(false);
    grupo.push(p);
    tramos += ocupa;
    muestras += muestrasDe(p);
    total += muestrasDe(p);
  }
  cerrar(true);
  return new Blob(paginas, { type: 'audio/ogg' });
}

/** Los canales que dice la cabecera de un OGG con Opus; 0 si no lo es. */
export function canalesDeOgg(b: Uint8Array): number {
  const en = 27 + (b[26] ?? 0);
  return texto(b, 0, 4) === 'OggS' && texto(b, en, 8) === 'OpusHead' ? b[en + 9] : 0;
}

function texto(b: Uint8Array, desde: number, largo: number): string {
  return String.fromCharCode(...b.subarray(desde, desde + largo));
}
