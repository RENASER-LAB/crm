/* El iframe del editor visual: escala (celular 390 px, escritorio 1280 px), resaltado y selección,
   edición de textos en el lugar, vista en vivo de los ajustes y de las fotos cambiadas. */
import { E, cambiar, css, nuevoId } from './estado.js';
import { bloqueoDe, tipoDe, NOMBRE_TIPO, textoEn, textosIguales, pistaDe, imgDe, elementoConFormato, htmlLimpio, textoPlano } from './dom.js';
import { urlFoto, urlVista } from './api.js';

const ANCHO = { celular: 390, escritorio: 1280 };
/** Los nodos de texto y las fotos tocados en la página cargada: id del cambio → nodo y cómo estaba. */
const nodos = new Map();
const fotos = new Map();
/** Los elementos editados con formato: id del cambio → elemento, su HTML y su texto originales. */
const conFormato = new Map();
let iframe = null, lienzo = null, cajaHover = null, cajaSel = null, raf = 0, hover = null;
let al = {};

export const doc = () => { try { return iframe?.contentDocument ?? null; } catch { return null; } };

/** Arma el escenario dentro de "contenedor". "eventos": { seleccionar(el), bloqueado(b), cargada(), teclas(ev) }. */
export function montar(contenedor, eventos) {
  al = eventos;
  contenedor.innerHTML = `<div class="dv-medida"><div class="dv-lienzo"><iframe title="Página que estás editando"></iframe>
    <div class="dv-capa" aria-hidden="true"><div class="dv-caja hover" hidden></div><div class="dv-caja sel" hidden><span class="tag"></span></div></div></div></div>`;
  iframe = contenedor.querySelector('iframe');
  lienzo = contenedor.querySelector('.dv-lienzo');
  [cajaHover, cajaSel] = contenedor.querySelectorAll('.dv-caja');
  iframe.addEventListener('load', alCargar);
  new ResizeObserver(escalar).observe(contenedor);
  cancelAnimationFrame(raf);
  const seguir = () => { if (!iframe?.isConnected) return; posicionar(); raf = requestAnimationFrame(seguir); };
  raf = requestAnimationFrame(seguir);
}

export function cargar(ruta, recargar = false) {
  if (!iframe) return;
  const url = urlVista(E.evento, ruta) + (recargar ? `?v=${Date.now()}` : '');
  E.sel = null; hover = null;
  iframe.src = url;
}

export function escalar() {
  if (!lienzo) return;
  const medida = lienzo.parentElement, escena = medida.parentElement;
  const ancho = ANCHO[E.dispositivo];
  const libreW = escena.clientWidth - 32, libreH = escena.clientHeight - 32;
  const s = Math.min(1, libreW / ancho);
  lienzo.style.width = `${ancho}px`;
  lienzo.style.height = `${Math.max(320, libreH / s)}px`;
  lienzo.style.transform = `scale(${s})`;
  lienzo.style.setProperty('--escala', s);
  medida.style.width = `${ancho * s}px`;
  medida.style.height = `${Math.max(320, libreH)}px`;
  medida.classList.toggle('cel', E.dispositivo === 'celular');
}

/* ---------- al cargar una página ---------- */
function alCargar() {
  const d = doc();
  if (!d?.documentElement) return;
  nodos.clear(); fotos.clear(); conFormato.clear(); E.editando = null;
  E.pagina = d.documentElement.dataset.rnPagina || E.paginaId;
  // Estilo del editor dentro de la página, y los ajustes en vivo en lugar de los del build.
  d.getElementById('rn-ajustes')?.remove();
  const base = d.createElement('style');
  base.id = 'rn-editor-base';
  base.textContent = `[data-rn-editando]{outline:2px solid #6AA4FF;outline-offset:3px;border-radius:2px;background:rgba(106,164,255,.14);cursor:text}
    [data-rn-editando="texto"]{-webkit-user-modify:read-write-plaintext-only}
    html{cursor:default}a,button,[role="button"],summary,label{cursor:default!important}`;
  const vivo = d.createElement('style');
  vivo.id = 'rn-ajustes-editor';
  d.head.append(base, vivo);
  pintarCss();
  const w = d.defaultView;
  w.addEventListener('click', alClic, true);
  w.addEventListener('dblclick', alDobleClic, true);
  w.addEventListener('submit', ev => { ev.preventDefault(); ev.stopPropagation(); }, true);
  w.addEventListener('mousemove', ev => { hover = ev.target?.nodeType === 1 ? ev.target : null; }, true);
  d.documentElement.addEventListener('mouseleave', () => { hover = null; });
  w.addEventListener('keydown', ev => { if (!E.editando) al.teclas?.(ev); }, true);
  // El doble clic no selecciona la palabra: se edita el texto entero.
  w.addEventListener('mousedown', ev => { if (ev.detail > 1 && !E.editando?.span.contains(ev.target)) ev.preventDefault(); }, true);
  w.addEventListener('auxclick', ev => { ev.preventDefault(); ev.stopPropagation(); }, true);
  reaplicar();
  al.cargada?.();
}

export function pintarCss() {
  const v = doc()?.getElementById('rn-ajustes-editor');
  if (v) v.textContent = css();
}

/* ---------- resaltado ---------- */
function caja(c, el, conTag) {
  if (!el || !el.isConnected) { c.hidden = true; return; }
  const r = el.getBoundingClientRect();
  if (!r.width && !r.height) { c.hidden = true; return; }
  c.hidden = false;
  Object.assign(c.style, { left: `${r.left}px`, top: `${r.top}px`, width: `${r.width}px`, height: `${r.height}px` });
  if (conTag) {
    const t = c.firstElementChild, tipo = tipoDe(el);
    t.textContent = `${NOMBRE_TIPO[tipo]} · ${el.tagName.toLowerCase()}`;
    c.classList.toggle('abajo', r.top < 24);
  }
}
function posicionar() {
  if (!cajaSel) return;
  caja(cajaSel, E.sel, true);
  caja(cajaHover, hover && hover !== E.sel && !E.editando ? hover : null, false);
}

/* ---------- clics ---------- */
function alClic(ev) {
  if (E.editando && E.editando.span.contains(ev.target)) return; // mover el cursor dentro del texto
  ev.preventDefault(); ev.stopPropagation();
  if (E.editando) confirmarTexto();
  const d = doc();
  const el = ev.target?.nodeType === 1 ? ev.target : ev.target?.parentElement;
  if (!el || el === d.documentElement || el === d.body) return al.seleccionar?.(null);
  // Lo que hay apilado en ese punto (una foto debajo de un texto, un velo encima de la foto).
  const capas = d.elementsFromPoint(ev.clientX, ev.clientY).filter(c => c !== d.documentElement && c !== d.body && !c.closest('[data-rn-editando]')).slice(0, 8);
  al.seleccionar?.(el, { capas });
}
function alDobleClic(ev) {
  ev.preventDefault(); ev.stopPropagation();
  if (E.editando) return;
  const nodo = textoEn(doc(), ev.clientX, ev.clientY);
  if (nodo) editarTexto(nodo);
}

/* ---------- edición de textos en el lugar ---------- */
/**
 * Empieza a editar un nodo de texto. Si su elemento está escrito directo en la plantilla, se edita el
 * elemento entero con negrita y saltos de línea; si no, solo ese texto, sin formato. Devuelve false si
 * está bloqueado.
 */
export function editarTexto(nodo) {
  const d = doc();
  if (!nodo || !d || E.editando) return false;
  const rico = elementoConFormato(nodo, E.formato);
  if (rico) return editarConFormato(rico);
  const el = nodo.parentElement;
  const b = bloqueoDe(el);
  if (b) { al.bloqueado?.(b); return false; }
  if (el.closest('script, style, noscript, template, svg')) return false;
  const lead = nodo.data.match(/^\s*/)[0], trail = nodo.data.slice(lead.length).match(/\s*$/)[0];
  const actual = nodo.data.slice(lead.length, nodo.data.length - trail.length);
  const span = d.createElement('span');
  span.setAttribute('data-rn-editando', 'texto');
  try { span.contentEditable = 'plaintext-only'; } catch { span.contentEditable = 'true'; }
  if (span.contentEditable !== 'plaintext-only') span.contentEditable = 'true';
  span.spellcheck = true;
  span.textContent = actual;
  const izq = d.createTextNode(lead), der = d.createTextNode(trail);
  nodo.replaceWith(izq, span, der);
  E.editando = { nodo, span, izq, der, lead, trail, actual };
  span.addEventListener('keydown', ev => {
    if (ev.key === 'Enter') { ev.preventDefault(); confirmarTexto(); }
    else if (ev.key === 'Escape') { ev.preventDefault(); cancelarTexto(); }
    ev.stopPropagation();
  });
  span.addEventListener('paste', ev => {
    ev.preventDefault();
    const t = (ev.clipboardData?.getData('text/plain') ?? '').replace(/\s+/g, ' ');
    d.execCommand('insertText', false, t);
  });
  span.addEventListener('blur', () => setTimeout(() => { if (E.editando?.span === span) confirmarTexto(); }, 0));
  span.focus();
  const rango = d.createRange(); rango.selectNodeContents(span);
  const s = d.getSelection(); s.removeAllRanges(); s.addRange(rango);
  al.seleccionar?.(el);
  return true;
}
function cerrarEdicion(texto) {
  const ed = E.editando; if (!ed) return;
  E.editando = null;
  ed.nodo.data = ed.lead + texto + ed.trail;
  ed.izq.remove(); ed.der.remove();
  ed.span.replaceWith(ed.nodo);
}
export function cancelarTexto() {
  const ed = E.editando; if (!ed) return;
  if (ed.formato) { cerrarFormato(); ed.el.innerHTML = ed.htmlAntes; return; }
  cerrarEdicion(ed.actual);
}
export function confirmarTexto() {
  const ed = E.editando; if (!ed) return;
  if (ed.formato) return confirmarFormato();
  const nuevo = (ed.span.textContent ?? '').replace(/\s+/g, ' ').trim();
  if (!nuevo) { cerrarEdicion(ed.actual); al.aviso?.('El texto no puede quedar vacío. Si quieres quitarlo, oculta el elemento.'); return; }
  if (nuevo.length > 2000) { cerrarEdicion(ed.actual); al.aviso?.('Ese texto es demasiado largo (máx. 2000 caracteres).'); return; }
  cerrarEdicion(nuevo);
  if (nuevo === ed.actual) return;
  let id = [...nodos].find(([, v]) => v.nodo === ed.nodo)?.[0];
  const antes = id ? nodos.get(id).antes : ed.actual;
  cambiar(() => {
    if (!id) { id = nuevoId(); nodos.set(id, { nodo: ed.nodo, lead: ed.lead, trail: ed.trail, antes }); }
    const i = E.textos.findIndex(t => t.id === id);
    if (nuevo === antes) { if (i >= 0) E.textos.splice(i, 1); return; }
    const rec = { id, antes, despues: nuevo, pista: pistaDe(ed.nodo.parentElement) };
    if (i >= 0) E.textos[i] = { ...E.textos[i], despues: nuevo }; else E.textos.push(rec);
  });
}

/* ---------- textos con formato (negrita y saltos de línea) ---------- */
function editarConFormato(el) {
  const d = doc();
  const b = bloqueoDe(el);
  if (b) { al.bloqueado?.(b); return false; }
  const ctl = new AbortController(), on = { signal: ctl.signal };
  E.editando = { formato: true, el, span: el, htmlAntes: el.innerHTML, ctl };
  el.setAttribute('data-rn-editando', 'formato');
  el.contentEditable = 'true';
  el.spellcheck = true;
  el.addEventListener('keydown', ev => {
    const mod = ev.ctrlKey || ev.metaKey, k = ev.key.toLowerCase();
    if (ev.key === 'Enter' && ev.shiftKey) { ev.preventDefault(); if (!d.execCommand('insertLineBreak')) d.execCommand('insertHTML', false, '<br>'); }
    else if (ev.key === 'Enter') { ev.preventDefault(); confirmarTexto(); }
    else if (ev.key === 'Escape') { ev.preventDefault(); cancelarTexto(); }
    else if (mod && k === 'b') { ev.preventDefault(); d.execCommand('bold'); }
    else if (mod && (k === 'i' || k === 'u')) ev.preventDefault(); // solo negrita
    ev.stopPropagation();
  }, on);
  el.addEventListener('paste', ev => {
    ev.preventDefault();
    d.execCommand('insertText', false, (ev.clipboardData?.getData('text/plain') ?? '').replace(/\s+/g, ' '));
  }, on);
  el.addEventListener('blur', () => setTimeout(() => { if (E.editando?.el === el && d.activeElement !== el) confirmarTexto(); }, 0), on);
  el.focus();
  const rango = d.createRange(); rango.selectNodeContents(el);
  const s = d.getSelection(); s.removeAllRanges(); s.addRange(rango);
  al.seleccionar?.(el);
  return true;
}
function cerrarFormato() {
  const ed = E.editando; if (!ed) return;
  E.editando = null;
  ed.ctl.abort();
  ed.el.removeAttribute('contenteditable');
  ed.el.removeAttribute('data-rn-editando');
  ed.el.removeAttribute('spellcheck');
}
function confirmarFormato() {
  const ed = E.editando, el = ed.el;
  const html = htmlLimpio(el), texto = textoPlano(el);
  cerrarFormato();
  if (!texto) { el.innerHTML = ed.htmlAntes; al.aviso?.('El texto no puede quedar vacío. Si quieres quitarlo, oculta el elemento.'); return; }
  if (texto.length > 2000) { el.innerHTML = ed.htmlAntes; al.aviso?.('Ese texto es demasiado largo (máx. 2000 caracteres).'); return; }
  let id = [...conFormato].find(([, v]) => v.el === el)?.[0];
  // Cómo estaba al cargar la página (no al empezar esta edición): con eso compara el servidor.
  let orig = id ? conFormato.get(id) : null;
  if (!orig) {
    const tmp = el.ownerDocument.createElement('div');
    tmp.innerHTML = ed.htmlAntes;
    orig = { el, html: htmlLimpio(tmp), texto: textoPlano(tmp), htmlDom: ed.htmlAntes };
  }
  if (html === orig.html && !id) { el.innerHTML = ed.htmlAntes; return; } // no cambió nada
  el.innerHTML = html;
  cambiar(() => {
    if (!id) { id = nuevoId(); conFormato.set(id, orig); }
    const i = E.textos.findIndex(t => t.id === id);
    if (html === orig.html) { if (i >= 0) E.textos.splice(i, 1); return; }
    const rec = { id, antes: orig.texto, despues: texto, html, pista: el.getAttribute('data-rn-src') };
    if (i >= 0) E.textos[i] = rec; else E.textos.push(rec);
  });
}
/** Pone en negrita lo elegido del texto que se está editando (botón del panel). */
export function negrita() {
  const ed = E.editando;
  if (!ed?.formato) return false;
  ed.el.focus();
  doc()?.execCommand('bold');
  return true;
}

/* ---------- fotos ---------- */
function verFoto(ent, nombre) {
  ent.img.removeAttribute('srcset'); ent.img.removeAttribute('sizes');
  ent.img.src = urlFoto(E.evento, nombre);
  for (const f of ent.fuentes) f.el.removeAttribute('srcset');
}
function devolverFoto(ent) {
  for (const k of ['src', 'srcset', 'sizes']) ent.orig[k] === null ? ent.img.removeAttribute(k) : ent.img.setAttribute(k, ent.orig[k]);
  for (const f of ent.fuentes) f.srcset === null ? f.el.removeAttribute('srcset') : f.el.setAttribute('srcset', f.srcset);
}
function registrarFoto(id, img) {
  const ent = { img, orig: { src: img.getAttribute('src'), srcset: img.getAttribute('srcset'), sizes: img.getAttribute('sizes') },
    fuentes: img.parentElement?.tagName === 'PICTURE' ? [...img.parentElement.querySelectorAll('source')].map(el => ({ el, srcset: el.getAttribute('srcset') })) : [] };
  fotos.set(id, ent);
  return ent;
}
/** Cambia la foto del elemento seleccionado por "nombre" (de medios/ o "marca/fotos/…"). */
export function cambiarFoto(el, nombre) {
  const img = imgDe(el);
  const antesMedio = img?.getAttribute('data-rn-medio');
  if (!img || !antesMedio) return false;
  let id = [...fotos].find(([, v]) => v.img === img)?.[0];
  cambiar(() => {
    if (!id) { id = nuevoId(); registrarFoto(id, img); }
    const i = E.imagenes.findIndex(t => t.id === id);
    if (nombre === antesMedio) { if (i >= 0) E.imagenes.splice(i, 1); return; }
    if (i >= 0) E.imagenes[i] = { ...E.imagenes[i], despues: nombre };
    else E.imagenes.push({ id, antes: antesMedio, despues: nombre, pista: pistaDe(img) });
  });
  return true;
}

/* ---------- el DOM al día con el estado (deshacer, rehacer, quitar) ---------- */
export function sincronizar() {
  for (const [id, v] of conFormato) {
    if (E.editando?.el === v.el) continue;
    const t = E.textos.find(x => x.id === id);
    v.el.innerHTML = t ? t.html : v.htmlDom;
  }
  for (const [id, v] of nodos) {
    const t = E.textos.find(x => x.id === id);
    v.nodo.data = v.lead + (t ? t.despues : v.antes) + v.trail;
  }
  for (const [id, v] of fotos) {
    const f = E.imagenes.find(x => x.id === id);
    f ? verFoto(v, f.despues) : devolverFoto(v);
  }
  reaplicar();
}
/** Al cargar una página (o al deshacer un cambio que no está en ella), busca los nodos de los cambios pendientes. */
function reaplicar() {
  const d = doc(); if (!d?.body) return;
  for (const t of E.textos) {
    if (nodos.has(t.id) || conFormato.has(t.id)) continue;
    if (t.html !== undefined) {
      let el = null;
      try { el = [...d.querySelectorAll(`[data-rn-src="${CSS.escape(t.pista)}"]`)].find(x => textoPlano(x) === t.antes) ?? null; } catch { /* pista rara */ }
      if (!el) continue;
      conFormato.set(t.id, { el, html: htmlLimpio(el), texto: t.antes, htmlDom: el.innerHTML });
      el.innerHTML = t.html;
      continue;
    }
    const candidatos = textosIguales(d, t.antes);
    const nodo = candidatos.find(n => pistaDe(n.parentElement) === t.pista) ?? (t.todas || !t.pista ? candidatos[0] : candidatos.length === 1 ? candidatos[0] : null);
    if (!nodo) continue;
    const lead = nodo.data.match(/^\s*/)[0], trail = nodo.data.slice(lead.length).match(/\s*$/)[0];
    nodos.set(t.id, { nodo, lead, trail, antes: t.antes });
    nodo.data = lead + t.despues + trail;
  }
  for (const f of E.imagenes) {
    if (fotos.has(f.id)) continue;
    const img = [...d.querySelectorAll('img[data-rn-medio]')].find(i => i.getAttribute('data-rn-medio') === f.antes && (!f.pista || pistaDe(i) === f.pista));
    if (img) verFoto(registrarFoto(f.id, img), f.despues);
  }
}
/** Para la lista de cambios: el nodo de un texto pendiente en la página cargada. */
export const nodoDe = id => nodos.get(id)?.nodo ?? conFormato.get(id)?.el ?? null;
