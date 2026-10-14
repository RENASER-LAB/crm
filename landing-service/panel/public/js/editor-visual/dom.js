/* Lo que el editor visual necesita saber de la página dentro del iframe: selectores estables, qué tipo
   de elemento es, qué está bloqueado y por qué, secciones y variables de color del tema. */

const ANCLA = '[data-seccion], [data-kit], [id]';
/** Clases que no sirven para un selector estable: las de Astro, las de Tailwind con variantes y las raras. */
const claseUtil = c => c && !/^astro-/.test(c) && !/[:[\]/()]/.test(c) && c.length < 48;

function paso(el) {
  const tag = el.tagName.toLowerCase();
  const clases = [...el.classList].filter(claseUtil).slice(0, 2);
  let s = tag + clases.map(c => `.${CSS.escape(c)}`).join('');
  const padre = el.parentElement;
  if (padre) {
    const iguales = [...padre.children].filter(h => h.tagName === el.tagName && clases.every(c => h.classList.contains(c)));
    if (iguales.length > 1) s += `:nth-of-type(${[...padre.children].filter(h => h.tagName === el.tagName).indexOf(el) + 1})`;
  }
  return s;
}
function ancla(el) {
  if (el.id && !/^astro/.test(el.id)) return `#${CSS.escape(el.id)}`;
  if (el.hasAttribute('data-seccion')) return `[data-seccion="${CSS.escape(el.getAttribute('data-seccion'))}"]`;
  if (el.hasAttribute('data-kit')) return `[data-kit="${CSS.escape(el.getAttribute('data-kit'))}"]`;
  return null;
}
export const esUnico = (doc, sel, el) => { try { const l = doc.querySelectorAll(sel); return l.length === 1 && l[0] === el; } catch { return false; } };

/**
 * Selector anclado al ancestro más cercano con data-seccion, data-kit o id; baja con etiqueta + clases
 * propias y :nth-of-type() solo si hace falta. Comprueba que encuentre exactamente ese elemento.
 */
export function selectorDe(el) {
  const doc = el.ownerDocument;
  if (el === doc.body || el === doc.documentElement) return null;
  // Un paso de la cadena: su ancla si es única; si no, etiqueta + clases (+ data-kit) + :nth-of-type().
  const pasoDe = n => {
    const a = ancla(n);
    if (a && esUnico(doc, a, n)) return a;
    const kit = n.getAttribute('data-kit');
    const p = paso(n);
    return kit ? p.replace(/^([a-z0-9-]+(?:\.[^\s:]+)*)/i, `$1[data-kit="${CSS.escape(kit)}"]`) : p;
  };
  const propio = pasoDe(el);
  if (esUnico(doc, propio, el) && ancla(el)) return propio;
  // Cadena exacta (con ">") desde cada ancla posible hasta el elemento; a la primera única, se intenta acortar.
  const cadena = [propio];
  for (let cur = el.parentElement; cur && cur !== doc.documentElement; cur = cur.parentElement) {
    const a = cur === doc.body ? 'body' : (ancla(cur) && esUnico(doc, ancla(cur), cur) ? ancla(cur) : null);
    if (a) {
      const corto = `${a} ${propio}`;
      if (esUnico(doc, corto, el)) return corto;
      const largo = `${a} > ${cadena.join(' > ')}`;
      if (esUnico(doc, largo, el)) return largo;
      if (cur === doc.body) break;
    }
    cadena.unshift(pasoDe(cur));
  }
  return null;
}

/* ---------- Tipos de elemento ---------- */
const TEXTUALES = new Set(['H1', 'H2', 'H3', 'H4', 'H5', 'H6', 'P', 'LI', 'SPAN', 'A', 'STRONG', 'EM', 'B', 'I', 'SMALL', 'DT', 'DD', 'LABEL', 'BLOCKQUOTE', 'FIGCAPTION', 'Q', 'CITE', 'MARK', 'SUMMARY', 'LEGEND', 'TD', 'TH']);
export const tieneTextoPropio = el => [...el.childNodes].some(n => n.nodeType === 3 && n.data.trim());

/** 'imagen' | 'seccion' | 'boton' | 'texto' | 'contenedor' */
export function tipoDe(el) {
  if (el.tagName === 'IMG' || el.tagName === 'PICTURE' || el.tagName === 'VIDEO' || el.tagName === 'svg' || el.tagName === 'SVG') return 'imagen';
  if (el.hasAttribute('data-seccion')) return 'seccion';
  if (el.matches('[data-kit="cta"], .rn-boton, button, [role="button"], a[class*="boton"], a[class*="pildora"], a[class*="btn"]')) return 'boton';
  if (TEXTUALES.has(el.tagName) || tieneTextoPropio(el)) return 'texto';
  return 'contenedor';
}
/** El <img> de un elemento de tipo imagen (el picture apunta a su img). */
export const imgDe = el => el.tagName === 'IMG' ? el : el.querySelector?.('img');

export const NOMBRE_TIPO = { imagen: 'Imagen', seccion: 'Sección', boton: 'Botón', texto: 'Texto', contenedor: 'Bloque' };

/* ---------- Bloqueos (§1) ---------- */
const BLOQUEOS = [
  { sel: '[data-kit-dato], [data-kit="sesiones"], [data-kit="plan"], [data-kit="cuenta-regresiva"]', tipo: 'dato',
    mensaje: 'Este dato sale del formulario del evento (fecha, hora, lugar, cupos o precios). Se cambia en los datos del evento, no aquí.' },
  { sel: '[data-kit="cifras"], [data-kit="testimonios"], [data-kit="ponente"]', tipo: 'marca',
    mensaje: 'Este texto sale de Marca (cifras, testimonios o ponente). Se cambia en Marca y vale para todos los eventos.' },
  { sel: '[data-kit="registro"], [data-kit="cabecera-registro"]', tipo: 'registro',
    mensaje: 'Los textos del formulario se cambian en el editor de preguntas. Dentro del formulario tampoco se puede ocultar nada.' },
  { sel: '[data-kit="pie"]', tipo: 'pie',
    mensaje: 'El pie es igual en todas las páginas: no se cambia su texto ni se puede ocultar. Sí sus colores.' },
];
/** Por qué no se puede editar el texto de este elemento, o null. */
export function bloqueoDe(el) {
  for (const b of BLOQUEOS) if (el.closest(b.sel)) return b;
  return null;
}
/** Dentro del formulario o en el pie no se oculta nada. */
export const sePuedeOcultar = el => !el.closest('[data-kit="registro"], [data-kit="pie"]');

/** Nombre corto para listas: Texto "Crea tu reino", Imagen "kelin-1.png", Sección "portada". */
export function etiquetaDe(el, tipo = tipoDe(el)) {
  const corto = s => { s = s.replace(/\s+/g, ' ').trim(); return s.length > 38 ? s.slice(0, 36) + '…' : s; };
  if (tipo === 'seccion') return `Sección "${el.getAttribute('data-seccion')}"`;
  if (tipo === 'imagen') { const i = imgDe(el); const m = i?.getAttribute('data-rn-medio') || i?.getAttribute('alt') || el.tagName.toLowerCase(); return `Imagen "${corto(m)}"`; }
  const t = corto(el.textContent || '');
  return `${NOMBRE_TIPO[tipo]}${t ? ` "${t}"` : ` <${el.tagName.toLowerCase()}>`}`.slice(0, 120);
}

/** Ruta de contenedores desde body (sin incluirlo) hasta el elemento. */
export function rutaDe(el) {
  const r = [];
  for (let cur = el; cur && cur !== cur.ownerDocument.body && cur !== cur.ownerDocument.documentElement; cur = cur.parentElement) r.unshift(cur);
  return r;
}

/* ---------- Texto en un punto ---------- */
/** El nodo de texto (con contenido) bajo el punto (x, y) del iframe. */
export function textoEn(doc, x, y) {
  let nodo = null;
  if (doc.caretPositionFromPoint) nodo = doc.caretPositionFromPoint(x, y)?.offsetNode ?? null;
  else if (doc.caretRangeFromPoint) nodo = doc.caretRangeFromPoint(x, y)?.startContainer ?? null;
  if (nodo?.nodeType === 3 && nodo.data.trim()) return nodo;
  // Si el punto cae en el elemento y no en la letra, el primer texto propio del elemento.
  const el = doc.elementFromPoint(x, y);
  return el ? primerTexto(el) : null;
}
export function primerTexto(el) {
  const w = el.ownerDocument.createTreeWalker(el, 4 /* SHOW_TEXT */, { acceptNode: n => n.data.trim() && !n.parentElement.closest('script, style, noscript, template') ? 1 : 3 });
  return w.nextNode();
}
/** Todos los nodos de texto de la página cuyo texto es "texto" (espacios aparte). */
export function textosIguales(doc, texto) {
  const buscado = texto.replace(/\s+/g, ' ').trim(), r = [];
  const w = doc.createTreeWalker(doc.body, 4, { acceptNode: n => n.data.replace(/\s+/g, ' ').trim() === buscado && !n.parentElement.closest('script, style, noscript, template, [data-rn-editando]') ? 1 : 3 });
  for (let n = w.nextNode(); n; n = w.nextNode()) r.push(n);
  return r;
}
/** El data-rn-src del elemento más cercano que lo tenga (la pista para ubicar el texto en el código). */
export const pistaDe = el => el?.closest?.('[data-rn-src]')?.getAttribute('data-rn-src') ?? undefined;

/* ---------- Negrita y saltos de línea ---------- */
const FORMATO = new Set(['STRONG', 'B', 'EM', 'I', 'BR']);
const soloFormato = n => [...n.childNodes].every(c => c.nodeType === 3 || c.nodeType === 8 || (c.nodeType === 1 && FORMATO.has(c.tagName) && soloFormato(c)));

/**
 * El elemento que se edita con formato para este nodo de texto: el primer ancestro que no es de formato,
 * si su data-rn-src está en `formato` (el servidor sabe que su contenido está escrito directo en la
 * plantilla) y en la página solo tiene texto, <strong>, <b>, <em>, <i> y <br>. Si no, null.
 */
export function elementoConFormato(nodo, formato) {
  let el = nodo?.nodeType === 3 ? nodo.parentElement : nodo;
  while (el && FORMATO.has(el.tagName)) el = el.parentElement;
  const pista = el?.getAttribute?.('data-rn-src');
  if (!pista || !formato?.has(pista)) return null;
  return soloFormato(el) ? el : null;
}

const escHtml = s => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
/** El contenido del elemento como lo guarda el servidor: texto escapado, <strong>, <em> y <br>. */
export function htmlLimpio(el) {
  const ir = (n, en) => {
    let s = '';
    for (const c of n.childNodes) {
      if (c.nodeType === 3) { s += escHtml(c.data.replace(/\s+/g, ' ')); continue; }
      if (c.nodeType !== 1) continue;
      const t = c.tagName;
      if (t === 'BR') s += '<br>';
      else if (t === 'STRONG' || t === 'B') { const x = ir(c, { ...en, strong: true }); s += en.strong || !x.trim() ? x : `<strong>${x}</strong>`; }
      else if (t === 'EM' || t === 'I') { const x = ir(c, { ...en, em: true }); s += en.em || !x.trim() ? x : `<em>${x}</em>`; }
      else if (t === 'DIV' || t === 'P') { const x = ir(c, en); s += (s && x ? '<br>' : '') + x; } // Chrome a veces arma bloques
      else s += ir(c, en);
    }
    return s;
  };
  return ir(el, {}).replace(/ {2,}/g, ' ').replace(/^(?:\s|<br>)+|(?:\s|<br>)+$/g, '');
}
/** El texto sin formato del elemento (un salto de línea cuenta como espacio), como lo compara el servidor. */
export function textoPlano(el) {
  const ir = n => [...n.childNodes].map(c => c.nodeType === 3 ? c.data : c.nodeType === 1 ? (c.tagName === 'BR' ? ' ' : ir(c)) : '').join('');
  return ir(el).replace(/\s+/g, ' ').trim();
}

/* ---------- Secciones ---------- */
/** Secciones de primer nivel (las que no están dentro de otra sección), en orden visual. */
export function seccionesDe(doc) {
  return [...doc.querySelectorAll('[data-seccion]')].filter(s => !s.parentElement.closest('[data-seccion]'));
}

/* ---------- Variables de color del tema ---------- */
function reglasDe(hoja) { try { return [...hoja.cssRules]; } catch { return []; } }
function* recorrer(reglas) {
  for (const r of reglas) {
    if (r.cssRules && !r.selectorText) yield* recorrer([...r.cssRules]); // @layer, @media, @supports
    else if (r.selectorText) yield r;
  }
}
/** Variables de :root que son colores, con su valor actual en #rrggbb. */
export function coloresDelTema(doc) {
  const nombres = new Set();
  for (const hoja of doc.styleSheets) {
    if (hoja.ownerNode?.id === 'rn-ajustes-editor') continue;
    for (const r of recorrer(reglasDe(hoja))) {
      if (!/(^|,)\s*(:root|html)(\s*,|\s*$|:root)/.test(r.selectorText)) continue;
      for (let i = 0; i < r.style.length; i++) if (r.style[i].startsWith('--')) nombres.add(r.style[i]);
    }
  }
  const raiz = getComputedStyle(doc.documentElement);
  const marco = doc.createElement('div'), sonda = doc.createElement('div');
  marco.style.cssText = 'position:absolute;width:0;height:0;overflow:hidden;color:rgb(1, 2, 3)';
  marco.append(sonda); doc.body.append(marco);
  const r = [];
  for (const n of nombres) {
    const crudo = raiz.getPropertyValue(n).trim();
    if (!crudo) continue;
    sonda.style.color = ''; sonda.style.color = `var(${n})`;
    const c = getComputedStyle(sonda).color;
    if (!c || c === 'rgb(1, 2, 3)') continue;
    const hex = aHex(c);
    if (hex) r.push({ nombre: n, valor: hex, crudo });
  }
  marco.remove();
  return r.sort((a, b) => a.nombre.localeCompare(b.nombre));
}
/** "rgb(244, 112, 15)" o "rgba(…)" → "#f4700f". */
export function aHex(c) {
  const m = /rgba?\(\s*([\d.]+)[,\s]+([\d.]+)[,\s]+([\d.]+)(?:[,\s/]+([\d.]+%?))?\s*\)/.exec(c);
  if (!m) return null;
  if (m[4] !== undefined && parseFloat(m[4]) === 0) return null;
  return '#' + [m[1], m[2], m[3]].map(v => Math.round(Number(v)).toString(16).padStart(2, '0')).join('');
}
