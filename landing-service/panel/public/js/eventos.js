/* Mis eventos, progreso de un trabajo y resultado (páginas en el marco de celular). */
import { S, ETAPAS } from './estado.js';
import { esc, api, toast, fechaCorta, fechaLarga, ICO } from './util.js';
import { ICO_DATOS } from './datos-evento.js';
import { bloque as bloqueCrm } from './crm.js';

const EN_CURSO = ['en_cola', 'validando', 'medios', 'referencias', 'disenando', 'revisando', 'exportando'];
/** Por qué se cortó el diseño (informe.causa), para decirlo claro. */
const TITULO_CAUSA = { sin_saldo: 'Sin saldo en OpenAI.', clave: 'Problema con la cuenta de OpenAI.', saturado: 'OpenAI no respondió.', tope: 'Se llegó al tope del diseño.' };
/** El mensaje sin repetir el título ("Sin saldo en OpenAI: …" → "…"). */
const sinTitulo = d => { const t = TITULO_CAUSA[d.causa]?.slice(0, -1); return t && d.mensaje.startsWith(t) ? d.mensaje.slice(t.length).replace(/^[:.]\s*/, '').replace(/^./, c => c.toUpperCase()) : d.mensaje; };
export const enCurso = e => EN_CURSO.includes(e.etapa);

/* ---------- Mis eventos ---------- */
function estado(e) {
  if (enCurso(e)) return `<span class="estado e-dis"><i></i>${e.etapa === 'en_cola' ? 'Esperando su turno' : `Diseñando… ${e.avance}%`}</span>`;
  if (e.etapa === 'listo') return `<span class="estado e-listo"><i></i>Listo · versión ${e.version}</span>`;
  if (e.etapa === 'interrumpido') return '<span class="estado e-mal"><i></i>Se interrumpió</span>';
  return `<span class="estado e-mal"><i></i>${e.causa === 'sin_saldo' ? 'Sin saldo en OpenAI' : 'Algo falló'}</span>`;
}
function menu(e) {
  if (S.confirmar) return `<div class="menu" role="menu"><p class="small" style="padding:8px 12px">¿Borrar "${esc(e.campana)}"? Se borran sus páginas y sus fotos. No se puede deshacer.</p>
    <button class="btn-danger" data-a="borrar-si" data-id="${esc(e.evento)}">Sí, borrar</button><button data-a="menu-cerrar">Cancelar</button></div>`;
  return `<div class="menu" role="menu">
    ${e.version ? `<button data-a="cambios-ev" data-id="${esc(e.evento)}">Pedir cambios</button>` : ''}
    ${e.version && !enCurso(e) ? `<button data-a="datos-ev" data-id="${esc(e.evento)}">Datos del evento</button>` : ''}
    <button data-a="duplicar" data-id="${esc(e.evento)}">Duplicar</button>
    ${e.tiene_cuestionario ? `<button data-a="editor-ev" data-id="${esc(e.evento)}">Editar preguntas</button>` : ''}
    <button class="btn-danger" data-a="borrar" data-id="${esc(e.evento)}">Borrar</button></div>`;
}
export function vInicio() {
  const tarjeta = e => `<article class="card ev">
    <div class="ev-top"><div style="display:grid;gap:4px;min-width:0"><h3>${esc(e.campana)}</h3>
      <p class="muted small">${esc(fechaCorta(e.proxima_sesion.fecha))} · ${esc(e.proxima_sesion.ciudad)}</p></div>
      <button class="icon-btn" data-a="menu" data-id="${esc(e.evento)}" aria-label="Más acciones" aria-expanded="${S.menu === e.evento}">${ICO.puntos}</button></div>
    ${estado(e)}
    ${enCurso(e) ? `<div class="barra"><b style="width:${e.avance}%"></b></div><div class="row"><button class="btn" data-a="ver-progreso" data-id="${esc(e.trabajo_id)}" data-ev="${esc(e.evento)}">Ver progreso</button></div>` : ''}
    ${!enCurso(e) && e.etapa !== 'listo' ? `<p class="small muted">${esc(e.mensaje)}</p><div class="row"><button class="btn" data-a="reintentar" data-id="${esc(e.evento)}">Intentar de nuevo</button></div>` : ''}
    ${e.version && !enCurso(e) ? `<div class="row"><button class="btn" data-a="ver" data-id="${esc(e.evento)}">Ver páginas</button><button class="btn" data-a="diseno-ev" data-id="${esc(e.evento)}">${ICO.pincel}Editar diseño</button><a class="btn" href="/api/eventos/${esc(e.evento)}/descargar" download>${ICO.bajar}Descargar</a></div>` : ''}
    ${S.menu === e.evento ? menu(e) : ''}
  </article>`;
  return `<div class="wrap">
    <div style="display:grid;gap:6px"><p class="eyebrow">Mis eventos</p><h1>Crea las páginas de tu próximo evento</h1>
      <p class="muted">Llenas los datos, la IA diseña la landing y el cuestionario, y descargas el HTML.</p></div>
    ${S.config.simulado ? '<p class="banda">El panel está en simulación: recorre las etapas y deja páginas de muestra, sin llamar a la IA.</p>' : ''}
    ${!S.config.simulado && S.config.ia && !S.config.ia.lista ? `<p class="banda" role="alert">${esc(S.config.ia.modo === 'chatgpt' ? 'Falta iniciar sesión con ChatGPT en el generador. Sin eso la IA no diseña ni arma cuestionarios: pídeselo a quien administra el panel.' : S.config.ia.mensaje)}</p>` : ''}
    <button class="btn btn-primary btn-big" data-a="nuevo">${ICO.mas}${S.b.campana ? 'Seguir con el borrador' : 'Nuevo evento'}</button>
    ${S.b.campana ? `<p class="small muted" style="text-align:center">Borrador: "${esc(S.b.campana)}" · <button class="btn-link" data-a="descartar-borrador">Empezar uno nuevo</button></p>` : ''}
    ${S.eventos.length ? S.eventos.map(tarjeta).join('') : `<div class="card vacio"><h2>Todavía no hay eventos</h2><p class="muted">Empieza por el primero: solo necesitas el nombre, la fecha y el lugar.</p><button class="btn btn-primary" data-a="nuevo">Crear mi primer evento</button></div>`}
  </div>`;
}

/* ---------- Progreso ---------- */
export function vProgreso() {
  const t = S.trabajo, d = t?.datos;
  if (!d) return '<div class="cargando">Cargando…</div>';
  const hechas = new Set(d.historial.map(h => h.etapa));
  const actual = d.etapa;
  const lista = ETAPAS.map(([k, txt]) => {
    const estado = actual === k ? 'ahora' : (hechas.has(k) || actual === 'listo') ? 'hecha' : '';
    return `<li class="${estado}"><span class="dot">${estado === 'hecha' ? '✓' : ''}</span>${txt}${estado === 'ahora' ? '…' : ''}</li>`;
  }).join('');
  const fallo = d.etapa === 'fallo' || d.etapa === 'interrumpido';
  return `<div class="wrap"><p class="eyebrow">${d.tipo === 'cambios' ? 'Aplicando cambios' : 'Creando páginas'}</p><h1>${esc(t.campana ?? d.evento)}</h1>
    <div class="card"><ul class="etapas">${lista}</ul>${!fallo && d.mensaje ? `<p class="small muted">${esc(d.mensaje)}</p>` : ''}</div>
    ${fallo ? `<div class="errores" role="alert"><p><strong>${d.etapa === 'interrumpido' ? 'Se interrumpió.' : TITULO_CAUSA[d.causa] ?? 'Algo falló.'}</strong> ${esc(sinTitulo(d))}</p></div>
      <div class="row"><button class="btn btn-primary" data-a="reintentar" data-id="${esc(d.evento)}">Intentar de nuevo</button><button class="btn" data-a="inicio">Ir a Mis eventos</button></div>`
    : `<p class="muted small">Puedes cerrar esta pantalla: el evento sigue creándose y lo encuentras en Mis eventos.</p><button class="btn" data-a="inicio">Ir a Mis eventos</button>`}</div>`;
}

/* ---------- Resultado ---------- */
export function vResultado() {
  const d = S.detalle;
  if (!d) return '<div class="cargando">Cargando…</div>';
  const paginas = d.paginas;
  if (!paginas.some(p => p.id === S.tab)) S.tab = paginas[0]?.id ?? 'landing';
  const pag = paginas.find(p => p.id === S.tab);
  const rel = pag ? pag.ruta.replace(`/vista/${d.evento}/`, '') : '';
  const src = pag ? (S.version ? `/vista/${d.evento}@${S.version}/${rel}` : pag.ruta) : '';
  const trabajando = enCurso(d);
  const inf = d.informe;
  const malos = (inf?.controles ?? []).filter(c => !c.ok);
  return `<div class="wrap ancho"><div style="display:grid;gap:6px"><p class="eyebrow">${trabajando ? `Creando versión ${d.version + 1}…` : `Listo · versión ${d.version}`}</p><h1>${esc(d.campana)}</h1>
    <p class="muted small">${esc(fechaLarga(d.proxima_sesion.fecha))} · ${esc(d.proxima_sesion.ciudad)}</p></div>
    ${S.config.simulado ? '<p class="banda">Simulación: estas páginas son de muestra. Con el agente encendido, aquí se ve el diseño real.</p>' : ''}
    ${!paginas.length ? `<div class="card"><p>Todavía no hay páginas para mostrar.</p>${!trabajando ? `<button class="btn" data-a="reintentar" data-id="${esc(d.evento)}">Intentar de nuevo</button>` : ''}</div>` : `
    <div class="res"><div style="display:grid;gap:12px;min-width:0">
      <div class="row" style="justify-content:space-between"><div class="tabs" role="tablist">${paginas.map(p => `<button class="tab" role="tab" data-a="tab" data-v="${esc(p.id)}" aria-selected="${S.tab === p.id}">${esc(p.nombre)}</button>`).join('')}</div>
        <div class="chips"><button class="chip" data-a="disp" data-v="0" aria-pressed="${!S.escritorio}">Celular</button><button class="chip" data-a="disp" data-v="1" aria-pressed="${S.escritorio}">Escritorio</button></div></div>
      <div class="marco ${S.escritorio ? 'esc' : ''}" id="marco"><iframe src="${esc(src)}" title="Vista previa: ${esc(pag?.nombre ?? '')}" loading="eager"></iframe></div>
      ${d.versiones.length ? `<div class="version-chips" aria-label="Versiones"><span class="small muted" style="align-self:center">Ver:</span><button class="chip" data-a="version" data-v="" aria-pressed="${!S.version}">Versión ${d.version} (actual)</button>${[...d.versiones].reverse().map(v => `<button class="chip" data-a="version" data-v="${v}" aria-pressed="${S.version === v}">Versión ${v}</button>`).join('')}</div>` : ''}
    </div>
    <div style="display:grid;gap:12px;align-content:start;min-width:0">
      <a class="btn btn-primary btn-big" href="/api/eventos/${esc(d.evento)}/descargar" download>${ICO.bajar}Descargar HTML (.zip)</a>
      ${d.version && !trabajando ? `<button class="btn" data-a="diseno-ev" data-id="${esc(d.evento)}">${ICO.pincel}Editar diseño a mano</button><p class="small muted" style="margin-top:-6px">Textos, tamaños, colores y fotos, sin gastar IA.</p>
        <button class="btn" data-a="datos-ev" data-id="${esc(d.evento)}">${ICO_DATOS}Datos del evento</button><p class="small muted" style="margin-top:-6px">Fechas, lugar, cupos y precios, sin gastar IA.</p>` : ''}
      ${d.version ? bloqueCrm(d, trabajando) : ''}
      <div class="row"><button class="btn" style="flex:1" data-a="cambios" ${trabajando ? 'disabled' : ''}>Pedir cambios</button><a class="btn" style="flex:1" href="${esc(src)}" target="_blank" rel="noopener">${ICO.abrir}Pantalla completa</a></div>
      ${trabajando ? `<div class="card"><p><strong>Aplicando tus cambios…</strong></p><p class="small muted">${esc(d.mensaje)}</p><div class="barra"><b style="width:${d.avance}%"></b></div></div>` : ''}
      ${S.cambios && !trabajando ? `<div class="card"><h3>¿Qué quieres cambiar?</h3>
        <textarea class="in-txt" id="cambio-txt" aria-label="Qué quieres cambiar" placeholder="Más foto del público arriba, el botón más grande…"></textarea>
        <div class="chips">${[['todas', 'Todas'], ...paginas.map(p => [p.id, p.nombre])].map(([v, t]) => `<button class="chip" data-a="cambio-pag" data-v="${esc(v)}" aria-pressed="${S.cambioPag === v}">${esc(t)}</button>`).join('')}</div>
        <button class="btn btn-primary" data-a="enviar-cambio">Enviar</button></div>` : ''}
      ${inf ? `<div class="card"><h3>Lo que revisamos</h3>
        ${malos.length ? malos.map(c => `<div class="aviso mal"><i></i>${esc(c.nombre)}${c.detalle ? `: ${esc(c.detalle)}` : ''}</div>`).join('') : '<div class="aviso ok"><i></i>Todos los controles pasaron: Pixel, registro, celular y peso.</div>'}
        ${(inf.avisos ?? []).map(a => `<div class="aviso"><i></i>${esc(a)}</div>`).join('')}
        ${inf.costo_usd ? `<p class="small muted">Costo de esta versión: ≈ ${inf.costo_usd.toFixed(2)} USD</p>` : ''}</div>` : ''}
    </div></div>`}</div>`;
}

/* ---------- acciones ---------- */
export const acciones = {
  'menu': (el, ctx) => { S.menu = S.menu === el.dataset.id ? null : el.dataset.id; S.confirmar = false; ctx.render(); },
  'menu-cerrar': (el, ctx) => { S.menu = null; S.confirmar = false; ctx.render(); },
  'borrar': (el, ctx) => { S.confirmar = true; ctx.render(); },
  'borrar-si': async (el, ctx) => {
    try { await api(`/api/eventos/${el.dataset.id}`, { method: 'DELETE' }); toast('Evento borrado.'); } catch (e) { toast(e.message); }
    S.menu = null; S.confirmar = false; await ctx.cargarEventos(); ctx.render();
  },
  'ver': (el, ctx) => ctx.abrirResultado(el.dataset.id),
  'cambios-ev': (el, ctx) => ctx.abrirResultado(el.dataset.id, { cambios: true }),
  'ver-progreso': (el, ctx) => ctx.seguirTrabajo(el.dataset.id, el.dataset.ev),
  'reintentar': async (el, ctx) => {
    try { const r = await api(`/api/eventos/${el.dataset.id}/reintentar`, { method: 'POST' }); ctx.seguirTrabajo(r.trabajo_id, r.evento); } catch (e) { toast(e.message); }
  },
  'tab': (el, ctx) => { S.tab = el.dataset.v; ctx.render(); },
  'disp': (el, ctx) => { S.escritorio = el.dataset.v === '1'; ctx.render(); },
  'version': (el, ctx) => { S.version = el.dataset.v ? Number(el.dataset.v) : null; ctx.render(); },
  'cambios': (el, ctx) => { S.cambios = !S.cambios; ctx.render(); if (S.cambios) document.getElementById('cambio-txt')?.focus(); },
  'cambio-pag': (el, ctx) => { const t = document.getElementById('cambio-txt')?.value; S.cambioPag = el.dataset.v; ctx.render(); const x = document.getElementById('cambio-txt'); if (x && t) x.value = t; },
  'enviar-cambio': async (el, ctx) => {
    const texto = document.getElementById('cambio-txt').value.trim();
    if (!texto) return toast('Escribe qué quieres cambiar.');
    try {
      await api(`/api/eventos/${S.detalle.evento}/cambios`, { method: 'POST', json: { texto, pagina: S.cambioPag } });
      S.cambios = false; S.version = null; toast('Pedido enviado. Te avisamos cuando esté lista la versión nueva.');
      await ctx.recargarDetalle(); ctx.render();
    } catch (e) { toast(e.message); }
  },
};
