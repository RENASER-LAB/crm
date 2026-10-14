/* Datos del evento (#/datos/<evento>): fechas, horas, lugar, cupos, entradas, gracias, Pixel y etapas del
   recorrido, sin la IA.
   Al guardar, el servidor cambia el brief y evento.json y vuelve a armar el HTML. */
import { S } from './estado.js';
import { esc, api, toast, sumarHoras, clon, ICO } from './util.js';
import * as etapas from './etapas.js';

export const ICO_DATOS = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" aria-hidden="true"><rect x="3" y="5" width="18" height="16" rx="2"/><path d="M3 10h18M8 3v4M16 3v4M7 14h3M7 17h6"/></svg>';

/** D = { id, cargando, error, info (respuesta del GET), f (formulario en strings), base, errores, campos, guardando, ok } */
let D = null;
let ctx = null;

const vacioSesion = (ciudad = '') => ({ fecha: '', hora_inicio: '', hora_fin: '', hora_registro: '', ciudad, lugar: '', direccion: '', mapa_url: '' });
const vacioPlan = () => ({ nombre: '', precio: '', moneda: 'PEN', incluye: '', link_pago: '', destacado: false });

/** De los datos del servidor al formulario (todo en strings, como en los campos). */
function formulario(d) {
  return {
    campana: d.campana, seo: { titulo: d.seo.titulo, descripcion: d.seo.descripcion },
    sesiones: d.sesiones.map(s => ({ id: s.id, fecha: s.fecha, hora_inicio: s.hora_inicio, hora_fin: s.hora_fin, hora_registro: s.hora_registro ?? '', ciudad: s.ciudad, lugar: s.lugar, direccion: s.direccion ?? '', mapa_url: s.mapa_url ?? '' })),
    tipo: d.acceso.tipo, cupos: d.acceso.cupos == null ? '' : String(d.acceso.cupos),
    planes: d.planes.map(p => ({ id: p.id, nombre: p.nombre, precio: String(p.precio), moneda: p.moneda, incluye: p.incluye.join('\n'), link_pago: p.link_pago ?? '', destacado: p.destacado })),
    gracias: { titulo: d.gracias.titulo ?? '', grupo_whatsapp: d.gracias.grupo_whatsapp ?? '', video_vimeo: d.gracias.video_vimeo ?? '', redes: d.gracias.redes },
    pixel_id: d.pixel_id ?? '',
    crm_evento: d.crm_evento ?? '',
    /** null = las de la marca. Al pasar a propias se copian las de la marca que van en este evento. */
    propias: d.embudo !== null && d.embudo !== undefined, etapas: clon(d.embudo ?? []),
  };
}

/** Del formulario a lo que espera PUT /api/eventos/:evento/datos. */
function cuerpo() {
  const f = D.f, t = s => String(s ?? '').trim();
  return {
    campana: t(f.campana), seo: { titulo: t(f.seo.titulo), descripcion: t(f.seo.descripcion) },
    sesiones: f.sesiones.map(s => ({ ...(s.id ? { id: s.id } : {}), ciudad: t(s.ciudad), lugar: t(s.lugar), direccion: t(s.direccion), fecha: s.fecha, hora_inicio: s.hora_inicio, hora_fin: s.hora_fin, hora_registro: s.hora_registro || null, mapa_url: t(s.mapa_url) || null })),
    acceso: { tipo: f.tipo, cupos: t(f.cupos) ? Number(t(f.cupos)) : null },
    planes: f.planes.filter(p => t(p.nombre) || t(p.precio)).map(p => ({ ...(p.id ? { id: p.id } : {}), nombre: t(p.nombre), precio: Number(t(p.precio).replace(',', '.')), moneda: p.moneda, incluye: String(p.incluye).split('\n').map(x => x.trim()).filter(Boolean), link_pago: t(p.link_pago) || null, destacado: !!p.destacado })),
    gracias: { titulo: t(f.gracias.titulo) || null, grupo_whatsapp: t(f.gracias.grupo_whatsapp) || null, video_vimeo: t(f.gracias.video_vimeo) || null, redes: !!f.gracias.redes },
    pixel_id: f.pixel_id || null,
    crm_evento: t(f.crm_evento).toLowerCase() || null,
    embudo: f.propias ? f.etapas.map(x => ({ nombre: t(x.nombre), disparador: x.disparador })) : null,
  };
}

/* ---------- etapas del recorrido ---------- */
const conPago = () => D.f.tipo === 'pagado' && D.f.planes.some(p => String(p.nombre).trim() && String(p.link_pago).trim());
const conPlanes = () => D.f.planes.some(p => String(p.nombre).trim());
/** Por qué una etapa no se contaría en esta landing (el pago, con lo que se está editando). */
const falta = d => d === 'clic:pago' ? (conPago() ? null : 'el evento no tiene entradas con link de pago')
  : D.info.etapas?.disparadores.find(x => x.valor === d)?.falta ?? null;
/** Las de la marca que van en este evento (como embudoDelEvento): sin precios sin entradas, sin pago sin link. */
const deLaMarca = () => (D.info.etapas?.marca ?? []).filter(x => (x.disparador !== 'clic:pago' || conPago()) && (x.disparador !== 'seccion:planes' || conPlanes()));
const opcionesEtapas = () => ({ a: 'datos-et', disparadores: D.info.etapas?.disparadores ?? [], prefijo: D.info.prefijo_eventos, falta, max: D.info.etapas?.max ?? 7 });

/** Lo que se puede revisar antes de mandar. Devuelve { clave: mensaje }. */
function validar() {
  const f = D.f, e = {}, t = s => String(s ?? '').trim();
  if (!t(f.campana)) e.campana = 'Escribe el nombre del evento.';
  f.sesiones.forEach((s, i) => {
    if (!s.fecha) e[`s.${i}.fecha`] = 'Elige la fecha.';
    if (!t(s.ciudad)) e[`s.${i}.ciudad`] = 'Escribe la ciudad.';
    if (!t(s.lugar)) e[`s.${i}.lugar`] = 'Escribe el lugar.';
    if (!s.hora_inicio) e[`s.${i}.hora_inicio`] = 'Pon la hora de inicio.';
    if (!s.hora_fin) e[`s.${i}.hora_fin`] = 'Pon la hora de término.';
    else if (s.hora_inicio && s.hora_fin <= s.hora_inicio) e[`s.${i}.hora_fin`] = 'Tiene que ser después del inicio.';
    if (t(s.mapa_url) && !/^https?:\/\//.test(t(s.mapa_url))) e[`s.${i}.mapa_url`] = 'Tiene que empezar con https://';
  });
  if (t(f.cupos) && !(/^\d+$/.test(t(f.cupos)) && Number(t(f.cupos)) > 0)) e.cupos = 'Pon un número entero, o déjalo vacío.';
  f.planes.forEach((p, i) => {
    if (!t(p.nombre) && !t(p.precio)) return;
    if (!t(p.nombre)) e[`p.${i}.nombre`] = 'Ponle nombre.';
    const n = Number(t(p.precio).replace(',', '.'));
    if (!t(p.precio) || isNaN(n) || n < 0) e[`p.${i}.precio`] = 'Pon el precio en números.';
    if (t(p.link_pago) && !/^https?:\/\//.test(t(p.link_pago))) e[`p.${i}.link_pago`] = 'Tiene que empezar con https://';
  });
  if (f.tipo === 'pagado' && !f.planes.some(p => String(p.nombre).trim() && String(p.precio).trim())) e.planes = 'Un evento de pago necesita al menos una entrada con nombre y precio.';
  for (const k of ['grupo_whatsapp', 'video_vimeo']) if (t(f.gracias[k]) && !/^https?:\/\//.test(t(f.gracias[k]))) e[`g.${k}`] = 'Tiene que empezar con https://';
  if (t(f.crm_evento) && !/^[a-z0-9]+(?:-[a-z0-9]+)*$/.test(t(f.crm_evento).toLowerCase())) e.crm_evento = 'Solo letras sin tildes, números y guiones, como en el CRM.';
  if (f.propias) Object.assign(e, etapas.validar(f.etapas, { max: D.info.etapas?.max, prefijo: D.info.prefijo_eventos, maxEvento: D.info.etapas?.max_evento }));
  return e;
}

export const abierto = () => D?.id ?? null;
export const hayCambios = () => !!(D?.f && !D.guardando && JSON.stringify(cuerpo()) !== D.base);

export async function abrir(id, contexto) {
  ctx = contexto;
  D = { id, cargando: true };
  try {
    const info = await api(`/api/eventos/${id}/datos`);
    if (D?.id !== id) return;
    D = { id, info, f: formulario(info.datos), campos: {}, errores: null, avisos: info.avisos ?? [], ok: null };
    D.base = JSON.stringify(cuerpo());
  } catch (e) { if (D?.id === id) D = { id, error: e.message }; }
  if (S.vista === 'datos') ctx.render();
}

/* ---------- vista ---------- */
const campo = (clave, label, val, o = {}) => {
  const err = D.campos[clave], id = 'd-' + clave.replace(/\./g, '-');
  const control = o.area
    ? `<textarea class="in-txt" id="${id}" data-d="${clave}" placeholder="${esc(o.ph || '')}" style="min-height:${o.alto || 70}px">${esc(val)}</textarea>`
    : `<input class="in-txt${err ? ' bad' : ''}" id="${id}" data-d="${clave}" type="${o.type || 'text'}" value="${esc(val)}" placeholder="${esc(o.ph || '')}"${o.im ? ` inputmode="${o.im}"` : ''}${err ? ' aria-invalid="true"' : ''}>`;
  return `<div class="field"${o.full ? ' style="grid-column:1/-1"' : ''}><label for="${id}">${label}${o.op ? ' <span class="muted small">(opcional)</span>' : ''}</label>${control}
    ${err ? `<p class="err">${esc(err)}</p>` : o.hint ? `<p class="hint">${o.hint}</p>` : ''}</div>`;
};
const casilla = (clave, label, on, hint = '') => `<label class="check" style="border:0;padding:4px 0"><input type="checkbox" data-d="${clave}" ${on ? 'checked' : ''}><span class="tx"><strong>${label}</strong>${hint ? `<span class="muted small">${hint}</span>` : ''}</span></label>`;

function vSesiones() {
  const f = D.f;
  return f.sesiones.map((s, i) => `<div class="sesion">
    <div class="row" style="justify-content:space-between"><strong>${f.sesiones.length > 1 ? `Fecha ${i + 1}` : 'Fecha'}</strong>${f.sesiones.length > 1 ? `<button class="btn-link btn-danger" data-a="datos-quitar-sesion" data-i="${i}">Quitar</button>` : ''}</div>
    <div class="grid2">${campo(`s.${i}.fecha`, 'Fecha', s.fecha, { type: 'date' })}${campo(`s.${i}.ciudad`, 'Ciudad', s.ciudad)}</div>
    <div class="grid2">${campo(`s.${i}.hora_inicio`, 'Hora de inicio', s.hora_inicio, { type: 'time' })}${campo(`s.${i}.hora_fin`, 'Hora de término', s.hora_fin, { type: 'time' })}</div>
    ${campo(`s.${i}.hora_registro`, 'Hora de registro', s.hora_registro, { type: 'time', op: 1, hint: 'Cuándo se abren las puertas.' })}
    ${campo(`s.${i}.lugar`, 'Lugar', s.lugar, { ph: 'Teatro Fénix' })}
    ${campo(`s.${i}.direccion`, 'Dirección', s.direccion, { op: 1 })}
    ${campo(`s.${i}.mapa_url`, 'Link de Google Maps', s.mapa_url, { op: 1, ph: 'https://maps.app.goo.gl/…' })}</div>`).join('');
}

function vPlanes() {
  const f = D.f;
  const filas = f.planes.map((p, i) => `<div class="plan">
      ${campo(`p.${i}.nombre`, 'Nombre', p.nombre, { ph: 'Entrada General' })}
      ${campo(`p.${i}.precio`, `Precio (${p.moneda === 'USD' ? 'US$' : 'S/'})`, p.precio, { im: 'decimal', ph: '150' })}
      <button class="mini" data-a="datos-quitar-plan" data-i="${i}" aria-label="Quitar entrada" style="margin-bottom:7px">${ICO.borrar}</button>
      <div class="field" style="grid-column:1/-1"><label for="d-p-${i}-moneda">Moneda</label><select class="in-txt" id="d-p-${i}-moneda" data-d="p.${i}.moneda"><option value="PEN" ${p.moneda === 'PEN' ? 'selected' : ''}>Soles (S/)</option><option value="USD" ${p.moneda === 'USD' ? 'selected' : ''}>Dólares (US$)</option></select></div>
      ${campo(`p.${i}.incluye`, 'Qué incluye <span class="muted small">(una cosa por línea, opcional)</span>', p.incluye, { area: 1, full: 1 })}
      ${campo(`p.${i}.link_pago`, 'Link de pago: Hotmart o Niubiz', p.link_pago, { op: 1, full: 1, ph: 'https://pay.hotmart.com/…', hint: 'El link del checkout de esta entrada. Sin link, el botón lleva a WhatsApp con la entrada en el mensaje.' })}
      <div style="grid-column:1/-1">${casilla(`p.${i}.destacado`, 'Destacarla', p.destacado, 'Se muestra como la recomendada.')}</div></div>`).join('<hr style="border:0;border-top:1px solid var(--line);width:100%">');
  return `<div class="card"><h3>Entradas y precios</h3>
    ${!f.planes.length ? `<p class="muted small">${f.tipo === 'pagado' ? 'Agrega al menos una entrada.' : 'Es gratis: no hace falta poner entradas.'}</p>` : filas}
    <button class="btn" data-a="datos-agregar-plan">${ICO.mas}${f.planes.length ? 'Otra entrada' : 'Agregar una entrada'}</button>
    ${D.campos.planes ? `<p class="err">${esc(D.campos.planes)}</p>` : ''}
    ${f.planes.length && D.info.tiene_planes === false && !D.avisos.some(x => /sección de entradas/.test(x)) ? '<p class="hint">Este diseño no tiene una sección de precios: los precios se ven solo donde el diseño ya los muestra. Para agregarla, pídeselo a la IA.</p>' : ''}</div>`;
}

function vEtapas() {
  const f = D.f, info = D.info.etapas;
  if (!info) return '';
  const heredadas = deLaMarca(), sinIr = info.marca.filter(x => !heredadas.includes(x));
  const errores = Object.fromEntries(Object.entries(D.campos).filter(([k]) => k.startsWith('et.') || k === 'etapas'));
  const op = [['marca', 'Las de la marca', 'Las mismas de todos los eventos. Se cambian en Marca.'], ['propias', 'Propias de este evento', 'Para una landing distinta: otras secciones, otro orden.']];
  return `<div class="card" id="etapas"><h3>Etapas del recorrido</h3>
    <p class="small muted">Hasta dónde llega la gente en la landing. Cada etapa va al Pixel de Meta como un evento propio y, si la landing está en una campaña del CRM, se ve en su recorrido.</p>
    <div class="opciones">${op.map(([v, t, d]) => `<button class="opcion" data-a="datos-etapas" data-v="${v}" aria-pressed="${f.propias === (v === 'propias')}"><strong>${t}</strong><span class="muted small">${d}</span></button>`).join('')}</div>
    ${f.propias ? etapas.vLista(f.etapas, { ...opcionesEtapas(), errores })
      : `${heredadas.length ? etapas.vLectura(heredadas, opcionesEtapas()) : '<p class="small muted">La marca no tiene etapas.</p>'}
        ${sinIr.length ? `<p class="small muted">No van en este evento: ${sinIr.map(x => `«${esc(x.nombre)}»`).join(', ')}${conPlanes() ? ' (no tiene entradas con link de pago)' : ' (no tiene entradas)'}.</p>` : ''}`}
    ${!info.armada ? '<p class="hint">La página todavía no está armada: no se puede saber qué secciones tiene.</p>' : ''}
    <p class="hint">Si cambias el nombre de una etapa, en Meta y en el recorrido empieza a contarse como una etapa nueva.${info.en_crm ? ' La landing de la campaña del CRM toma los cambios cuando la vuelves a publicar y la apruebas.' : ''}</p></div>`;
}

export function vDatos() {
  if (!D || D.cargando) return '<div class="cargando">Cargando…</div>';
  if (D.error) return `<div class="wrap"><div class="errores" role="alert"><p><strong>No se pudieron abrir los datos.</strong> ${esc(D.error)}</p></div><button class="btn" data-a="datos-volver">Volver</button></div>`;
  const f = D.f, i = D.info, auto = i.automatico?.seo ?? {};
  const acc = [['gratuito', 'Gratis', 'No pagan entrada.', ICO.gratis], ['pagado', 'De pago', 'Compran su entrada con el link de Niubiz.', ICO.pago]];
  const pixels = i.pixels ?? [];
  const porDefecto = (pixels.find(p => p.por_defecto) ?? pixels[0])?.id ?? '';
  const ocupado = i.ocupado || D.guardando;
  return `<div class="wrap">
    <div style="display:grid;gap:6px"><p class="eyebrow">Datos del evento</p><h1>${esc(f.campana || D.id)}</h1>
      <p class="muted">Cambia fechas, lugar, cupos y precios sin gastar IA. Al guardar se vuelve a armar el HTML, en unos 20 segundos.</p></div>
    ${D.guardando ? '<div class="card" role="status"><p><strong>Guardando y armando la página…</strong></p><p class="small muted">No cierres esta pantalla.</p><div class="barra"><b style="width:60%"></b></div></div>' : ''}
    ${D.ok ? `<div class="card" role="status"><div class="aviso ok"><i></i>${esc(D.ok)}</div><div class="row"><button class="btn" data-a="ver" data-id="${esc(D.id)}">Ver páginas</button><a class="btn" href="/api/eventos/${esc(D.id)}/descargar" download>${ICO.bajar}Descargar</a></div></div>` : ''}
    ${D.errores ? `<div class="errores" role="alert"><p><strong>${esc(D.errores.error)}</strong></p>${D.errores.detalles?.length ? `<ul>${D.errores.detalles.map(x => `<li>${esc(x)}</li>`).join('')}</ul>` : ''}</div>` : ''}
    ${i.ocupado && !D.guardando ? '<p class="banda">Este evento se está creando o guardando. Espera a que termine para guardar los datos.</p>' : ''}
    ${D.avisos.length ? `<div class="card">${D.avisos.map(a => `<div class="aviso"><i></i>${esc(a)}</div>`).join('')}</div>` : ''}

    ${campo('campana', 'Nombre del evento', f.campana, { hint: 'Cambia en todas las páginas, en la pestaña y en los mensajes de WhatsApp. La dirección de la página no cambia.' })}

    <h2>Fechas y lugar</h2>
    ${vSesiones()}
    <button class="btn" data-a="datos-agregar-sesion">${ICO.mas}Agregar otra fecha o ciudad</button>
    <p class="hint small muted">Si quitas una fecha que el diseño nombra directo, el guardado avisa y no cambia nada.</p>

    <h2>Acceso</h2>
    <div class="opciones">${acc.map(([v, t, d, ic]) => `<button class="opcion" data-a="datos-acceso" data-v="${v}" aria-pressed="${f.tipo === v}">${ic}<strong>${t}</strong><span class="muted small">${d}</span></button>`).join('')}</div>
    ${campo('cupos', 'Cupos', f.cupos, { op: 1, im: 'numeric', ph: '30', hint: 'Vacío = sin límite a la vista.' })}

    ${vPlanes()}

    <div class="card"><h3>Después de registrarse</h3>
      ${campo('g.grupo_whatsapp', 'Grupo de WhatsApp al que van', f.gracias.grupo_whatsapp, { op: 1, ph: 'https://chat.whatsapp.com/…' })}
      ${campo('g.titulo', 'Título de la página de gracias', f.gracias.titulo, { op: 1, ph: '¡Ya tienes tu lugar!' })}
      ${campo('g.video_vimeo', 'Video de Vimeo para la página de gracias', f.gracias.video_vimeo, { op: 1, ph: 'https://vimeo.com/…' })}
      ${casilla('g.redes', 'Mostrar las redes de Renaser', f.gracias.redes)}</div>

    ${vEtapas()}

    <details class="av"><summary>Google y redes (SEO)</summary><div style="display:grid;gap:12px">
      ${campo('seo.titulo', 'Título', f.seo.titulo, { ph: auto.titulo || '', hint: 'Vacío = se arma solo con el nombre del evento.' })}
      ${campo('seo.descripcion', 'Descripción', f.seo.descripcion, { area: 1, ph: auto.descripcion || '', hint: 'Vacío = el nombre del evento y las ciudades.' })}</div></details>

    <details class="av" ${f.crm_evento ? 'open' : ''}><summary>CRM</summary><div style="display:grid;gap:12px">
      ${campo('crm_evento', 'Evento en el CRM', f.crm_evento, { op: 1, ph: 'renaser-riqueza-16', hint: 'El mismo nombre corto del evento en el CRM. Con esto, cada registro llega al CRM y, en un evento de pago, el pago de Hotmart se asocia a este evento.' })}</div></details>

    <details class="av"><summary>Pixel de Meta</summary><div style="display:grid;gap:12px">
      <div class="field"><label for="d-pixel_id">Pixel</label><select class="in-txt" id="d-pixel_id" data-d="pixel_id"><option value="">El de la marca por defecto${porDefecto ? ` (${esc(porDefecto)})` : ''}</option>${pixels.map(x => `<option value="${esc(x.id)}" ${f.pixel_id === x.id ? 'selected' : ''}>${esc(x.id)}${x.nombre ? ` · ${esc(x.nombre)}` : ''}</option>`).join('')}</select></div>
      ${i.prefijo_eventos ? `<p class="small muted">Nombre de los eventos del Pixel: <strong>${esc(i.prefijo_eventos)}</strong>. No se cambia aquí, para no cortar las métricas que ya se juntaron con ese nombre.</p>` : ''}</div></details>
  </div>
  <div class="bottom"><div class="in"><button class="btn" data-a="datos-volver">Volver</button><button class="btn btn-primary" data-a="datos-guardar" ${ocupado ? 'disabled' : ''}>${D.guardando ? 'Guardando…' : 'Guardar cambios'}</button></div></div>`;
}

/* ---------- escribir y acciones ---------- */
/** Lo que se escribe en los campos (sin volver a pintar, para no perder el foco). */
export function escribir(t) {
  if (t.dataset.et && D?.f?.propias) {
    const r = etapas.escribir(D.f.etapas, t, D.info.prefijo_eventos);
    delete D.campos[`et.${t.dataset.et}`]; D.ok = null;
    if (r === 'render') ctx.render();
    return !!r;
  }
  const clave = t.dataset.d; if (!clave || !D?.f) return false;
  const f = D.f, valor = t.type === 'checkbox' ? t.checked : t.value;
  const [a, b, c] = clave.split('.');
  if (a === 's') {
    f.sesiones[b][c] = valor;
    if (c === 'hora_inicio' && valor && (!f.sesiones[b].hora_fin || f.sesiones[b].hora_fin <= valor)) { f.sesiones[b].hora_fin = sumarHoras(valor, 3); const hf = document.getElementById(`d-s-${b}-hora_fin`); if (hf) hf.value = f.sesiones[b].hora_fin; }
  } else if (a === 'p') { f.planes[b][c] = valor; if (c === 'moneda') { ctx.render(); return true; } }
  else if (a === 'g') f.gracias[b] = valor;
  else if (a === 'seo') f.seo[b] = valor;
  else f[a] = valor;
  if (D.campos[clave]) { delete D.campos[clave]; t.classList.remove('bad'); t.removeAttribute('aria-invalid'); t.parentElement.querySelector('.err')?.remove(); }
  D.ok = null;
  return true;
}

async function guardar() {
  if (!D?.f || D.guardando) return;
  D.campos = validar();
  if (Object.keys(D.campos).length) { D.errores = { error: 'Revisa los campos marcados.' }; ctx.render(); document.querySelector('.in-txt.bad, .err')?.scrollIntoView({ block: 'center' }); return; }
  if (!hayCambios()) { toast('No hay cambios para guardar.'); return; }
  D.guardando = true; D.errores = null; D.ok = null; ctx.render(); window.scrollTo(0, 0);
  try {
    const r = await api(`/api/eventos/${D.id}/datos`, { method: 'PUT', json: cuerpo() });
    D.f = formulario(r.datos); D.base = JSON.stringify(cuerpo());
    D.avisos = r.avisos ?? []; D.ok = r.sin_cambios ? 'No había nada que cambiar.' : 'Datos guardados. La página ya tiene los datos nuevos.';
    toast(r.sin_cambios ? 'No había nada que cambiar.' : 'Datos guardados.');
    void ctx.cargarEventos();
  } catch (e) {
    D.errores = { error: e.message, detalles: e.detalles ?? [] };
    if (e.codigo === 409) D.info.ocupado = true;
  } finally {
    D.guardando = false;
    if (S.vista === 'datos') { ctx.render(); window.scrollTo(0, 0); }
  }
}

export const acciones = {
  'datos-agregar-sesion': (el, c) => { D.f.sesiones.push(vacioSesion(D.f.sesiones[0]?.ciudad ?? '')); c.render(); },
  'datos-quitar-sesion': (el, c) => { D.f.sesiones.splice(Number(el.dataset.i), 1); D.campos = {}; c.render(); },
  'datos-acceso': (el, c) => { D.f.tipo = el.dataset.v; if (D.f.tipo === 'pagado' && !D.f.planes.length) D.f.planes.push(vacioPlan()); delete D.campos.planes; c.render(); },
  'datos-agregar-plan': (el, c) => { D.f.planes.push(vacioPlan()); delete D.campos.planes; c.render(); },
  'datos-quitar-plan': (el, c) => { D.f.planes.splice(Number(el.dataset.i), 1); D.campos = {}; c.render(); },
  'datos-etapas': (el, c) => {
    D.f.propias = el.dataset.v === 'propias';
    if (D.f.propias && !D.f.etapas.length) D.f.etapas = clon(deLaMarca());
    c.render();
  },
  'datos-et-agregar': (el, c) => { D.f.etapas.push(etapas.nueva(D.f.etapas, D.info.etapas.disparadores)); delete D.campos.etapas; c.render(); document.getElementById(`et-${D.f.etapas.length - 1}-nombre`)?.focus(); },
  'datos-et-quitar': (el, c) => { D.f.etapas.splice(Number(el.dataset.i), 1); D.campos = {}; c.render(); },
  'datos-et-subir': (el, c) => { etapas.mover(D.f.etapas, Number(el.dataset.i), -1); D.campos = {}; c.render(); },
  'datos-et-bajar': (el, c) => { etapas.mover(D.f.etapas, Number(el.dataset.i), 1); D.campos = {}; c.render(); },
  'datos-guardar': () => guardar(),
  'datos-volver': (el, c) => c.abrirResultado(D.id),
};

window.addEventListener('beforeunload', ev => { if (S.vista === 'datos' && hayCambios()) { ev.preventDefault(); ev.returnValue = ''; } });
