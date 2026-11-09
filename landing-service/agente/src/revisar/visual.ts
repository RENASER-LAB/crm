/**
 * Controles visuales deterministas de la revisión, en celular (390 px) y escritorio (1440 px):
 * - la misma imagen dos veces en una página (por su archivo de medios, también como fondo);
 * - fotos de personas cortadas arriba (por `object-fit: cover` mal anclado o por un contenedor con
 *   `overflow: hidden`) y fotos deformadas (`object-fit: fill` que cambia la proporción);
 * - texto cortado por su contenedor y quieto (la marquesina que quedó estática y desbordada);
 * - casillas e íconos de un `<label>` desalineados con la primera línea de su texto;
 * - scroll horizontal en escritorio.
 * Avisan sin bloquear; la pasada de QA visual (qa-visual.ts) los manda al agente para que los corrija.
 */
import type { Browser, Page } from 'playwright';
import { SCRIPT_NAME } from '../rutas.ts';
import { bajarYVolver } from '../referencias.ts';

export type Vista = 'movil' | 'escritorio';
export const VISTAS: Record<Vista, { viewport: { width: number; height: number }; isMobile?: boolean; hasTouch?: boolean; deviceScaleFactor: number }> = {
  movil: { viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true, deviceScaleFactor: 1 },
  escritorio: { viewport: { width: 1440, height: 900 }, deviceScaleFactor: 1 },
};

/** Lo que se mide de cada imagen visible de la página. */
export interface MedidaImagen {
  src: string;
  /** Imagen de fondo (CSS) en vez de `<img>`. */
  fondo: boolean;
  /** Ancho y alto con que se ve, y los naturales del archivo (0 en los fondos). */
  w: number; h: number; nw: number; nh: number;
  /** object-fit y la posición vertical ya resuelta: fracción (0 = arriba) o px si venía en px. */
  ajuste: string; posY: { valor: number; px: boolean };
  /** Cuánto de la imagen (en px) queda por encima del borde de arriba de un contenedor que recorta. */
  cortePx: number;
  /** Está dentro de algo con aria-hidden o de algo que se mueve en bucle (las copias de una marquesina). */
  copia: boolean;
}

export interface MedidasVisuales {
  imagenes: MedidaImagen[];
  /** Casillas cuyo centro está a `dy` px del centro de la primera línea de su texto. */
  casillas: { texto: string; dy: number; alto: number }[];
  /** Textos cortados por un contenedor y quietos. */
  textoCortado: string[];
  ancho: number;
}

/**
 * La clave de una imagen por su archivo: «kelin-1.mHtMQMwS» para `/_astro/kelin-1.mHtMQMwS_1Rmif4.webp` (Astro le
 * pone al nombre el hash del original y, tras un `_`, el de cada tamaño del srcset), «kelin-1» para `kelin-1.webp`.
 * Las imágenes en línea (`data:`) y las vacías no tienen clave.
 */
export function claveImagen(url: string): string | null {
  if (!url || /^(data|blob):/i.test(url)) return null;
  let ruta = url;
  try { ruta = new URL(url, 'http://x/').pathname; } catch { /* queda tal cual */ }
  const base = decodeURIComponent(ruta.split('/').pop() ?? '');
  if (!base) return null;
  const astro = base.match(/^(.+)\.([A-Za-z0-9_-]{8})_[A-Za-z0-9_-]+\.[a-z0-9]+$/i);
  if (astro) return `${astro[1]}.${astro[2]}`;
  return base.replace(/\.[a-z0-9]+$/i, '') || null;
}

/** El nombre del archivo de medios detrás de una clave («kelin-1.mHtMQMwS» → «kelin-1»). */
export const nombreDeClave = (clave: string) => clave.replace(/\.[A-Za-z0-9_-]{8}$/, '');

/** Las claves que se usan más de una vez (sin contar las copias de una marquesina). */
export function imagenesRepetidas(imagenes: Pick<MedidaImagen, 'src' | 'copia'>[]): string[] {
  const cuenta = new Map<string, number>();
  for (const i of imagenes) {
    if (i.copia) continue;
    const k = claveImagen(i.src);
    if (k) cuenta.set(k, (cuenta.get(k) ?? 0) + 1);
  }
  return [...cuenta].filter(([, n]) => n > 1).map(([k]) => k);
}

/**
 * Qué fracción del alto de la foto queda escondida ARRIBA. Con `cover` (o `none`), si la caja es más apaisada que la
 * foto, la foto se escala al ancho y se corta arriba y abajo según `object-position`; además, un contenedor con
 * `overflow: hidden` puede cortarla por arriba (`cortePx`).
 */
export function recorteArriba(m: Pick<MedidaImagen, 'w' | 'h' | 'nw' | 'nh' | 'ajuste' | 'posY' | 'cortePx'>): number {
  let porAjuste = 0;
  if (m.nw > 0 && m.nh > 0 && m.w > 0 && m.h > 0 && (m.ajuste === 'cover' || m.ajuste === 'none')) {
    const escala = m.ajuste === 'cover' ? Math.max(m.w / m.nw, m.h / m.nh) : 1;
    const altoVisto = m.nh * escala;
    const libre = m.h - altoVisto; // negativo si sobra foto
    if (libre < 0) {
      const desplazamiento = m.posY.px ? m.posY.valor : libre * m.posY.valor;
      porAjuste = Math.max(0, -desplazamiento) / altoVisto;
    }
  }
  const porContenedor = m.h > 0 ? Math.max(0, m.cortePx) / m.h : 0;
  return Math.max(porAjuste, porContenedor);
}

/** Cuánto se deforma una foto (0 = nada): con `fill`, la diferencia entre la proporción de la caja y la del archivo. */
export function deformacion(m: Pick<MedidaImagen, 'w' | 'h' | 'nw' | 'nh' | 'ajuste'>): number {
  if (m.ajuste !== 'fill' || !(m.nw > 0 && m.nh > 0 && m.w > 0 && m.h > 0)) return 0;
  return Math.abs((m.w / m.h) / (m.nw / m.nh) - 1);
}

/** Tolerancias: 6 % de la foto escondida arriba ya corta pelo o frente; 8 % de deformación ya se nota. */
export const UMBRAL = { recorteArriba: 0.06, deformacion: 0.08, casillaPx: 4 };

/** ¿La casilla está desalineada con la primera línea de su texto? */
export const casillaDesalineada = (c: { dy: number; alto: number }) => Math.abs(c.dy) > Math.max(UMBRAL.casillaPx, c.alto * 0.25);

/** Mide la página ya cargada (después de bajar y volver, para que las imágenes perezosas y lo que aparece al bajar estén). */
export const medirVisual = (page: Page) => page.evaluate((): MedidasVisuales => {
  const enBucle = new Set<Element>();
  for (const a of document.getAnimations?.() ?? []) {
    const ef = a.effect as KeyframeEffect | null;
    const t = ef?.getComputedTiming?.();
    if (ef?.target && t && t.iterations === Infinity && a.playState === 'running') enBucle.add(ef.target);
  }
  const animado = (el: Element) => { for (let e: Element | null = el; e; e = e.parentElement) if (enBucle.has(e)) return true; return false; };
  const opacidad = (el: Element) => { let o = 1; for (let e: Element | null = el; e && e !== document.documentElement; e = e.parentElement) o *= Number(getComputedStyle(e).opacity); return o; };
  const visible = (el: Element, min = 40) => {
    const r = el.getBoundingClientRect();
    if (r.width < min || r.height < min) return false;
    const s = getComputedStyle(el);
    return s.visibility !== 'hidden' && s.display !== 'none' && opacidad(el) > 0.05;
  };
  const recorta = (s: CSSStyleDeclaration, eje: 'x' | 'y') => {
    const v = eje === 'x' ? s.overflowX : s.overflowY;
    return v === 'hidden' || v === 'clip';
  };
  const posicionY = (img: Element): { valor: number; px: boolean } => {
    const partes = getComputedStyle(img).objectPosition.trim().split(/\s+/);
    const y = partes[1] ?? '50%';
    if (y.endsWith('%')) return { valor: Number.parseFloat(y) / 100, px: false };
    if (y.endsWith('px')) return { valor: Number.parseFloat(y), px: true };
    return { valor: y === 'top' ? 0 : y === 'bottom' ? 1 : 0.5, px: false };
  };
  const cortePorArriba = (el: Element) => {
    const r = el.getBoundingClientRect();
    let corte = 0;
    for (let e = el.parentElement; e && e !== document.documentElement; e = e.parentElement) {
      const s = getComputedStyle(e);
      if (!recorta(s, 'y')) continue;
      corte = Math.max(corte, e.getBoundingClientRect().top - r.top);
    }
    return corte;
  };
  const copia = (el: Element) => !!el.closest('[aria-hidden="true"]') || animado(el);

  const imagenes: MedidaImagen[] = [];
  for (const img of Array.from(document.images)) {
    if (!visible(img)) continue;
    const r = img.getBoundingClientRect();
    imagenes.push({
      src: img.currentSrc || img.src, fondo: false, w: r.width, h: r.height, nw: img.naturalWidth, nh: img.naturalHeight,
      ajuste: getComputedStyle(img).objectFit, posY: posicionY(img), cortePx: cortePorArriba(img), copia: copia(img),
    });
  }
  for (const el of Array.from(document.querySelectorAll('body *')).slice(0, 4000)) {
    if (el.tagName === 'IMG') continue;
    const bg = getComputedStyle(el).backgroundImage;
    if (!bg || bg === 'none' || !bg.includes('url(')) continue;
    if (!visible(el, 80)) continue;
    for (const m of bg.matchAll(/url\(["']?([^"')]+)["']?\)/g)) {
      const r = el.getBoundingClientRect();
      imagenes.push({ src: new URL(m[1], location.href).href, fondo: true, w: r.width, h: r.height, nw: 0, nh: 0, ajuste: 'fondo', posY: { valor: 0.5, px: false }, cortePx: 0, copia: copia(el) });
    }
  }

  const casillas: MedidasVisuales['casillas'] = [];
  for (const label of Array.from(document.querySelectorAll('label'))) {
    const input = label.querySelector('input[type="checkbox"], input[type="radio"]');
    if (!input || !visible(input, 6) || !visible(label, 6)) continue;
    const andador = document.createTreeWalker(label, NodeFilter.SHOW_TEXT, { acceptNode: n => (n.textContent?.trim() ? NodeFilter.FILTER_ACCEPT : NodeFilter.FILTER_REJECT) });
    const texto = andador.nextNode();
    if (!texto) continue;
    const rango = document.createRange();
    rango.selectNodeContents(texto);
    const linea = rango.getClientRects()[0];
    if (!linea || linea.height < 4) continue;
    const ri = input.getBoundingClientRect();
    casillas.push({ texto: (label.textContent ?? '').replace(/\s+/g, ' ').trim().slice(0, 50), dy: Math.round((ri.top + ri.height / 2) - (linea.top + linea.height / 2)), alto: linea.height });
  }

  const textoCortado: string[] = [];
  const vistos = new Set<Element>();
  for (const el of Array.from(document.querySelectorAll('body *')).slice(0, 4000)) {
    const propio = Array.from(el.childNodes).some(n => n.nodeType === 3 && n.textContent!.trim().length > 1);
    if (!propio || !visible(el, 2)) continue;
    const s = getComputedStyle(el);
    if (s.textOverflow === 'ellipsis' || el.closest('noscript, [hidden], .rn-sr, .sr-only, .visually-hidden')) continue;
    const rango = document.createRange();
    rango.selectNodeContents(el);
    const rt = rango.getBoundingClientRect();
    if (rt.width < 2) continue;
    for (let e: Element | null = el; e && e !== document.documentElement; e = e.parentElement) {
      const se = getComputedStyle(e);
      if (!recorta(se, 'x')) continue;
      const rc = e.getBoundingClientRect();
      if (rc.width < 8 || rc.height < 8) break;
      if ((rt.right > rc.right + 4 || rt.left < rc.left - 4) && !animado(el)) {
        const raiz = e;
        if (!vistos.has(raiz)) { vistos.add(raiz); textoCortado.push((el.textContent ?? '').replace(/\s+/g, ' ').trim().slice(0, 40)); }
      }
      break;
    }
    if (textoCortado.length >= 8) break;
  }
  return { imagenes, casillas, textoCortado, ancho: document.documentElement.scrollWidth };
});

/** Lo que encontró la revisión visual en una página y vista. */
export interface HallazgosVisuales {
  pagina: string;
  vista: Vista;
  repetidas: string[];
  recortadas: { nombre: string; arriba: number }[];
  deformadas: { nombre: string; cuanto: number }[];
  casillas: { texto: string; dy: number }[];
  textoCortado: string[];
  ancho: number;
}

/**
 * Lo que hay que avisar de unas medidas. `personas`: nombres de medios que son fotos de personas (kelin-1,
 * molde-kelin-2, grupal-3…); si viene vacío, se miran todas las `<img>`.
 */
export function analizarMedidas(m: MedidasVisuales, pagina: string, vista: Vista, personas: Set<string>): HallazgosVisuales {
  const esPersona = (src: string) => { const k = claveImagen(src); return !!k && (!personas.size || personas.has(nombreDeClave(k))); };
  const recortadas: HallazgosVisuales['recortadas'] = [];
  const deformadas: HallazgosVisuales['deformadas'] = [];
  for (const i of m.imagenes) {
    if (i.fondo || i.copia || i.h < 120) continue;
    const k = claveImagen(i.src);
    if (!k) continue;
    const nombre = nombreDeClave(k);
    const arriba = recorteArriba(i);
    if (esPersona(i.src) && arriba > UMBRAL.recorteArriba && !recortadas.some(x => x.nombre === nombre)) recortadas.push({ nombre, arriba: Math.round(arriba * 100) / 100 });
    const cuanto = deformacion(i);
    if (cuanto > UMBRAL.deformacion && !deformadas.some(x => x.nombre === nombre)) deformadas.push({ nombre, cuanto: Math.round(cuanto * 100) / 100 });
  }
  return {
    pagina, vista, repetidas: imagenesRepetidas(m.imagenes).map(nombreDeClave), recortadas, deformadas,
    casillas: m.casillas.filter(casillaDesalineada).map(c => ({ texto: c.texto, dy: c.dy })),
    textoCortado: m.textoCortado, ancho: m.ancho,
  };
}

/** Abre cada página en celular y en escritorio y junta los hallazgos. */
export async function revisarVisual(browser: Browser, url: string, paginas: { pagina: string; ruta: string }[], personas: Set<string>): Promise<HallazgosVisuales[]> {
  const salida: HallazgosVisuales[] = [];
  for (const vista of ['movil', 'escritorio'] as const) {
    const ctx = await browser.newContext(VISTAS[vista]);
    await ctx.addInitScript({ content: SCRIPT_NAME });
    try {
      for (const p of paginas) {
        const page = await ctx.newPage();
        try {
          await page.goto(url + p.ruta, { waitUntil: 'networkidle', timeout: 30_000 });
          await bajarYVolver(page);
          await page.waitForLoadState('networkidle', { timeout: 10_000 }).catch(() => undefined);
          salida.push(analizarMedidas(await medirVisual(page), p.pagina, vista, personas));
        } catch { /* la página que no abre ya la marca el control de consola */ } finally { await page.close(); }
      }
    } finally { await ctx.close(); }
  }
  return salida;
}

const VISTA_TXT: Record<Vista, string> = { movil: 'celular', escritorio: 'escritorio' };

/** Los controles (id, nombre, ok, detalle) que salen de los hallazgos. Ninguno bloquea. */
export function controlesVisuales(hs: HallazgosVisuales[]): { id: string; nombre: string; ok: boolean; detalle?: string }[] {
  const junta = (f: (h: HallazgosVisuales) => string | null) => hs.map(h => { const t = f(h); return t ? `${h.pagina} (${VISTA_TXT[h.vista]}): ${t}` : null; }).filter(Boolean) as string[];
  const rep = junta(h => (h.repetidas.length ? `se repite ${h.repetidas.join(', ')}` : null));
  const rec = junta(h => [...h.recortadas.map(r => `${r.nombre} cortada arriba (${Math.round(r.arriba * 100)} % escondido)`), ...h.deformadas.map(d => `${d.nombre} deformada (${Math.round(d.cuanto * 100)} %)`)].join(', ') || null);
  const tex = junta(h => (h.textoCortado.length ? h.textoCortado.slice(0, 3).map(t => `«${t}»`).join(', ') : null));
  const cas = junta(h => (h.casillas.length ? h.casillas.slice(0, 3).map(c => `«${c.texto.slice(0, 30)}» ${c.dy > 0 ? 'más abajo' : 'más arriba'} (${Math.abs(c.dy)} px)`).join(', ') : null));
  const esc = hs.filter(h => h.vista === 'escritorio' && h.ancho > VISTAS.escritorio.viewport.width).map(h => `${h.pagina}: mide ${h.ancho} px`);
  const c = (id: string, nombre: string, lista: string[], consejo: string) => ({ id, nombre, ok: !lista.length, ...(lista.length ? { detalle: `${lista.slice(0, 6).join('; ')}. ${consejo}` } : {}) });
  return [
    c('imagenes_repetidas', 'Ninguna imagen se repite en una página', rep, 'Cada foto va una sola vez por página: cámbiala por otra de la hoja de contactos o quita ese bloque de imagen.'),
    c('fotos_recortadas', 'Fotos de personas sin recortar ni deformar', rec, 'Caja con la proporción de la foto, object-position: center top y sin overflow que la corte por arriba; nada de object-fit: fill.'),
    c('texto_cortado', 'Ningún texto queda cortado por su contenedor', tex, 'Achica el texto con clamp() o, si es una marquesina, que se mueva de verdad (pista repetida con translateX); si no, quítala.'),
    c('casillas', 'Casillas alineadas con la primera línea de su texto', cas, 'No cambies tamaño, margen ni interlineado de las casillas del kit; la letra va en .rn-reg.'),
    c('escritorio_scroll', 'Sin scroll horizontal a 1440 px', esc, 'Algo es más ancho que la pantalla: búscalo y ajústalo.'),
  ];
}
