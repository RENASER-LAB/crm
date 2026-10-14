import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import http from 'node:http';
import { afterAll, beforeAll, beforeEach, describe, expect, it } from 'vitest';
import { bloquesLatinos, descargarFuentesMolde, familiasDelMolde, familiasDeUrls, fontFace, limpiarFamilia } from '../src/fuentes.ts';
import { aRgb, medirParecido } from '../src/revisar/molde.ts';
import { capturarReferencias } from '../src/referencias.ts';
import { prepararBrief } from '../src/brief.ts';
import { promptUsuario } from '../src/prompt.ts';
import { promptSistema } from '../src/disenar.ts';
import { briefBase, raizTemporal } from './ayuda.ts';

const CSS = `/* latin-ext */
@font-face { font-family: 'Host Grotesk'; font-style: normal; font-weight: 300 800; src: url(https://fonts.gstatic.com/s/x/ext.woff2) format('woff2'); }
/* latin */
@font-face { font-family: 'Host Grotesk'; font-style: normal; font-weight: 300 800; src: url(https://fonts.gstatic.com/s/x/latin.woff2) format('woff2'); }
/* latin */
@font-face { font-family: 'Host Grotesk'; font-style: italic; font-weight: 300 800; src: url(https://fonts.gstatic.com/s/x/italic.woff2) format('woff2'); }`;

/** fetch falso: Google Fonts solo conoce "Host Grotesk". */
const fetchFalso = (async (u: string | URL) => {
  const url = String(u);
  if (url.startsWith('https://fonts.googleapis.com/css2')) return url.includes('Host+Grotesk') ? new Response(CSS) : new Response('no', { status: 400 });
  if (url.endsWith('latin.woff2')) return new Response(new Uint8Array([119, 79, 70, 50]));
  return new Response('', { status: 404 });
}) as typeof fetch;

describe('fuentes del molde', () => {
  it('limpia los nombres que deja next/font y descarta las del sistema', () => {
    expect(limpiarFamilia('__Host_Grotesk_5f8e3a')).toBe('Host Grotesk');
    expect(limpiarFamilia('"Host Grotesk Fallback"')).toBe('Host Grotesk');
    expect(familiasDeUrls(['https://fonts.googleapis.com/css2?family=Inter+Tight:wght@400&family=Poppins'])).toEqual(['Inter Tight', 'Poppins']);
    expect(familiasDelMolde({ familias: ['Arial', 'Host Grotesk'], escala: { h1: { familia: '__Host_Grotesk_5f8e3a' } } })).toEqual(['Host Grotesk']);
  });
  it('toma solo el woff2 latino de estilo normal', () => {
    expect(bloquesLatinos(CSS)).toEqual([{ url: 'https://fonts.gstatic.com/s/x/latin.woff2', peso: '300 800', estilo: 'normal' }]);
  });
  it('descarga la de Google Fonts y sugiere otra para la comercial', async () => {
    const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'rn-fuentes-'));
    const r = await descargarFuentesMolde(['Host Grotesk', 'Neue Montreal'], dir, fetchFalso);
    expect(r[0]).toMatchObject({ familia: 'Host Grotesk', enGoogle: true, archivos: [{ archivo: 'fuentes/host-grotesk-300-800.woff2', peso: '300 800' }] });
    expect(fs.existsSync(path.join(dir, 'fuentes/host-grotesk-300-800.woff2'))).toBe(true);
    expect(r[1]).toMatchObject({ familia: 'Neue Montreal', enGoogle: false, sugerencia: 'Host Grotesk' });
    expect(fontFace(r[0])[0]).toContain('url("./fuentes/host-grotesk-300-800.woff2")');
  });
});

describe('parecido con el molde', () => {
  const molde = { familias: ['Host Grotesk'], colores_fondo: ['rgb(7, 7, 7)', 'degradado linear-gradient(100deg, rgb(244, 112, 15), rgb(226, 24, 12))', 'rgb(22, 22, 22)'], secciones: new Array(9).fill({}) };
  it('lee colores sueltos y el primero de un degradado', () => {
    expect(aRgb('rgba(255, 91, 26, 0.5)')).toEqual([255, 91, 26]);
    expect(aRgb('degradado linear-gradient(100deg, rgb(244, 112, 15) 0%)')).toEqual([244, 112, 15]);
  });
  it('aprueba una página con la misma fuente, la paleta y las secciones parecidas', () => {
    const r = medirParecido(molde, { familias: ['Host Grotesk'], colores_fondo: ['rgb(7, 7, 7)', 'rgb(240, 110, 20)', 'rgb(21, 21, 21)'], secciones: new Array(8).fill({}) });
    expect(r.ok).toBe(true);
    expect(r.detalle).toMatch(/tipografía: Host Grotesk en el molde, Host Grotesk en tu página ✓/);
  });
  it('avisa cuando cambia la fuente o faltan secciones', () => {
    const r = medirParecido(molde, { familias: ['Georgia'], colores_fondo: ['rgb(250, 240, 220)'], secciones: new Array(3).fill({}) });
    expect(r.ok).toBe(false);
    expect(r.detalle).toMatch(/✗/);
  });
});

describe('prompt con molde', () => {
  beforeEach(() => { raizTemporal(); });
  it('con molde manda replicar, pasa la ficha y las fuentes, y no pide "no repetir"', () => {
    const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'rn-molde-'));
    const fichaMolde = path.join(dir, 'ficha-molde.json');
    fs.writeFileSync(fichaMolde, JSON.stringify({ alto_total: 15600, secciones: [{ tipo: 'portada', alto: 900, titulo: 'Visualise', fondo: 'degradado x', columnas: 1, imagenes: 1, palabras: 20, alineacion: 'left' }], escala: { h1: { familia: 'Host Grotesk', tamano: '120px', peso: '400', interlineado: '108px', espaciado: 'normal', mayusculas: false }, h2: null, h3: null, cuerpo: null }, familias: ['Host Grotesk'], colores_fondo: ['rgb(7, 7, 7)'], colores_texto: [], radios: ['18px'], tinte_fotos: ['img: filter grayscale(1), mix-blend-mode multiply'], botones: [] }));
    const prep = prepararBrief(briefBase({ referencias: [{ url: 'https://molde.com', modo: 'modelo' }] }));
    const p = promptUsuario({
      prep, medios: [], temaAnterior: '/repo/sitio/src/eventos/otro/tema.css', hayEjemplo: false,
      referencias: [{ url: 'https://molde.com', modo: 'modelo', propia: false, deMarca: false, carpeta: dir, capturas: [path.join(dir, 'mosaico-movil-1.jpg')], ficha: null, fichaMolde, pantallas: { movil: [], escritorio: [] } }],
      fuentesMolde: [{ familia: 'Host Grotesk', enGoogle: true, archivos: [{ archivo: 'fuentes/host-grotesk-300-800.woff2', peso: '300 800', estilo: 'normal' }] }],
    });
    expect(p).toContain('## Molde: la página tiene que parecerse a esta');
    expect(p).toContain('https://molde.com');
    expect(p).toContain('1. portada — «Visualise»');
    expect(p).toContain('h1: Host Grotesk 120px');
    expect(p).toContain('@font-face { font-family: "Host Grotesk"; src: url("./fuentes/host-grotesk-300-800.woff2")');
    expect(p).toContain('comparacion-movil.jpg');
    expect(p).not.toContain('no repetirlo');
  });
  it('el prompt de sistema explica qué hacer con un molde', () => {
    const s = promptSistema();
    for (const frase of ['Cuando hay un molde', 'mix-blend-mode: screen', 'comparacion-movil.jpg', 'Sin molde: un diseño nuevo']) expect(s).toContain(frase);
  });
});

describe('captura pantalla por pantalla', () => {
  // Página que, como las plantillas animadas, solo muestra cada bloque cuando entra en pantalla al bajar.
  const HTML = `<!doctype html><html><head><meta name="viewport" content="width=device-width"><style>
    body{margin:0;font-family:sans-serif;background:#070707;color:#fff}
    section{height:900px;display:grid;place-items:center;font-size:48px}
    .oculto{opacity:0;transition:opacity .2s}.visto{opacity:1}
    section:nth-child(odd){background:rgb(244,112,15)}</style></head><body>
    <section><h1>Portada</h1></section><section class="oculto"><h2>Dos</h2></section><section class="oculto"><h2>Tres</h2></section>
    <script>const io=new IntersectionObserver(es=>es.forEach(e=>e.isIntersecting&&e.target.classList.add('visto')));document.querySelectorAll('.oculto').forEach(s=>io.observe(s));</script>
    </body></html>`;
  let servidor: http.Server, url = '';
  beforeAll(async () => {
    servidor = http.createServer((_q, r) => { r.setHeader('content-type', 'text/html'); r.end(HTML); });
    await new Promise<void>(ok => servidor.listen(0, '127.0.0.1', ok));
    url = `http://127.0.0.1:${(servidor.address() as { port: number }).port}/`;
  });
  afterAll(() => servidor.close());
  it('deja mosaicos, la ficha del molde y las pantallas sueltas para comparar', async () => {
    const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'rn-capturas-'));
    const avisos: string[] = [];
    const [ref] = await capturarReferencias([{ url, modo: 'modelo' }], dir, [], avisos);
    expect(avisos).toEqual([]);
    expect(ref.modo).toBe('modelo');
    expect(ref.capturas.some(c => /mosaico-movil-1\.jpg$/.test(c))).toBe(true);
    expect(ref.capturas.some(c => /mosaico-escritorio-1\.jpg$/.test(c))).toBe(true);
    expect(ref.pantallas!.escritorio.length).toBeGreaterThanOrEqual(3);
    const ficha = JSON.parse(fs.readFileSync(ref.fichaMolde!, 'utf8'));
    expect(ficha.secciones.map((s: { tipo: string }) => s.tipo)[0]).toBe('portada');
    expect(ficha.secciones.length).toBe(3);
    expect(ficha.escala.h1.tamano).toBe('96px'); // 2em sobre los 48px de la sección
    // La tercera pantalla quedó revelada: no es un bloque negro.
    const { default: sharp } = await import('sharp');
    const stats = await sharp(ref.pantallas!.escritorio[2]).stats();
    expect(stats.channels[0].mean).toBeGreaterThan(150);
  }, 120_000);
});
