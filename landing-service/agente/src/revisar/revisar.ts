/**
 * Revisión automática de las páginas de un evento (specs/fase-2-agente-disenador.md §4).
 * Exporta con el Pixel en stub y el registro apuntando a un receptor falso, sirve la salida y corre
 * con Playwright los controles. Deja trabajo/<id>/revision.json y las capturas.
 */
import fs from 'node:fs';
import path from 'node:path';
import { createRequire } from 'node:module';
import { chromium, type Browser, type BrowserContext, type Page } from 'playwright';
import { Ajustes, Cuestionario, EnvioRegistro, Evento, Marca, cuestionarioCorto, embudoDelEvento, faltaParaDisparar, finDeSesion, tienePago, type Control, type EtapaResuelta, type Pregunta } from '@rn/contratos';
import { SCRIPT_NAME, escribirJson, leerJson, rutaChrome, rutas } from '../rutas.ts';
import { exportar } from '../exportar.ts';
import { bajarYVolver, mosaicos } from '../referencias.ts';
import { compararConMolde, moldeDelEvento } from './molde.ts';
import { servir, type Servidor } from './servidor.ts';
import { controlesVisuales, revisarVisual } from './visual.ts';

export interface Pagina { pagina: string; ruta: string }
export interface ResultadoRevision {
  evento: string; ok: boolean; fecha: string; controles: Control[]; avisos: string[]; capturas: string[]; paginas: Pagina[];
}
export interface OpcionesRevisar {
  /** Solo exportar y sacar capturas (npm run capturar). */
  soloCapturas?: boolean;
  /** Usar la salida que ya existe (pruebas). */
  omitirExportar?: boolean;
  registrar?: (t: string) => void;
}

export const LIMITES = { landing: 1.5 * 1024 * 1024, otra: 500 * 1024, js: 250 * 1024 };
export const DOMINIOS_PERMITIDOS = ['connect.facebook.net', 'www.facebook.com', 'fonts.googleapis.com', 'fonts.gstatic.com', 'maps.google.com', 'www.google.com', 'maps.googleapis.com', 'maps.gstatic.com'];
export const RELLENO = /\bLorem\b|\bTODO\b|\bundefined\b|\{\{|\bNaN\b/;
const MOVIL = { viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true, deviceScaleFactor: 1 };
const ESCRITORIO = { viewport: { width: 1440, height: 900 }, deviceScaleFactor: 1 };
const BOTON = /siguiente|continuar|enviar|reservar|solicitar|confirmar|quiero|registrarme|listo/i;
const kb = (n: number) => `${Math.round(n / 1024)} KB`;
const corto = (u: string) => { try { const x = new URL(u); return x.host + x.pathname; } catch { return u; } };

class Controles {
  lista: Control[] = [];
  agregar(id: string, nombre: string, bloquea: boolean, ok: boolean, detalle?: string) {
    const c = this.lista.find(x => x.id === id);
    if (!c) { this.lista.push({ id, nombre, bloquea, ok, ...(detalle ? { detalle } : {}) }); return; }
    c.ok = c.ok && ok;
    if (detalle) c.detalle = c.detalle ? `${c.detalle}; ${detalle}` : detalle;
  }
}

interface EventoPixel { tipo: string; nombre: string; datos?: Record<string, unknown>; opciones?: { eventID?: string }; url: string }

/** Captura los eventos del Pixel stub aunque la página navegue (window.__eventosPixel se pierde al cambiar de página). */
async function espiarPixel(ctx: BrowserContext): Promise<EventoPixel[]> {
  const eventos: EventoPixel[] = [];
  await ctx.exposeBinding('__rnRevisionPixel', (src, e: Omit<EventoPixel, 'url'>) => { eventos.push({ ...e, url: src.page?.url() ?? '' }); });
  await ctx.addInitScript(() => {
    const w = window as unknown as { __rnRevisionPixel: (e: unknown) => void; __eventosPixel: unknown[] };
    const avisar = (x: unknown) => { try { w.__rnRevisionPixel(JSON.parse(JSON.stringify(x))); } catch { /* sin datos serializables */ } };
    const envolver = (arr: unknown[]) => {
      arr.forEach(avisar);
      const push = arr.push.bind(arr);
      Object.defineProperty(arr, 'push', { configurable: true, value: (...xs: unknown[]) => { xs.forEach(avisar); return push(...xs); } });
      return arr;
    };
    let actual = envolver([]);
    Object.defineProperty(window, '__eventosPixel', { configurable: true, get: () => actual, set: (v: unknown) => { actual = envolver(Array.isArray(v) ? v : []); } });
  });
  return eventos;
}

const tiene = (ev: EventoPixel[], nombre: string, tipo?: string) => ev.some(e => e.nombre === nombre && (!tipo || e.tipo === tipo));

async function elegirOpcion(raiz: ReturnType<Page['locator']>, q: Pregunta, texto: string) {
  const sel = `[name=${JSON.stringify(q.id)}]`;
  const primero = raiz.locator(sel).first();
  if ((await primero.evaluate(e => e.tagName)) === 'SELECT') { await primero.selectOption({ label: texto }); return; }
  const porValor = raiz.locator(`${sel}[value=${JSON.stringify(texto)}]`);
  if (await porValor.count()) { await porValor.first().check({ force: true }); return; }
  await raiz.getByLabel(texto, { exact: true }).first().check({ force: true });
}

/**
 * Llena el cuestionario con el motor del kit. Asume el contrato: cada pregunta tiene inputs con
 * name="<id de la pregunta>", y las opciones value="<texto>" (o <label> con el texto).
 */
export async function llenarCuestionario(page: Page, c: Cuestionario, o: { descalificar: boolean }): Promise<boolean> {
  let descalifico = false;
  const raiz = page.locator('[data-kit="registro"]').first();
  for (let vuelta = 0; vuelta < c.pasos.length + 3; vuelta++) {
    if (/\/gracias\//.test(page.url())) return true;
    for (const q of c.pasos.flatMap(p => p.preguntas)) {
      const campos = raiz.locator(`[name=${JSON.stringify(q.id)}]`);
      if (!(await campos.count())) continue;
      const visible = await campos.evaluateAll(els => els.some(e => { const r = (e.closest('label') ?? e).getBoundingClientRect(); return r.width > 0 && r.height > 0; }));
      if (!visible) continue;
      const tipoInput = await campos.first().evaluate(e => (e as HTMLInputElement).type);
      if (q.opciones?.length) {
        const disq = q.opciones.find(x => x.descalifica);
        const ops = [...q.opciones].filter(x => !x.descalifica).sort((a, b) => b.puntos - a.puntos);
        const elegida = o.descalificar && !descalifico && disq ? (descalifico = true, disq) : ops[0] ?? q.opciones[0];
        if (tipoInput === 'checkbox' || tipoInput === 'radio') { if (await raiz.locator(`[name=${JSON.stringify(q.id)}]:checked`).count()) continue; }
        await elegirOpcion(raiz, q, elegida.texto);
      } else if (q.tipo === 'sesion') {
        const f = campos.first();
        if ((await f.evaluate(e => e.tagName)) === 'SELECT') {
          const valor = await f.evaluate(e => [...(e as HTMLSelectElement).options].find(op => op.value)?.value ?? '');
          await f.selectOption(valor);
        } else if (!(await raiz.locator(`[name=${JSON.stringify(q.id)}]:checked`).count())) await f.check({ force: true });
      } else if (q.tipo === 'consentimiento') {
        if (!(await campos.first().isChecked())) await campos.first().check({ force: true });
      } else {
        const valor = { nombre: 'Prueba Revisión', email: 'prueba@ejemplo.com', whatsapp: '987654321', texto_corto: 'Prueba', texto_largo: 'Respuesta de prueba de la revisión automática.', palabra_clave: q.palabra ?? '' }[q.tipo as string] ?? 'Prueba';
        if (!(await campos.first().inputValue())) await campos.first().fill(valor);
      }
    }
    for (const cb of await raiz.locator('input[type=checkbox][required], input[type=checkbox][name="acepta_privacidad"]').all()) {
      if ((await cb.isVisible().catch(() => false)) || (await cb.evaluate(e => !!e.closest('label')?.getBoundingClientRect().width))) {
        if (!(await cb.isChecked())) await cb.check({ force: true });
      }
    }
    const boton = raiz.getByRole('button', { name: BOTON }).filter({ visible: true }).last();
    if (!(await boton.count())) break;
    await boton.click();
    await page.waitForTimeout(500);
    await page.waitForLoadState('networkidle', { timeout: 10_000 }).catch(() => undefined);
  }
  return /\/gracias\//.test(page.url());
}

/**
 * Espera (como mucho `max` ms) a que terminen las animaciones que no son bucles: las entradas y lo que aparece al
 * bajar. Así las capturas y las medidas (el botón en la primera pantalla) no se toman a mitad de un movimiento.
 */
export async function esperarAnimaciones(page: Page, max = 2500): Promise<void> {
  await page.evaluate(max => Promise.race([
    Promise.all((document.getAnimations?.() ?? [])
      .filter(a => { const t = a.effect?.getComputedTiming(); return t && t.iterations !== Infinity && Number(t.endTime) < 20_000; })
      .map(a => a.finished.catch(() => undefined))),
    new Promise(ok => setTimeout(ok, max)),
  ]), max).catch(() => undefined);
}

/**
 * Texto que no se ve sin JavaScript: titulares, párrafos, enlaces y botones con tamaño pero transparentes o
 * escondidos (opacidad acumulada < 0,05 o visibility hidden). Pasa cuando un efecto de aparecer al bajar deja el
 * contenido en opacity 0 y espera a un script.
 */
export async function ocultoSinJs(browser: Browser, url: string): Promise<string[]> {
  const ctx = await browser.newContext({ ...MOVIL, javaScriptEnabled: false });
  const page = await ctx.newPage();
  try {
    await page.goto(url, { waitUntil: 'load', timeout: 30_000 }).catch(() => undefined);
    await page.waitForTimeout(300);
    return await page.evaluate(() => {
      const opacidad = (el: Element | null): number => { let o = 1; for (let e = el; e && e !== document.documentElement; e = e.parentElement) o *= Number(getComputedStyle(e).opacity); return o; };
      const malos: string[] = [];
      for (const el of Array.from(document.querySelectorAll('[data-seccion] h1, [data-seccion] h2, [data-seccion] h3, [data-seccion] p, [data-seccion] a, [data-seccion] button, h1'))) {
        const r = el.getBoundingClientRect();
        if (r.width < 2 || r.height < 2 || !(el as HTMLElement).innerText?.trim()) continue;
        if (el.closest('noscript, [aria-hidden="true"], details:not([open]) > :not(summary), [hidden]')) continue;
        if (opacidad(el) < 0.05 || getComputedStyle(el).visibility === 'hidden') {
          const txt = (el as HTMLElement).innerText.replace(/\s+/g, ' ').trim().slice(0, 40);
          if (!malos.includes(txt)) malos.push(txt);
        }
      }
      return malos;
    });
  } catch { return []; } finally { await ctx.close(); }
}

async function capturar(browser: Browser, url: string, base: string, eventos?: (ctx: BrowserContext) => Promise<void>): Promise<string[]> {
  const salida: string[] = [];
  for (const [modo, opts] of [['movil', MOVIL], ['escritorio', ESCRITORIO]] as const) {
    const ctx = await browser.newContext(opts);
  await ctx.addInitScript({ content: SCRIPT_NAME });
    if (eventos) await eventos(ctx);
    const page = await ctx.newPage();
    try {
      await page.goto(url, { waitUntil: 'networkidle', timeout: 30_000 }).catch(() => undefined);
      await esperarAnimaciones(page);
      const vista = `${base}-${modo}.png`;
      // Con animations: 'disabled' los bucles quedan quietos y las entradas, terminadas: capturas estables.
      await page.screenshot({ path: vista, animations: 'disabled' });
      salida.push(vista);
      await bajarYVolver(page);
      await esperarAnimaciones(page);
      const completa = `${base}-${modo}-completa.png`;
      await page.screenshot({ path: completa, fullPage: true, timeout: 30_000, animations: 'disabled' });
      salida.push(...await mosaicos(completa, `${base}-${modo}`, modo === 'escritorio' ? { ancho: 720, porFila: 3 } : {}));
      fs.rmSync(completa);
    } finally { await ctx.close(); }
  }
  return salida;
}

async function revisarBase(browser: Browser, url: string, paginas: Pagina[]): Promise<string[]> {
  const fallas: string[] = [];
  const ctx = await browser.newContext(MOVIL);
  await ctx.addInitScript({ content: SCRIPT_NAME });
  const page = await ctx.newPage();
  page.on('response', r => { if (r.status() >= 400) fallas.push(`${r.status()} ${corto(r.url())}`); });
  for (const p of paginas) await page.goto(url + p.ruta, { waitUntil: 'networkidle', timeout: 30_000 }).catch(e => fallas.push(`${p.pagina}: ${(e as Error).message.split('\n')[0]}`));
  await ctx.close();
  return [...new Set(fallas)];
}

/** Un ajuste manual del editor visual (ajustes.json) que ya no encuentra su elemento en su página. */
export interface AjusteSinAplicar { id: string; pagina: string; etiqueta: string; encontrados: number }

/**
 * Abre cada página que tiene ajustes y cuenta cuántos elementos encuentra el selector de cada regla.
 * Un ajuste vale si encuentra exactamente uno: después de un pedido de cambios la IA pudo haber
 * cambiado la estructura (specs/fase-4-editor-visual.md). Un selector que no se puede leer cuenta como 0.
 */
export async function ajustesSinAplicar(browser: Browser, url: string, paginas: Pagina[], ajustes: Ajustes): Promise<AjusteSinAplicar[]> {
  const malos: AjusteSinAplicar[] = [];
  const ctx = await browser.newContext(MOVIL);
  try {
    for (const p of paginas) {
      const reglas = ajustes.reglas.filter(x => x.pagina === p.pagina);
      if (!reglas.length) continue;
      const page = await ctx.newPage();
      await page.goto(url + p.ruta, { waitUntil: 'domcontentloaded', timeout: 30_000 }).catch(() => undefined);
      const cuentas = await page.evaluate(sels => sels.map(x => { try { return document.querySelectorAll(x).length; } catch { return 0; } }), reglas.map(x => x.selector)).catch(() => reglas.map(() => 0));
      await page.close();
      reglas.forEach((x, i) => { if (cuentas[i] !== 1) malos.push({ id: x.id, pagina: p.pagina, etiqueta: x.etiqueta || x.selector, encontrados: cuentas[i] }); });
    }
    // Reglas de páginas que ya no existen.
    const existentes = new Set(paginas.map(p => p.pagina));
    for (const x of ajustes.reglas) if (!existentes.has(x.pagina)) malos.push({ id: x.id, pagina: x.pagina, etiqueta: x.etiqueta || x.selector, encontrados: 0 });
  } finally { await ctx.close(); }
  return malos;
}

export const detalleAjustes = (malos: AjusteSinAplicar[], total: number) =>
  `${malos.length} de ${total} ajuste${total === 1 ? '' : 's'} manual${total === 1 ? '' : 'es'} ya no encuentra${malos.length === 1 ? '' : 'n'} su elemento: ` +
  malos.slice(0, 6).map(m => `${m.pagina}: ${m.etiqueta}${m.encontrados > 1 ? ` (encuentra ${m.encontrados})` : ''}`).join('; ') +
  (malos.length > 6 ? '…' : '') + '. Revísalos en el editor visual.';

const axeFuente = () => fs.readFileSync(createRequire(import.meta.url).resolve('axe-core/axe.min.js'), 'utf8');

async function revisarPagina(browser: Browser, s: Servidor, p: Pagina, evento: Evento, etapas: EtapaResuelta[], secciones: string[] | null, cs: Controles, avisos: string[], marca: Marca | null, seccionesVistas: Set<string>) {
  const ctx = await browser.newContext(MOVIL);
  await ctx.addInitScript({ content: SCRIPT_NAME });
  const pixel = await espiarPixel(ctx);
  const page = await ctx.newPage();
  const errores: string[] = [], malos: string[] = [], externos = new Set<string>(), medidas: Promise<void>[] = [];
  let bytes = 0, bytesJs = 0;
  page.on('console', m => { if (m.type() === 'error') errores.push(m.text().slice(0, 160)); });
  page.on('pageerror', e => errores.push(e.message.slice(0, 160)));
  page.on('response', r => { if (r.status() >= 400) malos.push(`${r.status()} ${corto(r.url())}`); });
  page.on('requestfailed', r => { if (!/aborted|cancel/i.test(r.failure()?.errorText ?? '')) malos.push(`falló ${corto(r.url())}`); });
  page.on('request', req => {
    const u = new URL(req.url());
    if ((u.protocol === 'http:' || u.protocol === 'https:') && !['127.0.0.1', 'localhost'].includes(u.hostname)) externos.add(u.hostname);
  });
  page.on('requestfinished', req => {
    const u = new URL(req.url());
    if (u.protocol === 'data:' || u.protocol === 'blob:') return;
    if (req.resourceType() === 'media') return;
    medidas.push(req.sizes().then(t => { bytes += t.responseBodySize; if (req.resourceType() === 'script') bytesJs += t.responseBodySize; }).catch(() => undefined));
  });
  const esLanding = p.pagina !== 'registro' && p.pagina !== 'gracias';
  try {
    const resp = await page.goto(s.url + p.ruta, { waitUntil: 'networkidle', timeout: 30_000 });
    if (!resp || resp.status() >= 400) { cs.agregar('consola', 'Sin errores en consola ni recursos rotos', true, false, `${p.pagina}: la página no abre (${resp?.status() ?? 'sin respuesta'})`); return; }
    await page.waitForTimeout(400);
    await esperarAnimaciones(page);
    await Promise.all(medidas);
    const d = await page.evaluate(() => {
      const visible = (e: Element) => { const r = e.getBoundingClientRect(); return r.width > 0 && r.height > 0; };
      const cta = [...document.querySelectorAll('[data-kit="cta"]')].find(visible);
      const r = cta?.getBoundingClientRect();
      return {
        lang: document.documentElement.lang, h1: document.querySelectorAll('h1').length,
        sinAlt: [...document.images].filter(i => !i.hasAttribute('alt')).map(i => (i.currentSrc || i.src).split('/').pop()).slice(0, 5),
        seguimiento: document.querySelectorAll('[data-kit="seguimiento"]').length,
        pie: document.querySelectorAll('[data-kit="pie"]').length,
        enlacesPie: [...document.querySelectorAll('[data-kit="pie"] a[href]')].map(a => a.getAttribute('href') ?? ''),
        cta: document.querySelectorAll('[data-kit="cta"]').length,
        ctaVisible: !!r && r.top >= 0 && r.bottom <= window.innerHeight + 1,
        datos: Object.fromEntries(['fecha', 'hora_inicio', 'ciudad', 'lugar'].map(c => [c, document.querySelectorAll(`[data-kit-dato="${c}"]`).length])),
        ancho: document.documentElement.scrollWidth,
        texto: `${document.title}\n${document.body.innerText}`,
        secciones: [...document.querySelectorAll('[data-seccion]')].map(e => e.getAttribute('data-seccion') ?? ''),
      };
    });
    const P = p.pagina;
    const privacidad = marca?.privacidad.url ?? 'privacidad';
    cs.agregar('kit', 'Usa el kit: Base, seguimiento, pie y botón de registro', true,
      d.seguimiento === 1 && d.pie === 1 && d.enlacesPie.some(h => h.includes(privacidad)) && (!esLanding || d.cta > 0),
      d.seguimiento !== 1 ? `${P}: ${d.seguimiento} bloques de seguimiento (debe haber 1)` : d.pie !== 1 ? `${P}: falta el pie del kit` : !d.enlacesPie.some(h => h.includes(privacidad)) ? `${P}: el pie no enlaza la política de privacidad` : esLanding && !d.cta ? `${P}: falta BotonRegistro` : undefined);
    if (esLanding) {
      const faltan = Object.entries(d.datos).filter(([, n]) => !n).map(([c]) => c);
      cs.agregar('datos', 'Fecha, hora, ciudad y lugar salen del kit (Dato)', true, !faltan.length, faltan.length ? `${P}: faltan ${faltan.join(', ')}` : undefined);
      cs.agregar('cta_visible', 'El botón de registro se ve en la primera pantalla del celular', true, d.ctaVisible, d.ctaVisible ? undefined : `${P}: hay que bajar para verlo`);
    }
    const pref = evento.seguimiento.prefijo_eventos;
    const entro = etapas.find(x => x.disparador === 'entro');
    const esperados = esLanding ? ['PageView', 'ViewContent', ...(pref ? [`${pref}_Info_View`] : [])]
      : p.pagina === 'registro' ? ['PageView', ...(pref ? [`${pref}_Formulario_Iniciado`] : [])] : ['PageView'];
    if (entro && p.pagina !== 'gracias') esperados.push(entro.evento);
    const faltanEv = esperados.filter(n => !tiene(pixel, n));
    cs.agregar('pixel_carga', 'El Pixel manda los eventos de carga', true, !faltanEv.length, faltanEv.length ? `${P}: faltan ${faltanEv.join(', ')}` : undefined);
    cs.agregar('movil_scroll', 'Sin scroll horizontal a 390 px', true, d.ancho <= 390, d.ancho > 390 ? `${P}: mide ${d.ancho} px` : undefined);
    const limite = esLanding ? LIMITES.landing : LIMITES.otra;
    cs.agregar('peso', 'Peso de la carga inicial dentro del límite', true, bytes <= limite && bytesJs <= LIMITES.js,
      bytes > limite || bytesJs > LIMITES.js ? `${P}: ${kb(bytes)} (límite ${kb(limite)}), JS ${kb(bytesJs)} (límite ${kb(LIMITES.js)})` : `${P}: ${kb(bytes)}`);
    const fuera = [...externos].filter(h => !DOMINIOS_PERMITIDOS.includes(h));
    cs.agregar('dominios', 'Sin peticiones a dominios fuera de la lista', true, !fuera.length, fuera.length ? `${P}: ${fuera.join(', ')}` : undefined);
    const problemas = [...new Set([...errores, ...malos])];
    cs.agregar('consola', 'Sin errores en consola ni recursos rotos', true, !problemas.length, problemas.length ? `${P}: ${problemas.slice(0, 4).join(' | ')}` : undefined);
    const accOk = d.sinAlt.length === 0 && d.h1 === 1 && d.lang === 'es';
    cs.agregar('accesibilidad', 'Imágenes con alt, un solo h1 y lang="es"', true, accOk,
      accOk ? undefined : `${P}: ${[d.sinAlt.length ? `sin alt: ${d.sinAlt.join(', ')}` : '', d.h1 !== 1 ? `${d.h1} h1` : '', d.lang !== 'es' ? `lang="${d.lang}"` : ''].filter(Boolean).join(', ')}`);
    if (esLanding) {
      const ocultos = await ocultoSinJs(browser, s.url + p.ruta);
      cs.agregar('sin_js', 'Se ve sin JavaScript (nada queda transparente esperando una animación)', false, !ocultos.length,
        ocultos.length ? `${P}: sin JS no se ven ${ocultos.length} textos (${ocultos.slice(0, 3).map(t => `«${t}»`).join(', ')}): esconde solo cuando el script ya corrió` : undefined);
    }
    const relleno = d.texto.match(RELLENO)?.[0];
    cs.agregar('relleno', 'Sin textos de relleno', true, !relleno, relleno ? `${P}: aparece "${relleno}"` : undefined);
    if (secciones && esLanding) {
      const faltanSec = secciones.filter(x => !d.secciones.includes(x));
      cs.agregar('secciones', 'Están las secciones del brief', false, !faltanSec.length, faltanSec.length ? `${P}: faltan ${faltanSec.join(', ')}` : undefined);
    }
    if (esLanding) {
      // Las etapas de las secciones, en un Chromium de verdad: se lleva cada sección al medio y se espera.
      d.secciones.forEach(x => seccionesVistas.add(x));
      const deSeccion = etapas.filter(x => x.disparador.startsWith('seccion:') && d.secciones.includes(x.disparador.slice(8)));
      for (const x of deSeccion) {
        await page.locator(`[data-seccion="${x.disparador.slice(8)}"]`).first().evaluate(e => e.scrollIntoView({ block: 'center', behavior: 'instant' })).catch(() => undefined);
        await page.waitForTimeout(1300);
      }
      const noSalieron = deSeccion.filter(x => !tiene(pixel, x.evento)).map(x => `«${x.nombre}»`);
      if (deSeccion.length) cs.agregar('embudo_secciones', 'Las etapas del embudo se disparan al ver su sección', false, !noSalieron.length, noSalieron.length ? `${P}: no se dispararon ${noSalieron.join(', ')}` : undefined);
    }
    try {
      await page.addScriptTag({ content: axeFuente() });
      const n = await page.evaluate(async () => {
        const axe = (window as unknown as { axe: { run: (c: Document, o: unknown) => Promise<{ violations: { impact: string; nodes: unknown[] }[] }> } }).axe;
        const r = await axe.run(document, { runOnly: ['color-contrast'] });
        return r.violations.filter(v => v.impact === 'serious' || v.impact === 'critical').reduce((t, v) => t + v.nodes.length, 0);
      });
      cs.agregar('contraste', 'Contraste del texto (axe-core)', false, n === 0, n ? `${P}: ${n} elementos con poco contraste` : undefined);
    } catch { avisos.push(`No se pudo medir el contraste en ${P}.`); }
  } finally { await ctx.close(); }
}

/** Etapas del embudo que esta landing no puede disparar (se quitó la sección, no hay pago…). Avisa, no bloquea. */
function revisarEmbudo(etapas: EtapaResuelta[], evento: Evento, cuest: Cuestionario | null, secciones: Set<string>, cs: Controles) {
  if (!etapas.length) return;
  const landing = { secciones: [...secciones], pasos: cuest?.pasos.length ?? 0, filtro: evento.registro.modo === 'cuestionario' && evento.registro.filtro, conPago: tienePago(evento), whatsapp: null };
  const sinDonde = etapas.flatMap(x => { const falta = faltaParaDisparar(x.disparador, landing); return falta ? [`«${x.nombre}»: ${falta}`] : []; });
  cs.agregar('embudo', 'Las etapas del embudo tienen dónde dispararse', false, !sinDonde.length,
    sinDonde.length ? sinDonde.join('; ') : `${etapas.length} etapas: ${etapas.map(x => x.evento).join(', ')}`);
}

async function flujoCuestionario(browser: Browser, s: Servidor, c: Cuestionario, evento: Evento, descalificar: boolean, cs: Controles, etapas: EtapaResuelta[] = []) {
  const ctx = await browser.newContext(MOVIL);
  await ctx.addInitScript({ content: SCRIPT_NAME });
  const pixel = await espiarPixel(ctx);
  const page = await ctx.newPage();
  s.recibidos.length = 0;
  s.recibidosCrm.length = 0;
  const id = descalificar ? 'cuestionario_no_calificado' : 'cuestionario_calificado';
  const nombre = descalificar ? 'Cuestionario no calificado: sin Lead y con el mensaje amable' : 'Cuestionario calificado de punta a punta';
  try {
    await page.goto(s.url + 'registro/', { waitUntil: 'networkidle', timeout: 30_000 });
    const llego = await llenarCuestionario(page, c, { descalificar });
    await page.waitForTimeout(300);
    const cuerpos = s.recibidos.map(x => EnvioRegistro.safeParse(x));
    const invalidos = cuerpos.filter(x => !x.success).length;
    const validos = cuerpos.flatMap(x => (x.success ? [x.data] : []));
    const parcial = validos.find(x => x.paso === 1 && !x.completo);
    const final = validos.find(x => x.completo);
    const leads = pixel.filter(e => e.nombre === 'Lead');
    const problemas: string[] = [];
    if (!llego) problemas.push('no llegó a la página de gracias');
    if (invalidos) problemas.push(`${invalidos} envíos no cumplen el contrato`);
    if (!parcial) problemas.push('no se envió el paso 1 (completo: false)');
    if (!final) problemas.push('no se envió el registro completo');
    for (const x of etapas.filter(e => e.disparador === 'registro' || e.disparador === 'califico')) {
      const debe = x.disparador === 'registro' || !descalificar;
      if (debe !== tiene(pixel, x.evento)) problemas.push(debe ? `no mandó la etapa ${x.evento}` : `mandó la etapa ${x.evento} a pesar de no calificar`);
    }
    if (descalificar) {
      if (leads.length) problemas.push('mandó Lead a pesar de no calificar');
      if (final && final.calificado !== false) problemas.push('el envío final no dice calificado: false');
      if (llego && !/[?&]r=nc\b/.test(page.url())) problemas.push('gracias no muestra el mensaje de no calificado (?r=nc)');
      if (llego) {
        // Si la página marca sus mensajes (data-rn-gracias), el visible tiene que ser el de "no calificado".
        const visibles = await page.evaluate(() => [...document.querySelectorAll('[data-rn-gracias]')].filter(e => { const r = e.getBoundingClientRect(); return r.width > 0 && r.height > 0; }).map(e => e.getAttribute('data-rn-gracias')));
        if (visibles.length && (visibles.includes('ok') || !visibles.includes('nc'))) problemas.push('gracias muestra el mensaje equivocado');
      }
    } else {
      if (final && final.calificado !== true) problemas.push('el envío final no dice calificado: true');
      const lead = pixel.find(e => e.nombre === 'Lead'), cr = pixel.find(e => e.nombre === 'CompleteRegistration');
      if (!lead) problemas.push('no mandó Lead');
      if (!cr) problemas.push('no mandó CompleteRegistration');
      if (final && lead && lead.opciones?.eventID !== final.event_ids.lead) problemas.push('el eventID de Lead no coincide con el envío');
      if (final && cr && cr.opciones?.eventID !== final.event_ids.complete_registration) problemas.push('el eventID de CompleteRegistration no coincide con el envío');
      const pref = evento.seguimiento.prefijo_eventos;
      if (pref && !tiene(pixel, `${pref}_Lead`)) problemas.push(`no mandó ${pref}_Lead`);
    }
    cs.agregar(id, nombre, true, !problemas.length, problemas.join(', ') || undefined);
    revisarCrm(s, evento, descalificar ? 'nada' : 'uno', 'cuestionario', cs);
  } catch (e) {
    cs.agregar(id, nombre, true, false, `no se pudo llenar: ${(e as Error).message.split('\n')[0]}`);
  } finally { await ctx.close(); }
}

async function flujoCorto(browser: Browser, s: Servidor, p: Pagina, evento: Evento, cs: Controles) {
  const ctx = await browser.newContext(MOVIL);
  await ctx.addInitScript({ content: SCRIPT_NAME });
  const pixel = await espiarPixel(ctx);
  const page = await ctx.newPage();
  s.recibidos.length = 0;
  s.recibidosCrm.length = 0;
  try {
    await page.goto(s.url + p.ruta, { waitUntil: 'networkidle', timeout: 30_000 });
    const llego = await llenarCuestionario(page, cuestionarioCorto(evento.sesiones.length > 1), { descalificar: false });
    const problemas = [!llego && 'no llegó a gracias', !tiene(pixel, 'Lead') && 'no mandó Lead', !s.recibidos.length && 'no envió el registro'].filter(Boolean);
    cs.agregar('registro_corto', 'Formulario corto: enviar desde la landing lleva a gracias', true, !problemas.length, problemas.length ? `${p.pagina}: ${problemas.join(', ')}` : undefined);
    revisarCrm(s, evento, 'uno', p.pagina, cs);
  } catch (e) {
    cs.agregar('registro_corto', 'Formulario corto: enviar desde la landing lleva a gracias', true, false, `${p.pagina}: ${(e as Error).message.split('\n')[0]}`);
  } finally { await ctx.close(); }
}

/** Evento de pago: las entradas con link de pago y sin él. */
export const pagoAparte = (e: Evento) => e.acceso.tipo === 'pagado' && e.planes.some(p => p.link_pago);

/**
 * Con evento en el CRM (seguimiento.crm_evento), el registro de quien califica llega a <CRM>/api/intake
 * con el contrato del CRM; quien no califica no llega. El CRM es el falso del servidor de la revisión.
 */
export function revisarCrm(s: Servidor, evento: Evento, esperado: 'uno' | 'nada', donde: string, cs: Controles) {
  const slug = evento.seguimiento.crm_evento;
  if (!slug) return;
  const nombre = 'El registro llega al CRM';
  const llegados = s.recibidosCrm as Record<string, any>[];
  if (esperado === 'nada') {
    cs.agregar('crm', nombre, true, !llegados.length, llegados.length ? `${donde}: mandó al CRM a quien no calificó` : undefined);
    return;
  }
  const b = llegados[0];
  const problemas: string[] = [];
  if (llegados.length !== 1) problemas.push(llegados.length ? `${llegados.length} envíos en vez de 1` : 'no llegó nada');
  if (b) {
    if (b.eventoSlug !== slug) problemas.push(`eventoSlug "${b.eventoSlug}" en vez de "${slug}"`);
    if (!/^\+51\d{9}$/.test(String(b.telefono))) problemas.push('el teléfono no está en formato +51…');
    if (!b.nombre) problemas.push('falta el nombre');
    if (b.consentimiento?.aceptado !== true || b.consentimiento?.canalOrigen !== 'LANDING' || !b.consentimiento?.textoVersion || !b.consentimiento?.textoAceptado)
      problemas.push('el consentimiento está incompleto');
    if (pagoAparte(evento) && b.requierePago !== true) problemas.push('evento de pago sin requierePago');
    if (!pagoAparte(evento) && b.requierePago) problemas.push('requierePago en un evento sin pago');
  }
  cs.agregar('crm', nombre, true, !problemas.length, problemas.length ? `${donde}: ${problemas.join(', ')}` : undefined);
}

/**
 * Evento de pago: en la landing, los botones de las entradas con link llevan al registro (no al pago), y
 * gracias muestra el pago (componente Pago) con el link de cada entrada.
 */
async function flujoPago(browser: Browser, s: Servidor, paginas: Pagina[], evento: Evento, cs: Controles) {
  if (!pagoAparte(evento)) return;
  const nombre = 'Evento de pago: primero el registro y el pago en gracias';
  const conLink = evento.planes.filter(p => p.link_pago);
  const ctx = await browser.newContext(MOVIL);
  await ctx.addInitScript({ content: SCRIPT_NAME });
  const page = await ctx.newPage();
  const problemas: string[] = [];
  try {
    for (const p of paginas.filter(x => x.pagina !== 'registro' && x.pagina !== 'gracias')) {
      await page.goto(s.url + p.ruta, { waitUntil: 'domcontentloaded', timeout: 30_000 });
      const directos = await page.evaluate(ids => [...document.querySelectorAll('[data-kit="plan"]')]
        .filter(a => ids.includes(a.getAttribute('data-plan') ?? '') && !a.hasAttribute('data-rn-registro'))
        .map(a => a.getAttribute('data-plan')), conLink.map(x => x.id));
      if (directos.length) problemas.push(`${p.pagina}: ${directos.join(', ')} va directo al pago, sin registro`);
    }
    await page.goto(s.url + 'gracias/', { waitUntil: 'domcontentloaded', timeout: 30_000 });
    const enGracias = await page.evaluate(() => {
      const pago = document.querySelector('[data-kit="pago"]');
      const visible = !!pago && pago.getBoundingClientRect().height > 0;
      return { visible, links: pago ? [...pago.querySelectorAll('[data-kit="plan"]')].map(a => a.getAttribute('href') ?? '') : [] };
    });
    if (!enGracias.visible) problemas.push('gracias no muestra el pago (falta <Pago />)');
    const faltan = conLink.filter(p => !enGracias.links.some(h => h === p.link_pago));
    if (enGracias.visible && faltan.length) problemas.push(`en gracias falta el pago de ${faltan.map(p => p.nombre).join(', ')}`);
  } catch (e) {
    problemas.push((e as Error).message.split('\n')[0]);
  } finally { await ctx.close(); }
  cs.agregar('pago', nombre, true, !problemas.length, problemas.join('; ') || undefined);
}

async function flujoPasado(browser: Browser, s: Servidor, evento: Evento, cs: Controles) {
  const ctx = await browser.newContext(MOVIL);
  await ctx.addInitScript({ content: SCRIPT_NAME });
  const fin = Math.max(...evento.sesiones.map(finDeSesion));
  await ctx.clock.install({ time: new Date(fin + 24 * 3600 * 1000) });
  const page = await ctx.newPage();
  try {
    await page.goto(s.url, { waitUntil: 'networkidle', timeout: 30_000 });
    await page.waitForTimeout(300);
    const r = await page.evaluate(() => {
      const visible = (e: Element) => { const b = e.getBoundingClientRect(); return b.width > 0 && b.height > 0; };
      const pasados = [...document.querySelectorAll('[data-rn-si="pasado"]')].filter(visible);
      return {
        estado: document.documentElement.dataset.rnEstado,
        pasados: pasados.length,
        activos: [...document.querySelectorAll('[data-kit="cta"][data-rn-si="activo"], [data-kit="registro"] input')].filter(visible).length,
        proximaFecha: pasados.some(e => /próxima fecha/i.test((e as HTMLElement).innerText)),
      };
    });
    const nombre = 'Después del evento se cierra el registro y aparece el aviso';
    cs.agregar('pasado', nombre, true, r.estado === 'pasado' && r.pasados > 0 && r.activos === 0,
      r.estado !== 'pasado' ? `data-rn-estado es "${r.estado ?? 'nada'}"` : !r.pasados ? 'no se ve ningún aviso de evento terminado' : r.activos ? 'el registro sigue abierto después del evento' : undefined);
    if (r.estado === 'pasado') cs.agregar('pasado_whatsapp', 'Después del evento ofrece "Avísame de la próxima fecha"', false, r.proximaFecha,
      r.proximaFecha ? undefined : 'no hay WhatsApp de consultas en la marca: solo dice que ya se realizó');
  } catch (e) {
    cs.agregar('pasado', 'Después del evento se cierra el registro y aparece el aviso', true, false, (e as Error).message.split('\n')[0]);
  } finally { await ctx.close(); }
}

/**
 * Los nombres (sin extensión) de las fotos de personas del evento: las del ponente, las del público, las de IA y las
 * de la marca de sus ponentes. La revisión visual solo mira el recorte de estas.
 */
export function fotosDePersonas(id: string, marca: Marca | null): Set<string> {
  const r = rutas(id);
  const nombres = new Set<string>();
  try {
    for (const m of leerJson<{ nombre: string; tipo: string; grupo: string }[]>(path.join(r.trabajo, 'medios.json')))
      if (m.tipo === 'imagen' && ['ponente', 'grupal', 'ia'].includes(m.grupo)) nombres.add(m.nombre.replace(/\.[a-z0-9]+$/i, ''));
  } catch { /* sin medios.json: se miran todas */ }
  for (const p of marca?.ponentes ?? []) for (const f of p.fotos) nombres.add(path.basename(f).replace(/\.[a-z0-9]+$/i, ''));
  return nombres;
}

/** Aviso si el tema repite el acento y la tipografía del último evento. */
function parecidoConUltimo(id: string): string | null {
  const r = rutas(id);
  const leerVars = (f: string) => { const t = fs.readFileSync(f, 'utf8'); const v = (n: string) => t.match(new RegExp(`--${n}\\s*:\\s*([^;]+);`))?.[1].trim(); return [v('rn-acento'), v('rn-fuente-titulos')]; };
  const propio = path.join(r.evento, 'tema.css');
  if (!fs.existsSync(propio) || !fs.existsSync(r.eventos)) return null;
  const otros = fs.readdirSync(r.eventos).filter(d => d !== id && d !== 'ejemplo' && !d.startsWith('_')).map(d => path.join(r.eventos, d, 'tema.css')).filter(f => fs.existsSync(f))
    .sort((a, b) => fs.statSync(b).mtimeMs - fs.statSync(a).mtimeMs);
  if (!otros.length) return null;
  const [a1, f1] = leerVars(propio), [a2, f2] = leerVars(otros[0]);
  return a1 && a1 === a2 && f1 && f1 === f2 ? `Usa el mismo acento y la misma tipografía que ${path.basename(path.dirname(otros[0]))}.` : null;
}

export async function revisar(id: string, o: OpcionesRevisar = {}): Promise<ResultadoRevision> {
  const r = rutas(id);
  const log = o.registrar ?? (() => undefined);
  const cs = new Controles(), avisos: string[] = [], capturas: string[] = [];
  const evento = Evento.parse(leerJson(path.join(r.evento, 'evento.json')));
  const cuest = evento.registro.modo === 'cuestionario' ? Cuestionario.parse(leerJson(path.join(r.evento, 'registro/cuestionario.json'))) : null;
  const marca = fs.existsSync(r.marcaJson) ? Marca.safeParse(leerJson(r.marcaJson)) : null;
  const seccionesF = path.join(r.trabajo, 'secciones.json');
  const secciones = fs.existsSync(seccionesF) ? leerJson<Record<string, string[]>>(seccionesF) : null;
  const paginas: Pagina[] = [
    { pagina: 'landing', ruta: '' }, ...evento.variantes.slice(1).map(v => ({ pagina: v, ruta: `${v}/` })),
    ...(cuest ? [{ pagina: 'registro', ruta: 'registro/' }] : []), { pagina: 'gracias', ruta: 'gracias/' },
  ];
  const dirCapturas = path.join(r.trabajo, 'capturas');
  fs.rmSync(dirCapturas, { recursive: true, force: true });
  fs.mkdirSync(dirCapturas, { recursive: true });
  const browser = await chromium.launch({ executablePath: rutaChrome() });
  let s: Servidor | null = null;
  try {
    if (!o.omitirExportar && !o.soloCapturas) {
      log('Probando la salida bajo una ruta (--base /prueba/)…');
      const sb = await servir(() => r.salida, '/prueba/');
      try {
        const ex = await exportar(id, { pixel: 'stub', base: '/prueba/', registroUrl: sb.receptor, crmUrl: sb.crm });
        if (ex.ok) { const f = await revisarBase(browser, sb.url, paginas); cs.agregar('base', 'Funciona servida bajo una ruta (--base /prueba/)', true, !f.length, f.slice(0, 4).join('; ') || undefined); }
        else cs.agregar('build', 'El build pasa', true, false, ex.log.trim().split('\n').slice(-8).join('\n'));
      } finally { await sb.cerrar(); }
      if (cs.lista.some(c => c.id === 'build' && !c.ok)) return finalizar();
    }
    s = await servir(() => r.salida, '/');
    if (!o.omitirExportar) {
      log('Exportando con el Pixel de prueba…');
      const ex = await exportar(id, { pixel: 'stub', registroUrl: s.receptor, crmUrl: s.crm });
      cs.agregar('build', 'El build pasa', true, ex.ok, ex.ok ? undefined : ex.log.trim().split('\n').slice(-8).join('\n'));
      if (!ex.ok) return finalizar();
    } else cs.agregar('build', 'El build pasa', true, fs.existsSync(path.join(r.salida, 'index.html')), 'salida ya exportada');
    for (const p of paginas) {
      log(`Capturando ${p.pagina}…`);
      capturas.push(...await capturar(browser, s.url + p.ruta, path.join(dirCapturas, p.pagina)));
    }
    const hayMolde = !!moldeDelEvento(id);
    if (hayMolde) {
      log('Comparando con el molde…');
      const comp = await compararConMolde(id, browser, s.url, dirCapturas).catch(e => { avisos.push(`No se pudo armar la comparación con el molde (${(e as Error).message.split('\n')[0]}).`); return null; });
      if (comp) {
        capturas.push(...comp.capturas);
        if (!o.soloCapturas) cs.agregar('molde', 'Parecido con el molde', false, comp.parecido.ok, comp.parecido.detalle);
      }
    }
    if (o.soloCapturas) return finalizar();
    const laMarca = marca?.success ? marca.data : null;
    const etapas = laMarca ? embudoDelEvento(evento, laMarca) : [];
    const seccionesVistas = new Set<string>();
    for (const p of paginas) {
      log(`Revisando ${p.pagina}…`);
      await revisarPagina(browser, s, p, evento, etapas, secciones?.[p.pagina] ?? null, cs, avisos, laMarca, seccionesVistas);
    }
    revisarEmbudo(etapas, evento, cuest, seccionesVistas, cs);
    if (cuest) {
      log('Llenando el cuestionario…');
      await flujoCuestionario(browser, s, cuest, evento, false, cs, etapas);
      if (evento.registro.filtro && cuest.pasos.some(p => p.preguntas.some(q => q.opciones?.some(x => x.descalifica)))) await flujoCuestionario(browser, s, cuest, evento, true, cs, etapas);
    }
    const ctxTmp = await browser.newContext(MOVIL);
  await ctxTmp.addInitScript({ content: SCRIPT_NAME });
    for (const p of paginas.filter(x => x.pagina !== 'registro' && x.pagina !== 'gracias')) {
      const pg = await ctxTmp.newPage();
      await pg.goto(s.url + p.ruta, { waitUntil: 'domcontentloaded' }).catch(() => undefined);
      const enLinea = await pg.locator('[data-kit="registro"] input').count().catch(() => 0);
      await pg.close();
      if (enLinea) await flujoCorto(browser, s, p, evento, cs);
    }
    await ctxTmp.close();
    // Lo visual en celular y escritorio: imágenes repetidas, fotos recortadas, texto cortado, casillas. Avisa.
    log('Revisando lo visual (celular y escritorio)…');
    try {
      const visuales = await revisarVisual(browser, s.url, paginas, fotosDePersonas(id, laMarca));
      for (const c of controlesVisuales(visuales)) cs.agregar(c.id, c.nombre, false, c.ok, c.detalle);
    } catch (e) { avisos.push(`No se pudo hacer la revisión visual (${(e as Error).message.split('\n')[0]}).`); }
    await flujoPago(browser, s, paginas, evento, cs);
    await flujoPasado(browser, s, evento, cs);
    // Ajustes manuales del editor visual: avisa los que la IA dejó sin elemento (no bloquea).
    const fAjustes = path.join(r.evento, 'ajustes.json');
    const ajustes = fs.existsSync(fAjustes) ? Ajustes.safeParse(leerJson(fAjustes)) : null;
    if (ajustes?.success && ajustes.data.reglas.length) {
      log('Revisando los ajustes manuales…');
      const malos = await ajustesSinAplicar(browser, s.url, paginas, ajustes.data);
      cs.agregar('ajustes', 'Ajustes manuales', false, !malos.length, malos.length ? detalleAjustes(malos, ajustes.data.reglas.length) : `${ajustes.data.reglas.length} encuentran su elemento`);
    } else if (ajustes && !ajustes.success) avisos.push('ajustes.json no es válido: los ajustes manuales no se pudieron revisar.');
    // Con molde, parecerse al molde es lo buscado: no se avisa por parecerse al último evento.
    if (!hayMolde) {
      const parecido = parecidoConUltimo(id);
      cs.agregar('parecido', 'Distinto del último evento', false, !parecido, parecido ?? undefined);
    }
  } finally {
    await s?.cerrar();
    await browser.close();
  }
  return finalizar();

  function finalizar(): ResultadoRevision {
    const res: ResultadoRevision = {
      evento: id, ok: cs.lista.every(c => !c.bloquea || c.ok), fecha: new Date().toISOString(),
      controles: cs.lista, avisos, capturas, paginas,
    };
    escribirJson(path.join(r.trabajo, 'revision.json'), res);
    return res;
  }
}

/** Resumen legible para la terminal (lo lee también el agente). */
export function resumenRevision(res: ResultadoRevision): string {
  const L = res.controles.map(c => `${c.ok ? '✓' : c.bloquea ? '✗' : '!'} ${c.nombre}${c.detalle && (!c.ok || c.id === 'peso') ? ` — ${c.detalle}` : ''}`);
  if (res.avisos.length) L.push(...res.avisos.map(a => `! ${a}`));
  L.push('', res.ok ? 'Revisión aprobada.' : 'Hay controles que bloquean: corrígelos y vuelve a revisar.');
  L.push(`Detalle: ${path.join(rutas(res.evento).trabajo, 'revision.json')}`, `Capturas: ${path.join(rutas(res.evento).trabajo, 'capturas')}`);
  return L.join('\n');
}
