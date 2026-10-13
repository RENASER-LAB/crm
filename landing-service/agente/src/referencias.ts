/**
 * Referencias visuales para el agente: siempre 3 de la marca (marca/referencias/) y, además, los links
 * del brief capturados con Playwright en celular (390×844) y escritorio (1440×900).
 *
 * Se captura **pantalla por pantalla**, bajando de a poco con la rueda y esperando cada animación: las
 * plantillas animadas (21st.dev, GSAP) muestran su contenido al hacer scroll, y una captura de página
 * completa las deja con bloques negros. Las pantallas se arman en mosaicos legibles.
 *
 * Una de las referencias puede ser el **molde** ("Que se parezca a esta"): además se guarda una ficha
 * detallada (secciones, escala tipográfica, fuentes, colores, radios, tinte de fotos, botones) y las
 * primeras pantallas sueltas para el montaje de comparación de la revisión.
 * De las páginas de terceros no se descarga nada más que eso (las fuentes del molde las baja fuentes.ts
 * desde Google Fonts, nunca desde la página).
 */
import fs from 'node:fs';
import path from 'node:path';
import sharp from 'sharp';
import { chromium, type Browser, type Page } from 'playwright';
import { SCRIPT_NAME, rutaChrome, escribirJson, rutas } from './rutas.ts';

export interface Referencia {
  url: string | null;
  /** "modelo" = molde: la página tiene que parecerse a esta. Las de la marca son siempre inspiración. */
  modo?: 'inspiracion' | 'modelo';
  /** De la marca (marca/referencias/) o de un dominio propio: se pueden retomar sus frases. */
  propia: boolean;
  deMarca: boolean;
  carpeta: string;
  /** Mosaicos JPG, primero celular y después escritorio. */
  capturas: string[];
  ficha: string | null;
  /** Solo el molde: pantallas sueltas (JPG) para el montaje de comparación, por modo. */
  pantallas?: { movil: string[]; escritorio: string[] };
  /** Solo el molde: ficha detallada (FichaMolde). */
  fichaMolde?: string;
}

export const VIEWPORTS = { movil: { width: 390, height: 844 }, escritorio: { width: 1440, height: 900 } } as const;
export type Modo = keyof typeof VIEWPORTS;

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
    url: `https://www.escuelarenaser.com/${path.basename(c)}`, modo: 'inspiracion' as const, propia: true, deMarca: true, carpeta: c,
    capturas: fs.readdirSync(c).filter(f => f.startsWith('mosaico-')).sort().map(f => path.join(c, f)),
    ficha: fs.existsSync(path.join(c, 'ficha.json')) ? path.join(c, 'ficha.json') : null,
  }));
}

/**
 * Captura pantalla por pantalla: baja con la rueda de a 150 px (las animaciones de scroll se disparan
 * con eventos de rueda, no con un salto) y espera a que cada pantalla se asiente antes de capturarla.
 * La altura se vuelve a medir en cada vuelta, porque las páginas con carga diferida crecen al bajar.
 */
export async function capturarPantallas(page: Page, vp: { width: number; height: number }, salidaBase: string, max = 16): Promise<string[]> {
  const archivos: string[] = [];
  await page.mouse.move(vp.width / 2, vp.height / 2).catch(() => undefined);
  for (let n = 0, y = 0; n < max; n++, y += vp.height) {
    const total = await page.evaluate(() => document.documentElement.scrollHeight);
    if (y >= total) break;
    const actual = await page.evaluate(() => window.scrollY);
    for (let s = actual; s < y - 150; s += 150) { await page.mouse.wheel(0, 150).catch(() => undefined); await page.waitForTimeout(60); }
    await page.evaluate(v => window.scrollTo(0, v), y);
    await page.waitForTimeout(1100);
    const f = `${salidaBase}-${String(n + 1).padStart(2, '0')}.png`;
    await page.screenshot({ path: f, timeout: 30_000 });
    archivos.push(f);
  }
  await page.evaluate(() => window.scrollTo(0, 0));
  return archivos;
}

/** Arma mosaicos con las pantallas: 5 por imagen en celular y 4 (2×2, a la mitad) en escritorio. */
export async function mosaicoDePantallas(pantallas: string[], salidaBase: string, modo: Modo): Promise<string[]> {
  const escala = modo === 'escritorio' ? 0.5 : 1, cols = modo === 'escritorio' ? 2 : 5, porImagen = modo === 'escritorio' ? 4 : 5, sep = 8;
  const w = Math.round(VIEWPORTS[modo].width * escala), h = Math.round(VIEWPORTS[modo].height * escala);
  const salida: string[] = [];
  for (let g = 0; g < pantallas.length; g += porImagen) {
    const grupo = pantallas.slice(g, g + porImagen);
    const filas = Math.ceil(grupo.length / cols), columnas = Math.min(cols, grupo.length);
    const piezas = await Promise.all(grupo.map(f => sharp(f).resize({ width: w, height: h, fit: 'cover', position: 'top' }).png().toBuffer()));
    const f = `${salidaBase}-${g / porImagen + 1}.jpg`;
    await sharp({ create: { width: w * columnas + sep * (columnas - 1), height: h * filas + sep * (filas - 1), channels: 3, background: '#ffffff' } })
      .composite(piezas.map((b, i) => ({ input: b, left: (i % cols) * (w + sep), top: Math.floor(i / cols) * (h + sep) })))
      .jpeg({ quality: 72 }).toFile(f);
    salida.push(f);
  }
  return salida;
}

/** Ficha detallada del molde, sacada en escritorio. Ver FichaMolde en el prompt. */
export interface FichaMolde {
  url: string;
  alto_total: number;
  secciones: { tipo: string; alto: number; titulo: string; fondo: string; columnas: number; imagenes: number; palabras: number; alineacion: string }[];
  escala: Record<'h1' | 'h2' | 'h3' | 'cuerpo', { tamano: string; peso: string; interlineado: string; espaciado: string; familia: string; mayusculas: boolean } | null>;
  familias: string[];
  colores_fondo: string[];
  colores_texto: string[];
  radios: string[];
  tinte_fotos: string[];
  botones: { texto: string; fondo: string; color: string; radio: string; relleno: string; borde: string }[];
  fuentes_cargadas: string[];
}

export const extraerFichaMolde = (page: Page) => page.evaluate(() => {
  const vis = (el: Element) => { const r = el.getBoundingClientRect(); const s = getComputedStyle(el); return r.width > 0 && r.height > 0 && s.visibility !== 'hidden' && s.display !== 'none' && Number(s.opacity) > 0.05; };
  const txt = (el: Element) => ((el as HTMLElement).innerText || '').replace(/\s+/g, ' ').trim();
  const suma = (o: Record<string, number>, k: string, v = 1) => { o[k] = (o[k] || 0) + v; };
  const top = (o: Record<string, number>, n: number) => Object.entries(o).sort((a, b) => b[1] - a[1]).slice(0, n).map(([k]) => k);
  const transparente = (c: string) => c === 'transparent' || /rgba\([^)]*,\s*0\)$/.test(c);
  const vw = window.innerWidth, altoTotal = document.documentElement.scrollHeight;
  const familia = (s: CSSStyleDeclaration) => s.fontFamily.split(',')[0].replace(/["']/g, '').trim();

  // Secciones: se baja por los envoltorios de un solo hijo grande y se toman los bloques anchos.
  let cont: Element = document.body;
  for (let i = 0; i < 8; i++) {
    const grandes = Array.from(cont.children).filter(vis).filter(h => h.getBoundingClientRect().height > 120);
    if (grandes.length === 1 && grandes[0].getBoundingClientRect().height > altoTotal * 0.6) cont = grandes[0]; else break;
  }
  const fondoDe = (el: Element): string => {
    const cola = [el, ...Array.from(el.children).slice(0, 4)];
    for (const x of cola) {
      const s = getComputedStyle(x);
      if (s.backgroundImage && s.backgroundImage !== 'none') return s.backgroundImage.includes('gradient') ? `degradado ${s.backgroundImage.slice(0, 140)}` : 'imagen de fondo';
      if (!transparente(s.backgroundColor)) return s.backgroundColor;
    }
    return 'transparente';
  };
  const columnasDe = (el: Element) => {
    let max = 1; const anchoBloque = el.getBoundingClientRect().width;
    const nodos = Array.from(el.querySelectorAll('*')).slice(0, 400);
    for (const n of nodos) {
      const hijos = Array.from(n.children).filter(vis).filter(h => h.getBoundingClientRect().width > anchoBloque * 0.15);
      if (hijos.length < 2) continue;
      const t0 = hijos[0].getBoundingClientRect().top;
      const enFila = hijos.filter(h => Math.abs(h.getBoundingClientRect().top - t0) < 24).length;
      max = Math.max(max, enFila);
    }
    return max;
  };
  const bloques = Array.from(cont.children).filter(vis).filter(h => { const r = h.getBoundingClientRect(); return r.height > 120 && r.width > vw * 0.6; });
  const secciones = bloques.slice(0, 30).map(b => {
    const r = b.getBoundingClientRect();
    const columnas = columnasDe(b);
    const imagenes = Array.from(b.querySelectorAll('img, picture, video, canvas')).filter(vis).filter(m => { const q = m.getBoundingClientRect(); return q.width * q.height > r.width * r.height * 0.03; }).length;
    const horizontal = Array.from(b.querySelectorAll('*')).slice(0, 300).some(x => (x as HTMLElement).scrollWidth > (x as HTMLElement).clientWidth + 40 && getComputedStyle(x).overflowX !== 'visible');
    const h = b.querySelector('h1, h2, h3');
    const alineacion = h ? getComputedStyle(h).textAlign : 'start';
    const tipo = b.querySelector('h1') ? 'portada' : horizontal ? 'carrusel horizontal' : b.querySelector('details, [aria-expanded]') ? 'acordeón' : columnas >= 3 ? `${columnas} columnas` : imagenes && columnas === 2 ? 'texto + imagen' : b.querySelectorAll('li').length >= 3 ? 'lista' : b.tagName === 'FOOTER' ? 'cierre / pie' : 'bloque de texto';
    return { tipo, alto: Math.round(r.height), titulo: h ? txt(h).slice(0, 90) : '', fondo: fondoDe(b), columnas, imagenes, palabras: txt(b).split(' ').length, alineacion };
  });

  const escala: Record<string, unknown> = {};
  for (const [nombre, sel] of [['h1', 'h1'], ['h2', 'h2'], ['h3', 'h3'], ['cuerpo', 'p']] as const) {
    const cuenta: Record<string, number> = {};
    for (const el of Array.from(document.querySelectorAll(sel)).filter(vis)) {
      const s = getComputedStyle(el);
      suma(cuenta, JSON.stringify({ tamano: s.fontSize, peso: s.fontWeight, interlineado: s.lineHeight, espaciado: s.letterSpacing, familia: familia(s), mayusculas: s.textTransform === 'uppercase' }), txt(el).length || 1);
    }
    const k = top(cuenta, 1)[0];
    escala[nombre] = k ? JSON.parse(k) : null;
  }
  const familias: Record<string, number> = {}, fondos: Record<string, number> = {}, textos: Record<string, number> = {}, radios: Record<string, number> = {};
  const tinte = new Set<string>();
  for (const el of Array.from(document.querySelectorAll('body *')).slice(0, 4000)) {
    if (!vis(el)) continue;
    const s = getComputedStyle(el), r = el.getBoundingClientRect();
    if (el.children.length === 0 && txt(el)) { suma(familias, familia(s), txt(el).length); suma(textos, s.color, txt(el).length); }
    if (!transparente(s.backgroundColor)) suma(fondos, s.backgroundColor, r.width * r.height);
    if (s.backgroundImage.includes('gradient')) suma(fondos, `degradado ${s.backgroundImage.slice(0, 120)}`, r.width * r.height);
    if (s.borderRadius !== '0px' && (!transparente(s.backgroundColor) || s.borderStyle !== 'none' || el.tagName === 'IMG')) suma(radios, s.borderRadius);
    const esFoto = el.tagName === 'IMG' || el.tagName === 'PICTURE' || el.tagName === 'VIDEO' || (s.backgroundImage.includes('url(') && r.width > 200);
    if ((esFoto && s.filter !== 'none') || s.mixBlendMode !== 'normal') tinte.add(`${el.tagName.toLowerCase()}: filter ${s.filter}, mix-blend-mode ${s.mixBlendMode}${s.opacity !== '1' ? `, opacidad ${s.opacity}` : ''}`);
  }
  const botones: Record<string, number> = {};
  for (const el of Array.from(document.querySelectorAll('a, button')).filter(vis)) {
    const s = getComputedStyle(el); const t = txt(el);
    if (!t || t.length > 40) continue;
    if (transparente(s.backgroundColor) && s.borderStyle === 'none') continue;
    suma(botones, JSON.stringify({ texto: t, fondo: s.backgroundColor, color: s.color, radio: s.borderRadius, relleno: s.padding, borde: s.borderStyle === 'none' ? 'sin borde' : `${s.borderWidth} ${s.borderStyle} ${s.borderColor}` }));
  }
  return {
    alto_total: altoTotal, secciones, escala, familias: top(familias, 3), colores_fondo: top(fondos, 6), colores_texto: top(textos, 4),
    radios: top(radios, 4), tinte_fotos: Array.from(tinte).slice(0, 8), botones: top(botones, 3).map(k => JSON.parse(k)),
  };
});

/** Captura cada link en celular y escritorio, pantalla por pantalla. Si uno falla, se avisa y se sigue. */
export async function capturarReferencias(refs: { url: string; modo: 'inspiracion' | 'modelo' }[], destino: string, dominiosPropios: string[], avisos: string[], signal?: AbortSignal): Promise<Referencia[]> {
  if (!refs.length) return [];
  fs.mkdirSync(destino, { recursive: true });
  let browser: Browser | null = null;
  const lista: Referencia[] = [];
  try {
    browser = await chromium.launch({ executablePath: rutaChrome() });
    for (const [i, { url, modo: modoRef }] of refs.entries()) {
      if (signal?.aborted) break;
      const carpeta = path.join(destino, String(i + 1));
      fs.rmSync(carpeta, { recursive: true, force: true });
      fs.mkdirSync(carpeta, { recursive: true });
      const propia = esPropia(url, dominiosPropios);
      const esMolde = modoRef === 'modelo';
      try {
        const capturas: string[] = [];
        const pantallas = { movil: [] as string[], escritorio: [] as string[] };
        let ficha: unknown = null, fichaMolde: unknown = null;
        for (const modo of ['movil', 'escritorio'] as const) {
          const vp = VIEWPORTS[modo];
          const ctx = await browser.newContext({ viewport: vp, isMobile: modo === 'movil', hasTouch: modo === 'movil', deviceScaleFactor: 1 });
          await ctx.addInitScript({ content: SCRIPT_NAME });
          const page = await ctx.newPage();
          const fuentesCargadas = new Set<string>();
          page.on('request', q => { if (q.resourceType() === 'font' || /fonts\.googleapis\.com\/css/.test(q.url())) fuentesCargadas.add(q.url()); });
          try {
            await page.goto(url, { waitUntil: 'networkidle', timeout: 45_000 }).catch(async () => { await page.waitForTimeout(1000); });
            await page.waitForTimeout(2500);
            const sueltas = await capturarPantallas(page, vp, path.join(carpeta, `pantalla-${modo}`));
            capturas.push(...await mosaicoDePantallas(sueltas, path.join(carpeta, `mosaico-${modo}`), modo));
            if (esMolde) {
              for (const f of sueltas.slice(0, 4)) {
                const jpg = f.replace(/\.png$/, '.jpg');
                await sharp(f).resize({ width: modo === 'escritorio' ? 720 : 390 }).jpeg({ quality: 78 }).toFile(jpg);
                pantallas[modo].push(jpg);
              }
            }
            sueltas.forEach(f => fs.rmSync(f, { force: true }));
            await page.waitForTimeout(800);
            if (modo === 'movil') ficha = { url, propia, modo: modoRef, ...(await extraerFicha(page, propia)) };
            if (modo === 'escritorio' && esMolde) fichaMolde = { url, ...(await extraerFichaMolde(page)), fuentes_cargadas: Array.from(fuentesCargadas).slice(0, 20) };
          } finally { await ctx.close(); }
        }
        const fFicha = path.join(carpeta, 'ficha.json');
        escribirJson(fFicha, ficha);
        const ref: Referencia = { url, modo: modoRef, propia, deMarca: false, carpeta, capturas, ficha: fFicha };
        if (esMolde) {
          ref.fichaMolde = path.join(carpeta, 'ficha-molde.json');
          escribirJson(ref.fichaMolde, fichaMolde);
          ref.pantallas = pantallas;
        }
        lista.push(ref);
      } catch (e) {
        avisos.push(`No pudimos abrir la referencia ${url}${esMolde ? ' (el molde)' : ''}: se siguió sin ella.`);
      }
    }
  } catch (e) {
    avisos.push(`No se pudo abrir el navegador para las referencias (${(e as Error).message.split('\n')[0]}).`);
  } finally { await browser?.close(); }
  return lista;
}
