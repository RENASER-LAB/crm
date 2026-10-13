/**
 * Hoja de contactos: todas las fotos del evento en una sola imagen chica, con el nombre que se usa en
 * <Imagen src="…"> debajo de cada una. El agente la mira una vez en vez de abrir cada foto a tamaño
 * completo (cada imagen abierta se vuelve a leer en todos los turnos que siguen).
 */
import fs from 'node:fs';
import path from 'node:path';
import sharp from 'sharp';

export interface FotoHoja {
  archivo: string;
  /** Lo que va en src de <Imagen>. */
  nombre: string;
  /** Segunda línea: de quién es. La hoja le suma el tamaño. */
  detalle: string;
}

const ANCHO = 220, ALTO = 275, PIE = 36, MARGEN = 10, COLUMNAS = 4;
export const MAX_FOTOS_HOJA = 16;

const escapar = (s: string) => s.replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]!));
const recortar = (s: string, n: number) => (s.length > n ? `${s.slice(0, n - 1)}…` : s);

const pie = (f: FotoHoja) => Buffer.from(`<svg xmlns="http://www.w3.org/2000/svg" width="${ANCHO}" height="${PIE}">
  <text x="3" y="14" font-family="DejaVu Sans, sans-serif" font-size="12" fill="#ffffff">${escapar(recortar(f.nombre, 32))}</text>
  <text x="3" y="30" font-family="DejaVu Sans, sans-serif" font-size="11" fill="#a8a8a8">${escapar(recortar(f.detalle, 36))}</text>
</svg>`);

/** Arma la hoja en `destino` (JPEG). Devuelve la ruta, o null si no hay ninguna foto que se pueda leer. */
export async function hojaDeFotos(fotos: FotoHoja[], destino: string): Promise<string | null> {
  const miniaturas: { foto: FotoHoja; datos: Buffer }[] = [];
  for (const foto of fotos) {
    if (miniaturas.length >= MAX_FOTOS_HOJA) break;
    if (!fs.existsSync(foto.archivo)) continue;
    try {
      const meta = await sharp(foto.archivo).metadata();
      const [w, h] = (meta.orientation ?? 1) >= 5 ? [meta.height, meta.width] : [meta.width, meta.height];
      const datos = await sharp(foto.archivo).rotate().resize(ANCHO, ALTO, { fit: 'contain', background: '#1c1c1c' }).toBuffer();
      miniaturas.push({ foto: { ...foto, detalle: `${foto.detalle} · ${w}×${h}` }, datos });
    } catch { /* no es una imagen: se salta */ }
  }
  if (!miniaturas.length) return null;
  const columnas = Math.min(COLUMNAS, miniaturas.length), filas = Math.ceil(miniaturas.length / COLUMNAS);
  const capas = miniaturas.flatMap((m, i) => {
    const left = MARGEN + (i % COLUMNAS) * (ANCHO + MARGEN), top = MARGEN + Math.floor(i / COLUMNAS) * (ALTO + PIE + MARGEN);
    return [{ input: m.datos, left, top }, { input: pie(m.foto), left, top: top + ALTO + 2 }];
  });
  fs.mkdirSync(path.dirname(destino), { recursive: true });
  await sharp({ create: { width: MARGEN + columnas * (ANCHO + MARGEN), height: MARGEN + filas * (ALTO + PIE + MARGEN), channels: 3, background: '#0b0b0b' } })
    .composite(capas).jpeg({ quality: 72 }).toFile(destino);
  return destino;
}
