/** Rutas de disco y utilidades de archivos. Todo cuelga de la raíz del repositorio. */
import { promises as fs } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

export interface Rutas {
  raiz: string;
  marca: string;          // marca/marca.json
  fotosMarca: string;     // marca/fotos/
  cuestionarios: string;  // marca/cuestionarios/
  trabajo: string;        // trabajo/
  salida: string;         // salida/
  sitio: string;          // sitio/
  eventos: string;        // sitio/src/eventos/
}

export function rutasDesde(raiz: string): Rutas {
  return {
    raiz,
    marca: path.join(raiz, 'marca', 'marca.json'),
    fotosMarca: path.join(raiz, 'marca', 'fotos'),
    cuestionarios: path.join(raiz, 'marca', 'cuestionarios'),
    trabajo: path.join(raiz, 'trabajo'),
    salida: path.join(raiz, 'salida'),
    sitio: path.join(raiz, 'sitio'),
    eventos: path.join(raiz, 'sitio', 'src', 'eventos'),
  };
}

export const RAIZ_REPO = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', '..');

/** Id de evento válido (kebab-case). Evita rutas como "../". */
export const esSlug = (s: unknown): s is string => typeof s === 'string' && /^[a-z0-9]+(?:-[a-z0-9]+)*$/.test(s);
export const esIdSeguro = (s: unknown): s is string => typeof s === 'string' && /^[A-Za-z0-9_-]{1,80}$/.test(s);

export async function existe(p: string) { try { await fs.access(p); return true; } catch { return false; } }
export async function leerJSON<T = unknown>(p: string): Promise<T | null> {
  try { return JSON.parse(await fs.readFile(p, 'utf8')) as T; } catch { return null; }
}
export async function escribirJSON(p: string, datos: unknown) {
  await fs.mkdir(path.dirname(p), { recursive: true });
  const tmp = `${p}.${process.pid}.tmp`;
  await fs.writeFile(tmp, JSON.stringify(datos, null, 2) + '\n');
  await fs.rename(tmp, p);
}
/** `hijo` está dentro de `padre` (sin escaparse con ".."). */
export const dentroDe = (padre: string, hijo: string) => { const r = path.relative(padre, hijo); return !!r && !r.startsWith('..') && !path.isAbsolute(r); };

/** Nombre de archivo sin rutas ni caracteres raros. */
export const nombreSeguro = (n: string) => (path.basename(n).normalize('NFD').replace(/[̀-ͯ]/g, '').replace(/[^A-Za-z0-9._-]+/g, '-').replace(/^-+|-+$/g, '') || 'archivo').slice(0, 80);

export async function copiarCarpeta(origen: string, destino: string) {
  await fs.rm(destino, { recursive: true, force: true });
  await fs.mkdir(path.dirname(destino), { recursive: true });
  await fs.cp(origen, destino, { recursive: true });
}
