#!/usr/bin/env node
/**
 * Sirve la compilación de producción con el service worker ACTIVO y hace de
 * proxy de /api al backend.
 *
 * Hace falta porque `ng serve` es una compilación de desarrollo y ahí el
 * service worker queda desactivado (`enabled: !isDevMode()`). Sin él, cerrar la
 * app sin red no vuelve a cargar, que es justo lo que promete la puerta. El
 * dispositivo de la puerta tiene que correr esto, no `ng serve`.
 *
 * Uso:
 *   npm run build && npm run servir:prod
 *   PUERTO=4300 API=http://localhost:8080 npm run servir:prod
 *
 * localhost cuenta como contexto seguro, así que el service worker y la cámara
 * funcionan sobre http sin certificado. Desde otro dispositivo haría falta https.
 */
import { createServer, request as pedir } from 'node:http';
import { createReadStream, statSync } from 'node:fs';
import { extname, join, normalize } from 'node:path';
import { fileURLToPath } from 'node:url';
import { dirname } from 'node:path';

const AQUI = dirname(fileURLToPath(import.meta.url));
const RAIZ = join(AQUI, '..', 'dist', 'crm-ui', 'browser');
const PUERTO = Number(process.env.PUERTO ?? 4300);
const API = new URL(process.env.API ?? 'http://localhost:8080');

const TIPOS = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.webmanifest': 'application/manifest+json; charset=utf-8',
  '.woff2': 'font/woff2',
  '.png': 'image/png',
  '.svg': 'image/svg+xml',
  '.ico': 'image/x-icon',
};

function servirArchivo(res, ruta) {
  const tipo = TIPOS[extname(ruta)] ?? 'application/octet-stream';
  // El service worker y su manifiesto nunca se cachean en el navegador, o una
  // versión vieja se queda pegada y no hay forma de actualizar la puerta.
  const noCachear = /ngsw(-worker)?\.(js|json)$/.test(ruta) || ruta.endsWith('index.html');
  res.writeHead(200, {
    'Content-Type': tipo,
    'Cache-Control': noCachear ? 'no-cache, no-store, must-revalidate' : 'public, max-age=3600',
    'Service-Worker-Allowed': '/',
  });
  createReadStream(ruta).pipe(res);
}

createServer((req, res) => {
  const url = new URL(req.url ?? '/', `http://localhost:${PUERTO}`);

  if (url.pathname.startsWith('/api/')) {
    const salida = pedir(
      { hostname: API.hostname, port: API.port, path: req.url, method: req.method, headers: { ...req.headers, host: API.host } },
      (respuesta) => {
        res.writeHead(respuesta.statusCode ?? 502, respuesta.headers);
        respuesta.pipe(res);
      },
    );
    salida.on('error', () => {
      res.writeHead(502, { 'Content-Type': 'application/json' });
      res.end(JSON.stringify({ error: `No se pudo hablar con el backend en ${API.origin}` }));
    });
    req.pipe(salida);
    return;
  }

  const relativa = normalize(decodeURIComponent(url.pathname)).replace(/^(\.\.[/\\])+/, '');
  const candidata = join(RAIZ, relativa);

  try {
    if (statSync(candidata).isFile()) return servirArchivo(res, candidata);
  } catch {
    /* no existe: se cae al index para que enrute Angular */
  }

  try {
    return servirArchivo(res, join(RAIZ, 'index.html'));
  } catch {
    res.writeHead(500, { 'Content-Type': 'text/plain; charset=utf-8' });
    res.end('Falta la compilación. Corre primero: npm run build');
  }
}).listen(PUERTO, () => {
  console.log(`\nProducción servida en http://localhost:${PUERTO}`);
  console.log(`  service worker ACTIVO · /api → ${API.origin}\n`);
});
