/* Editar preguntas del cuestionario, con vista previa en vivo. */
import { S, TIPOS, persistir } from './estado.js';
import { $, esc, api, toast, clon, sinTildes, fechaLarga, ICO } from './util.js';

const CON_OPCIONES = ['opcion_unica', 'opcion_multiple'];
const FIJOS = { nombre: 'nombre', whatsapp: 'telefono', email: 'email', sesion: 'sesion' };
const BASES = { texto_corto: 'texto', texto_largo: 'comentario', opcion_unica: 'eleccion', opcion_multiple: 'opciones', consentimiento: 'autorizacion', palabra_clave: 'confirmacion' };
const ids = c => new Set(c.pasos.flatMap(p => p.preguntas.map(q => q.id)));
function nuevoId(c, tipo) {
  const usados = ids(c), base = FIJOS[tipo] ?? BASES[tipo] ?? 'pregunta';
  if (!usados.has(base) && FIJOS[tipo]) return base;
  let n = 1; while (usados.has(`${base}_${n}`)) n++; return `${base}_${n}`;
}

export function abrir(op) {
  S.editor = { de: op.de, c: clon(op.cuestionario), filtro: op.filtro !== false, err: null, agregando: null, avanzado: (op.cuestionario?.puntaje_minimo ?? null) !== null, volver: op.volver, prev: { i: 0, desc: false, fin: null } };
}

/** Validación igual a la del contrato, en palabras simples. */
export function validar(c) {
  const p1 = c.pasos[0]?.preguntas.map(q => q.tipo) ?? [];
  if (!p1.includes('nombre') || !p1.includes('whatsapp')) return 'el paso 1 debe pedir el nombre y el WhatsApp, para poder escribirle a quien no termina.';
  for (const [i, p] of c.pasos.entries()) {
    if (!p.titulo.trim()) return `el paso ${i + 1} no tiene título.`;
    if (!p.preguntas.length) return `el paso ${i + 1} no tiene preguntas. Agrega una o quita el paso.`;
    for (const q of p.preguntas) {
      if (!q.etiqueta.trim()) return `hay una pregunta sin texto en el paso ${i + 1}.`;
      if (CON_OPCIONES.includes(q.tipo) && (q.opciones ?? []).filter(o => o.texto.trim()).length < 2) return `"${q.etiqueta}" necesita al menos 2 opciones con texto.`;
      if (q.tipo === 'palabra_clave' && !q.palabra?.trim()) return `"${q.etiqueta}" necesita la palabra de confirmación.`;
    }
  }
  if (!c.titulo.trim()) return 'el cuestionario necesita un título.';
  return null;
}
function limpio(c) {
  const out = clon(c);
  for (const p of out.pasos) p.preguntas = p.preguntas.map(q => {
    const x = { id: q.id, tipo: q.tipo, etiqueta: q.etiqueta.trim(), requerida: q.requerida !== false };
    if (CON_OPCIONES.includes(q.tipo)) x.opciones = q.opciones.filter(o => o.texto.trim()).map(o => ({ texto: o.texto.trim(), descalifica: !!o.descalifica, puntos: Number(o.puntos) || 0 }));
    if (q.tipo === 'palabra_clave') x.palabra = q.palabra.trim();
    return x;
  });
  out.puntaje_minimo = S.editor.avanzado && out.puntaje_minimo !== null && out.puntaje_minimo !== '' ? Number(out.puntaje_minimo) : null;
  return out;
}

/* ---------- vista previa (la apariencia base de la marca; el diseño del evento lo pone el agente) ---------- */
/** Los marcadores ({ciudad}, {fecha}…) se reemplazan con los datos del evento, como hace el motor. */
function datosEvento() {
  if (S.editor.de === 'b') { const s = S.b.sesiones[0] ?? {}; return { campana: S.b.campana, ciudad: s.ciudad, lugar: s.lugar, fecha: s.fecha ? fechaLarga(s.fecha) : '', hora_inicio: s.hora_inicio, hora_registro: s.hora_registro }; }
  const ev = S.eventos.find(x => x.evento === S.editor.de), s = ev?.proxima_sesion ?? {};
  return { campana: ev?.campana, ciudad: s.ciudad, lugar: s.lugar, fecha: s.fecha ? fechaLarga(s.fecha) : '', hora_inicio: s.hora_inicio, hora_registro: '' };
}
const conDatos = (txt, d) => esc(String(txt ?? '').replace(/\{(campana|ciudad|lugar|fecha|hora_inicio|hora_registro)\}/g, (m, k) => d[k] || m));
function vistaPrevia() {
  const e = S.editor, c = e.c, v = e.prev, paso = c.pasos[Math.min(v.i, c.pasos.length - 1)], dd = datosEvento(), T = x => conDatos(x, dd);
  if (v.fin) return `<div class="pv"><div class="pv-hero" style="min-height:100%;align-content:center"><p class="pv-eb">${v.fin === 'nc' ? 'No pasó el filtro' : 'Solicitud recibida'}</p>
    <h2 class="pv-h2" style="font-size:1.4rem">${v.fin === 'nc' ? 'Esta vez no es tu momento, y está bien.' : 'Felicidades. Ya casi estás a bordo.'}</h2>
    <p class="pv-p">${v.fin === 'nc' ? 'Así se ve la página de gracias para quien no califica.' : 'Así se ve la página de gracias para quien califica.'}</p><button class="pv-btn" data-a="pv-ed-reiniciar">Probar de nuevo</button></div></div>`;
  if (!paso) return '<div class="pv"><div class="pv-sec">Agrega un paso para ver la vista previa.</div></div>';
  const preg = q => {
    if (['nombre', 'email', 'whatsapp', 'texto_corto', 'palabra_clave'].includes(q.tipo)) return `<label class="pv-q"><span>${T(q.etiqueta)}${q.requerida === false ? ' <small style="opacity:.6">(opcional)</small>' : ''}</span><input class="pv-in" ${q.tipo === 'whatsapp' ? 'inputmode="tel" placeholder="9XX XXX XXX"' : q.tipo === 'palabra_clave' ? `placeholder="${esc(q.palabra ?? '')}"` : ''}></label>`;
    if (q.tipo === 'texto_largo') return `<label class="pv-q"><span>${T(q.etiqueta)}</span><textarea class="pv-in" style="min-height:80px;padding:10px 12px" placeholder="Escribe aquí…"></textarea></label>`;
    if (q.tipo === 'consentimiento') return `<label class="pv-op"><input type="checkbox"> ${T(q.etiqueta)}</label>`;
    if (q.tipo === 'sesion') return `<label class="pv-q"><span>${T(q.etiqueta)}</span><select class="pv-in"><option>Las fechas del evento</option></select></label>`;
    return `<fieldset class="pv-q" style="border:0;padding:0;margin:0"><legend style="margin-bottom:8px">${T(q.etiqueta)}</legend>${(q.opciones ?? []).map(o =>
      `<label class="pv-op"><input type="${q.tipo === 'opcion_multiple' ? 'checkbox' : 'radio'}" name="pv-${esc(q.id)}" ${o.descalifica && e.filtro ? 'data-desc="1"' : ''}> ${T(o.texto)}</label>`).join('')}</fieldset>`;
  };
  const ultimo = v.i >= c.pasos.length - 1;
  return `<div class="pv"><div class="pv-hero" style="padding-bottom:18px">${c.intro?.etiqueta ? `<p class="pv-eb">${T(c.intro.etiqueta)}</p>` : ''}<h2 class="pv-h" style="font-size:1.6rem">${T(c.titulo)}</h2>${c.intro?.texto ? `<p class="pv-p">${T(c.intro.texto)}</p>` : ''}</div>
    <div class="pv-sec" style="border:0"><div class="pv-bar"><b style="width:${((v.i + 1) / c.pasos.length) * 100}%"></b></div>
      <p class="pv-eb">Paso ${v.i + 1} de ${c.pasos.length} · ${T(paso.titulo)}</p>${paso.preguntas.map(preg).join('')}
      ${ultimo && c.consentimiento_datos ? '<label class="pv-op"><input type="checkbox"> Acepto la política de privacidad</label>' : ''}
      <div style="display:flex;gap:8px;justify-content:space-between">${v.i ? '<button class="pv-btn" style="background:transparent;color:var(--pv-fg);box-shadow:none;border:1px solid var(--pv-line)" data-a="pv-ed-atras">Atrás</button>' : '<span></span>'}
      <button class="pv-btn" data-a="pv-ed-sig">${ultimo ? 'Enviar' : 'Siguiente'}</button></div></div></div>`;
}
export function pintarVistaPrevia() { const p = document.getElementById('ed-prev'); if (p) p.innerHTML = vistaPrevia(); }

export function vEditor() {
  const e = S.editor, c = e.c;
  const qcard = (q, i, j) => `<div class="q"><div class="q-top"><span class="tipo">${TIPOS[q.tipo]}</span><span style="flex:1"></span>
      <button class="mini" data-a="ed-subir" data-i="${i}" data-j="${j}" aria-label="Subir pregunta">${ICO.arriba}</button><button class="mini" data-a="ed-bajar" data-i="${i}" data-j="${j}" aria-label="Bajar pregunta">${ICO.abajo}</button><button class="mini" data-a="ed-borrar" data-i="${i}" data-j="${j}" aria-label="Borrar pregunta">${ICO.borrar}</button></div>
    <input class="in-txt" data-ed="${i}.${j}" value="${esc(q.etiqueta)}" aria-label="Texto de la pregunta">
    ${CON_OPCIONES.includes(q.tipo) ? (q.opciones ?? []).map((o, k) => `<div class="op-row"><input class="in-txt" style="flex:1;min-width:0" data-edo="${i}.${j}.${k}" value="${esc(o.texto)}" aria-label="Opción ${k + 1}">
      ${e.avanzado ? `<input class="in-txt numero" type="number" step="1" data-edpt="${i}.${j}.${k}" value="${Number(o.puntos) || 0}" aria-label="Puntos de la opción" title="Puntos">` : ''}
      <label class="sw" ${e.filtro ? '' : 'style="opacity:.45" title="Sin filtro: nadie queda fuera"'}><input type="checkbox" data-edc="${i}.${j}.${k}" ${o.descalifica && e.filtro ? 'checked' : ''} ${e.filtro ? '' : 'disabled'}>Descarta</label>
      <button class="mini" data-a="ed-op-borrar" data-i="${i}" data-j="${j}" data-k="${k}" aria-label="Quitar opción">×</button></div>`).join('') + `<button class="btn-link" data-a="ed-op-mas" data-i="${i}" data-j="${j}" style="justify-self:start">+ Opción</button>` : ''}
    ${q.tipo === 'palabra_clave' ? `<div class="field"><label for="w${i}-${j}">Palabra que deben escribir</label><input class="in-txt" id="w${i}-${j}" data-edw="${i}.${j}" value="${esc(q.palabra ?? '')}"><p class="hint">Se compara sin tildes ni mayúsculas.</p></div>` : ''}
    <label class="sw" style="color:var(--fg)"><input type="checkbox" style="accent-color:var(--accent)" data-edr="${i}.${j}" ${q.requerida !== false ? 'checked' : ''}>Obligatoria</label></div>`;
  return `<div class="wrap editor"><div style="display:grid;gap:4px"><p class="eyebrow">Cuestionario</p><h1>Editar preguntas</h1></div>
    ${e.filtro ? `<p class="muted small">"Descarta" significa que quien elige esa respuesta no pasa el filtro: no se cuenta como lead y ve un mensaje amable.</p>`
      : `<div class="card" style="border-color:var(--accent)"><p class="small">Este cuestionario es <strong>solo para conocerlos</strong>: nadie queda fuera, así que "Descarta" está apagado. Para filtrar, actívalo en el paso 2.</p></div>`}
    ${e.err ? `<div class="errores" role="alert"><p><strong>Falta algo:</strong> ${esc(e.err)}</p></div>` : ''}
    <div class="editor-grid"><div style="display:grid;gap:14px;min-width:0">
      <section class="card"><div class="field"><label for="ed-t">Título del cuestionario</label><input class="in-txt" id="ed-t" data-edt="titulo" value="${esc(c.titulo)}"></div>
        <div class="field"><label for="ed-ie">Etiqueta de arriba <span class="muted small">(opcional)</span></label><input class="in-txt" id="ed-ie" data-edt="intro.etiqueta" value="${esc(c.intro?.etiqueta ?? '')}" placeholder="Registro oficial · Arequipa"></div>
        <div class="field"><label for="ed-it">Texto de inicio <span class="muted small">(opcional)</span></label><textarea class="in-txt" id="ed-it" data-edt="intro.texto" placeholder="Este formulario no es solo un registro, es un filtro.">${esc(c.intro?.texto ?? '')}</textarea></div>
        <p class="hint">En cualquier texto puedes usar {ciudad}, {fecha}, {hora_inicio}, {hora_registro}, {lugar} y {campana}: se reemplazan con los datos del evento.</p></section>
      ${c.pasos.map((p, i) => `<section class="card"><div class="row"><span class="eyebrow">Paso ${i + 1}</span><span style="flex:1"></span>${c.pasos.length > 1 ? `<button class="btn-link btn-danger" data-a="ed-paso-borrar" data-i="${i}">Quitar paso</button>` : ''}</div>
        <input class="in-txt" data-edp="${i}" value="${esc(p.titulo)}" aria-label="Título del paso ${i + 1}" style="font-weight:700">
        ${p.preguntas.map((q, j) => qcard(q, i, j)).join('')}
        ${e.agregando === i ? `<div class="chips">${Object.entries(TIPOS).map(([k, t]) => `<button class="chip" data-a="ed-tipo" data-i="${i}" data-v="${k}">${t}</button>`).join('')}<button class="chip" data-a="ed-tipo-no">Cancelar</button></div>`
          : `<button class="btn" data-a="ed-agregar" data-i="${i}">${ICO.mas}Agregar pregunta</button>`}</section>`).join('')}
      <button class="btn" data-a="ed-paso-mas">${ICO.mas}Agregar paso</button>
      <details class="av" ${e.avanzado ? 'open' : ''}><summary data-a="ed-avanzado">Opciones avanzadas: puntaje</summary>
        <div class="field"><label for="ed-min">Puntaje mínimo para entrar <span class="muted small">(opcional)</span></label><input class="in-txt numero" id="ed-min" type="number" step="1" data-edmin="1" value="${c.puntaje_minimo ?? ''}"><p class="hint">Cada opción suma sus puntos. Quien no llega al mínimo no pasa el filtro.</p></div></details>
    </div>
    <div class="prev"><p class="small muted" style="margin-bottom:8px">Vista previa · puedes responderla para probar</p><div class="marco"><div class="pant" id="ed-prev">${vistaPrevia()}</div></div></div></div></div>
    <div class="bottom"><div class="in"><button class="btn" data-a="ed-volver">Volver sin guardar</button><button class="btn btn-primary" data-a="ed-listo">Guardar preguntas</button></div></div>`;
}

const q = (el) => { const [i, j] = (el.dataset.i !== undefined ? [el.dataset.i, el.dataset.j] : []).map(Number); return S.editor.c.pasos[i].preguntas[j]; };
export const acciones = {
  'ed-subir': (el, ctx) => { const l = S.editor.c.pasos[el.dataset.i].preguntas, j = Number(el.dataset.j); if (j > 0) [l[j - 1], l[j]] = [l[j], l[j - 1]]; ctx.render(); },
  'ed-bajar': (el, ctx) => { const l = S.editor.c.pasos[el.dataset.i].preguntas, j = Number(el.dataset.j); if (j < l.length - 1) [l[j + 1], l[j]] = [l[j], l[j + 1]]; ctx.render(); },
  'ed-borrar': (el, ctx) => { S.editor.c.pasos[el.dataset.i].preguntas.splice(Number(el.dataset.j), 1); ctx.render(); },
  'ed-op-mas': (el, ctx) => { const x = q(el); x.opciones = [...(x.opciones ?? []), { texto: `Opción ${(x.opciones?.length ?? 0) + 1}`, descalifica: false, puntos: 0 }]; ctx.render(); },
  'ed-op-borrar': (el, ctx) => { q(el).opciones.splice(Number(el.dataset.k), 1); ctx.render(); },
  'ed-agregar': (el, ctx) => { S.editor.agregando = Number(el.dataset.i); ctx.render(); },
  'ed-tipo-no': (el, ctx) => { S.editor.agregando = null; ctx.render(); },
  'ed-tipo': (el, ctx) => {
    const c = S.editor.c, tipo = el.dataset.v;
    const nueva = { id: nuevoId(c, tipo), tipo, etiqueta: tipo === 'palabra_clave' ? 'Escribe CONTESTARÉ' : tipo === 'consentimiento' ? 'Autorizo el uso de mi imagen en fotos y videos del evento' : TIPOS[tipo] === 'Nombre' ? 'Nombre completo' : 'Nueva pregunta', requerida: true };
    if (CON_OPCIONES.includes(tipo)) nueva.opciones = [{ texto: 'Opción 1', descalifica: false, puntos: 0 }, { texto: 'Opción 2', descalifica: false, puntos: 0 }];
    if (tipo === 'palabra_clave') nueva.palabra = 'CONTESTARÉ';
    c.pasos[el.dataset.i].preguntas.push(nueva); S.editor.agregando = null; ctx.render();
  },
  'ed-paso-mas': (el, ctx) => { S.editor.c.pasos.push({ titulo: 'Nuevo paso', preguntas: [] }); S.editor.agregando = S.editor.c.pasos.length - 1; ctx.render(); },
  'ed-paso-borrar': (el, ctx) => { S.editor.c.pasos.splice(Number(el.dataset.i), 1); S.editor.prev = { i: 0, desc: false, fin: null }; ctx.render(); },
  'ed-avanzado': (el, ctx) => { setTimeout(() => { S.editor.avanzado = el.parentElement.open; ctx.render(); }, 0); },
  'pv-ed-sig': (el, ctx) => {
    const v = S.editor.prev;
    if ($('#ed-prev').querySelector('input[data-desc]:checked')) v.desc = true;
    if (v.i >= S.editor.c.pasos.length - 1) v.fin = v.desc ? 'nc' : 'ok'; else v.i++;
    pintarVistaPrevia();
  },
  'pv-ed-atras': () => { S.editor.prev.i = Math.max(0, S.editor.prev.i - 1); pintarVistaPrevia(); },
  'pv-ed-reiniciar': () => { S.editor.prev = { i: 0, desc: false, fin: null }; pintarVistaPrevia(); },
  'ed-volver': (el, ctx) => { const v = S.editor.volver; S.editor = null; ctx.ir(v); },
  'ed-listo': async (el, ctx) => {
    const e = S.editor, err = validar(e.c);
    e.err = err; if (err) { ctx.render(true); return; }
    const c = limpio(e.c);
    if (e.de === 'b') { S.b.cuestionario = c; persistir(); toast('Preguntas guardadas.'); S.editor = null; return ctx.ir('asistente'); }
    try { const r = await api(`/api/eventos/${e.de}/cuestionario`, { method: 'PUT', json: { cuestionario: c } }); toast(r.mensaje); const v = e.volver; S.editor = null; ctx.ir(v); }
    catch (x) { e.err = [x.message, ...(x.detalles ?? [])].join(' '); ctx.render(true); }
  },
};

/** Escritura en los campos del editor; devuelve true si lo atendió. */
export function escribir(t) {
  const e = S.editor; if (!e) return false;
  const d = t.dataset, num = s => s.split('.').map(Number);
  if (d.ed) { const [i, j] = num(d.ed); e.c.pasos[i].preguntas[j].etiqueta = t.value; }
  else if (d.edo) { const [i, j, k] = num(d.edo); e.c.pasos[i].preguntas[j].opciones[k].texto = t.value; }
  else if (d.edpt) { const [i, j, k] = num(d.edpt); e.c.pasos[i].preguntas[j].opciones[k].puntos = Number(t.value) || 0; }
  else if (d.edc) { const [i, j, k] = num(d.edc); e.c.pasos[i].preguntas[j].opciones[k].descalifica = t.checked; }
  else if (d.edr) { const [i, j] = num(d.edr); e.c.pasos[i].preguntas[j].requerida = t.checked; }
  else if (d.edw) { const [i, j] = num(d.edw); e.c.pasos[i].preguntas[j].palabra = t.value; }
  else if (d.edp !== undefined) e.c.pasos[Number(d.edp)].titulo = t.value;
  else if (d.edt) { if (d.edt === 'titulo') e.c.titulo = t.value; else { e.c.intro ??= { etiqueta: '', texto: '' }; e.c.intro[d.edt.split('.')[1]] = t.value; } }
  else if (d.edmin) e.c.puntaje_minimo = t.value === '' ? null : Number(t.value);
  else return false;
  pintarVistaPrevia();
  return true;
}
export { sinTildes };
