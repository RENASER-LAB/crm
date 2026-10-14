/* Panel de eventos Renaser: arranque, pantallas, clics y consultas periódicas. */
import * as consola from './consola.js';
import { S, ARCH, SECCIONES, persistir, reiniciarBorrador, completarConMarca, nuevoBorrador, normalizarReferencias } from './estado.js';
import { $, api, toast, clon } from './util.js';
import * as asistente from './asistente.js';
import * as eventos from './eventos.js';
import * as editor from './editor.js';
import * as marca from './marca.js';
import * as diseno from './editor-visual/index.js';
import * as datos from './datos-evento.js';
import * as crm from './crm.js';

const VISTAS = { inicio: eventos.vInicio, asistente: asistente.vAsistente, progreso: eventos.vProgreso, resultado: eventos.vResultado, editor: editor.vEditor, marca: marca.vMarca, diseno: diseno.vDiseno, datos: datos.vDatos };

function render(arriba) {
  document.body.dataset.vista = S.vista;
  $('#app').innerHTML = (VISTAS[S.vista] ?? VISTAS.inicio)();
  if (arriba) window.scrollTo(0, 0);
}
function ir(vista, extra = {}) {
  // Salir del editor visual con cambios sin guardar: primero se pregunta.
  if (S.vista === 'diseno' && vista !== 'diseno' && diseno.hayCambios()) { diseno.confirmarSalida().then(ok => ok && ir(vista, extra)); return; }
  // Salir de los datos del evento con cambios sin guardar: también se pregunta.
  if (S.vista === 'datos' && vista !== 'datos' && datos.hayCambios() && !confirm('Tienes cambios sin guardar en los datos del evento. ¿Salir igual?')) return;
  if ((vista !== 'diseno' && location.hash.startsWith('#/editar/')) || (vista !== 'datos' && location.hash.startsWith('#/datos/'))) history.replaceState(null, '', location.pathname + location.search);
  Object.assign(S, { menu: null, confirmar: false }, extra, { vista });
  render(true);
  if (vista === 'inicio') cargarEventos().then(() => S.vista === 'inicio' && render());
}
async function cargarEventos() { try { S.eventos = (await api('/api/eventos')).eventos; } catch (e) { toast(e.message); } }
async function recargarDetalle() { if (!S.detalle?.evento && !S.actual) return; try { S.detalle = await api(`/api/eventos/${S.actual}`); } catch (e) { toast(e.message); } }
async function abrirResultado(id, op = {}) {
  S.actual = id; S.detalle = null; S.tab = 'landing'; S.version = null; S.cambios = !!op.cambios; S.cambioPag = 'todas';
  ir('resultado'); await recargarDetalle(); render(); void crm.cargar(id, ctx);
}
function seguirTrabajo(trabajo_id, evento) {
  S.trabajo = { id: trabajo_id, evento, campana: S.eventos.find(e => e.evento === evento)?.campana ?? null, datos: null };
  ir('progreso'); void consultarTrabajo();
}
function abrirEditor(op) { editor.abrir(op); ir('editor'); }
/** Editor visual de la página generada: #/editar/<evento>. */
function abrirDiseno(id) {
  if (S.vista === 'diseno' && diseno.hayCambios()) return;
  diseno.abrir(id, ctx); ir('diseno');
  if (location.hash !== `#/editar/${id}`) history.replaceState(null, '', `#/editar/${id}`);
}
/** Datos del evento (fechas, lugar, cupos, precios) sin la IA: #/datos/<evento>. */
function abrirDatos(id) {
  if (S.vista === 'datos' && datos.abierto() === id) return;
  void datos.abrir(id, ctx); ir('datos');
  if (location.hash !== `#/datos/${id}`) history.replaceState(null, '', `#/datos/${id}`);
}
const ctx = { render, ir, cargarEventos, recargarDetalle, abrirResultado, seguirTrabajo, abrirEditor, abrirDiseno, abrirDatos, ejecutar: (accion, dataset = {}) => ACCIONES[accion]({ dataset }, ctx) };

/** De los datos de "Duplicar" (DatosPanel) al borrador del asistente. */
function borradorDesde(d) {
  const b = nuevoBorrador();
  return Object.assign(b, {
    campana: d.campana, acceso: d.acceso, cupos: d.cupos ?? '', ponentes: d.ponentes, modo: d.modo, filtro: d.filtro, corta: d.corta,
    cuestionario: d.cuestionario, partida: d.cuestionario ? 'copiar' : null,
    sesiones: d.sesiones.map(s => ({ ...s, hora_registro: s.hora_registro ?? '', direccion: s.direccion ?? '' })),
    referencias: normalizarReferencias(d.referencias), indicaciones: d.indicaciones,
    secciones: Object.fromEntries(SECCIONES.map(s => [s.id, d.secciones.includes(s.id)])),
    planes: d.planes.length ? d.planes.map(p => ({ nombre: p.nombre, precio: String(p.precio), incluye: p.incluye.join('\n'), link_pago: p.link_pago ?? '' })) : b.planes,
    grupo: d.grupo_whatsapp ?? '', pixel: d.pixel_id ?? '', prefijo: d.prefijo_eventos ?? '', vimeo: d.videos_vimeo, previos: d.previos,
  });
}

const locales = {
  'inicio': () => ir('inicio'),
  'marca': () => { S.marcaEd = clon(S.marca); S.marcaErr = null; S.marcaEtErr = null; ir('marca'); },
  'nuevo': () => { if (S.b.campana) toast('Seguimos con tu borrador.'); completarConMarca(); ir('asistente', { paso: Math.min(Math.max(S.paso || 1, 1), 5) }); },
  'descartar-borrador': () => { reiniciarBorrador(); toast('Borrador descartado.'); render(); },
  'duplicar': async el => {
    try {
      const { borrador } = await api(`/api/eventos/${el.dataset.id}/duplicar`, { method: 'POST' });
      reiniciarBorrador(); S.b = borradorDesde(borrador); completarConMarca(); persistir();
      toast('Copiamos todo menos las fechas.'); ir('asistente', { paso: 1, errores: {} });
    } catch (e) { toast(e.message); }
  },
  'diseno-ev': el => abrirDiseno(el.dataset.id),
  'datos-ev': el => abrirDatos(el.dataset.id),
  'editor-ev': async el => {
    try { const r = await api(`/api/eventos/${el.dataset.id}/cuestionario`); abrirEditor({ de: el.dataset.id, cuestionario: r.cuestionario, filtro: r.filtro, volver: 'inicio' }); }
    catch (e) { toast(e.message); }
  },
};
const ACCIONES = { ...asistente.acciones, ...eventos.acciones, ...editor.acciones, ...marca.acciones, ...datos.acciones, ...crm.acciones, ...locales };

document.addEventListener('click', ev => {
  const el = ev.target.closest('[data-a]');
  if (S.menu && !ev.target.closest('.menu') && el?.dataset.a !== 'menu') { S.menu = null; S.confirmar = false; if (!el) return render(); }
  if (!el || !ACCIONES[el.dataset.a]) return;
  if (el.tagName === 'A') return;
  if (el.tagName !== 'INPUT' && el.tagName !== 'SUMMARY') ev.preventDefault();
  Promise.resolve(ACCIONES[el.dataset.a](el, ctx)).catch(e => toast(e.message || 'Algo falló.'));
});
document.addEventListener('input', ev => {
  const t = ev.target;
  if (S.vista === 'editor' && editor.escribir(t)) return;
  if (S.vista === 'marca') { const r = marca.escribir(t); if (r === 'render') return render(); if (r) return; }
  if (S.vista === 'datos' && datos.escribir(t)) return;
  if (S.vista === 'asistente') { const r = asistente.escribir(t); if (r === 'render') render(); }
});
document.addEventListener('change', async ev => {
  const t = ev.target, d = t.dataset;
  if (d.crm) return crm.cambiar(t, ctx);
  if (d.sec) { S.b.secciones[d.sec] = t.checked; persistir(); return render(); }
  if (d.file) { asistente.agregarArchivos(d.file, t.files); return render(); }
  if (d.marcaFotos) return marca.subirFotos(d.marcaFotos, t.files, ctx);
  if (d.aCambio === 'copiar-de' && t.value) {
    try { const r = await api(`/api/eventos/${t.value}/cuestionario`); S.b.cuestionario = r.cuestionario; persistir(); toast('Copiamos las preguntas.'); } catch (e) { toast(e.message); }
    return render();
  }
  if (S.vista === 'editor') editor.escribir(t);
  if (S.vista === 'marca' && !d.et) marca.escribir(t);
});
['dragover', 'dragleave', 'drop'].forEach(tipo => document.addEventListener(tipo, ev => {
  const z = ev.target.closest?.('[data-drop]'); if (!z) return;
  ev.preventDefault(); z.classList.toggle('over', tipo === 'dragover');
  if (tipo === 'drop') { asistente.agregarArchivos(z.dataset.drop, ev.dataTransfer.files); render(); }
}));

/* ---------- consultas periódicas ---------- */
async function consultarTrabajo() {
  const t = S.trabajo; if (!t || S.vista !== 'progreso') return;
  try { t.datos = await api(`/api/trabajos/${t.id}`); } catch (e) { toast(e.message); return; }
  if (t.datos.etapa === 'listo') { toast('Las páginas están listas.'); return abrirResultado(t.datos.evento); }
  render();
}
const escribiendo = () => document.activeElement?.matches?.('#app input, #app textarea, #app select');
let tic = 0;
setInterval(async () => {
  tic++;
  if (S.vista === 'progreso' && S.trabajo && !S.trabajo.datos?.terminado) await consultarTrabajo();
  if (S.vista === 'inicio' && tic % 2 === 0 && S.eventos.some(eventos.enCurso)) { await cargarEventos(); if (S.vista === 'inicio' && !escribiendo()) render(); }
  if (S.vista === 'resultado' && S.detalle && eventos.enCurso(S.detalle)) {
    const antes = S.detalle.version; await recargarDetalle();
    if (S.vista === 'resultado' && !escribiendo()) { if (S.detalle.version !== antes) toast(`Versión ${S.detalle.version} lista.`); render(); }
  }
}, 1500);

window.addEventListener('hashchange', () => {
  const m = /^#\/editar\/([a-z0-9]+(?:-[a-z0-9]+)*)$/.exec(location.hash);
  if (m && S.config && !(S.vista === 'diseno' && diseno.abierto() === m[1])) abrirDiseno(m[1]);
  const d = /^#\/datos\/([a-z0-9]+(?:-[a-z0-9]+)*)$/.exec(location.hash);
  if (d && S.config && !(S.vista === 'datos' && datos.abierto() === d[1])) abrirDatos(d[1]);
});

/* ---------- arranque ---------- */
(async () => {
  try {
    const [estado, m, p] = await Promise.all([api('/api/estado'), api('/api/marca'), api('/api/cuestionarios/plantillas'), cargarEventos()]);
    consola.conectar({ hayCambios: () => (S.vista === 'datos' && datos.hayCambios()) || (S.vista === 'diseno' && diseno.hayCambios()) });
    if (consola.enConsola) $('.topbar .marca').lastChild.textContent = 'Mis landings';
    S.config = estado; S.marca = m.marca; S.etapasMarca = m.etapas; S.plantillas = p.plantillas;
    void crm.iniciar(ctx);
    $('#modo').hidden = !estado.simulado;
    completarConMarca(); persistir();
    const editar = /^#\/editar\/([a-z0-9]+(?:-[a-z0-9]+)*)$/.exec(location.hash);
    const deDatos = /^#\/datos\/([a-z0-9]+(?:-[a-z0-9]+)*)$/.exec(location.hash);
    if (editar) abrirDiseno(editar[1]); else if (deDatos) abrirDatos(deDatos[1]); else { S.vista = 'inicio'; render(); }
  } catch (e) {
    $('#app').innerHTML = `<div class="wrap"><div class="errores" role="alert"><p><strong>No se pudo abrir el panel.</strong> ${e.message}</p></div><button class="btn" onclick="location.reload()">Intentar de nuevo</button></div>`;
  }
})();
