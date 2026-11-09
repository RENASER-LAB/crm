/**
 * El movimiento del molde ("Que se parezca a esta"): qué se anima, cómo y cuándo, para que el diseño le dé a la
 * página la misma vida con CSS propio (y, si hace falta, unas líneas de IntersectionObserver).
 *
 * Mientras se captura el molde en escritorio, un script de inicio (ESPIA_ANIMACIONES) anota lo que pasa:
 * - las animaciones CSS que arrancan (`animationstart`) y las transiciones que corren (`transitionrun`), con la
 *   duración, la curva, si se repiten y si fue al cargar o al bajar;
 * - las animaciones de JavaScript: `Element.animate` (Web Animations, lo usa framer-motion) y los cambios de
 *   `transform` / `opacity` en el atributo style (GSAP, scroll suave, contadores);
 * - cuántos IntersectionObserver se crean y cuántas clases cambian al bajar (aparecer al hacer scroll).
 * Al final (leerAnimaciones) se suman los @keyframes de las hojas de estilo, las reglas `:hover`, las transiciones
 * de los enlaces y botones y las librerías que se ven (GSAP, AOS, Lenis…). resumirAnimaciones lo deja en una ficha
 * corta, agrupada por sección. No se copia el código del molde: solo se describe el movimiento.
 */
import type { Page } from 'playwright';
import { seccionDe } from './referencias.ts';

/** Script de inicio (texto plano: corre en la página antes que sus scripts). */
export const ESPIA_ANIMACIONES = `(() => {
  if (window.__rnAnim) return;
  const reg = window.__rnAnim = { t0: performance.now(), anim: [], trans: [], waapi: [], estilos: [], clases: 0, clasesScroll: 0, io: 0 };
  const desc = (el) => {
    if (!el || !el.tagName) return '?';
    const clases = typeof el.className === 'string' ? el.className.trim().split(/\\s+/).filter(Boolean).slice(0, 2).map(c => '.' + c.slice(0, 24)).join('') : '';
    const texto = (el.innerText || el.getAttribute('aria-label') || el.getAttribute('alt') || '').replace(/\\s+/g, ' ').trim().slice(0, 32);
    return el.tagName.toLowerCase() + (el.id ? '#' + el.id.slice(0, 24) : '') + clases + (texto ? ' «' + texto + '»' : '');
  };
  const pos = (el) => { try { const r = el.getBoundingClientRect(); return { y: Math.round(r.top + scrollY), w: Math.round(r.width), h: Math.round(r.height) }; } catch (e) { return { y: 0, w: 0, h: 0 }; } };
  const t = () => Math.round(performance.now() - reg.t0);
  addEventListener('animationstart', (e) => {
    if (reg.anim.length >= 400) return;
    const s = getComputedStyle(e.target);
    reg.anim.push({ nombre: e.animationName, el: desc(e.target), ...pos(e.target), t: t(), scroll: Math.round(scrollY), duracion: s.animationDuration.split(',')[0], curva: s.animationTimingFunction.split(',')[0], veces: s.animationIterationCount.split(',')[0], retraso: s.animationDelay.split(',')[0] });
  }, true);
  addEventListener('transitionrun', (e) => {
    if (reg.trans.length >= 600) return;
    const s = getComputedStyle(e.target);
    reg.trans.push({ prop: e.propertyName, el: desc(e.target), ...pos(e.target), t: t(), scroll: Math.round(scrollY), duracion: s.transitionDuration.split(',')[0], curva: s.transitionTimingFunction.split(',')[0] });
  }, true);
  try {
    const IO = window.IntersectionObserver;
    if (IO) window.IntersectionObserver = class extends IO { constructor(...a) { super(...a); reg.io++; } };
  } catch (e) {}
  try {
    const animar = Element.prototype.animate;
    Element.prototype.animate = function (k, o) {
      try {
        if (reg.waapi.length < 200) {
          const lista = Array.isArray(k) ? k : k ? [k] : [];
          const props = [...new Set(lista.flatMap(x => Object.keys(x || {})).filter(p => !['offset', 'easing', 'composite'].includes(p)))];
          const d = typeof o === 'number' ? o : (o && o.duration) || 0;
          reg.waapi.push({ el: desc(this), ...pos(this), props, duracion: String(d) + 'ms', curva: (o && o.easing) || 'linear', veces: String((o && o.iterations) || 1), t: t(), scroll: Math.round(scrollY) });
        }
      } catch (e) {}
      return animar.apply(this, arguments);
    };
  } catch (e) {}
  const porEl = new Map();
  new MutationObserver((ms) => {
    for (const m of ms) {
      const el = m.target;
      if (m.attributeName === 'class') { reg.clases++; if (scrollY > 0) reg.clasesScroll++; continue; }
      if (!el.style || (!el.style.transform && !el.style.opacity && !el.style.translate && !el.style.rotate && !el.style.scale)) continue;
      let x = porEl.get(el);
      if (!x) {
        if (porEl.size >= 300) continue;
        x = { el: desc(el), ...pos(el), n: 0, t: t(), scroll: Math.round(scrollY), props: [] };
        porEl.set(el, x); reg.estilos.push(x);
      }
      x.n++;
      for (const p of ['transform', 'opacity', 'translate', 'rotate', 'scale']) if (el.style[p] && !x.props.includes(p)) x.props.push(p);
    }
  }).observe(document, { subtree: true, attributes: true, attributeFilter: ['style', 'class'] });
})();`;

export interface CrudoAnimaciones {
  anim: { nombre: string; el: string; y: number; w: number; h: number; t: number; scroll: number; duracion: string; curva: string; veces: string; retraso: string }[];
  trans: { prop: string; el: string; y: number; w: number; h: number; t: number; scroll: number; duracion: string; curva: string }[];
  waapi: { el: string; y: number; w: number; h: number; props: string[]; duracion: string; curva: string; veces: string; t: number; scroll: number }[];
  estilos: { el: string; y: number; w: number; h: number; n: number; t: number; scroll: number; props: string[] }[];
  clases: number;
  clasesScroll: number;
  io: number;
  /** Lo que sigue corriendo al final (document.getAnimations): sobre todo los bucles. */
  activas: { tipo: string; nombre: string; el: string; y: number; w: number; h: number; duracion: string; curva: string; veces: string; props: string[] }[];
  keyframes: { nombre: string; props: string[]; texto: string }[];
  hover: { selector: string; props: string[] }[];
  transicionesEnlaces: string[];
  librerias: string[];
}

/** Lee lo que anotó el espía y lo que se ve al final en la página. */
export const leerAnimaciones = (page: Page) => page.evaluate((): CrudoAnimaciones => {
  const w = window as unknown as { __rnAnim?: Omit<CrudoAnimaciones, 'activas' | 'keyframes' | 'hover' | 'transicionesEnlaces' | 'librerias'> };
  const reg = w.__rnAnim ?? { anim: [], trans: [], waapi: [], estilos: [], clases: 0, clasesScroll: 0, io: 0 };
  const desc = (el: Element | null) => {
    if (!el?.tagName) return '?';
    const clases = typeof el.className === 'string' ? el.className.trim().split(/\s+/).filter(Boolean).slice(0, 2).map(c => `.${c.slice(0, 24)}`).join('') : '';
    const texto = ((el as HTMLElement).innerText || el.getAttribute('aria-label') || '').replace(/\s+/g, ' ').trim().slice(0, 32);
    return el.tagName.toLowerCase() + (el.id ? `#${el.id.slice(0, 24)}` : '') + clases + (texto ? ` «${texto}»` : '');
  };
  const activas: CrudoAnimaciones['activas'] = [];
  for (const a of (document.getAnimations?.() ?? []).slice(0, 120)) {
    const ef = a.effect as KeyframeEffect | null;
    const target = ef?.target ?? null;
    if (!target) continue;
    const r = target.getBoundingClientRect();
    const tm = ef!.getComputedTiming();
    let props: string[] = [];
    try { props = [...new Set(ef!.getKeyframes().flatMap(k => Object.keys(k)).filter(p => !['offset', 'easing', 'composite', 'computedOffset'].includes(p)))]; } catch { /* sin keyframes */ }
    activas.push({
      tipo: a.constructor.name, nombre: (a as CSSAnimation).animationName ?? (a as CSSTransition).transitionProperty ?? '',
      el: desc(target), y: Math.round(r.top + window.scrollY), w: Math.round(r.width), h: Math.round(r.height),
      duracion: `${Math.round(Number(tm.duration) || 0)}ms`, curva: String(tm.easing ?? 'linear'), veces: String(tm.iterations), props,
    });
  }
  const keyframes: CrudoAnimaciones['keyframes'] = [];
  const hover: CrudoAnimaciones['hover'] = [];
  const recorrer = (reglas: CSSRuleList) => {
    for (const regla of Array.from(reglas)) {
      if (regla instanceof CSSKeyframesRule) {
        if (keyframes.length >= 30 || keyframes.some(k => k.nombre === regla.name)) continue;
        const props = new Set<string>();
        for (const k of Array.from(regla.cssRules) as CSSKeyframeRule[]) for (let i = 0; i < k.style.length; i++) props.add(k.style[i]);
        const texto = (Array.from(regla.cssRules) as CSSKeyframeRule[]).map(k => `${k.keyText}{${k.style.cssText}}`).join(' ').replace(/\s+/g, ' ').slice(0, 220);
        keyframes.push({ nombre: regla.name, props: [...props].slice(0, 8), texto });
      } else if (regla instanceof CSSStyleRule && /:hover/.test(regla.selectorText) && hover.length < 40) {
        // Solo las reglas que tocan algo que está en la página (los frameworks traen muchas que no se usan).
        const usados = regla.selectorText.split(',').map(s => s.trim()).filter(s => /:hover/.test(s) && !/::/.test(s)).filter(s => {
          try { return !!document.querySelector(s.replace(/:hover/g, '')); } catch { return false; }
        });
        if (!usados.length) continue;
        const props = new Set<string>();
        for (let i = 0; i < regla.style.length; i++) {
          const p = regla.style[i];
          if (p.startsWith('--') || p === 'cursor') continue;
          props.add(p.replace(/^(border|margin|padding|inset)-(top|right|bottom|left|inline|block)(-start|-end)?/, '$1').replace(/^text-decoration-.*/, 'text-decoration'));
        }
        if (props.size) hover.push({ selector: usados.join(', ').slice(0, 80), props: [...props].slice(0, 6) });
      } else if ('cssRules' in regla && (regla as CSSGroupingRule).cssRules) {
        recorrer((regla as CSSGroupingRule).cssRules);
      }
    }
  };
  for (const hoja of Array.from(document.styleSheets)) { try { recorrer(hoja.cssRules); } catch { /* de otro dominio: no se puede leer */ } }
  const transicionesEnlaces = [...new Set(Array.from(document.querySelectorAll('a, button')).slice(0, 200).map(e => {
    const s = getComputedStyle(e);
    return s.transitionProperty !== 'all' || s.transitionDuration !== '0s' ? (s.transitionDuration === '0s' ? '' : `${s.transitionProperty} ${s.transitionDuration} ${s.transitionTimingFunction}`.slice(0, 120)) : '';
  }).filter(Boolean))].slice(0, 6);
  const g = window as unknown as Record<string, unknown>;
  const librerias = [
    g.gsap || g.TweenMax ? 'GSAP' : '', g.ScrollTrigger || (g.gsap as { plugins?: Record<string, unknown> } | undefined)?.plugins?.scrollTrigger ? 'ScrollTrigger (GSAP)' : '',
    g.AOS || document.querySelector('[data-aos]') ? 'AOS' : '', g.WOW ? 'WOW.js' : '', g.Lenis || document.documentElement.classList.contains('lenis') ? 'Lenis (scroll suave)' : '',
    g.LocomotiveScroll || document.querySelector('[data-scroll-container]') ? 'Locomotive Scroll' : '', g.anime ? 'anime.js' : '', g.THREE ? 'three.js' : '',
    document.querySelector('[data-framer-name], [data-framer-appear-id], [data-projection-id]') ? 'Framer / framer-motion' : '',
    g.Swiper || document.querySelector('.swiper') ? 'Swiper' : '', document.querySelector('[class*="marquee" i]') ? 'marquesina' : '',
  ].filter(Boolean);
  return { ...reg, activas, keyframes, hover, transicionesEnlaces, librerias } as CrudoAnimaciones;
});

/** Cuándo se dispara un movimiento. */
export type Disparo = 'al cargar' | 'al bajar' | 'en bucle' | 'al pasar el mouse' | 'sigue al scroll';

export interface Movimiento {
  disparo: Disparo;
  /** Qué se mueve, en palabras: el nombre de la animación o las propiedades. */
  que: string;
  /** Un elemento de ejemplo («div.anillo» o con su texto). */
  ejemplo: string;
  elementos: number;
  seccion: number | null;
  duracion: string | null;
  curva: string | null;
  /** CSS, JS (Web Animations o estilos en línea). */
  via: 'css' | 'js';
}

export interface AnimacionesMolde {
  librerias: string[];
  movimientos: Movimiento[];
  keyframes: { nombre: string; props: string[]; texto: string }[];
  hover: { selector: string; props: string[] }[];
  transiciones_enlaces: string[];
  /** Aparece al bajar: IntersectionObserver creados y clases que cambiaron al hacer scroll. */
  revelado: { observadores: number; clases_al_bajar: number };
}

const MAX_MOVIMIENTOS = 24;
const infinito = (v: string) => /infinite|Infinity/i.test(v);
/** Milisegundos legibles: «0.8s» → «800 ms». */
export const ms = (v: string | null | undefined): string | null => {
  if (!v) return null;
  const m = String(v).trim().match(/^(-?[\d.]+)(ms|s)?$/);
  if (!m) return null;
  const n = Math.round(Number(m[1]) * (m[2] === 's' ? 1000 : 1));
  return n > 0 ? `${n} ms` : null;
};
/** Un elemento chico (menos de 8 px) o enorme sin tamaño no cuenta: suelen ser cursores o capas técnicas. */
const cuenta = (x: { w: number; h: number }) => x.w >= 8 && x.h >= 8;

/** Agrupa lo anotado por sección, disparo y qué se mueve. */
export function resumirAnimaciones(c: Partial<CrudoAnimaciones>, secciones: { arriba?: number; alto: number }[] = []): AnimacionesMolde {
  const grupos = new Map<string, Movimiento>();
  const sumar = (m: Omit<Movimiento, 'elementos' | 'seccion'> & { y: number; h: number }) => {
    const seccion = seccionDe(secciones, m.y, m.h);
    const clave = `${seccion}|${m.disparo}|${m.que}|${m.via}`;
    const g = grupos.get(clave);
    if (g) { g.elementos++; return; }
    const { y: _y, h: _h, ...resto } = m;
    grupos.set(clave, { ...resto, seccion, elementos: 1 });
  };
  const disparoDe = (x: { t: number; scroll: number }): Disparo => (x.scroll > 0 || x.t > 4000 ? 'al bajar' : 'al cargar');
  const vistos = new Set<string>();
  // Primero lo que sigue corriendo al final (los bucles, con su duración medida), después lo que arrancó al cargar o al bajar.
  for (const a of (c.activas ?? []).filter(cuenta)) {
    if (!infinito(a.veces) || a.tipo === 'CSSTransition') continue;
    const nombre = a.tipo === 'CSSAnimation' ? `animación «${a.nombre}»` : `${a.props.join(', ') || 'movimiento'}`;
    const k = `${a.el}|${a.tipo === 'CSSAnimation' ? a.nombre : a.props.join()}`;
    if (vistos.has(k)) continue; vistos.add(k);
    sumar({ disparo: 'en bucle', que: nombre, ejemplo: a.el, duracion: ms(a.duracion), curva: a.curva || null, via: a.tipo === 'CSSAnimation' ? 'css' : 'js', y: a.y, h: a.h });
  }
  for (const a of (c.anim ?? []).filter(cuenta)) {
    const k = `${a.el}|${a.nombre}`;
    if (vistos.has(k)) continue; vistos.add(k);
    sumar({ disparo: infinito(a.veces) ? 'en bucle' : disparoDe(a), que: `animación «${a.nombre}»`, ejemplo: a.el, duracion: ms(a.duracion), curva: a.curva || null, via: 'css', y: a.y, h: a.h });
  }
  // Transiciones: una por elemento, con todas sus propiedades (opacity + transform = aparecer subiendo).
  const porElemento = new Map<string, { t: CrudoAnimaciones['trans'][number]; props: Set<string> }>();
  for (const t of (c.trans ?? []).filter(cuenta)) {
    const prop = t.prop.replace(/^(border|margin|padding|inset)-(top|right|bottom|left)(-\w+)?$/, (_m, a, _b, c2) => `${a}${c2 ?? ''}`);
    const x = porElemento.get(t.el);
    if (x) x.props.add(prop); else porElemento.set(t.el, { t, props: new Set([prop]) });
  }
  for (const { t, props } of porElemento.values()) {
    sumar({ disparo: disparoDe(t), que: `transición de ${[...props].sort().join(', ')}`, ejemplo: t.el, duracion: ms(t.duracion), curva: t.curva || null, via: 'css', y: t.y, h: t.h });
  }
  for (const a of (c.waapi ?? []).filter(cuenta)) {
    sumar({ disparo: infinito(a.veces) ? 'en bucle' : disparoDe(a), que: a.props.join(', ') || 'movimiento', ejemplo: a.el, duracion: ms(a.duracion), curva: a.curva || null, via: 'js', y: a.y, h: a.h });
  }
  for (const e of (c.estilos ?? []).filter(cuenta).filter(x => x.n >= 2)) {
    sumar({ disparo: e.n > 40 ? 'sigue al scroll' : disparoDe(e), que: e.props.join(', ') || 'transform', ejemplo: e.el, duracion: null, curva: null, via: 'js', y: e.y, h: e.h });
  }
  const orden: Disparo[] = ['al cargar', 'en bucle', 'al bajar', 'sigue al scroll', 'al pasar el mouse'];
  const movimientos = [...grupos.values()]
    .sort((a, b) => (a.seccion ?? 999) - (b.seccion ?? 999) || orden.indexOf(a.disparo) - orden.indexOf(b.disparo) || b.elementos - a.elementos)
    .slice(0, MAX_MOVIMIENTOS);
  return {
    librerias: c.librerias ?? [],
    movimientos,
    // Solo los @keyframes que se usan (o todos si no se pudo saber), como mucho 10.
    keyframes: (c.keyframes ?? []).filter(k => !movimientos.length || movimientos.some(m => m.que === `animación «${k.nombre}»`)).slice(0, 10),
    hover: (c.hover ?? []).slice(0, 12),
    transiciones_enlaces: c.transicionesEnlaces ?? [],
    revelado: { observadores: c.io ?? 0, clases_al_bajar: c.clasesScroll ?? 0 },
  };
}

/** ¿Hay algo que contar? */
export const hayMovimiento = (a: AnimacionesMolde | null | undefined) =>
  !!a && (a.movimientos.length > 0 || a.hover.length > 0 || a.librerias.length > 0 || a.revelado.clases_al_bajar > 0);

/**
 * ¿El molde tiene una marquesina (texto o logos que pasan solos en bucle)? Se ve por la librería «marquesina»
 * (una clase *marquee*), por un bucle que mueve en horizontal (@keyframes con translateX / translate3d) o por un
 * bucle de `transform` con JS sobre algo ancho.
 */
export function hayMarquesina(a: AnimacionesMolde | null | undefined): boolean {
  if (!a) return false;
  if (a.librerias.includes('marquesina')) return true;
  const horizontal = (t: string) => /translateX\(|translate3d\(\s*-?[\d.]+(%|px)|translate:\s*-?[\d.]+(%|px)\s*(0|0px)?\s*[;}]/i.test(t);
  const enBucle = a.movimientos.filter(m => m.disparo === 'en bucle');
  return enBucle.some(m => a.keyframes.some(k => m.que === `animación «${k.nombre}»` && horizontal(k.texto)) || /marquee|marquesina|ticker/i.test(m.ejemplo));
}

/** Las líneas del prompt sobre el movimiento del molde. */
export function lineasAnimaciones(a: AnimacionesMolde, secciones: { tipo: string; titulo: string }[] = []): string[] {
  if (!hayMovimiento(a)) return [];
  const L = ['', '### Movimiento del molde (dale a la página la misma vida)', ''];
  if (a.librerias.length) L.push(`- El molde usa: ${a.librerias.join(', ')}. **No** las agregues: rehaz el efecto con CSS y, si hace falta, unas líneas de JS propio.`);
  if (a.revelado.clases_al_bajar > 0 || a.revelado.observadores > 0) L.push(`- Hay contenido que aparece al bajar (${[a.revelado.observadores ? `${a.revelado.observadores} IntersectionObserver` : '', a.revelado.clases_al_bajar ? 'clases que cambian al hacer scroll' : ''].filter(Boolean).join(', ')}).`);
  const nombreSeccion = (i: number | null) => (i === null ? 'en la página' : `sección ${i + 1}${secciones[i] ? ` (${secciones[i].tipo}${secciones[i].titulo ? ` «${secciones[i].titulo.slice(0, 40)}»` : ''})` : ''}`);
  for (const m of a.movimientos) {
    L.push(`- ${nombreSeccion(m.seccion)} · **${m.disparo}** · ${m.que}${m.elementos > 1 ? ` en ${m.elementos} elementos` : ''}${m.duracion ? ` · ${m.duracion}` : ''}${m.curva && m.curva !== 'ease' ? ` · ${m.curva}` : ''}${m.via === 'js' ? ' · con JS' : ''} · p. ej. ${m.ejemplo}`);
  }
  if (a.keyframes.length) {
    L.push('- @keyframes del molde (como medida del movimiento: escribe los tuyos con otro nombre, no los copies):');
    for (const k of a.keyframes) L.push(`  - ${k.nombre}: ${k.texto}`);
  }
  if (a.hover.length) L.push(`- Al pasar el mouse: ${a.hover.map(h => `${h.selector} → ${h.props.join(', ')}`).join(' | ')}`);
  if (a.transiciones_enlaces.length) L.push(`- Transiciones de enlaces y botones: ${a.transiciones_enlaces.join(' | ')}`);
  if (hayMarquesina(a)) L.push('- **Marquesina:** el molde tiene una cinta que pasa sola. Hazla como dice «Textos grandes y marquesinas» (banda a todo el ancho sin caja, pista con el contenido repetido y `translateX(-50%)` en bucle lineal) y comprueba en la revisión que se mueve y que ningún texto queda cortado (control `texto_cortado`). Si no te sale, quítala: nunca un título gigante quieto dentro de una caja.');
  L.push('- Cómo hacerlo: ver «Movimiento con molde» en tus instrucciones (solo `transform` y `opacity`, `prefers-reduced-motion`, contenido visible sin JS, la portada y el botón de registro nunca escondidos).');
  return L;
}
