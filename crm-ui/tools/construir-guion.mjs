#!/usr/bin/env node
/**
 * Compila el guion de registro de las landings a dos ficheros sueltos:
 *
 *   public/landing/registro.js   IIFE con el global `RenaserRegistro` (minificado)
 *   public/landing/registro.css  los estilos del formulario y del panel con el QR
 *
 * Los usan dos consumidores, y por eso viven aparte:
 *
 * - `tools/construir-landing.mjs` (`npm run landing`), que los incrusta en las landings del repo.
 * - El CRM, al montar el HTML final de una campaña: Angular copia `public/` al build, el
 *   Dockerfile mete el build en `src/main/resources/static/`, y el backend los lee del classpath
 *   (`static/landing/`) para incrustarlos en línea. El HTML final queda autónomo.
 *
 * La salida es determinista (sin fechas ni azar): dos compilaciones del mismo código dan los
 * mismos bytes, y así el HTML final de una versión aprobada se puede volver a descargar idéntico.
 *
 * Son artefactos generados, como `public/inscribirse/`: no se versionan (ver `.gitignore`).
 *
 * Uso:  npm run landing:guion
 */
import { build, transform } from 'esbuild';
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const AQUI = dirname(fileURLToPath(import.meta.url));
const SALIDA_GUION = resolve(AQUI, '../public/landing');
const RUTA_JS = join(SALIDA_GUION, 'registro.js');
const RUTA_CSS = join(SALIDA_GUION, 'registro.css');

const { outputFiles } = await build({
  entryPoints: [resolve(AQUI, '../src/landing/registro.ts')],
  bundle: true,
  minify: true,
  format: 'iife',
  globalName: 'RenaserRegistro',
  target: 'es2020',
  write: false,
  legalComments: 'none',
});
const guion = outputFiles[0].text;

const { code: estilos } = await transform(readFileSync(resolve(AQUI, '../src/landing/estilos.css'), 'utf8'), {
  loader: 'css',
  minify: true,
  legalComments: 'none',
});

mkdirSync(SALIDA_GUION, { recursive: true });
writeFileSync(RUTA_JS, guion);
writeFileSync(RUTA_CSS, estilos);

const kb = (texto) => (Buffer.byteLength(texto) / 1024).toFixed(1);
console.log(`✓ public/landing/registro.js   (${kb(guion)} kB)`);
console.log(`✓ public/landing/registro.css  (${kb(estilos)} kB)`);
