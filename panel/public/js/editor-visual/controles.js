/* Panel derecho del editor visual: controles del elemento elegido, o Tema, Secciones y Cambios cuando
   no hay nada elegido. Solo arma HTML; los eventos los atiende index.js (data-ev, data-prop). */
import { E, valorAjuste, tieneAjustes, reglasDePagina } from './estado.js';
import { tipoDe, imgDe, bloqueoDe, sePuedeOcultar, etiquetaDe, rutaDe, seccionesDe, aHex, NOMBRE_TIPO, elementoConFormato, primerTexto } from './dom.js';
import { doc } from './marco.js';
import { esc, ICO } from '../util.js';
import { SECCIONES } from '../estado.js';

const num = v => { const n = parseFloat(v); return Number.isFinite(n) ? n : 0; };
const redondear = (v, paso) => { const d = String(paso).split('.')[1]?.length ?? 0; return Number(v.toFixed(d)); };

/** Qué control tiene cada propiedad y cómo se lee su valor actual de la página. */
export const CTL = {
  'font-size': { n: 'Tamaño de letra', t: 'rango', min: 8, max: 200, paso: 1, u: 'px', leer: cs => num(cs.fontSize) },
  'font-weight': { n: 'Grosor', t: 'lista', ops: [['300', 'Fino'], ['400', 'Normal'], ['500', 'Medio'], ['600', 'Seminegrita'], ['700', 'Negrita'], ['800', 'Extra'], ['900', 'Máximo']], leer: cs => String(Math.min(900, Math.max(100, Math.round(num(cs.fontWeight) / 100) * 100))) },
  'font-style': { n: 'Cursiva', t: 'chips', ops: [['normal', 'No'], ['italic', 'Sí']], leer: cs => cs.fontStyle === 'italic' ? 'italic' : 'normal' },
  'line-height': { n: 'Interlineado', t: 'rango', min: 0.7, max: 2.4, paso: 0.05, u: '', leer: cs => cs.lineHeight === 'normal' ? 1.2 : num(cs.lineHeight) / num(cs.fontSize) },
  'letter-spacing': { n: 'Espacio entre letras', t: 'rango', min: -0.1, max: 0.4, paso: 0.005, u: 'em', leer: cs => cs.letterSpacing === 'normal' ? 0 : num(cs.letterSpacing) / num(cs.fontSize) },
  'text-align': { n: 'Alineación', t: 'chips', ops: [['left', 'Izquierda'], ['center', 'Centro'], ['right', 'Derecha']], leer: cs => ({ start: 'left', end: 'right', justify: 'left', '-webkit-center': 'center' }[cs.textAlign] ?? cs.textAlign) },
  'text-transform': { n: 'Mayúsculas', t: 'chips', ops: [['none', 'Como está'], ['uppercase', 'MAYÚSCULAS']], leer: cs => cs.textTransform === 'uppercase' ? 'uppercase' : 'none' },
  'color': { n: 'Color del texto', t: 'color', leer: cs => aHex(cs.color) },
  'background-color': { n: 'Color de fondo', t: 'color', leer: cs => aHex(cs.backgroundColor) },
  'max-width': { n: 'Ancho máximo', t: 'rango', min: 120, max: 1600, paso: 10, u: 'px', leer: (cs, el) => cs.maxWidth === 'none' ? Math.round(el.getBoundingClientRect().width) : num(cs.maxWidth) },
  'width': { n: 'Ancho', t: 'rango', min: 5, max: 100, paso: 1, u: '%', leer: (cs, el) => { const p = el.parentElement?.clientWidth || 1; return Math.min(100, Math.round(el.getBoundingClientRect().width / p * 100)); } },
  'height': { n: 'Alto', t: 'rango', min: 40, max: 1400, paso: 4, u: 'px', leer: (cs, el) => Math.round(el.getBoundingClientRect().height) },
  'object-fit': { n: 'Cómo llena su espacio', t: 'chips', ops: [['cover', 'Llenar (recorta)'], ['contain', 'Foto completa']], leer: cs => cs.objectFit === 'contain' ? 'contain' : 'cover' },
  'object-position': { n: 'Encuadre', t: 'encuadre' },
  'border-radius': { n: 'Esquinas redondeadas', t: 'rango', min: 0, max: 200, paso: 1, u: 'px', leer: cs => num(cs.borderTopLeftRadius) },
  'opacity': { n: 'Opacidad', t: 'rango', min: 0, max: 1, paso: 0.05, u: '', leer: cs => num(cs.opacity) },
  'padding-top': { n: 'Espacio adentro, arriba', t: 'rango', min: 0, max: 320, paso: 2, u: 'px', leer: cs => num(cs.paddingTop) },
  'padding-bottom': { n: 'Espacio adentro, abajo', t: 'rango', min: 0, max: 320, paso: 2, u: 'px', leer: cs => num(cs.paddingBottom) },
  'margin-top': { n: 'Separación arriba', t: 'rango', min: -200, max: 320, paso: 2, u: 'px', leer: cs => num(cs.marginTop) },
  'margin-bottom': { n: 'Separación abajo', t: 'rango', min: -200, max: 320, paso: 2, u: 'px', leer: cs => num(cs.marginBottom) },
};
const POR_TIPO = {
  texto: ['font-size', 'font-weight', 'font-style', 'line-height', 'letter-spacing', 'text-align', 'text-transform', 'color', 'max-width'],
  boton: ['background-color', 'color', 'font-size', 'font-weight', 'border-radius', 'text-transform'],
  imagen: ['width', 'height', 'object-fit', 'object-position', 'border-radius', 'opacity'],
  seccion: ['background-color', 'padding-top', 'padding-bottom', 'margin-top', 'margin-bottom'],
  contenedor: ['background-color', 'padding-top', 'padding-bottom', 'margin-top', 'margin-bottom', 'max-width', 'border-radius', 'opacity'],
};
const NOMBRES_TEMA = {
  '--rn-fondo': 'Fondo de la página', '--rn-superficie': 'Fondo de tarjetas', '--rn-texto': 'Texto', '--rn-texto-suave': 'Texto secundario',
  '--rn-acento': 'Color principal (botones)', '--rn-acento-texto': 'Texto sobre el color principal', '--rn-borde': 'Bordes y líneas',
  '--rn-error': 'Errores', '--rn-exito': 'Confirmaciones', '--rn-whatsapp': 'Botón de WhatsApp', '--rn-whatsapp-texto': 'Texto del botón de WhatsApp',
};
const nombreSeccion = id => SECCIONES.find(s => s.id === id)?.n ?? id.replace(/[_-]/g, ' ').replace(/^./, c => c.toUpperCase());
const dondeVale = () => E.enLosDos ? 'celular y escritorio' : E.dispositivo === 'celular' ? 'el celular' : 'el escritorio';

/** Valor que muestra un control: el ajuste (si lo hay) o lo que la página tiene ahora. */
export function valorDe(prop, el = E.sel) {
  const propio = valorAjuste(E.selector, prop);
  const c = CTL[prop];
  if (prop === 'object-position') {
    const v = propio ?? el.ownerDocument.defaultView.getComputedStyle(el).objectPosition;
    const [x = '50%', y = '50%'] = String(v).split(/\s+/);
    const pct = s => s.endsWith('%') ? num(s) : s === 'left' || s === 'top' ? 0 : s === 'right' || s === 'bottom' ? 100 : 50;
    return { propio: propio !== undefined, x: pct(x), y: pct(y) };
  }
  if (propio !== undefined) return { propio: true, valor: c.t === 'rango' ? num(propio) : propio };
  const cs = el.ownerDocument.defaultView.getComputedStyle(el);
  let v = c.leer ? c.leer(cs, el) : '';
  if (c.t === 'rango') v = redondear(Math.min(c.max, Math.max(c.min, v)), c.paso);
  return { propio: false, valor: v };
}

function control(prop) {
  const c = CTL[prop], v = valorDe(prop), id = `ctl-${prop}`;
  const quitar = v.propio ? `<button class="dv-x" data-ev="quitar-prop" data-prop="${prop}" title="Volver a como estaba" aria-label="Volver a como estaba">×</button>` : '';
  const cabeza = (salida = '') => `<div class="dv-ctl-top"><label for="${id}">${c.n}</label>${salida}${quitar}</div>`;
  if (c.t === 'rango') return `<div class="dv-ctl${v.propio ? ' propio' : ''}">${cabeza(`<span class="dv-num"><input type="number" data-prop="${prop}" data-par="${id}" value="${v.valor}" min="${c.min}" max="${c.max}" step="${c.paso}" aria-label="${c.n} (número)">${c.u ? `<i>${c.u}</i>` : ''}</span>`)}
    <input type="range" id="${id}" data-prop="${prop}" min="${c.min}" max="${c.max}" step="${c.paso}" value="${v.valor}"></div>`;
  if (c.t === 'lista') return `<div class="dv-ctl${v.propio ? ' propio' : ''}">${cabeza()}<select class="in-txt dv-sel" id="${id}" data-prop="${prop}">${c.ops.map(([k, t]) => `<option value="${k}" ${String(v.valor) === k ? 'selected' : ''}>${t}</option>`).join('')}</select></div>`;
  if (c.t === 'chips') return `<div class="dv-ctl${v.propio ? ' propio' : ''}">${cabeza()}<div class="dv-chips" role="group" aria-label="${c.n}">${c.ops.map(([k, t]) => `<button class="chip" data-ev="valor" data-prop="${prop}" data-valor="${k}" aria-pressed="${String(v.valor) === k}">${t}</button>`).join('')}</div></div>`;
  if (c.t === 'color') return `<div class="dv-ctl dv-ctl-color${v.propio ? ' propio' : ''}">${cabeza()}<input type="color" id="${id}" data-prop="${prop}" value="${v.valor || '#000000'}"></div>`;
  if (c.t === 'encuadre') return `<div class="dv-ctl${v.propio ? ' propio' : ''}">${cabeza()}
    <div class="dv-encuadre"><label>Horizontal<input type="range" data-prop="object-position" data-eje="x" min="0" max="100" step="1" value="${v.x}"></label>
    <label>Vertical<input type="range" data-prop="object-position" data-eje="y" min="0" max="100" step="1" value="${v.y}"></label></div>
    <p class="hint">Qué parte de la foto se ve cuando la recorta.</p></div>`;
  return '';
}

/* ---------- escribir el texto ---------- */
/** Botón para escribir y, si el texto está escrito directo en la plantilla, Negrita y saltos de línea. */
function vEscribir(el) {
  const ed = E.editando;
  if (ed?.formato && (ed.el === el || ed.el.contains(el) || el.contains(ed.el))) {
    return `<div class="dv-formato" role="group" aria-label="Formato del texto"><button class="btn" data-ev="negrita" data-mantener title="Negrita (Ctrl+B)"><strong>N</strong> Negrita</button></div>
      <p class="hint"><strong>Shift+Enter</strong>: salto de línea · <strong>Ctrl+B</strong>: negrita · <strong>Enter</strong>: listo · <strong>Esc</strong>: cancelar.</p>`;
  }
  if (ed && !ed.formato) return '<p class="hint">Este texto sale de una lista o de un dato del código: se escribe sin negrita ni saltos de línea.</p>';
  const nodo = primerTexto(el);
  const conFormato = !!(nodo && elementoConFormato(nodo, E.formato));
  return `<button class="btn" data-ev="editar-texto">Escribir el texto</button><p class="hint">O haz doble clic sobre el texto en la página.${conFormato ? ' Puedes usar negrita (Ctrl+B) y saltos de línea (Shift+Enter).' : ''}</p>`;
}

/* ---------- con un elemento elegido ---------- */
function vElemento() {
  const el = E.sel, tipo = tipoDe(el), b = bloqueoDe(el);
  const img = tipo === 'imagen' ? imgDe(el) : null;
  const ruta = rutaDe(el).slice(-5);
  const nombreEl = n => { const c = [...n.classList].find(x => !/^astro-/.test(x)); return n.hasAttribute('data-seccion') ? nombreSeccion(n.getAttribute('data-seccion')) : `${n.tagName.toLowerCase()}${c ? '.' + c : ''}`; };
  const irA = b?.tipo === 'dato' ? '<button class="btn" data-ev="ir-datos">Cambiar los datos del evento</button>'
    : b?.tipo === 'marca' ? '<button class="btn" data-ev="ir-marca">Abrir Marca</button>'
    : b?.tipo === 'registro' && E.info?.tiene_cuestionario !== false ? '<button class="btn" data-ev="ir-preguntas">Editar preguntas</button>' : '';
  const capas = (E.capas ?? []).filter(c => c.isConnected);
  return `<div class="dv-bloque">
    <div class="dv-sel-top"><div style="min-width:0"><p class="eyebrow">${NOMBRE_TIPO[tipo]}</p><h3 class="dv-etq">${esc(etiquetaDe(el, tipo).replace(/^\S+\s/, '') || NOMBRE_TIPO[tipo])}</h3></div>
      <button class="mini" data-ev="deseleccionar" aria-label="Soltar el elemento" title="Soltar (Esc)">×</button></div>
    <nav class="dv-ruta" aria-label="Contenedores">${ruta.map((n, i) => `<button class="dv-miga" data-ev="sel-ruta" data-i="${rutaDe(el).length - ruta.length + i}" ${n === el ? 'aria-current="true"' : ''}>${esc(nombreEl(n))}</button>`).join('<span aria-hidden="true">›</span>')}</nav>
    ${capas.length > 1 ? `<details class="dv-capas"><summary>Hay ${capas.length} cosas en ese punto</summary><div class="dv-chips">${capas.map((c, i) => `<button class="chip" data-ev="sel-capa" data-i="${i}" aria-pressed="${c === el}">${esc(NOMBRE_TIPO[tipoDe(c)])} · ${esc(c.tagName.toLowerCase())}</button>`).join('')}</div></details>` : ''}
    ${!E.selector ? '<div class="dv-aviso">No encontré una forma estable de nombrar este elemento, así que no se le pueden poner ajustes. Elige el contenedor de arriba.</div>' : ''}
    ${b ? `<div class="dv-aviso">${esc(b.mensaje)}${irA ? `<div class="row" style="margin-top:8px">${irA}</div>` : ''}</div>` : ''}
    ${(tipo === 'texto' || tipo === 'boton') && !b ? vEscribir(el) : ''}
    ${img ? (img.hasAttribute('data-rn-medio') ? `<button class="btn" data-ev="fotos">Cambiar foto</button>` : '<p class="hint">Esta imagen no sale de las fotos del evento: se puede ajustar, pero no cambiar desde aquí.</p>') : ''}
  </div>
  ${E.selector ? `<div class="dv-bloque"><div class="dv-ctl-top"><h3>Ajustes</h3><span class="small muted">en ${dondeVale()}</span></div>
    ${POR_TIPO[tipo].map(control).join('')}
    ${sePuedeOcultar(el) ? `<label class="dv-ocultar"><input type="checkbox" data-ev="ocultar" ${valorAjuste(E.selector, 'display') === 'none' ? 'checked' : ''}> Ocultar en ${dondeVale()}</label>` : ''}
    ${tipo === 'seccion' ? `<div class="row"><button class="btn" data-ev="mover" data-dir="-1">${ICO.arriba}Subir sección</button><button class="btn" data-ev="mover" data-dir="1">${ICO.abajo}Bajar sección</button></div>` : ''}
    ${tieneAjustes(E.selector) ? '<button class="btn-link btn-danger" data-ev="quitar-ajustes">Quitar todos los ajustes de este elemento</button>' : ''}
  </div>` : ''}`;
}

/* ---------- sin nada elegido ---------- */
function vGeneral() {
  const d = doc();
  const secs = d?.body ? seccionesDe(d) : [];
  const reglas = reglasDePagina();
  const pendientes = [...E.textos.map(t => ({ t: 'texto', id: t.id, txt: `"${t.antes}" → "${t.despues}"` })), ...E.imagenes.map(f => ({ t: 'foto', id: f.id, txt: `${f.antes} → ${f.despues}` }))];
  const disp = { todos: 'Celular y escritorio', celular: 'Celular', escritorio: 'Escritorio' };
  const sinAplicar = E.sinAplicar.length ? `<div class="dv-bloque" id="dv-sin-aplicar"><div class="dv-aviso"><h3 style="margin:0 0 4px">Ajustes sin aplicar</h3>
      <p class="small" style="margin:0 0 8px">Pasa cuando la página cambió (por ejemplo, un pedido de cambios a la IA) después de ajustarla a mano. Quítalos y vuelve a ajustar ese elemento.</p>
      <ul class="dv-lista">${E.sinAplicar.map(x => `<li><span class="dv-lista-n">${esc(x.etiqueta)} <span class="muted small">${esc(x.motivo)}</span></span><button class="btn-link btn-danger" data-ev="quitar-regla" data-id="${esc(x.id)}">Quitar</button></li>`).join('')}</ul>
      ${E.sinAplicar.length > 1 ? '<button class="btn" data-ev="quitar-sin-aplicar">Quitar todos</button>' : ''}</div></div>` : '';
  const sinElemento = new Set(E.sinAplicar.map(x => x.id));
  return `${sinAplicar}<div class="dv-bloque dv-ayuda"><p><strong>Clic</strong> en algo de la página para elegirlo. <strong>Doble clic</strong> en un texto para escribir encima.</p>
      <p class="small muted">Los textos y las fotos cambian en todas las páginas que comparten esa parte. Los tamaños y colores, solo en esta página y en ${dondeVale()}.</p></div>
    <div class="dv-bloque"><h3>Secciones</h3>${secs.length ? `<ul class="dv-lista">${secs.map((s, i) => {
      const id = s.getAttribute('data-seccion');
      return `<li><button class="dv-lista-n" data-ev="sel-seccion" data-i="${i}">${esc(nombreSeccion(id))}</button>
        <span class="dv-lista-acc"><button class="mini" data-ev="mover-i" data-i="${i}" data-dir="-1" aria-label="Subir ${esc(nombreSeccion(id))}">${ICO.arriba}</button><button class="mini" data-ev="mover-i" data-i="${i}" data-dir="1" aria-label="Bajar ${esc(nombreSeccion(id))}">${ICO.abajo}</button>
        <label class="sw" title="Ocultar en ${dondeVale()}"><input type="checkbox" data-ev="ocultar-i" data-i="${i}" ${s.ownerDocument.defaultView.getComputedStyle(s).display === 'none' ? 'checked' : ''} ${sePuedeOcultar(s) ? '' : 'disabled'}>Ocultar</label></span></li>`;
    }).join('')}</ul><p class="hint">Ocultar vale para ${dondeVale()}. El orden vale para celular y escritorio.</p>` : '<p class="small muted">Esta página no tiene secciones marcadas.</p>'}</div>
    <div class="dv-bloque"><h3>Colores del tema</h3><p class="hint">Valen para todas las páginas del evento.</p>${E.colores.length ? E.colores.map(c => {
      const propio = E.ajustes.tema[c.nombre];
      return `<div class="dv-ctl dv-ctl-color${propio ? ' propio' : ''}"><div class="dv-ctl-top"><label for="tm${esc(c.nombre)}">${esc(NOMBRES_TEMA[c.nombre] ?? c.nombre.slice(2))}</label>${propio ? `<button class="dv-x" data-ev="quitar-tema" data-var="${esc(c.nombre)}" title="Volver al original" aria-label="Volver al original">×</button>` : ''}</div>
        <input type="color" id="tm${esc(c.nombre)}" data-tema="${esc(c.nombre)}" value="${esc(propio && /^#[0-9a-f]{6}$/i.test(propio) ? propio : c.valor)}"></div>`;
    }).join('') : '<p class="small muted">No encontré colores en el tema de esta página.</p>'}</div>
    <div class="dv-bloque"><h3>Textos y fotos sin guardar</h3>${pendientes.length ? `<ul class="dv-lista">
      ${pendientes.map(p => `<li><span class="dv-lista-n">${p.t === 'texto' ? 'Texto' : 'Foto'}: ${esc(p.txt.length > 90 ? p.txt.slice(0, 88) + '…' : p.txt)}</span><button class="btn-link btn-danger" data-ev="quitar-pend" data-tipo="${p.t}" data-id="${esc(p.id)}">Quitar</button></li>`).join('')}
    </ul>` : '<p class="small muted">Nada todavía.</p>'}</div>
    <div class="dv-bloque"><h3>Ajustes de esta página</h3>${reglas.length ? `<ul class="dv-lista">
      ${reglas.map(r => `<li><button class="dv-lista-n" data-ev="sel-regla" data-id="${esc(r.id)}">${sinElemento.has(r.id) ? '<span class="dv-sin" title="Ya no encuentra su elemento">sin aplicar</span> ' : ''}${esc(r.etiqueta ?? r.selector)} <span class="muted small">${disp[r.dispositivo]} · ${Object.entries(r.propiedades).map(([k, v]) => k === 'display' && v === 'none' ? 'oculto' : k === 'order' ? 'orden' : CTL[k]?.n.toLowerCase() ?? k).join(', ')}</span></button><button class="btn-link btn-danger" data-ev="quitar-regla" data-id="${esc(r.id)}">Quitar</button></li>`).join('')}
    </ul><p class="hint">Incluye los ajustes ya guardados. Clic en uno para ir a ese elemento.</p>` : '<p class="small muted">Esta página no tiene ajustes.</p>'}</div>`;
}

export function vLateral() {
  if (E.cargando) return '<div class="cargando">Preparando la página…</div>';
  const errores = E.erroresGuardado?.length ? `<div class="errores" role="alert"><p><strong>Estos cambios no se pudieron guardar:</strong></p><ul>${E.erroresGuardado.map(e => `<li>${e.cambio ? `<strong>${esc(e.cambio)}</strong>: ` : ''}${esc(e.mensaje)}</li>`).join('')}</ul></div>` : '';
  return errores + (E.sel?.isConnected ? vElemento() : vGeneral());
}
