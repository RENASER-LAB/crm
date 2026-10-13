// npm run ver -- <evento> [--puerto 4321] [--base /ruta/]
// Sirve salida/<evento>/ en local, en la misma ruta (base) con la que se exportó.
import { createReadStream, existsSync, readFileSync, statSync } from 'node:fs';
import { createServer } from 'node:http';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { leerArgumentos, normalizarBase, salir } from './argumentos.ts';

const sitio = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const { posicionales, opciones } = leerArgumentos();
const id = posicionales[0] ?? salir('Falta el evento. Uso: npm run ver -- <evento> [--puerto 4321]');
const raizSalida = path.resolve(typeof opciones.salida === 'string' ? opciones.salida : path.join(sitio, '..', 'salida'));
const carpeta = path.join(raizSalida, id);
if (!existsSync(path.join(carpeta, 'index.html'))) salir(`No existe ${carpeta}/index.html. Primero: npm run exportar -- ${id}`);
let base = '/';
try { base = JSON.parse(readFileSync(path.join(raizSalida, `${id}.json`), 'utf8')).base ?? '/'; } catch {}
if (opciones.base) base = normalizarBase(opciones.base);

const TIPOS: Record<string, string> = {
  '.html': 'text/html; charset=utf-8', '.css': 'text/css; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.json': 'application/json',
  '.webp': 'image/webp', '.avif': 'image/avif', '.jpg': 'image/jpeg', '.jpeg': 'image/jpeg', '.png': 'image/png', '.svg': 'image/svg+xml', '.gif': 'image/gif',
  '.mp4': 'video/mp4', '.webm': 'video/webm', '.woff2': 'font/woff2', '.woff': 'font/woff', '.ico': 'image/x-icon', '.ics': 'text/calendar', '.txt': 'text/plain; charset=utf-8',
};

const servidor = createServer((req, res) => {
  const url = new URL(req.url ?? '/', 'http://localhost');
  let ruta = decodeURIComponent(url.pathname);
  if (!ruta.startsWith(base)) {
    if (ruta === '/' || ruta + '/' === base) { res.writeHead(302, { Location: base }); return res.end(); }
    res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' }); return res.end(`No encontrado. La página está en ${base}`);
  }
  ruta = ruta.slice(base.length);
  let archivo = path.join(carpeta, ruta);
  if (!archivo.startsWith(carpeta)) { res.writeHead(403); return res.end(); }
  if (existsSync(archivo) && statSync(archivo).isDirectory()) {
    if (!url.pathname.endsWith('/')) { res.writeHead(301, { Location: url.pathname + '/' + url.search }); return res.end(); }
    archivo = path.join(archivo, 'index.html');
  }
  if (!existsSync(archivo)) { res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' }); return res.end('No encontrado'); }
  const tam = statSync(archivo).size;
  const tipo = TIPOS[path.extname(archivo).toLowerCase()] ?? 'application/octet-stream';
  const rango = req.headers.range?.match(/bytes=(\d*)-(\d*)/);
  if (rango) {
    const ini = rango[1] ? Number(rango[1]) : 0, fin = rango[2] ? Math.min(Number(rango[2]), tam - 1) : tam - 1;
    if (ini >= tam || ini > fin) { res.writeHead(416, { 'Content-Range': `bytes */${tam}` }); return res.end(); }
    res.writeHead(206, { 'Content-Type': tipo, 'Content-Length': fin - ini + 1, 'Content-Range': `bytes ${ini}-${fin}/${tam}`, 'Accept-Ranges': 'bytes' });
    return req.method === 'HEAD' ? res.end() : createReadStream(archivo, { start: ini, end: fin }).pipe(res);
  }
  res.writeHead(200, { 'Content-Type': tipo, 'Content-Length': tam, 'Accept-Ranges': 'bytes', 'Cache-Control': 'no-cache' });
  return req.method === 'HEAD' ? res.end() : createReadStream(archivo).pipe(res);
});

let puerto = Number(opciones.puerto ?? 4321);
const intentar = (intentos: number) => {
  servidor.once('error', (e: NodeJS.ErrnoException) => {
    if (e.code === 'EADDRINUSE' && intentos > 0 && !opciones.puerto) { puerto++; intentar(intentos - 1); } else salir(`No se pudo abrir el puerto ${puerto}: ${e.message}`);
  });
  servidor.listen(puerto, '127.0.0.1', () => console.log(`\n✓ ${id}: http://localhost:${puerto}${base}\n  (Ctrl+C para cerrar)\n`));
};
intentar(20);
