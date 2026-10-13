/**
 * Servidor local para la revisión: sirve salida/<id>/ (con gzip, como un hosting real) bajo un `base`
 * y hace de receptor falso de registros en /__receptor/registro y del CRM en /__receptor/crm/api/intake
 * (guarda lo que llega). Así la revisión nunca le escribe al CRM de verdad.
 */
import fs from 'node:fs';
import http from 'node:http';
import path from 'node:path';
import zlib from 'node:zlib';
import type { AddressInfo } from 'node:net';

const TIPOS: Record<string, string> = {
  '.html': 'text/html; charset=utf-8', '.css': 'text/css; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.mjs': 'text/javascript; charset=utf-8',
  '.json': 'application/json', '.svg': 'image/svg+xml', '.png': 'image/png', '.jpg': 'image/jpeg', '.jpeg': 'image/jpeg', '.webp': 'image/webp',
  '.avif': 'image/avif', '.gif': 'image/gif', '.ico': 'image/x-icon', '.woff2': 'font/woff2', '.woff': 'font/woff', '.mp4': 'video/mp4', '.ics': 'text/calendar', '.txt': 'text/plain; charset=utf-8',
};
const COMPRIMIBLE = /^(text\/|application\/json|image\/svg)/;

export interface Servidor {
  url: string;
  /** URL del receptor de registros. */
  receptor: string;
  recibidos: unknown[];
  /** Base del CRM falso: el registro va a <crm>/api/intake. */
  crm: string;
  recibidosCrm: unknown[];
  cerrar(): Promise<void>;
}

export async function servir(dir: () => string, base = '/'): Promise<Servidor> {
  const recibidos: unknown[] = [];
  const recibidosCrm: unknown[] = [];
  const b = base.endsWith('/') ? base : base + '/';
  const srv = http.createServer((req, res) => {
    const url = new URL(req.url ?? '/', 'http://x');
    const destino = url.pathname === '/__receptor/registro' ? recibidos : url.pathname === '/__receptor/crm/api/intake' ? recibidosCrm : null;
    if (destino) {
      res.setHeader('Access-Control-Allow-Origin', '*');
      res.setHeader('Access-Control-Allow-Methods', 'POST, OPTIONS');
      res.setHeader('Access-Control-Allow-Headers', 'content-type');
      if (req.method === 'OPTIONS') { res.writeHead(204).end(); return; }
      let cuerpo = '';
      req.on('data', c => (cuerpo += c));
      req.on('end', () => { try { destino.push(JSON.parse(cuerpo)); } catch { destino.push({ __invalido: cuerpo }); } res.writeHead(200, { 'content-type': 'application/json' }).end('{"ok":true}'); });
      return;
    }
    if (!url.pathname.startsWith(b)) { res.writeHead(404).end('fuera del base'); return; }
    let rel = decodeURIComponent(url.pathname.slice(b.length));
    let f = path.join(dir(), rel);
    if (!f.startsWith(path.resolve(dir()))) { res.writeHead(403).end(); return; }
    if (fs.existsSync(f) && fs.statSync(f).isDirectory()) f = path.join(f, 'index.html');
    if (!fs.existsSync(f)) { res.writeHead(404, { 'content-type': 'text/plain' }).end('no existe'); return; }
    const tipo = TIPOS[path.extname(f).toLowerCase()] ?? 'application/octet-stream';
    let datos = fs.readFileSync(f);
    const cab: Record<string, string> = { 'content-type': tipo, 'cache-control': 'no-store' };
    if (COMPRIMIBLE.test(tipo) && /gzip/.test(String(req.headers['accept-encoding'] ?? ''))) { datos = zlib.gzipSync(datos); cab['content-encoding'] = 'gzip'; }
    cab['content-length'] = String(datos.length);
    res.writeHead(200, cab).end(req.method === 'HEAD' ? undefined : datos);
  });
  await new Promise<void>(ok => srv.listen(0, '127.0.0.1', ok));
  const { port } = srv.address() as AddressInfo;
  return {
    url: `http://127.0.0.1:${port}${b}`,
    receptor: `http://127.0.0.1:${port}/__receptor/registro`,
    recibidos,
    crm: `http://127.0.0.1:${port}/__receptor/crm`,
    recibidosCrm,
    cerrar: () => new Promise(ok => srv.close(() => ok())),
  };
}
