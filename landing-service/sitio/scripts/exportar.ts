// npm run exportar -- <evento> [--base /ruta/] [--pixel real|stub] [--registro-url URL] [--crm-url URL]
// Compila un solo evento y deja salida/<evento>/ (HTML listo para cualquier hosting), salida/<evento>.zip
// y salida/<evento>.json (cómo se exportó: lo leen `npm run ver`, el agente y el panel).
import { spawnSync } from 'node:child_process';
import { cpSync, existsSync, mkdirSync, readdirSync, readFileSync, rmSync, statSync, writeFileSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { zipSync } from 'fflate';
import { leerArgumentos, normalizarBase, quitarMarcas, salir } from './argumentos.ts';

const sitio = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const { posicionales, opciones } = leerArgumentos();
const id = posicionales[0] ?? salir('Falta el evento. Uso: npm run exportar -- <evento> [--base /ruta/] [--pixel real|stub] [--registro-url URL]');
if (!/^[a-z0-9]+(?:-[a-z0-9]+)*$/.test(id)) salir(`"${id}" no es un nombre de evento válido (minúsculas, números y guiones).`);
if (!existsSync(path.join(sitio, 'src', 'eventos', id, 'evento.json'))) salir(`No existe src/eventos/${id}/evento.json`);

const base = normalizarBase(opciones.base);
const pixel = opciones.pixel === 'real' ? 'real' : 'stub';
if (opciones.pixel && opciones.pixel !== 'real' && opciones.pixel !== 'stub') salir('--pixel solo acepta "real" o "stub".');
// Por defecto, la URL del evento (seguimiento.registro_url); --registro-url la pisa (vacía = modo demo).
let urlDelEvento = '';
try { urlDelEvento = JSON.parse(readFileSync(path.join(sitio, 'src', 'eventos', id, 'evento.json'), 'utf8'))?.seguimiento?.registro_url ?? ''; } catch { /* la validación completa la hace el build */ }
const registroUrl = typeof opciones['registro-url'] === 'string' ? opciones['registro-url'] : urlDelEvento;
if (registroUrl && !/^https?:\/\//.test(registroUrl)) salir('--registro-url tiene que empezar con http:// o https://');
// El CRM (registros a /api/intake): --crm-url, o RN_CRM_URL del entorno. Vacía = no se manda al CRM.
const crmUrl = (typeof opciones['crm-url'] === 'string' ? opciones['crm-url'] : process.env.RN_CRM_URL ?? '').replace(/\/+$/, '');
if (crmUrl && !/^https?:\/\//.test(crmUrl)) salir('--crm-url tiene que empezar con http:// o https://');

// --dist: otra carpeta de compilación (la del CRM no pisa la de dist/<id>, que usa el editor visual).
const dist = typeof opciones.dist === 'string' ? path.resolve(opciones.dist) : path.join(sitio, 'dist', id);
const raizSalida = path.resolve(typeof opciones.salida === 'string' ? opciones.salida : path.join(sitio, '..', 'salida'));
const destino = path.join(raizSalida, id);

console.log(`\n→ Compilando "${id}" (base ${base}, Pixel ${pixel}, registros ${registroUrl || 'modo demo'}${crmUrl ? `, CRM ${crmUrl}` : ''})\n`);
rmSync(dist, { recursive: true, force: true });
const r = spawnSync(process.execPath, [path.join(sitio, 'node_modules', 'astro', 'bin', 'astro.mjs'), 'build'], {
  cwd: sitio,
  stdio: 'inherit',
  env: { ...process.env, EVENTO: id, RN_BASE: base, RN_OUT: dist, PUBLIC_PIXEL_MODO: pixel, PUBLIC_REGISTRO_URL: registroUrl, PUBLIC_CRM_URL: crmUrl },
});
if (r.status !== 0) salir('La compilación falló: el motivo está arriba.');

rmSync(destino, { recursive: true, force: true });
mkdirSync(raizSalida, { recursive: true });
cpSync(dist, destino, { recursive: true });

const archivos: string[] = [];
const recorrer = (dir: string) => { for (const n of readdirSync(dir)) { const p = path.join(dir, n); statSync(p).isDirectory() ? recorrer(p) : archivos.push(p); } };
recorrer(destino);

// Las marcas del editor visual (data-rn-src, data-rn-medio) solo sirven en dist/: la salida va limpia.
for (const a of archivos.filter(a => a.endsWith('.html'))) {
  const html = readFileSync(a, 'utf8');
  const limpio = quitarMarcas(html);
  if (limpio !== html) writeFileSync(a, limpio);
}

// Astro copia a _astro/ los originales de las imágenes aunque las páginas solo usen sus versiones
// optimizadas (una foto de cámara pesa 15 MB). Se borra de _astro/ todo lo que ningún HTML, CSS o JS
// nombra, para que la carpeta y el zip pesen lo que de verdad se publica.
const textos = archivos.filter(a => /\.(html|css|js|mjs|json|svg|webmanifest)$/.test(a)).map(a => readFileSync(a, 'utf8')).join('\n');
const sinUso = archivos.filter(a => a.includes(`${path.sep}_astro${path.sep}`) && !/\.(css|js|mjs)$/.test(a) && !textos.includes(path.basename(a)));
for (const a of sinUso) rmSync(a);
if (sinUso.length) archivos.splice(0, archivos.length, ...archivos.filter(a => !sinUso.includes(a)));
const contenido: Record<string, Uint8Array> = {};
for (const a of archivos) contenido[`${id}/${path.relative(destino, a).split(path.sep).join('/')}`] = readFileSync(a);
const zip = path.join(raizSalida, `${id}.zip`);
writeFileSync(zip, zipSync(contenido, { level: 6 }));

const paginas = archivos.filter(a => a.endsWith('index.html')).map(a => path.relative(destino, path.dirname(a)).split(path.sep).join('/')).map(p => (p ? `/${p}/` : '/')).sort((a, b) => (a === '/' ? -1 : b === '/' ? 1 : a.localeCompare(b)));
const peso = archivos.reduce((n, a) => n + statSync(a).size, 0);
writeFileSync(path.join(raizSalida, `${id}.json`), JSON.stringify({ evento: id, base, pixel, registro_url: registroUrl || null, crm_url: crmUrl || null, exportado_en: new Date().toISOString(), paginas, carpeta: destino, zip }, null, 2) + '\n');

const mb = (n: number) => `${(n / 1024 / 1024).toFixed(2)} MB`;
console.log(`\n✓ Listo: ${destino}`);
console.log(`  Páginas: ${paginas.join('  ')}`);
console.log(`  Peso: ${mb(peso)} · zip: ${zip} (${mb(statSync(zip).size)})`);
console.log(`  Para mirarla: npm run ver -- ${id}\n`);
