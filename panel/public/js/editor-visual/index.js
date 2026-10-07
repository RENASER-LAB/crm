/* Editor visual (specs/fase-4-editor-visual.md): #/editar/<evento>. La página va en un iframe del mismo
   origen y se edita directo; Guardar manda textos, fotos y ajustes al servidor, que exporta de nuevo. */
import { S } from '../estado.js';
import { esc, toast, ICO } from '../util.js';
import { valorValido } from '../ajustes-css.js';
import * as api from './api.js';
import { E, reiniciar, conInfo, cambiar, deshacer, rehacer, hayPendientes, cuantosPendientes, fijar, quitarAjustes, valorAjuste, dispositivoActivo } from './estado.js';
import * as marco from './marco.js';
import { vLateral, CTL } from './controles.js';
import { selectorDe, etiquetaDe, rutaDe, seccionesDe, coloresDelTema, primerTexto, sePuedeOcultar } from './dom.js';

let ctx = null;
const $ = s => document.querySelector(s);
const paginas = () => E.info?.paginas?.length ? E.info.paginas : [{ id: 'landing', nombre: 'Landing', ruta: '/' }];
const paginaActual = () => paginas().find(p => p.id === E.paginaId) ?? paginas()[0];
const campana = () => E.info?.campana ?? S.eventos.find(e => e.evento === E.evento)?.campana ?? S.detalle?.campana ?? E.evento;

/* ---------- abrir y salir ---------- */
export function abrir(evento, c) {
  ctx = c;
  reiniciar(evento);
  E.alCambiar = alCambiar;
  void cargarInfo(false);
}
async function cargarInfo(recargar) {
  E.cargando = true; E.error = null; pintar();
  const r = await api.info(E.evento);
  if (!r.ok) { E.cargando = false; E.error = r.datos.error || 'No se pudo abrir el editor.'; pintar(); return; }
  conInfo(r.datos);
  E.info.medios = { evento: r.datos.medios?.evento ?? [], marca: r.datos.medios?.marca ?? [] };
  E.cargando = false;
  if (!paginas().some(p => p.id === E.paginaId)) E.paginaId = paginas()[0].id;
  pintar();
  marco.cargar(paginaActual().ruta, recargar);
}
export const hayCambios = () => S.vista === 'diseno' && hayPendientes();
export const abierto = () => E.evento;
/** Antes de salir del editor con cambios sin guardar. */
export async function confirmarSalida() {
  if (!hayPendientes()) return true;
  const v = await dialogo({ titulo: 'Tienes cambios sin guardar', html: `<p class="muted">Si sales ahora se pierden (${cuantosPendientes()}).</p>`,
    botones: [{ texto: 'Seguir editando', valor: false }, { texto: 'Salir sin guardar', valor: true, peligro: true }] });
  if (v) { E.textos = []; E.imagenes = []; E.ajustes = JSON.parse(JSON.stringify(E.guardados)); }
  return !!v;
}

/* ---------- vista ---------- */
export function vDiseno() {
  queueMicrotask(montar);
  return `<div class="dv" id="dv">
    <header class="dv-barra" id="dv-barra"></header>
    <div class="dv-cuerpo"><div class="dv-escena" id="dv-escena"></div><aside class="dv-lado" id="dv-lado" aria-label="Ajustes"></aside></div>
    <div class="dv-guardando" id="dv-guardando" hidden><div class="card" role="status"><span class="dv-giro" aria-hidden="true"></span><p><strong>Guardando y armando la página…</strong></p><p class="small muted">Tarda unos 20 segundos.</p></div></div>
  </div>`;
}
function montar() {
  const raiz = $('#dv');
  if (!raiz || raiz.dataset.montado) return;
  raiz.dataset.montado = '1';
  marco.montar($('#dv-escena'), {
    seleccionar, cargada: alCargarPagina, teclas: atajos,
    bloqueado: b => toast(b.mensaje), aviso: m => toast(m),
  });
  raiz.addEventListener('click', alClic);
  // Los botones que actúan sobre el texto que se está escribiendo (Negrita) no le quitan el foco.
  raiz.addEventListener('mousedown', ev => { if (ev.target.closest('[data-mantener]')) ev.preventDefault(); });
  raiz.addEventListener('input', ev => alValor(ev, false));
  raiz.addEventListener('change', ev => alValor(ev, true));
  pintar();
  if (E.info && !E.cargando) marco.cargar(paginaActual().ruta);
}
function pintar() { pintarBarra(); pintarLado(); }
function pintarBarra() {
  const b = $('#dv-barra'); if (!b) return;
  const n = cuantosPendientes();
  const ocupado = !!E.info?.ocupado;
  b.innerHTML = `<button class="btn dv-volver" data-ev="volver" aria-label="Volver">‹ Volver</button>
    <div class="dv-titulo"><p class="eyebrow">Editar diseño</p><strong>${esc(campana())}</strong></div>
    ${E.info ? `<div class="tabs" role="tablist" aria-label="Página">${paginas().map(p => `<button class="tab" role="tab" data-ev="pagina" data-id="${esc(p.id)}" aria-selected="${p.id === E.paginaId}">${esc(p.nombre)}</button>`).join('')}</div>` : ''}
    <div class="chips" role="group" aria-label="Dispositivo"><button class="chip" data-ev="disp" data-v="celular" aria-pressed="${E.dispositivo === 'celular'}">Celular</button><button class="chip" data-ev="disp" data-v="escritorio" aria-pressed="${E.dispositivo === 'escritorio'}">Escritorio</button></div>
    <span class="sp"></span>
    <button class="mini dv-icono" data-ev="deshacer" ${E.historia.length ? '' : 'disabled'} aria-label="Deshacer" title="Deshacer (Ctrl+Z)">${ICO_DESHACER}</button>
    <button class="mini dv-icono" data-ev="rehacer" ${E.rehacer.length ? '' : 'disabled'} aria-label="Rehacer" title="Rehacer (Ctrl+Shift+Z)">${ICO_REHACER}</button>
    ${E.sinAplicar.length ? `<button class="btn dv-alerta" data-ev="ver-sin-aplicar" title="Ver cuáles son">${E.sinAplicar.length === 1 ? '1 ajuste ya no encuentra su elemento' : `${E.sinAplicar.length} ajustes ya no encuentran su elemento`}</button>` : ''}
    <button class="btn" data-ev="historial" ${E.info ? '' : 'disabled'}>Historial</button>
    <button class="btn btn-primary" data-ev="guardar" ${!E.info || ocupado || E.guardando || !n ? 'disabled' : ''}>${n ? `Guardar (${n})` : 'Guardado'}</button>
    ${ocupado ? '<p class="banda dv-banda">Hay un trabajo en curso para este evento: espera a que termine para guardar.</p>' : ''}`;
}
function pintarLado() {
  const l = $('#dv-lado'); if (!l) return;
  if (E.error) { l.innerHTML = `<div class="errores" role="alert"><p><strong>No se pudo abrir el editor.</strong> ${esc(E.error)}</p></div><button class="btn" data-ev="reintentar">Intentar de nuevo</button>`; return; }
  const arriba = l.scrollTop;
  l.innerHTML = `<div class="dv-lado-top"><span class="small muted">Cambios para</span><strong>${E.enLosDos ? 'celular y escritorio' : E.dispositivo === 'celular' ? 'celular' : 'escritorio'}</strong>
    <label class="sw" style="color:var(--fg)"><input type="checkbox" data-ev="en-los-dos" ${E.enLosDos ? 'checked' : ''} style="accent-color:var(--accent)">En los dos</label></div>${vLateral()}`;
  l.scrollTop = arriba;
}
const ICO_DESHACER = '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true"><path d="M9 14 4 9l5-5"/><path d="M4 9h11a5 5 0 0 1 0 10h-3"/></svg>';
const ICO_REHACER = '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true"><path d="m15 14 5-5-5-5"/><path d="M20 9H9a5 5 0 0 0 0 10h3"/></svg>';

/**
 * Reglas guardadas que ya no se aplican bien: en esta página su selector no encuentra exactamente un
 * elemento (pasa cuando la IA cambió la página después del ajuste), o su página ya no existe.
 */
function revisarAjustes() {
  const d = marco.doc(), ids = new Set(paginas().map(p => p.id));
  E.sinAplicar = [];
  for (const r of E.ajustes.reglas) {
    const etiqueta = r.etiqueta ?? r.selector;
    if (!ids.has(r.pagina)) { E.sinAplicar.push({ id: r.id, etiqueta, motivo: `Su página ("${r.pagina}") ya no existe.` }); continue; }
    if (r.pagina !== E.pagina || !d?.body) continue;
    let n = 0;
    try { n = d.querySelectorAll(r.selector).length; } catch { n = 0; }
    if (n !== 1) E.sinAplicar.push({ id: r.id, etiqueta, motivo: n ? `Encuentra ${n} elementos: se aplicaría a todos.` : 'Ya no encuentra su elemento en esta página.' });
  }
}

let pintarLadoAlCambiar = true;
function alCambiar() {
  revisarAjustes();
  marco.pintarCss();
  marco.sincronizar();
  pintarBarra();
  if (pintarLadoAlCambiar) pintarLado();
}
function alCargarPagina() {
  const d = marco.doc();
  E.colores = d ? coloresDelTema(d) : [];
  E.sel = null; E.selector = null; E.capas = [];
  revisarAjustes();
  pintar();
}

/* ---------- selección ---------- */
function seleccionar(el, op = {}) {
  if (el?.tagName === 'PICTURE') el = el.querySelector('img') ?? el;
  if (el?.tagName === 'SOURCE') el = el.parentElement?.querySelector('img') ?? el;
  if (el && el.namespaceURI === 'http://www.w3.org/2000/svg' && el.ownerSVGElement) { let s = el; while (s.ownerSVGElement) s = s.ownerSVGElement; el = s; }
  E.sel = el ?? null;
  E.selector = el ? selectorDe(el) : null;
  if (op.capas) E.capas = op.capas;
  if (!el) E.capas = [];
  pintarLado();
}
const verEnPagina = el => el?.scrollIntoView?.({ block: 'center', behavior: 'smooth' });

/* ---------- valores de los controles ---------- */
function alValor(ev, final) {
  const t = ev.target;
  if (t.dataset.tema) {
    const n = t.dataset.tema, v = t.value;
    if (!valorValido(v)) return;
    pintarLadoAlCambiar = final;
    cambiar(() => { E.ajustes.tema[n] = v; }, `tema|${n}`);
    pintarLadoAlCambiar = true;
    return;
  }
  const prop = t.dataset.prop;
  if (!prop || !E.sel || !E.selector) return;
  if (t.type === 'range' && final) return pintarLado();
  const c = CTL[prop];
  let valor;
  if (prop === 'object-position') {
    const x = $('#dv-lado [data-eje="x"]')?.value ?? 50, y = $('#dv-lado [data-eje="y"]')?.value ?? 50;
    valor = `${x}% ${y}%`;
  } else if (c.t === 'rango') {
    const v = Number(t.value);
    if (!Number.isFinite(v)) return;
    const par = t.type === 'number' ? $(`#${t.dataset.par}`) : $(`#dv-lado input[type="number"][data-par="${t.id}"]`);
    if (par) par.value = String(v);
    valor = `${v}${c.u}`;
  } else valor = t.value;
  if (!valorValido(valor)) return;
  pintarLadoAlCambiar = final;
  cambiar(() => fijar(E.selector, prop, valor, etiquetaDe(E.sel)), `${E.selector}|${prop}`);
  pintarLadoAlCambiar = true;
}

/* ---------- secciones ---------- */
function ocultar(el, si) {
  if (!sePuedeOcultar(el)) return toast('Esto no se puede ocultar.');
  const sel = selectorDe(el); if (!sel) return toast('No encontré cómo nombrar ese elemento.');
  cambiar(() => fijar(sel, 'display', si ? 'none' : null, etiquetaDe(el)));
}
function mover(sec, dir) {
  const padre = sec.parentElement, d = marco.doc();
  const w = d.defaultView;
  const hijos = [...padre.children].filter(h => !['SCRIPT', 'STYLE', 'TEMPLATE', 'LINK', 'META'].includes(h.tagName));
  const orden = hijos.map((h, i) => ({ h, o: parseFloat(w.getComputedStyle(h).order) || 0, i })).sort((a, b) => a.o - b.o || a.i - b.i).map(x => x.h);
  const i = orden.indexOf(sec);
  let j = i + dir;
  while (j >= 0 && j < orden.length && !orden[j].hasAttribute('data-seccion')) j += dir;
  if (j < 0 || j >= orden.length) return toast(dir < 0 ? 'Ya es la primera sección.' : 'Ya es la última sección.');
  [orden[i], orden[j]] = [orden[j], orden[i]];
  const selPadre = selectorDe(padre), sels = orden.map(selectorDe);
  if (!selPadre || sels.some(s => !s)) return toast('No pude mover esta sección: su contenedor no tiene una forma estable de nombrarse.');
  const disp = w.getComputedStyle(padre).display;
  cambiar(() => {
    if (!/flex|grid/.test(disp) || valorAjuste(selPadre, 'display') === 'flex') { fijar(selPadre, 'display', 'flex', 'Contenedor de las secciones', 'todos'); fijar(selPadre, 'flex-direction', 'column', null, 'todos'); }
    orden.forEach((h, k) => fijar(sels[k], 'order', String(k), etiquetaDe(h), 'todos'));
  });
  setTimeout(() => verEnPagina(sec), 50);
}

/* ---------- acciones ---------- */
const ACC = {
  'volver': async () => { if (await confirmarSalida()) ctx.abrirResultado(E.evento); },
  'reintentar': () => cargarInfo(false),
  'pagina': async el => {
    if (el.dataset.id === E.paginaId) return;
    marco.confirmarTexto();
    E.paginaId = el.dataset.id; E.sel = null; E.selector = null;
    pintar(); marco.cargar(paginaActual().ruta);
  },
  'disp': el => { E.dispositivo = el.dataset.v; marco.escalar(); pintar(); },
  'en-los-dos': el => { E.enLosDos = el.checked; pintarLado(); },
  'deshacer': () => { marco.confirmarTexto(); if (!deshacer()) toast('No hay nada que deshacer.'); },
  'rehacer': () => { if (!rehacer()) toast('No hay nada que rehacer.'); },
  'historial': () => historial(),
  'guardar': () => guardar(),
  'deseleccionar': () => seleccionar(null),
  'sel-ruta': el => seleccionar(rutaDe(E.sel)[Number(el.dataset.i)]),
  'sel-capa': el => seleccionar(E.capas[Number(el.dataset.i)]),
  'sel-seccion': el => { const s = seccionesDe(marco.doc())[Number(el.dataset.i)]; seleccionar(s); verEnPagina(s); },
  'sel-regla': el => {
    const r = E.ajustes.reglas.find(x => x.id === el.dataset.id);
    let n = null; try { n = r && marco.doc().querySelector(r.selector); } catch { /* selector viejo */ }
    if (!n) return toast('Ese elemento ya no está en la página.');
    seleccionar(n); verEnPagina(n);
  },
  'negrita': () => { if (!marco.negrita()) toast('Primero haz doble clic en el texto para escribir.'); },
  'ver-sin-aplicar': () => { seleccionar(null); setTimeout(() => $('#dv-sin-aplicar')?.scrollIntoView({ block: 'start', behavior: 'smooth' }), 30); },
  'quitar-sin-aplicar': () => { const ids = new Set(E.sinAplicar.map(x => x.id)); cambiar(() => { E.ajustes.reglas = E.ajustes.reglas.filter(r => !ids.has(r.id)); }); },
  'editar-texto': () => { const n = primerTexto(E.sel); if (!n) return toast('Este elemento no tiene texto propio. Elige el texto directamente.'); marco.editarTexto(n); },
  'fotos': () => elegirFoto(),
  'valor': el => cambiar(() => fijar(E.selector, el.dataset.prop, el.dataset.valor, etiquetaDe(E.sel))),
  'quitar-prop': el => cambiar(() => {
    fijar(E.selector, el.dataset.prop, null, null, dispositivoActivo());
    if (valorAjuste(E.selector, el.dataset.prop) !== undefined) fijar(E.selector, el.dataset.prop, null, null, 'todos');
  }),
  'ocultar': el => ocultar(E.sel, el.checked),
  'ocultar-i': el => ocultar(seccionesDe(marco.doc())[Number(el.dataset.i)], el.checked),
  'mover': el => mover(E.sel, Number(el.dataset.dir)),
  'mover-i': el => mover(seccionesDe(marco.doc())[Number(el.dataset.i)], Number(el.dataset.dir)),
  'quitar-ajustes': () => cambiar(() => quitarAjustes(E.selector)),
  'quitar-tema': el => cambiar(() => { delete E.ajustes.tema[el.dataset.var]; }),
  'quitar-pend': el => cambiar(() => {
    const l = el.dataset.tipo === 'foto' ? E.imagenes : E.textos;
    const i = l.findIndex(x => x.id === el.dataset.id); if (i >= 0) l.splice(i, 1);
  }),
  'quitar-regla': el => cambiar(() => { E.ajustes.reglas = E.ajustes.reglas.filter(r => r.id !== el.dataset.id); }),
  'ir-ficha': async () => { if (await confirmarSalida()) ctx.abrirResultado(E.evento); },
  'ir-datos': async () => { if (await confirmarSalida()) ctx.abrirDatos(E.evento); },
  'ir-marca': async () => { if (await confirmarSalida()) ctx.ejecutar('marca', {}); },
  'ir-preguntas': async () => { if (await confirmarSalida()) ctx.ejecutar('editor-ev', { id: E.evento }); },
};
function alClic(ev) {
  const el = ev.target.closest('[data-ev]');
  if (!el || !ACC[el.dataset.ev] || el.disabled) return;
  if (el.tagName !== 'INPUT') ev.preventDefault();
  Promise.resolve(ACC[el.dataset.ev](el)).catch(e => toast(e.message || 'Algo falló.'));
}
function atajos(ev) {
  const mod = ev.ctrlKey || ev.metaKey;
  if (mod && ev.key.toLowerCase() === 'z' && !ev.shiftKey) { ev.preventDefault(); ACC.deshacer(); }
  else if (mod && (ev.key.toLowerCase() === 'y' || ev.key.toLowerCase() === 'z' && ev.shiftKey)) { ev.preventDefault(); ACC.rehacer(); }
  else if (ev.key === 'Escape' && E.sel) { ev.preventDefault(); seleccionar(null); }
}
let teclado = false;
function escucharTeclado() {
  if (teclado) return; teclado = true;
  document.addEventListener('keydown', ev => {
    if (S.vista !== 'diseno' || document.querySelector('dialog[open]')) return;
    if (ev.target.matches?.('input[type="text"], input[type="number"], textarea, select')) return;
    atajos(ev);
  });
  window.addEventListener('beforeunload', ev => { if (hayCambios()) { ev.preventDefault(); ev.returnValue = ''; } });
}
escucharTeclado();

/* ---------- guardar ---------- */
const cuerpo = () => ({
  textos: E.textos.map(({ antes, despues, pista, todas, dato, html }) => ({ antes, despues, ...(pista ? { pista } : {}), ...(todas ? { todas: true } : {}), ...(dato ? { dato } : {}), ...(html !== undefined ? { html } : {}) })),
  imagenes: E.imagenes.map(({ antes, despues, pista, todas }) => ({ antes, despues, ...(pista ? { pista } : {}), ...(todas ? { todas: true } : {}) })),
  ajustes: E.ajustes,
});
async function guardar() {
  marco.confirmarTexto();
  if (!hayPendientes()) return toast('No hay cambios para guardar.');
  E.guardando = true; E.erroresGuardado = null;
  $('#dv-guardando').hidden = false; pintarBarra();
  try {
    for (let intento = 0; intento < 5; intento++) {
      const enviado = cuerpo();
      const r = await api.guardar(E.evento, enviado);
      if (r.ok) {
        toast('Guardado. La página quedó lista para descargar.');
        E.textos = []; E.imagenes = []; E.historia = []; E.rehacer = [];
        await cargarInfo(true);
        return;
      }
      const ambiguos = Array.isArray(r.datos.ambiguos) ? r.datos.ambiguos : [];
      const datos = Array.isArray(r.datos.datos) ? r.datos.datos : [];
      if (r.status === 409 && (ambiguos.length || datos.length)) {
        $('#dv-guardando').hidden = true;
        const quitar = [];
        // Textos que son el nombre del evento: cambiarlos cambia evento.json y todo lo que lo usa.
        for (const d of datos) {
          const rec = E.textos[d.indice]; if (!rec) continue;
          const v = await dialogo({
            titulo: '¿Cambiar el nombre del evento?',
            html: `<p class="muted">"${esc(d.antes)}" es el nombre del evento. Si lo cambias a <strong>"${esc(d.despues)}"</strong>, cambia en todas las páginas, en el título de la pestaña, en el calendario y en los mensajes de WhatsApp. La dirección de la página no cambia.</p>`,
            botones: [{ texto: 'Cancelar', valor: 'cancelar' }, { texto: 'No cambiarlo', valor: 'no' }, { texto: 'Sí, cambiar el nombre', valor: 'si', primario: true }],
          });
          if (v === 'si') rec.dato = 'campana';
          else if (v === 'no') quitar.push(rec);
          else { toast('No se guardó nada. Tus cambios siguen aquí.'); return; }
        }
        for (const a of ambiguos) {
          const lista = a.tipo === 'imagen' || a.tipo === 'foto' ? E.imagenes : E.textos;
          const rec = lista[a.indice]; if (!rec) continue;
          const v = await dialogo({
            titulo: `Aparece ${a.ocurrencias} veces. ¿Cambiar en todas?`,
            html: `<p class="muted">${a.tipo === 'imagen' || a.tipo === 'foto' ? `La foto <strong>${esc(rec.antes)}</strong>` : `El texto <strong>"${esc(rec.antes)}"</strong>`} está ${a.ocurrencias} veces en el evento y no sé cuál es la que cambiaste.</p>`,
            botones: [{ texto: 'Cancelar', valor: 'cancelar' }, { texto: 'No cambiarlo', valor: 'no' }, { texto: 'Sí, en todas', valor: 'si', primario: true }],
          });
          if (v === 'si') rec.todas = true;
          else if (v === 'no') quitar.push(rec);
          else { toast('No se guardó nada. Tus cambios siguen aquí.'); return; }
        }
        if (quitar.length) cambiar(() => { E.textos = E.textos.filter(t => !quitar.includes(t)); E.imagenes = E.imagenes.filter(t => !quitar.includes(t)); });
        if (!hayPendientes()) return toast('No quedaron cambios para guardar.');
        $('#dv-guardando').hidden = false;
        continue;
      }
      E.erroresGuardado = api.erroresDe(r.datos).map(e => {
        const foto = e.tipo === 'imagen' || e.tipo === 'foto';
        const lista = foto ? enviado.imagenes : e.tipo === 'texto' ? enviado.textos : null;
        const c = lista && Number.isInteger(e.indice) ? lista[e.indice] : null;
        return { mensaje: e.mensaje ?? e.error ?? String(e), cambio: c ? `${foto ? 'Foto' : 'Texto'} "${c.antes}"` : null };
      });
      if (r.status === 409) { E.info.ocupado = true; E.erroresGuardado = [{ mensaje: r.datos.error || 'Hay un trabajo en curso para este evento. Espera a que termine.' }]; }
      toast(r.status === 422 ? 'Hay cambios que no se pudieron aplicar: mira el panel de la derecha.' : (r.datos.error || 'No se pudo guardar.'));
      seleccionar(null);
      return;
    }
  } finally {
    E.guardando = false;
    const g = $('#dv-guardando'); if (g) g.hidden = true;
    pintarBarra();
  }
}

/* ---------- historial ---------- */
const hora = iso => { const d = new Date(iso); return Number.isNaN(+d) ? '' : d.toLocaleString('es-PE', { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' }); };
async function historial() {
  const ed = [...(E.info?.ediciones ?? [])].sort((a, b) => String(b.en).localeCompare(String(a.en)));
  const ultima = ed.length - 1;
  const v = await dialogo({
    titulo: 'Historial',
    html: ed.length ? `<p class="muted small">Cada vez que guardas queda una copia de cómo estaba antes. La más antigua es la versión del agente.</p>
      <ul class="dv-lista dv-hist">${ed.map((e, i) => `<li><span class="dv-lista-n">${esc(e.etiqueta || (i === ultima ? 'Versión del agente' : `Antes de la edición del ${hora(e.en)}`))}<span class="small muted">${esc(hora(e.en))}</span></span><button class="btn" value="${i + 1}">Restaurar</button></li>`).join('')}</ul>`
      : '<p class="muted">Todavía no hay copias: aparecen cuando guardas por primera vez.</p>',
    botones: [{ texto: 'Cerrar', valor: null }],
    valores: ed,
  });
  if (!v) return;
  const ok = await dialogo({ titulo: '¿Volver a esta versión?', html: `<p class="muted">Se guarda una copia de cómo está ahora y la página vuelve a armarse.${hayPendientes() ? ' <strong>Los cambios sin guardar se pierden.</strong>' : ''}</p>`,
    botones: [{ texto: 'Cancelar', valor: false }, { texto: 'Sí, restaurar', valor: true, primario: true }] });
  if (!ok) return;
  E.guardando = true; $('#dv-guardando').hidden = false; pintarBarra();
  try {
    const r = await api.restaurar(E.evento, v.id);
    if (!r.ok) return toast(r.datos.error || 'No se pudo restaurar.');
    E.textos = []; E.imagenes = []; E.historia = []; E.rehacer = []; E.erroresGuardado = null;
    toast('Listo: volvió esa versión.');
    await cargarInfo(true);
  } finally { E.guardando = false; const g = $('#dv-guardando'); if (g) g.hidden = true; pintarBarra(); }
}

/* ---------- fotos ---------- */
const esImagen = n => /\.(jpe?g|png|webp|avif)$/i.test(n);
async function elegirFoto() {
  const el = E.sel;
  if (!el) return;
  let pestaña = 'evento';
  const d = document.createElement('dialog');
  d.className = 'dv-dialogo dv-fotos';
  const pintarFotos = () => {
    const lista = (E.info.medios[pestaña] ?? []).filter(esImagen);
    d.innerHTML = `<div class="dv-dialogo-in"><div class="row" style="justify-content:space-between"><h2>Cambiar foto</h2><button class="mini" data-f="cerrar" aria-label="Cerrar">×</button></div>
      <div class="chips"><button class="chip" data-f="tab" data-v="evento" aria-pressed="${pestaña === 'evento'}">Del evento</button><button class="chip" data-f="tab" data-v="marca" aria-pressed="${pestaña === 'marca'}">De la marca</button>
        <label class="btn" style="margin-left:auto">${ICO.mas}Subir foto<input type="file" class="oculto-visual" accept="image/jpeg,image/png,image/webp,image/avif" data-f="subir"></label></div>
      ${lista.length ? `<div class="dv-grilla">${lista.map(n => `<button class="dv-foto" data-f="usar" data-v="${esc(n)}" title="${esc(n)}"><img src="${esc(api.urlFoto(E.evento, n))}" alt="" loading="lazy"><span>${esc(n.split('/').pop())}</span></button>`).join('')}</div>`
        : `<p class="muted">${pestaña === 'evento' ? 'Este evento no tiene fotos propias todavía. Sube una.' : 'La marca no tiene fotos.'}</p>`}
      <p class="hint">La foto nueva toma el mismo lugar y tamaño. Al guardar, se optimiza para la web.</p></div>`;
  };
  pintarFotos();
  d.addEventListener('click', async ev => {
    const b = ev.target.closest('[data-f]');
    if (!b) { if (ev.target === d) d.close(); return; }
    if (b.dataset.f === 'cerrar') d.close();
    if (b.dataset.f === 'tab') { pestaña = b.dataset.v; pintarFotos(); }
    if (b.dataset.f === 'usar') {
      if (!marco.cambiarFoto(el, b.dataset.v)) toast('Esta imagen no se puede cambiar desde aquí.');
      else toast('Foto cambiada. Se aplica al guardar.');
      d.close();
    }
  });
  d.addEventListener('change', async ev => {
    if (ev.target.dataset.f !== 'subir' || !ev.target.files?.[0]) return;
    const f = ev.target.files[0];
    if (f.size > 25 * 1024 * 1024) return toast('La foto pesa más de 25 MB.');
    toast('Subiendo la foto…');
    const r = await api.subirFoto(E.evento, f);
    if (!r.ok || !r.nombre) return toast(r.datos.error || 'No se pudo subir la foto.');
    if (!E.info.medios.evento.includes(r.nombre)) E.info.medios.evento.push(r.nombre);
    pestaña = 'evento'; pintarFotos(); toast('Foto subida. Elígela para usarla.');
  });
  d.addEventListener('close', () => d.remove());
  document.body.append(d);
  d.showModal();
}

/* ---------- diálogo ---------- */
/** Muestra un diálogo y resuelve con el "valor" del botón elegido (o con valores[n-1] si un botón del html trae value="n"). Esc → null. */
function dialogo({ titulo, html = '', botones, valores = [] }) {
  return new Promise(res => {
    const d = document.createElement('dialog');
    d.className = 'dv-dialogo';
    d.innerHTML = `<form method="dialog" class="dv-dialogo-in"><h2>${esc(titulo)}</h2>${html}<div class="row dv-dialogo-acc">${botones.map((b, i) => `<button class="btn${b.primario ? ' btn-primary' : ''}${b.peligro ? ' btn-danger' : ''}" value="b${i}">${esc(b.texto)}</button>`).join('')}</div></form>`;
    d.addEventListener('close', () => {
      const v = d.returnValue; d.remove();
      if (/^b\d+$/.test(v)) return res(botones[Number(v.slice(1))]?.valor ?? null);
      if (/^\d+$/.test(v)) return res(valores[Number(v) - 1] ?? null);
      res(null);
    });
    document.body.append(d);
    d.showModal();
    d.querySelector('.btn-primary, .dv-dialogo-acc .btn:last-child')?.focus();
  });
}
