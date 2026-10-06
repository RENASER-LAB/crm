import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

/** Raíz del repositorio. RN_RAIZ la cambia (pruebas). */
export const raiz = () => (process.env.RN_RAIZ ? path.resolve(process.env.RN_RAIZ) : path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..'));

export function rutas(id: string) {
  const r = raiz();
  return {
    raiz: r,
    sitio: path.join(r, 'sitio'),
    eventos: path.join(r, 'sitio/src/eventos'),
    evento: path.join(r, 'sitio/src/eventos', id),
    trabajo: path.join(r, 'trabajo', id),
    salida: path.join(r, 'salida', id),
    zip: path.join(r, 'salida', `${id}.zip`),
    marca: path.join(r, 'marca'),
    marcaJson: path.join(r, 'marca/marca.json'),
    referenciasMarca: path.join(r, 'marca/referencias'),
    contratos: path.join(r, 'contratos'),
  };
}

/** ¿`hijo` está dentro de `padre` (o es el mismo)? Sin seguir enlaces. */
export const dentroDe = (padre: string, hijo: string) => {
  const rel = path.relative(path.resolve(padre), path.resolve(hijo));
  return rel === '' || (!rel.startsWith('..') && !path.isAbsolute(rel));
};

export const leerJson = <T = unknown>(f: string): T => JSON.parse(fs.readFileSync(f, 'utf8')) as T;
export const escribirJson = (f: string, v: unknown) => { fs.mkdirSync(path.dirname(f), { recursive: true }); fs.writeFileSync(f, JSON.stringify(v, null, 2) + '\n'); };

/** Chromium de Playwright: RN_CHROME, o el que ya está descargado en la máquina, o el por defecto de Playwright. */
export function rutaChrome(): string | undefined {
  if (process.env.RN_CHROME) return process.env.RN_CHROME;
  const local = path.join(process.env.HOME ?? '', '.cache/ms-playwright/chromium-1234/chrome-linux64/chrome');
  return fs.existsSync(local) ? local : undefined;
}

/**
 * tsx (esbuild) envuelve las funciones con nombre en `__name(...)`. Las funciones que se pasan a
 * page.evaluate corren en el navegador, donde ese ayudante no existe: lo definimos ahí.
 */
export const SCRIPT_NAME = 'window.__name = window.__name || function (f) { return f; };';
