// @ts-check
// Un build = un evento. EVENTO elige la carpeta de src/eventos/; RN_BASE es la ruta donde se va a servir.
import { defineConfig } from 'astro/config';
import tailwindcss from '@tailwindcss/vite';
import { anotarFuente } from './plugins/anotar-fuente.mjs';
import { existsSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const raiz = path.dirname(fileURLToPath(import.meta.url));
const EVENTO = process.env.EVENTO;
if (!EVENTO) throw new Error('Falta EVENTO. Ejemplo: EVENTO=ejemplo npm run dev');
const carpeta = path.join(raiz, 'src', 'eventos', EVENTO);
if (!existsSync(path.join(carpeta, 'evento.json'))) throw new Error(`No existe src/eventos/${EVENTO}/evento.json`);

let base = process.env.RN_BASE || '/';
if (!base.startsWith('/')) base = '/' + base;
if (!base.endsWith('/')) base += '/';

export default defineConfig({
  output: 'static',
  base,
  trailingSlash: 'always',
  build: { format: 'directory', assets: '_astro' },
  outDir: process.env.RN_OUT || path.join(raiz, 'dist', EVENTO),
  devToolbar: { enabled: false },
  vite: {
    // anotarFuente: marcas data-rn-src para el editor visual (exportar las quita de la salida).
    plugins: [anotarFuente({ carpeta }), tailwindcss()],
    resolve: {
      alias: {
        '@evento': carpeta,
        '@marca': path.join(raiz, '..', 'marca'),
        '@kit': path.join(raiz, 'src', 'kit'),
      },
    },
    define: {
      __RN_EVENTO__: JSON.stringify(EVENTO),
    },
    server: { fs: { allow: [path.join(raiz, '..')] } },
  },
});
