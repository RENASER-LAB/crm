/* Marca: ponentes, cifras, testimonios, contacto, Pixels, etapas del recorrido y política de privacidad. */
import { S } from './estado.js';
import { esc, api, toast, clon, slug, ICO } from './util.js';
import * as etapas from './etapas.js';

/** Las de la marca: un evento sin etapas propias usa estas, menos las que no puede tener. */
const NOTAS = { 'seccion:planes': 'Solo en los eventos con entradas.', 'clic:pago': 'Solo en los eventos de pago con link de pago.' };
const opcionesEtapas = () => ({ a: 'mk-et', disparadores: S.etapasMarca?.disparadores ?? [], prefijo: '…', max: S.etapasMarca?.max ?? 7, errores: S.marcaEtErr ?? {}, nota: d => NOTAS[d] ?? null });

const urlFoto = rel => `/api/marca/fotos/${rel.split('/').slice(-2).map(encodeURIComponent).join('/')}`;
const sw = (attr, on, texto, color = 'var(--ok)') => `<label class="sw" style="color:var(--fg)"><input type="checkbox" style="accent-color:${color}" ${attr} ${on ? 'checked' : ''}>${texto}</label>`;
const txt = (id, label, val, attr, o = {}) => `<div class="field"><label for="${id}">${label}${o.op ? ' <span class="muted small">(opcional)</span>' : ''}</label>${o.area
  ? `<textarea class="in-txt" id="${id}" ${attr}>${esc(val)}</textarea>` : `<input class="in-txt" id="${id}" ${attr} value="${esc(val)}" ${o.im ? `inputmode="${o.im}"` : ''} placeholder="${esc(o.ph ?? '')}">`}${o.hint ? `<p class="hint">${o.hint}</p>` : ''}</div>`;

export function vMarca() {
  const m = S.marcaEd;
  if (!m) return '<div class="cargando">Cargando…</div>';
  const guardados = new Set((S.marca?.ponentes ?? []).map(p => p.id));
  return `<div class="wrap"><div style="display:grid;gap:6px"><p class="eyebrow">Marca</p><h1>Datos que se usan en todos los eventos</h1><p class="muted">Se configura una vez. La IA solo usa lo que esté aprobado aquí.</p></div>
    ${S.marcaErr ? `<div class="errores" role="alert"><p><strong>${esc(S.marcaErr.mensaje)}</strong></p>${S.marcaErr.detalles?.length ? `<ul>${S.marcaErr.detalles.map(d => `<li>${esc(d)}</li>`).join('')}</ul>` : ''}</div>` : ''}
    <section class="card"><h2>Ponentes</h2>${m.ponentes.map((p, i) => `<div class="sesion">
      <div class="row" style="justify-content:space-between"><strong>${esc(p.nombre || 'Nuevo ponente')}</strong>${m.ponentes.length > 1 ? `<button class="btn-link btn-danger" data-a="mk-quitar" data-l="ponentes" data-i="${i}">Quitar</button>` : ''}</div>
      ${txt(`pn${i}`, 'Nombre', p.nombre, `data-mk="ponentes.${i}.nombre"`)}
      ${txt(`pc${i}`, 'Cargo', p.cargo, `data-mk="ponentes.${i}.cargo"`, { ph: 'Consultora empresarial · Arquitecta de empresarios y creadores' })}
      ${txt(`pb${i}`, 'Bio', p.bio, `data-mk="ponentes.${i}.bio"`, { area: 1, op: 1 })}
      <div class="field"><label>Fotos</label>${guardados.has(p.id) ? `<div class="thumbs">${p.fotos.map(rel => `<div class="thumb"><img src="${esc(urlFoto(rel))}" alt="Foto de ${esc(p.nombre)}"><button class="x" data-a="mk-foto-borrar" data-v="${esc(rel)}" data-id="${esc(p.id)}" aria-label="Quitar foto">×</button></div>`).join('')}
        <label class="add-tile">+ Agregar<input type="file" class="oculto-visual" multiple accept="image/jpeg,image/png,image/webp" data-marca-fotos="${esc(p.id)}"></label></div>` : '<p class="hint">Guarda la marca para poder subir sus fotos.</p>'}</div>
      ${sw(`data-mkb="ponentes.${i}.ia_autorizada"`, p.ia_autorizada, 'Autoriza crear fotos suyas con IA', 'var(--accent)')}</div>`).join('')}
      <button class="btn" data-a="mk-agregar" data-l="ponentes">${ICO.mas}Agregar ponente</button></section>
    <section class="card"><h2>Cifras</h2><p class="small muted">Aprueba solo las correctas: la IA no muestra las que no están aprobadas.</p>${m.cifras.map((c, i) => `<div class="fila">
      <input class="in-txt numero" data-mk="cifras.${i}.valor" value="${esc(c.valor)}" aria-label="Valor" placeholder="+12" style="width:100px">
      <input class="in-txt" data-mk="cifras.${i}.etiqueta" value="${esc(c.etiqueta)}" aria-label="Qué mide" placeholder="años de experiencia">
      ${sw(`data-mkb="cifras.${i}.aprobada"`, c.aprobada, 'Aprobada')}<button class="mini" data-a="mk-quitar" data-l="cifras" data-i="${i}" aria-label="Quitar cifra">${ICO.borrar}</button></div>`).join('')}
      <button class="btn" data-a="mk-agregar" data-l="cifras">${ICO.mas}Agregar cifra</button></section>
    <section class="card"><h2>Testimonios</h2>${m.testimonios.map((t, i) => `<div class="sesion">
      ${txt(`tt${i}`, 'Testimonio', t.texto, `data-mk="testimonios.${i}.texto"`, { area: 1 })}
      <div class="fila"><input class="in-txt" data-mk="testimonios.${i}.nombre" value="${esc(t.nombre)}" aria-label="Quién lo dijo" placeholder="Quién lo dijo">
      ${sw(`data-mkb="testimonios.${i}.aprobado"`, t.aprobado, 'Aprobado')}<button class="mini" data-a="mk-quitar" data-l="testimonios" data-i="${i}" aria-label="Quitar testimonio">${ICO.borrar}</button></div></div>`).join('')}
      <button class="btn" data-a="mk-agregar" data-l="testimonios">${ICO.mas}Agregar testimonio</button></section>
    <section class="card"><h2>Contacto y redes</h2>
      ${txt('mw', 'WhatsApp de consultas', m.whatsapp.consultas, 'data-mk="whatsapp.consultas"', { im: 'tel', ph: '51 9XX XXX XXX' })}
      ${txt('mwm', 'Mensaje que llega por WhatsApp', m.whatsapp.mensaje, 'data-mk="whatsapp.mensaje"')}
      <div class="grid2">${['instagram', 'tiktok', 'youtube', 'facebook'].map(r => txt(`r-${r}`, r[0].toUpperCase() + r.slice(1), m.redes[r] ?? '', `data-mk="redes.${r}"`, { op: 1, ph: 'https://…' })).join('')}</div></section>
    <section class="card"><h2>Pixel de Meta</h2>${m.pixels.map((p, i) => `<div class="fila">
      <input class="in-txt" data-mk="pixels.${i}.id" value="${esc(p.id)}" inputmode="numeric" aria-label="Id del Pixel" placeholder="1556298582507183" style="max-width:200px">
      <input class="in-txt" data-mk="pixels.${i}.nombre" value="${esc(p.nombre)}" aria-label="Nombre del Pixel" placeholder="Para qué se usa">
      <label class="sw" style="color:var(--fg)"><input type="radio" name="px-def" style="accent-color:var(--accent)" data-mkdef="${i}" ${p.por_defecto ? 'checked' : ''}>Por defecto</label>
      <button class="mini" data-a="mk-quitar" data-l="pixels" data-i="${i}" aria-label="Quitar Pixel">${ICO.borrar}</button></div>`).join('')}
      <button class="btn" data-a="mk-agregar" data-l="pixels">${ICO.mas}Agregar Pixel</button></section>
    <section class="card" id="etapas"><h2>Etapas del recorrido</h2>
      <p class="small muted">Hasta dónde llega la gente en la landing: cada etapa va al Pixel como un evento propio (como Etapa_Sistema_Alto_Vio_Precios) y se ve en el recorrido de la campaña en el CRM. Las usan todos los eventos que no tengan las suyas.</p>
      ${etapas.vLista(m.embudo, opcionesEtapas())}
      <button class="btn-link" data-a="mk-et-siempre">Volver a las de siempre</button>
      <p class="hint">Si cambias el nombre de una etapa, en Meta y en el recorrido empieza a contarse como una etapa nueva. Los eventos ya armados las toman cuando se vuelven a guardar o a publicar.</p></section>
    <section class="card"><h2>Política de privacidad</h2>
      ${txt('pv-url', 'Link a la política', m.privacidad.url ?? '', 'data-mk="privacidad.url"', { op: 1, ph: 'https://…', hint: 'Si lo dejas vacío, se crea una página con el texto de abajo.' })}
      ${txt('pv-txt', 'Texto', m.privacidad.texto, 'data-mk="privacidad.texto"', { area: 1 })}
      ${sw('data-mkb="privacidad.borrador"', m.privacidad.borrador, 'Todavía es un borrador (falta el texto aprobado)', 'var(--warn)')}</section></div>
    <div class="bottom"><div class="in"><button class="btn" data-a="inicio">Volver</button><button class="btn btn-primary" data-a="mk-guardar">Guardar marca</button></div></div>`;
}

const NUEVOS = {
  ponentes: () => ({ id: '', nombre: '', cargo: '', bio: '', fotos: [], ia_autorizada: false }),
  cifras: () => ({ valor: '', etiqueta: '', aprobada: false }),
  testimonios: () => ({ nombre: '', texto: '', video_vimeo: null, aprobado: false }),
  pixels: () => ({ id: '', nombre: '', por_defecto: false }),
};
function setRuta(obj, ruta, v) { const k = ruta.split('.'); let o = obj; k.slice(0, -1).forEach(x => (o = o[x])); o[k.at(-1)] = v; }

export const acciones = {
  'mk-agregar': (el, ctx) => { S.marcaEd[el.dataset.l].push(NUEVOS[el.dataset.l]()); ctx.render(); },
  'mk-quitar': (el, ctx) => { S.marcaEd[el.dataset.l].splice(Number(el.dataset.i), 1); ctx.render(); },
  'mk-et-agregar': (el, ctx) => { S.marcaEd.embudo.push(etapas.nueva(S.marcaEd.embudo, S.etapasMarca.disparadores)); ctx.render(); document.getElementById(`et-${S.marcaEd.embudo.length - 1}-nombre`)?.focus(); },
  'mk-et-quitar': (el, ctx) => { S.marcaEd.embudo.splice(Number(el.dataset.i), 1); S.marcaEtErr = null; ctx.render(); },
  'mk-et-subir': (el, ctx) => { etapas.mover(S.marcaEd.embudo, Number(el.dataset.i), -1); S.marcaEtErr = null; ctx.render(); },
  'mk-et-bajar': (el, ctx) => { etapas.mover(S.marcaEd.embudo, Number(el.dataset.i), 1); S.marcaEtErr = null; ctx.render(); },
  'mk-et-siempre': (el, ctx) => { S.marcaEd.embudo = clon(S.etapasMarca.por_defecto); S.marcaEtErr = null; ctx.render(); toast('Volvieron las etapas de siempre. Guarda la marca para usarlas.'); },
  'mk-guardar': async (el, ctx) => {
    const m = clon(S.marcaEd);
    m.embudo = m.embudo.map(x => ({ nombre: String(x.nombre ?? '').trim(), disparador: x.disparador }));
    S.marcaEtErr = etapas.validar(m.embudo, { max: S.etapasMarca?.max });
    if (Object.keys(S.marcaEtErr).length) { S.marcaErr = { mensaje: 'Revisa las etapas del recorrido.' }; ctx.render(); document.querySelector('#etapas .bad, #etapas .err')?.scrollIntoView({ block: 'center' }); return; }
    const usados = new Set();
    m.ponentes.forEach(p => { if (!p.id) { let b = slug(p.nombre) || 'ponente', id = b, n = 2; while (usados.has(id) || m.ponentes.some(x => x !== p && x.id === id)) id = `${b}-${n++}`; p.id = id; } usados.add(p.id); });
    m.privacidad.url = m.privacidad.url?.trim() || null;
    m.pixels = m.pixels.filter(p => p.id.trim());
    for (const r of Object.keys(m.redes)) if (!m.redes[r]) delete m.redes[r];
    try { const r = await api('/api/marca', { method: 'PUT', json: { marca: m } }); S.marca = r.marca; S.marcaEd = clon(r.marca); S.marcaErr = null; toast('Marca guardada.'); }
    catch (e) { S.marcaErr = { mensaje: e.message, detalles: e.detalles }; }
    ctx.render(true);
  },
  'mk-foto-borrar': async (el, ctx) => {
    try { const r = await api(`/api/marca/fotos/${encodeURIComponent(el.dataset.id)}/${encodeURIComponent(el.dataset.v.split('/').pop())}`, { method: 'DELETE' }); actualizarFotos(r.marca); }
    catch (e) { toast(e.message); }
    ctx.render();
  },
};
/** Al subir o borrar fotos, el servidor devuelve la marca: se actualizan solo las fotos para no perder lo que se está editando. */
export function actualizarFotos(marca) {
  S.marca = marca;
  for (const p of S.marcaEd?.ponentes ?? []) { const g = marca.ponentes.find(x => x.id === p.id); if (g) p.fotos = g.fotos; }
}
export async function subirFotos(id, files, ctx) {
  const form = new FormData(); [...files].forEach(f => form.append('fotos', f, f.name));
  try { const r = await api(`/api/marca/fotos/${encodeURIComponent(id)}`, { method: 'POST', form }); actualizarFotos(r.marca); toast('Fotos agregadas.'); }
  catch (e) { toast(e.message); }
  ctx.render();
}
export function escribir(t) {
  const m = S.marcaEd; if (!m) return false;
  const d = t.dataset;
  if (d.et) { const r = etapas.escribir(m.embudo, t, '…'); if (S.marcaEtErr) delete S.marcaEtErr[`et.${d.et}`]; return r; }
  if (d.mk) setRuta(m, d.mk, t.value);
  else if (d.mkb) setRuta(m, d.mkb, t.checked);
  else if (d.mkdef !== undefined) m.pixels.forEach((p, i) => (p.por_defecto = i === Number(d.mkdef)));
  else return false;
  return true;
}
