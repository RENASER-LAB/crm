/* El CRM (specs/010 del CRM): crear una landing desde una campaña, conectarla y publicarla en el CRM. */
import { S, persistir, reiniciarBorrador } from './estado.js';
import { api, esc, toast } from './util.js';
import { rutaConsola } from './consola.js';

const C = { conectado: null, eventos: null, detalle: null, eventoId: '', varianteId: '', estado: {}, abierto: null, publicando: null, ultimo: {} };

/** Al arrancar: ¿el panel tiene CRM? Si no, nada de esto se muestra. */
export async function iniciar(ctx) {
  try { C.conectado = (await api('/api/crm')).conectado; } catch { C.conectado = false; }
  if (!C.conectado) return;
  // Desde la consola del CRM («Crear con el generador de landings»): un evento nuevo con esa variante ya puesta.
  const vid = new URLSearchParams(location.search).get('crm_variante');
  if (vid) {
    history.replaceState(null, '', location.pathname + location.hash);
    try {
      const x = await api(`/api/crm/variantes/${encodeURIComponent(vid)}`);
      // Un borrador de otro evento no se mezcla con este: se empieza uno limpio.
      if (S.b.campana && S.b.crm_variante_id !== x.variante.id) reiniciarBorrador();
      usar(x.evento, x.campana, x.variante, x.sesiones);
      ctx.ejecutar('nuevo');
      toast(`Nueva landing para ${x.campana.nombre} · ${x.variante.nombre}: las fechas salen del CRM.`);
    } catch (e) { toast(e.message); }
  }
  ctx.render();
}

/** Pone en el borrador la variante del CRM y sus fechas. */
function usar(evento, campana, variante, sesiones) {
  S.b.crm_variante_id = variante.id;
  S.b.crm = { campana: campana.nombre, variante: variante.nombre, evento: evento.slug };
  if (!S.b.campana.trim()) S.b.campana = evento.nombre;
  if (sesiones?.length) S.b.sesiones = sesiones.map(s => ({ ciudad: s.ciudad, lugar: s.lugar, direccion: s.direccion ?? '', fecha: s.fecha, hora_inicio: s.hora_inicio, hora_fin: s.hora_fin, hora_registro: '' }));
  persistir();
}
export const hayCrm = () => !!C.conectado;

async function cargarEventos() { if (!C.eventos) C.eventos = (await api('/api/crm/eventos')).eventos; }
async function cargarDetalle() { C.detalle = C.eventoId ? await api(`/api/crm/eventos/${C.eventoId}`) : null; }

/** El vínculo de un evento con el CRM y cómo va su variante (en el resultado). */
export async function cargar(evento, ctx) {
  if (!C.conectado) return;
  try { C.estado[evento] = await api(`/api/eventos/${evento}/crm`); } catch (e) { C.estado[evento] = { conectado: true, error: e.message }; }
  ctx?.render();
}

const fecha = f => f ? new Date(`${f}T12:00:00`).toLocaleDateString('es-PE', { day: 'numeric', month: 'short', year: 'numeric' }) : '';

/** Elegir evento y variante del CRM (con la opción de crear una variante nueva en cada campaña). */
function selector(accion, texto) {
  const evs = (C.eventos ?? []).filter(e => !e.pasado);
  const det = C.detalle;
  return `<div class="field"><label for="crm-evento">Evento del CRM</label>
      <select class="in-txt" id="crm-evento" data-crm="evento"><option value="">Elige un evento…</option>${evs.map(e => `<option value="${esc(e.id)}" ${C.eventoId === e.id ? 'selected' : ''}>${esc(e.nombre)}${e.primerDia ? ` · ${esc(fecha(e.primerDia))}` : ''}</option>`).join('')}</select>
      ${C.eventos && !evs.length ? '<span class="small muted">El CRM no tiene eventos próximos. Créalo primero en la consola del CRM (Eventos).</span>' : ''}</div>
    ${det ? (det.campanas.length ? `<div class="field"><label for="crm-variante">Campaña y variante</label>
      <select class="in-txt" id="crm-variante" data-crm="variante"><option value="">Elige una variante…</option>${det.campanas.map(k => `<optgroup label="${esc(k.nombre)}">${k.variantes.map(v => `<option value="${esc(v.id)}" ${C.varianteId === v.id ? 'selected' : ''}>${esc(v.nombre)} · ${esc(v.etiqueta ?? '')}</option>`).join('')}</optgroup>`).join('')}</select>
      <span class="small muted">Cada landing va en su propia variante. ${det.campanas.map(k => `<button class="btn-link" data-a="crm-nueva-variante" data-campana="${esc(k.id)}">+ Variante nueva en «${esc(k.nombre)}»</button>`).join(' ')}</span></div>`
      : '<p class="small muted">Este evento no tiene campañas. Crea una en la consola del CRM (Campañas).</p>') : ''}
    <div class="row"><button class="btn btn-primary" data-a="${accion}" ${C.varianteId ? '' : 'disabled'}>${texto}</button></div>`;
}

/** La tarjeta del CRM en el resultado de un evento. */
export function bloque(d, trabajando) {
  if (!C.conectado) return '';
  const e = C.estado[d.evento];
  if (!e) return '<div class="card"><p class="small muted">Consultando el CRM…</p></div>';
  if (e.error && !e.vinculo) return `<div class="card"><h3>CRM</h3><div class="aviso mal"><i></i>${esc(e.error)}</div></div>`;
  const v = e.vinculo;
  if (!v) {
    return `<div class="card"><h3>Publicar en el CRM</h3>
      <p class="small muted">Conecta esta landing con una campaña del CRM: el registro llega a esa campaña, el WhatsApp va al bot con su código y el CRM la publica en su dominio.</p>
      ${C.abierto === d.evento ? selector('crm-conectar', 'Conectar') : `<button class="btn" data-a="crm-abrir" data-id="${esc(d.evento)}">Conectar con una campaña</button>`}</div>`;
  }
  const u = e.urls ?? {}, est = e.variante;
  const ultimo = C.ultimo[d.evento];
  return `<div class="card"><h3>CRM · ${esc(v.campana)}</h3>
    <p class="small muted">Variante «${esc(v.variante)}» (${esc(v.codigo)}) del evento ${esc(v.eventoSlug)}.${est ? ` Estado: <strong>${esc(est.etiqueta ?? '')}</strong>${est.hallazgos ? ` · ${est.hallazgos} observación(es) por revisar` : ''}.` : ''}</p>
    ${e.error ? `<div class="aviso mal"><i></i>${esc(e.error)}</div>` : ''}
    <button class="btn btn-primary" data-a="crm-publicar" data-id="${esc(d.evento)}" ${trabajando || C.publicando ? 'disabled' : ''}>${C.publicando === d.evento ? 'Publicando…' : 'Publicar esta versión en el CRM'}</button>
    <p class="small muted" style="margin-top:-6px">Se sube como versión nueva; en el CRM se revisa y se aprueba.</p>
    ${ultimo ? `<div class="aviso ok"><i></i>${esc(ultimo)}</div>` : ''}
    <div class="row">${u.consola ? `<a class="btn" href="${esc(u.consola)}" target="_blank" rel="noopener"${rutaConsola(u.consola)}>Revisar y aprobar en el CRM</a>` : ''}
      ${u.vista ? `<a class="btn" href="${esc(u.vista)}" target="_blank" rel="noopener">Ver la versión subida</a>` : ''}</div>
    ${u.publica ? `<p class="small">Publicada en <a href="${esc(u.publica)}" target="_blank" rel="noopener">${esc(u.publica)}</a>: es el link para los anuncios.</p>` : ''}
    ${C.abierto === d.evento ? selector('crm-conectar', 'Cambiar de variante') : `<button class="btn-link" data-a="crm-abrir" data-id="${esc(d.evento)}">Conectar con otra variante</button>`}</div>`;
}

/** En el asistente: crear la landing desde una campaña del CRM (sus fechas y su lugar). */
export function bloqueAsistente() {
  if (!C.conectado) return '';
  const b = S.b;
  if (b.crm_variante_id && b.crm) {
    return `<div class="aviso ok"><i></i>Desde el CRM: <strong>${esc(b.crm.campana)}</strong> · variante ${esc(b.crm.variante)} (${esc(b.crm.evento)}). Las fechas salen de ahí. <button class="btn-link" data-a="crm-quitar">Quitar</button></div>`;
  }
  return `<details class="av" ${C.abierto === 'asistente' ? 'open' : ''}><summary data-a="crm-abrir" data-id="asistente">¿Es para una campaña del CRM?</summary>
    <div style="display:grid;gap:12px">${C.eventos ? selector('crm-usar', 'Usar sus fechas') : '<p class="small muted">Cargando eventos del CRM…</p>'}</div></details>`;
}

/** Los <select> del CRM. */
export async function cambiar(t, ctx) {
  if (t.dataset.crm === 'evento') { C.eventoId = t.value; C.varianteId = ''; C.detalle = null; ctx.render(); await cargarDetalle(); }
  else if (t.dataset.crm === 'variante') C.varianteId = t.value;
  ctx.render();
}

const elegida = () => {
  for (const k of C.detalle?.campanas ?? []) { const v = k.variantes.find(x => x.id === C.varianteId); if (v) return { k, v }; }
  return null;
};

export const acciones = {
  'crm-abrir': async (el, ctx) => {
    C.abierto = C.abierto === el.dataset.id && el.dataset.id !== 'asistente' ? null : el.dataset.id;
    ctx.render();
    try { await cargarEventos(); } catch (e) { toast(e.message); }
    ctx.render();
  },
  'crm-nueva-variante': async (el, ctx) => {
    const r = await api(`/api/crm/campanas/${el.dataset.campana}/variantes`, { method: 'POST', json: { nombre: 'Generador' } });
    await cargarDetalle();
    C.varianteId = r.variante.id;
    toast(`Variante creada: ${r.variante.nombre} (${r.variante.codigo}).`);
    ctx.render();
  },
  'crm-conectar': async (el, ctx) => {
    const evento = S.detalle?.evento ?? S.actual;
    const r = await api(`/api/eventos/${evento}/crm`, { method: 'PUT', json: { varianteId: C.varianteId } });
    C.abierto = null;
    toast(r.avisos?.length ? r.avisos[0] : `Conectada a ${r.vinculo.campana}. El HTML ya lleva su código y su WhatsApp.`);
    await cargar(evento, ctx);
  },
  'crm-publicar': async (el, ctx) => {
    const evento = el.dataset.id;
    C.publicando = evento; ctx.render();
    try {
      const r = await api(`/api/eventos/${evento}/crm/publicar`, { method: 'POST' });
      C.ultimo[evento] = r.mensaje;
      await cargar(evento, ctx);
    } finally { C.publicando = null; ctx.render(); }
  },
  'crm-usar': (el, ctx) => {
    const x = elegida();
    if (!x) return;
    usar(C.detalle.evento, x.k, x.v, x.k.sesiones);
    C.abierto = null;
    toast('Fechas tomadas del CRM. Revisa la ciudad y el lugar.');
    ctx.render();
  },
  'crm-quitar': (el, ctx) => { delete S.b.crm_variante_id; delete S.b.crm; persistir(); ctx.render(); },
};
