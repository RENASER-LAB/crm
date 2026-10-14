/**
 * Comparación con el molde ("Que se parezca a esta"): arma comparacion-movil.jpg y
 * comparacion-escritorio.jpg (arriba las primeras pantallas del molde, abajo las de la landing) y mide
 * el parecido con cuentas simples: la familia tipográfica principal, la paleta dominante y la cantidad
 * de secciones. Es un aviso, no bloquea: el criterio final es mirar el montaje.
 */
import fs from 'node:fs';
import path from 'node:path';
import sharp, { type OverlayOptions } from 'sharp';
import type { Browser } from 'playwright';
import { capturarPantallas, extraerFichaMolde, VIEWPORTS, type FichaMolde, type Modo, type Referencia } from '../referencias.ts';
import { limpiarFamilia } from '../fuentes.ts';
import { leerJson, rutas, SCRIPT_NAME } from '../rutas.ts';

export function moldeDelEvento(id: string): Referencia | null {
  const f = path.join(rutas(id).trabajo, 'referencias', 'referencias.json');
  if (!fs.existsSync(f)) return null;
  try { return leerJson<Referencia[]>(f).find(x => x.modo === 'modelo' && x.pantallas && x.fichaMolde) ?? null; } catch { return null; }
}

/** "rgb(7, 7, 7)", "rgba(...)" o el primer color de un degradado → [r, g, b]. */
export function aRgb(c: string): [number, number, number] | null {
  const m = /rgba?\(\s*(\d+)[,\s]+(\d+)[,\s]+(\d+)/.exec(c);
  return m ? [Number(m[1]), Number(m[2]), Number(m[3])] : null;
}
const distancia = (a: [number, number, number], b: [number, number, number]) => Math.hypot(a[0] - b[0], a[1] - b[1], a[2] - b[2]);

export interface Parecido { ok: boolean; detalle: string; fuente: boolean; paleta: number; secciones: [number, number] }

/** Las tres cuentas del parecido. Exportada para las pruebas. */
export function medirParecido(molde: Partial<FichaMolde>, propia: Partial<FichaMolde>): Parecido {
  const fm = limpiarFamilia(molde.familias?.[0] ?? ''), fp = limpiarFamilia(propia.familias?.[0] ?? '');
  const fuente = !!fm && fm.toLowerCase() === fp.toLowerCase();
  const colores = (f: Partial<FichaMolde>) => (f.colores_fondo ?? []).map(aRgb).filter((x): x is [number, number, number] => !!x);
  const cm = colores(molde).slice(0, 3), cp = colores(propia).slice(0, 6);
  const paleta = cm.filter(c => cp.some(p => distancia(c, p) < 60)).length;
  const sm = molde.secciones?.length ?? 0, sp = propia.secciones?.length ?? 0;
  const ok = fuente && paleta >= Math.min(2, cm.length) && Math.abs(sm - sp) <= 2;
  const detalle = [
    `tipografía: ${fm || '?'} en el molde, ${fp || '?'} en tu página ${fuente ? '✓' : '✗'}`,
    `paleta: ${paleta} de ${cm.length} colores dominantes del molde ${paleta >= Math.min(2, cm.length) ? '✓' : '✗'}`,
    `secciones: ${sm} en el molde, ${sp} en tu página ${Math.abs(sm - sp) <= 2 ? '✓' : '✗'}`,
  ].join(' · ');
  return { ok, detalle, fuente, paleta, secciones: [sm, sp] };
}

const etiqueta = (texto: string, ancho: number) => Buffer.from(
  `<svg xmlns="http://www.w3.org/2000/svg" width="${ancho}" height="40"><rect width="100%" height="100%" fill="#111"/>` +
  `<text x="14" y="27" font-family="sans-serif" font-size="20" font-weight="700" fill="#fff">${texto}</text></svg>`);

/** Una fila por fuente (molde arriba, página abajo), con su rótulo. */
async function montaje(arriba: string[], abajo: string[], modo: Modo, salida: string) {
  const escala = modo === 'escritorio' ? 1 / 3 : 0.75, sep = 8;
  const w = Math.round(VIEWPORTS[modo].width * escala), h = Math.round(VIEWPORTS[modo].height * escala);
  const n = Math.max(arriba.length, abajo.length, 1);
  const ancho = w * n + sep * (n - 1), alto = (40 + h) * 2 + sep;
  const piezas: OverlayOptions[] = [
    { input: etiqueta('MOLDE', ancho), left: 0, top: 0 },
    { input: etiqueta('TU PÁGINA', ancho), left: 0, top: 40 + h + sep },
  ];
  for (const [fila, lista] of [[0, arriba], [1, abajo]] as const) {
    for (const [i, f] of lista.slice(0, n).entries()) {
      piezas.push({ input: await sharp(f).resize({ width: w, height: h, fit: 'cover', position: 'top' }).png().toBuffer(), left: i * (w + sep), top: fila * (40 + h + sep) + 40 });
    }
  }
  await sharp({ create: { width: ancho, height: alto, channels: 3, background: '#ffffff' } }).composite(piezas).jpeg({ quality: 74 }).toFile(salida);
}

/** Captura la landing pantalla por pantalla, arma los montajes y mide el parecido. null si no hay molde. */
export async function compararConMolde(id: string, browser: Browser, urlLanding: string, dirCapturas: string): Promise<{ capturas: string[]; parecido: Parecido } | null> {
  const molde = moldeDelEvento(id);
  if (!molde?.pantallas) return null;
  const capturas: string[] = [];
  let propia: Partial<FichaMolde> = {};
  for (const modo of ['movil', 'escritorio'] as const) {
    const vp = VIEWPORTS[modo];
    const ctx = await browser.newContext({ viewport: vp, isMobile: modo === 'movil', hasTouch: modo === 'movil', deviceScaleFactor: 1 });
    await ctx.addInitScript({ content: SCRIPT_NAME });
    const page = await ctx.newPage();
    try {
      await page.goto(urlLanding, { waitUntil: 'networkidle', timeout: 30_000 }).catch(() => undefined);
      await page.waitForTimeout(1200);
      const nuestras = await capturarPantallas(page, vp, path.join(dirCapturas, `comparacion-tmp-${modo}`), 4);
      const salida = path.join(dirCapturas, `comparacion-${modo}.jpg`);
      await montaje(molde.pantallas[modo], nuestras, modo, salida);
      capturas.push(salida);
      nuestras.forEach(f => fs.rmSync(f, { force: true }));
      if (modo === 'escritorio') { await page.waitForTimeout(500); propia = await extraerFichaMolde(page) as Partial<FichaMolde>; }
    } finally { await ctx.close(); }
  }
  let fichaMolde: Partial<FichaMolde> = {};
  try { fichaMolde = leerJson<FichaMolde>(molde.fichaMolde!); } catch { /* sin ficha */ }
  return { capturas, parecido: medirParecido(fichaMolde, propia) };
}
