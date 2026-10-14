/**
 * Fuentes del molde: si la página que hace de molde usa una familia que está en Google Fonts, el código
 * (no la IA, que no tiene red) baja su woff2 latino a sitio/src/eventos/<id>/fuentes/ antes de la
 * sesión, y el prompt le pasa al agente las líneas de @font-face. Si la familia no está en Google Fonts
 * (comercial o propia de la plantilla), se avisa y se sugiere la más parecida que sí está.
 */
import fs from 'node:fs';
import path from 'node:path';

export interface ArchivoFuente { archivo: string; peso: string; estilo: string }
export interface FuenteMolde {
  familia: string;
  enGoogle: boolean;
  /** Rutas relativas a la carpeta del evento ("fuentes/x.woff2"). */
  archivos: ArchivoFuente[];
  sugerencia?: string;
}

const UA = 'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36';
const DEL_SISTEMA = /^(arial|helvetica|times|times new roman|georgia|verdana|tahoma|system-ui|-apple-system|blinkmacsystemfont|segoe ui|sans-serif|serif|monospace|cursive|inherit|initial|courier|courier new|ui-sans-serif|ui-serif|ui-monospace)$/i;
/** Familias comerciales frecuentes en plantillas → la más parecida en Google Fonts. */
const PARECIDAS: Record<string, string> = {
  'helvetica neue': 'Host Grotesk', 'neue montreal': 'Host Grotesk', 'pp neue montreal': 'Host Grotesk', 'aeonik': 'Host Grotesk',
  'sf pro display': 'Host Grotesk', 'sf pro text': 'Host Grotesk', 'satoshi': 'Hanken Grotesk', 'switzer': 'Hanken Grotesk',
  'general sans': 'Familjen Grotesk', 'cabinet grotesk': 'Familjen Grotesk', 'clash grotesk': 'Familjen Grotesk',
  'clash display': 'Unbounded', 'gilroy': 'Onest', 'circular': 'Onest', 'graphik': 'Hanken Grotesk', 'canela': 'Instrument Serif',
  'pp editorial new': 'Instrument Serif', 'editorial new': 'Instrument Serif', 'gt sectra': 'Instrument Serif',
};

/** "__Host_Grotesk_5f8e3a" (next/font) o "Host Grotesk Fallback" → "Host Grotesk". */
export function limpiarFamilia(f: string): string {
  return f.replace(/["']/g, '').replace(/^_+/, '').replace(/_[0-9a-f]{5,8}$/i, '').replace(/_/g, ' ').replace(/\s+fallback$/i, '').replace(/\s+/g, ' ').trim();
}

/** Familias pedidas a fonts.googleapis.com/css en las URLs que cargó la página. */
export function familiasDeUrls(urls: string[]): string[] {
  const salida: string[] = [];
  for (const u of urls) {
    try {
      const x = new URL(u);
      if (!/fonts\.googleapis\.com$/.test(x.hostname)) continue;
      for (const f of x.searchParams.getAll('family')) salida.push(...f.split('|').map(s => s.split(':')[0].replace(/\+/g, ' ')));
    } catch { /* URL rara: se ignora */ }
  }
  return salida;
}

export function familiasDelMolde(ficha: { familias?: string[]; escala?: Record<string, { familia?: string } | null>; fuentes_cargadas?: string[] }): string[] {
  const todas = [
    ...Object.values(ficha.escala ?? {}).map(e => e?.familia ?? ''),
    ...(ficha.familias ?? []),
    ...familiasDeUrls(ficha.fuentes_cargadas ?? []),
  ].map(limpiarFamilia).filter(f => f && !DEL_SISTEMA.test(f));
  return [...new Set(todas)].slice(0, 2);
}

const slug = (s: string) => s.toLowerCase().normalize('NFD').replace(/[̀-ͯ]/g, '').replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '');

/** Pide el CSS de Google Fonts probando primero el eje de peso variable y después pesos sueltos. */
async function pedirCss(familia: string, f: typeof fetch): Promise<string | null> {
  const fam = encodeURIComponent(familia).replace(/%20/g, '+');
  for (const q of [`${fam}:wght@300..800`, `${fam}:wght@300;400;500;600;700`, fam]) {
    try {
      const r = await f(`https://fonts.googleapis.com/css2?family=${q}&display=swap`, { headers: { 'User-Agent': UA } });
      if (r.ok) { const t = await r.text(); if (t.includes('@font-face')) return t; }
    } catch { return null; }
  }
  return null;
}

/** Bloques @font-face del subconjunto latino, solo estilo normal. */
export function bloquesLatinos(css: string): { url: string; peso: string; estilo: string }[] {
  const bloques: { url: string; peso: string; estilo: string }[] = [];
  const re = /\/\*\s*latin\s*\*\/\s*@font-face\s*\{([^}]*)\}/g;
  for (let m; (m = re.exec(css));) {
    const cuerpo = m[1];
    const url = /url\((https:[^)]+\.woff2)\)/.exec(cuerpo)?.[1];
    const estilo = /font-style:\s*([a-z]+)/.exec(cuerpo)?.[1] ?? 'normal';
    const peso = /font-weight:\s*([0-9 ]+)/.exec(cuerpo)?.[1].trim() ?? '400';
    if (url && estilo === 'normal') bloques.push({ url, peso, estilo });
  }
  return bloques;
}

export async function descargarFuentesMolde(familias: string[], dirEvento: string, f: typeof fetch = fetch): Promise<FuenteMolde[]> {
  const salida: FuenteMolde[] = [];
  for (const familia of familias) {
    const css = await pedirCss(familia, f);
    const bloques = css ? bloquesLatinos(css) : [];
    if (!bloques.length) {
      salida.push({ familia, enGoogle: false, archivos: [], sugerencia: PARECIDAS[familia.toLowerCase()] ?? (/serif|display|editorial/i.test(familia) ? 'Instrument Serif' : 'Host Grotesk') });
      continue;
    }
    const dir = path.join(dirEvento, 'fuentes');
    fs.mkdirSync(dir, { recursive: true });
    const archivos: ArchivoFuente[] = [];
    for (const b of bloques) {
      const nombre = `${slug(familia)}-${b.peso.replace(/\s+/g, '-')}.woff2`;
      const destino = path.join(dir, nombre);
      if (!fs.existsSync(destino)) {
        const r = await f(b.url, { headers: { 'User-Agent': UA } }).catch(() => null);
        if (!r?.ok) continue;
        fs.writeFileSync(destino, Buffer.from(await r.arrayBuffer()));
      }
      if (!archivos.some(a => a.archivo === `fuentes/${nombre}`)) archivos.push({ archivo: `fuentes/${nombre}`, peso: b.peso, estilo: b.estilo });
    }
    salida.push({ familia, enGoogle: archivos.length > 0, archivos, ...(archivos.length ? {} : { sugerencia: PARECIDAS[familia.toLowerCase()] ?? 'Host Grotesk' }) });
  }
  return salida;
}

/** Líneas de @font-face listas para pegar al inicio de tema.css (las rutas son relativas a tema.css). */
export const fontFace = (fu: FuenteMolde) => fu.archivos.map(a =>
  `@font-face { font-family: "${fu.familia}"; src: url("./${a.archivo}") format("woff2"); font-weight: ${a.peso}; font-style: ${a.estilo}; font-display: swap; }`);
