/**
 * Referencias visuales para el agente: siempre 3 de la marca (marca/referencias/) y, además, los links
 * del brief capturados con Playwright en celular (390) y escritorio (1440), cortados en mosaicos legibles.
 * De las páginas de terceros no se descarga nada: solo se sacan capturas y una ficha de estructura.
 */
import fs from 'node:fs';
import path from 'node:path';
import sharp from 'sharp';
import { chromium, type Browser, type Page } from 'playwright';
import { SCRIPT_NAME, rutaChrome, escribirJson, rutas } from './rutas.ts';

export interface Referencia {
  url: string | null;
  /** De la marca (marca/referencias/) o de un dominio propio: se pueden retomar sus frases. */
  propia: boolean;
  deMarca: boolean;
  carpeta: string;
  /** Mosaicos JPG, primero celular y después escritorio. */
  capturas: string[];
  ficha: string | null;
}

const ALTO_TRAMO = 1300;

/** Corta una captura de página completa en mosaicos de hasta `porFila` tramos lado a lado. */
export async function mosaicos(png: string, salidaBase: string, opciones: { ancho?: number; porFila?: number } = {}): Promise<string[]> {
  let img = sharp(png);
  const meta = await img.metadata();
  let ancho = meta.width ?? 390, alto = meta.height ?? ALTO_TRAMO;
  if (opciones.ancho && ancho > opciones.ancho) {
    const buf = await img.resize({ width: opciones.ancho }).png().toBuffer();
    img = sharp(buf); const m = await img.metadata(); ancho = m.width!; alto = m.height!;
  }
  const base = await img.png().toBuffer();
  const tramos: Buffer[] = [];
  for (let y = 0; y < alto && tramos.length < 24; y += ALTO_TRAMO) {
    tramos.push(await sharp(base).extract({ left: 0, top: y, width: ancho, height: Math.min(ALTO_TRAMO, alto - y) }).png().toBuffer());
  }
  const porFila = opciones.porFila ?? 4, sep = 10, salida: string[] = [];
  for (let g = 0; g < tramos.length; g += porFila) {
    const grupo = tramos.slice(g, g + porFila);
    const f = `${salidaBase}-${g / porFila + 1}.jpg`;
    await sharp({ create: { width: ancho * grupo.length + sep * (grupo.length - 1), height: ALTO_TRAMO, channels: 3, background: '#ffffff' } })
      .composite(grupo.map((b, i) => ({ input: b, left: i * (ancho + sep), top: 0 })))
      .jpeg({ quality: 72 }).toFile(f);
    salida.push(f);
  }
  return salida;
}

export async function bajarYVolver(page: Page) {
  const alto = await page.evaluate(() => document.body.scrollHeight);
  for (let y = 0; y < Math.min(alto, 30_000); y += 700) { await page.evaluate(v => window.scrollTo(0, v), y); await page.waitForTimeout(120); }
  await page.evaluate(() => window.scrollTo(0, 0));
  await page.waitForTimeout(800);
}

/** Ficha de estructura: tipografías, colores, títulos, campos, si usa canvas o video, y el texto si es propia. */
const extraerFicha = (page: Page, conTexto: boolean) => page.evaluate((conTexto) => {
  const txt = (el: Element) => ((el as HTMLElement).innerText || '').replace(/\s+/g, ' ').trim();
  const vis = (el: Element) => { const r = el.getBoundingClientRect(); const s = getComputedStyle(el); return r.width > 0 && r.height > 0 && s.visibility !== 'hidden' && s.display !== 'none'; };
  const cuenta = (o: Record<string, number>, k: string) => { o[k] = (o[k] || 0) + 1; };
  const fuentes: Record<string, number> = {}, colores: Record<string, number> = {};
  for (const el of Array.from(document.querySelectorAll('h1,h2,h3,p,a,button,span,li'))) {
    if (!vis(el)) continue; const s = getComputedStyle(el);
    cuenta(fuentes, s.fontFamily.split(',')[0].replace(/["']/g, ''));
    if (txt(el) && el.children.length === 0) cuenta(colores, 'texto ' + s.color);
    if (s.backgroundColor !== 'rgba(0, 0, 0, 0)') cuenta(colores, 'fondo ' + s.backgroundColor);
  }
  const top = (o: Record<string, number>, n: number) => Object.entries(o).sort((a, b) => b[1] - a[1]).slice(0, n).map(([k]) => k);
  return {
    titulo: document.title,
    titulos: Array.from(document.querySelectorAll('h1,h2,h3')).filter(vis).map(h => `${h.tagName}: ${txt(h).slice(0, 120)}`).slice(0, 60),
    tipografias: top(fuentes, 5),
    colores: top(colores, 6),
    campos: Array.from(document.querySelectorAll('input,select,textarea')).filter(e => (e as HTMLInputElement).type !== 'hidden').length,
    usa_canvas: document.querySelectorAll('canvas').length > 0,
    usa_video: document.querySelectorAll('video,iframe[src*="vimeo"],iframe[src*="youtube"]').length > 0,
    alto: document.body.scrollHeight,
    texto: conTexto ? txt(document.body).slice(0, 6000) : undefined,
  };
}, conTexto);

export const esPropia = (url: string, dominios: string[]) => {
  try { const h = new URL(url).hostname.replace(/^www\./, ''); return dominios.some(d => h === d || h.endsWith('.' + d)); } catch { return false; }
};

/** Elige 3 referencias de la marca: las que comparten palabras con la campaña y, si faltan, las más recientes. */
export function referenciasDeMarca(campana: string, n = 3): Referencia[] {
  const dir = rutas('x').referenciasMarca;
  if (!fs.existsSync(dir)) return [];
  const palabras = campana.normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase().split(/\W+/).filter(w => w.length > 4);
  const carpetas = fs.readdirSync(dir, { withFileTypes: true }).filter(d => d.isDirectory()).map(d => path.join(dir, d.name));
  const puntaje = (c: string) => palabras.filter(w => path.basename(c).includes(w.slice(0, 7))).length;
  const elegidas = carpetas
    .filter(c => fs.readdirSync(c).some(f => f.startsWith('mosaico-')))
    .sort((a, b) => puntaje(b) - puntaje(a) || fs.statSync(b).mtimeMs - fs.statSync(a).mtimeMs)
    .slice(0, n);
  return elegidas.map(c => ({
    url: `https://www.escuelarenaser.com/${path.basename(c)}`, propia: true, deMarca: true, carpeta: c,
    capturas: fs.readdirSync(c).filter(f => f.startsWith('mosaico-')).sort().map(f => path.join(c, f)),
    ficha: fs.existsSync(path.join(c, 'ficha.json')) ? path.join(c, 'ficha.json') : null,
  }));
}

/** Captura cada link en celular y escritorio. Si uno falla, se avisa y se sigue. */
export async function capturarReferencias(urls: string[], destino: string, dominiosPropios: string[], avisos: string[], signal?: AbortSignal): Promise<Referencia[]> {
  if (!urls.length) return [];
  fs.mkdirSync(destino, { recursive: true });
  let browser: Browser | null = null;
  const lista: Referencia[] = [];
  try {
    browser = await chromium.launch({ executablePath: rutaChrome() });
    for (const [i, url] of urls.entries()) {
      if (signal?.aborted) break;
      const carpeta = path.join(destino, String(i + 1));
      fs.mkdirSync(carpeta, { recursive: true });
      const propia = esPropia(url, dominiosPropios);
      try {
        const capturas: string[] = [];
        let ficha: unknown = null;
        for (const [modo, vp] of [['movil', { width: 390, height: 844 }], ['escritorio', { width: 1440, height: 900 }]] as const) {
          const ctx = await browser.newContext({ viewport: vp, isMobile: modo === 'movil', hasTouch: modo === 'movil', deviceScaleFactor: 1 });
          await ctx.addInitScript({ content: SCRIPT_NAME });
          const page = await ctx.newPage();
          try {
            await page.goto(url, { waitUntil: 'networkidle', timeout: 30_000 }).catch(async () => { await page.waitForTimeout(1000); });
            await page.waitForTimeout(2000);
            await bajarYVolver(page);
            const png = path.join(carpeta, `${modo}.png`);
            await page.screenshot({ path: png, fullPage: true, timeout: 30_000 });
            capturas.push(...await mosaicos(png, path.join(carpeta, `mosaico-${modo}`), modo === 'escritorio' ? { ancho: 720, porFila: 3 } : {}));
            fs.rmSync(png);
            if (modo === 'movil') ficha = { url, propia, ...(await extraerFicha(page, propia)) };
          } finally { await ctx.close(); }
        }
        const fFicha = path.join(carpeta, 'ficha.json');
        escribirJson(fFicha, ficha);
        lista.push({ url, propia, deMarca: false, carpeta, capturas, ficha: fFicha });
      } catch (e) {
        avisos.push(`No pudimos abrir la referencia ${url}: se siguió sin ella.`);
      }
    }
  } catch (e) {
    avisos.push(`No se pudo abrir el navegador para las referencias (${(e as Error).message.split('\n')[0]}).`);
  } finally { await browser?.close(); }
  return lista;
}
