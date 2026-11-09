/* Nuevo evento: asistente de 4 pasos, fotos con IA y envío. */
import { bloqueAsistente } from './crm.js';
import { S, ARCH, SECCIONES, sesionVacia, cuestionarioDeCero, persistir, pixelPorDefecto, reiniciarBorrador } from './estado.js';
import { $, esc, api, toast, clon, fechaLarga, sumarHoras, sugerirPrefijo, ICO } from './util.js';

const TITULOS = ['El evento', 'Las páginas', 'Fotos y estilo', 'Secciones'];
const ponente = id => S.marca?.ponentes.find(p => p.id === id);
const moldeDe = b => (b.referencias ?? []).find(r => r.modo === 'modelo') ?? null;
const host = u => { try { return new URL(u).hostname.replace(/^www\./, ''); } catch { return u; } };
const fotoMarcaUrl = rel => `/api/marca/fotos/${rel.split('/').slice(-2).map(encodeURIComponent).join('/')}`;

const campo = (id, label, val, o = {}) => {
  const clave = o.b || id, err = S.errores[clave];
  return `<div class="field"><label for="${id}">${label}${o.op ? ' <span class="muted small">(opcional)</span>' : ''}</label>
  ${o.area ? `<textarea class="in-txt" id="${id}" data-b="${clave}" placeholder="${esc(o.ph || '')}">${esc(val)}</textarea>`
    : `<input class="in-txt${err ? ' bad' : ''}" id="${id}" data-b="${clave}" type="${o.type || 'text'}" value="${esc(val)}" placeholder="${esc(o.ph || '')}" ${o.im ? `inputmode="${o.im}"` : ''} ${err ? 'aria-invalid="true"' : ''}>`}
  ${err ? `<p class="err">${err}</p>` : o.hint ? `<p class="hint">${o.hint}</p>` : ''}</div>`;
};

/* ---------- disponibilidad de secciones (igual que seccionesPosibles del contrato) ---------- */
const fotosPonente = id => (ponente(id)?.fotos.length ?? 0) + (ARCH.ponentes[id]?.length ?? 0) + S.b.ia.filter(f => f.ponente === id).length + (S.b.previos?.ponentes?.[id]?.length ?? 0);
const nGrupales = () => ARCH.grupales.length + (S.b.previos?.grupales?.length ?? 0);
const nVideos = () => ARCH.videos.length + S.b.vimeo.length + (S.b.previos?.videos?.length ?? 0);
export function disponible(req) {
  const m = S.marca;
  if (req === 'cifras') return m?.cifras.some(c => c.aprobada) ? [true] : [false, 'No hay cifras aprobadas. Apruébalas en Marca.'];
  if (req === 'testimonios') return m?.testimonios.some(t => t.aprobado) ? [true] : [false, 'No hay testimonios aprobados. Apruébalos en Marca.'];
  if (req === 'galeria') return nGrupales() >= 3 || nVideos() ? [true] : [false, 'Sube al menos 3 fotos del público o un video en el paso 3.'];
  if (req === 'video') return nVideos() ? [true] : [false, 'Agrega un video o un link de Vimeo en el paso 3.'];
  if (req === 'ponentes') return S.b.ponentes.some(id => fotosPonente(id)) ? [true] : [false, 'Sube al menos una foto del ponente en el paso 3.'];
  return [true];
}
const planesValidos = () => S.b.planes.filter(p => p.nombre.trim() && p.precio !== '' && !isNaN(Number(p.precio)));

/* ---------- vista ---------- */
export function vAsistente() {
  const p = S.paso, cuerpo = [null, paso1, paso2, paso3, paso4, resumen][p]();
  const cab = p <= 4 ? `<div class="pasos"><div class="t"><span>Paso ${p} de 4</span><span>${TITULOS[p - 1]}</span></div><div class="barra" role="progressbar" aria-valuenow="${p}" aria-valuemin="1" aria-valuemax="4"><b style="width:${p * 25}%"></b></div></div>` : '';
  const pie = p <= 4
    ? `<div class="bottom"><div class="in"><button class="btn" data-a="atras">${p === 1 ? 'Cancelar' : 'Atrás'}</button><button class="btn btn-primary" data-a="siguiente">${p === 4 ? 'Revisar' : 'Siguiente'}</button></div></div>`
    : `<div class="bottom"><div class="in"><button class="btn" data-a="atras">Atrás</button><button class="btn btn-primary" data-a="crear" ${S.enviando ? 'disabled' : ''}>${S.enviando ? 'Enviando…' : 'Crear páginas'}</button></div></div>`;
  return `<div class="wrap">${cab}${cuerpo}</div>${pie}`;
}

function paso1() {
  const b = S.b;
  const ses = b.sesiones.map((s, i) => `<div class="sesion">
    ${b.sesiones.length > 1 ? `<div class="row" style="justify-content:space-between"><strong>Fecha ${i + 1}</strong><button class="btn-link btn-danger" data-a="quitar-sesion" data-i="${i}">Quitar</button></div>` : ''}
    <div class="grid2">${campo('f' + i, 'Fecha', s.fecha, { type: 'date', b: `s.${i}.fecha` })}${campo('c' + i, 'Ciudad', s.ciudad, { b: `s.${i}.ciudad` })}</div>
    <div class="grid2">${campo('h' + i, 'Hora de inicio', s.hora_inicio, { type: 'time', b: `s.${i}.hora_inicio` })}${campo('hf' + i, 'Hora de término', s.hora_fin, { type: 'time', b: `s.${i}.hora_fin`, hint: 'Se llena sola con 3 horas.' })}</div>
    ${campo('r' + i, 'Hora de registro', s.hora_registro, { type: 'time', b: `s.${i}.hora_registro`, op: 1, hint: 'Cuándo se abren las puertas.' })}
    ${campo('l' + i, 'Lugar', s.lugar, { b: `s.${i}.lugar`, ph: 'Teatro Fénix' })}
    ${campo('d' + i, 'Dirección', s.direccion, { b: `s.${i}.direccion`, op: 1 })}</div>`).join('');
  const acc = [['gratuito', 'Gratis', 'No pagan entrada. En el paso 2 eliges si se registran directo o pasan un filtro.', ICO.gratis], ['pagado', 'De pago', 'Compran su entrada (General, VIP…) con el link de Hotmart o Niubiz, después de registrarse.', ICO.pago]];
  const ponentes = S.marca?.ponentes ?? [];
  return `<h1>¿De qué evento se trata?</h1>
    ${bloqueAsistente()}
    ${campo('nombre', 'Nombre del evento', b.campana, { b: 'campana', ph: 'Alquimia para Crear Riqueza' })}
    ${ses}
    <button class="btn" data-a="agregar-sesion">${ICO.mas}Agregar otra fecha o ciudad</button>
    <div class="field"><label>Acceso</label><div class="opciones">${acc.map(([v, t, d, ic]) =>
      `<button class="opcion" data-a="acceso" data-v="${v}" aria-pressed="${b.acceso === v}">${ic}<strong>${t}</strong><span class="muted small">${d}</span></button>`).join('')}</div></div>
    ${campo('cupos', 'Cupos', b.cupos, { op: 1, im: 'numeric', ph: '30', b: 'cupos' })}
    <div class="field"><label>Quién lo dirige</label>${ponentes.length ? `<div class="chips">${ponentes.map(x =>
      `<button class="chip" data-a="ponente" data-v="${esc(x.id)}" aria-pressed="${b.ponentes.includes(x.id)}">${esc(x.nombre)}</button>`).join('')}</div>` : '<p class="err">No hay ponentes en Marca. Agrégalos con el botón de arriba a la derecha.</p>'}
    ${S.errores.ponentes ? `<p class="err">${S.errores.ponentes}</p>` : ''}</div>`;
}

function resumenPreguntas(c) {
  const n = c.pasos.reduce((t, p) => t + p.preguntas.length, 0);
  return `<div class="card" style="gap:8px"><div class="row" style="justify-content:space-between"><strong>${c.pasos.length} ${c.pasos.length === 1 ? 'paso' : 'pasos'} · ${n} ${n === 1 ? 'pregunta' : 'preguntas'}</strong>
    <button class="btn-link" data-a="editor">Editar preguntas</button></div>
    <ol class="small muted" style="margin:0;padding-left:18px;display:grid;gap:2px">${c.pasos.map(p => `<li>${esc(p.titulo)}</li>`).join('')}</ol>
    <p class="hint small muted">No hace falta tocarlo: ya viene listo.</p></div>`;
}
function paso2() {
  const b = S.b;
  const partidas = [...S.plantillas.map(p => [`plantilla:${p.id}`, `Como el de ${p.nombre}`]), ['ia', 'Que la IA lo arme'], ['copiar', 'Copiar el de otro evento'], ['cero', 'Empezar de cero']];
  const conCuestionario = S.eventos.filter(e => e.tiene_cuestionario);
  return `<h1>¿Cómo se registra la gente?</h1>
    <div class="opciones">
      <button class="opcion" data-a="modo" data-v="corto" aria-pressed="${b.modo === 'corto'}">${ICO.form}<strong>Formulario corto en la landing</strong><span class="muted small">Nombre y WhatsApp, sin salir de la página.</span></button>
      <button class="opcion" data-a="modo" data-v="cuestionario" aria-pressed="${b.modo === 'cuestionario'}">${ICO.pasos}<strong>Cuestionario en una página aparte</strong><span class="muted small">Por pasos. Puede servir de filtro.</span></button>
    </div>
    ${b.modo === 'cuestionario' ? `<div class="card" style="gap:0;padding-block:4px"><label class="check" style="border:0"><input type="checkbox" data-b="filtro" ${b.filtro ? 'checked' : ''}><span class="tx"><strong>Usarlo como filtro: ustedes eligen quién entra</strong>
      <span class="muted small">${b.filtro ? 'Las respuestas marcadas con "Descarta" dejan fuera a la persona. En la landing sale "Libre acceso por postulación".' : 'Solo para conocerlos: entra todo el que lo llene.'}</span></span></label></div>` : ''}
    <label class="check" style="border:0"><input type="checkbox" data-b="corta" ${b.corta ? 'checked' : ''}><span class="tx"><strong>Hacer también una versión corta de la landing</strong><span class="muted small">Va directo al registro. Útil para probar dos anuncios.</span></span></label>
    ${b.modo === 'cuestionario' ? `<div class="field"><label>¿De dónde parten las preguntas?</label><div class="chips">${partidas.map(([v, t]) =>
      `<button class="chip" data-a="partida" data-v="${esc(v)}" aria-pressed="${b.partida === v}">${esc(t)}</button>`).join('')}</div></div>
      ${b.partida === 'copiar' ? (conCuestionario.length ? `<div class="field"><label for="copiar-de">¿De qué evento?</label><select class="in-txt" id="copiar-de" data-a-cambio="copiar-de"><option value="">Elige un evento</option>${conCuestionario.map(e => `<option value="${esc(e.evento)}">${esc(e.campana)} · ${esc(fechaLarga(e.proxima_sesion.fecha))}</option>`).join('')}</select></div>` : '<p class="muted small">Todavía no hay eventos con cuestionario para copiar.</p>') : ''}
      ${S.armando ? '<div class="card"><p>La IA está armando las preguntas… (unos 30 segundos)</p><div class="barra"><b style="width:70%"></b></div></div>'
        : S.errorIA ? `<div class="errores"><p>${esc(S.errorIA)}</p></div>` : ''}
      ${b.cuestionario && !S.armando ? resumenPreguntas(b.cuestionario) : ''}` : ''}`;
}

function miniatura({ url, tag, quitar, video, alt }) {
  return `<div class="thumb">${video ? `<div class="ph" style="background:var(--surface-2);font-size:.8rem;color:var(--fg)">Video</div>` : `<img src="${esc(url)}" alt="${esc(alt || 'Foto')}">`}
    ${tag ? `<span class="tag">${tag}</span>` : ''}${quitar ? `<button class="x" ${quitar} aria-label="Quitar">×</button>` : ''}</div>`;
}
function tiras(clave, etiqueta) {
  const p = ponente(clave);
  const subidas = p ? (ARCH.ponentes[clave] ?? []) : ARCH[clave];
  const previos = p ? S.b.previos?.ponentes?.[clave] ?? [] : S.b.previos?.[clave] ?? [];
  const ia = p ? S.b.ia.filter(f => f.ponente === clave) : [];
  const deMarca = p ? p.fotos : [];
  const total = subidas.length + previos.length + ia.length + deMarca.length + (clave === 'videos' ? S.b.vimeo.length : 0);
  return `<div class="drop" data-drop="${esc(clave)}"><div class="row" style="justify-content:space-between"><strong>${esc(etiqueta)}</strong><span class="muted small">${total} ${total === 1 ? 'archivo' : 'archivos'}</span></div>
    <div class="thumbs">
      ${deMarca.map(rel => miniatura({ url: fotoMarcaUrl(rel), tag: 'De la marca', alt: `Foto de ${p.nombre}` })).join('')}
      ${ia.map(f => miniatura({ url: f.url, tag: 'IA', quitar: `data-a="quitar-ia" data-id="${esc(f.id)}"`, alt: `Foto con IA de ${p.nombre}` })).join('')}
      ${subidas.map((a, i) => miniatura({ url: a.url, video: clave === 'videos', quitar: `data-a="quitar-foto" data-k="${esc(clave)}" data-i="${i}"`, alt: a.file.name })).join('')}
      ${previos.length ? `<div class="thumb"><div class="ph" style="background:var(--surface-2);font-size:.75rem;color:var(--fg);text-align:center;padding:6px">${previos.length} del evento anterior</div><button class="x" data-a="quitar-previos" data-k="${esc(clave)}" aria-label="Quitar los del evento anterior">×</button></div>` : ''}
      <label class="add-tile">+ Agregar<input type="file" class="oculto-visual" multiple accept="${clave === 'videos' ? 'video/mp4' : 'image/jpeg,image/png,image/webp'}" data-file="${esc(clave)}"></label></div>
    ${p ? `<button class="btn" data-a="ia-abrir" data-v="${esc(clave)}" style="justify-self:start">${ICO.chispa}Crear más fotos con IA</button>${S.ia?.p === clave ? cajaIA(p) : ''}` : ''}
    ${clave === 'videos' ? `${S.b.vimeo.length ? `<div class="chips">${S.b.vimeo.map((v, i) => `<span class="chip" style="display:inline-flex;align-items:center;gap:8px;max-width:100%"><span style="overflow:hidden;text-overflow:ellipsis;white-space:nowrap">${esc(v.replace(/^https?:\/\//, ''))}</span><button class="btn-link" data-a="quitar-vimeo" data-i="${i}" aria-label="Quitar">×</button></span>`).join('')}</div>` : ''}
      <div class="row"><input class="in-txt" id="vimeo" style="flex:1;min-width:0" placeholder="O pega un link de Vimeo" aria-label="Link de Vimeo"><button class="btn" data-a="vimeo">Agregar</button></div>` : ''}</div>`;
}
function cajaIA(p) {
  const ia = S.ia, nombre = p.nombre.split(' ')[0];
  // Fotos con la suscripción de ChatGPT (modo chatgpt) o con la clave de la API (modo apikey).
  const fotos = S.config.fotos ?? { modo: 'apikey', lista: S.config.claves.openai };
  const conSuscripcion = fotos.modo === 'chatgpt';
  if (!fotos.lista) return conSuscripcion
    ? `<div class="ia-box"><p><strong>Falta iniciar sesión con ChatGPT en el generador.</strong></p><p class="small muted">Sin eso no se pueden crear fotos con IA. Pídeselo a quien administra el panel.</p></div>`
    : `<div class="ia-box"><p><strong>Falta la clave de OpenAI en el servidor.</strong></p><p class="small muted">Sin ella (o sin iniciar sesión con ChatGPT en el generador) no se pueden crear fotos con IA. Pídela a quien administra el panel.</p></div>`;
  if (!p.ia_autorizada) return `<div class="ia-box"><p><strong>${esc(p.nombre)} no autorizó fotos con IA.</strong></p><p class="small muted">Se activa en Marca, cuando dé su permiso.</p></div>`;
  const reales = (ARCH.ponentes[p.id]?.length ?? 0) + p.fotos.length;
  const cambios = ['Ropa', 'Pose', 'Fondo', 'Encuadre'];
  return `<div class="ia-box">
    <p class="small">Se crean 4 retratos de ${esc(nombre)} a partir de sus fotos reales. Su cara no cambia.</p>
    ${reales < 2 ? `<p class="small" style="color:var(--warn)">Hacen falta al menos 2 fotos reales de ${esc(nombre)} (subidas o de la marca).</p>` : ''}
    <div class="chips">${cambios.map(c => `<button class="chip" data-a="ia-chip" data-v="${c}" aria-pressed="${ia.chips.includes(c)}">${c}</button>`).join('')}</div>
    <input class="in-txt" id="ia-txt" placeholder="Algo más (opcional): blazer claro, con micrófono…" value="${esc(ia.txt)}" aria-label="Indicaciones para las fotos">
    <label class="check" style="border:0;padding:0"><input type="checkbox" data-a="ia-ok" ${ia.ok ? 'checked' : ''}><span class="tx small">${esc(p.nombre)} aprobó que se creen fotos suyas con IA</span></label>
    ${ia.error ? `<p class="small" style="color:var(--bad)">${esc(ia.error)}</p>` : ''}
    ${ia.aviso ? `<p class="small" style="color:var(--warn)">${esc(ia.aviso)}</p>` : ''}
    ${ia.estado === 'creando' ? `<p class="small">Creando 4 fotos… (${conSuscripcion ? 'unos minutos' : 'cerca de un minuto'})</p><div class="barra"><b style="width:55%"></b></div>`
      : ia.fotos?.length ? `<div class="thumbs ia-res">${ia.fotos.map((f, i) => `<div class="thumb ${f.estado === 'usada' ? 'usada' : ''}"><img src="${esc(f.url)}" alt="Foto creada con IA ${i + 1}">
        ${f.estado === 'nueva' ? `<div class="ia-acc"><button class="u" data-a="ia-usar" data-i="${i}">Usar</button><button class="d" data-a="ia-descartar" data-i="${i}">Descartar</button></div>` : '<span class="tag">Agregada</span>'}</div>`).join('')}</div>
        <button class="btn-link" data-a="ia-otra" style="justify-self:start">Crear otras 4</button>`
      : `<button class="btn btn-primary" data-a="ia-crear" ${ia.ok && reales >= 2 ? '' : 'disabled style="opacity:.5;cursor:not-allowed"'}>Crear 4 fotos · ${conSuscripcion ? 'con la suscripción de ChatGPT' : '≈ 0,33 USD'}</button>`}
  </div>`;
}
function paso3() {
  const b = S.b, sug = ['más sobrio', 'más energía', 'más premium', 'menos texto', 'colores claros'];
  return `<h1>Fotos y estilo</h1><p class="muted">Todo es opcional. Sin nada, la IA usa las fotos de la marca y el estilo de Renaser.</p>
    <p class="small muted">Las fotos se suben al crear las páginas. Si recargas esta pantalla antes, vuelve a elegirlas.</p>
    ${b.ponentes.map(id => tiras(id, 'Fotos de ' + (ponente(id)?.nombre ?? id))).join('')}
    ${tiras('grupales', 'Fotos del público / de eventos')}
    ${tiras('videos', 'Videos')}
    <div class="field"><label for="ref">¿Alguna página que te guste? <span class="muted small">(opcional)</span></label>
      <div class="row"><input class="in-txt" id="ref" style="flex:1;min-width:0" placeholder="https://…" value="${esc(b.ref)}" data-b="ref"><button class="btn" data-a="ref">Agregar</button></div>
      <p class="hint">Marca una como <strong>«Que se parezca a esta»</strong> y la página copia su forma (orden de secciones, tipografía, colores, botones) con el contenido de tu evento. Las demás son solo inspiración. Solo una puede ser el molde. Nunca se copian textos ni imágenes de páginas ajenas.</p>
      ${b.referencias.length ? `<ul class="refs" role="list">${b.referencias.map((r, i) => `<li class="ref-fila${r.modo === 'modelo' ? ' ref-fila--molde' : ''}">
        <span class="ref-url" title="${esc(r.url)}">${esc(r.url.replace(/^https?:\/\//, ''))}</span>
        <div class="segmento" role="radiogroup" aria-label="Cómo usar esta página">
          <button class="chip" role="radio" aria-checked="${r.modo !== 'modelo'}" aria-pressed="${r.modo !== 'modelo'}" data-a="ref-modo" data-i="${i}" data-v="inspiracion">Solo inspiración</button>
          <button class="chip" role="radio" aria-checked="${r.modo === 'modelo'}" aria-pressed="${r.modo === 'modelo'}" data-a="ref-modo" data-i="${i}" data-v="modelo">Que se parezca a esta</button>
        </div>
        <button class="btn-link" data-a="quitar-ref" data-i="${i}" aria-label="Quitar ${esc(r.url)}">Quitar</button></li>`).join('')}</ul>` : ''}</div>
    ${campo('ind', '¿Algo que quieras pedir?', b.indicaciones, { area: 1, b: 'indicaciones', op: 1, ph: 'Que se sienta exclusivo, con mucha foto del público…' })}
    <div class="chips">${sug.map(s => `<button class="chip" data-a="sug" data-v="${s}">+ ${s}</button>`).join('')}</div>`;
}
function paso4() {
  const b = S.b;
  const filas = SECCIONES.map(s => {
    const [ok, why] = s.req === 'planes' ? [true] : disponible(s.req);
    const on = s.fija || (ok && b.secciones[s.id]);
    return `<label class="check ${ok ? '' : 'off'}"><input type="checkbox" data-sec="${s.id}" ${on ? 'checked' : ''} ${s.fija || !ok ? 'disabled' : ''}>
      <span class="tx"><strong>${s.n}</strong>${s.d ? `<span class="muted small">${s.d}</span>` : ''}${!ok ? `<span class="why">${why}</span>` : ''}</span></label>`;
  }).join('');
  const planes = b.secciones.planes ? `<div class="card"><h3>Entradas</h3>${b.planes.map((p, i) => `<div class="plan">
      <div class="field"><label for="pn${i}">Nombre</label><input class="in-txt" id="pn${i}" data-b="p.${i}.nombre" value="${esc(p.nombre)}"></div>
      <div class="field"><label for="pp${i}">Precio (S/)</label><input class="in-txt" id="pp${i}" inputmode="decimal" data-b="p.${i}.precio" value="${esc(p.precio)}" placeholder="150"></div>
      <button class="mini" data-a="quitar-plan" data-i="${i}" aria-label="Quitar entrada" style="margin-bottom:7px">${ICO.borrar}</button>
      <div class="field full" style="grid-column:1/-1"><label for="pi${i}">Qué incluye <span class="muted small">(una cosa por línea, opcional)</span></label><textarea class="in-txt" id="pi${i}" data-b="p.${i}.incluye" style="min-height:70px">${esc(p.incluye)}</textarea></div>
      <div class="field full" style="grid-column:1/-1"><label for="pl${i}">Link de pago: Hotmart o Niubiz <span class="muted small">(opcional)</span></label><input class="in-txt" id="pl${i}" data-b="p.${i}.link_pago" value="${esc(p.link_pago)}" placeholder="https://pay.hotmart.com/…"><span class="small muted">El link del checkout de esta entrada. Sin link, el botón lleva a WhatsApp.</span></div></div>`).join('<hr style="border:0;border-top:1px solid var(--line);width:100%">')}
      <button class="btn" data-a="agregar-plan">${ICO.mas}Otra entrada</button>
      ${S.errores.planes ? `<p class="err">${S.errores.planes}</p>` : ''}</div>` : '';
  const pixels = S.marca?.pixels ?? [];
  return `<h1>¿Qué secciones lleva?</h1><p class="muted">Vienen todas marcadas. Quita las que no quieras.</p>
    <div class="card" style="gap:0;padding-block:4px">${filas}</div>${planes}
    ${campo('grupo', 'Después de registrarse, ¿a qué grupo de WhatsApp van?', b.grupo, { b: 'grupo', op: 1, ph: 'https://chat.whatsapp.com/…' })}
    <details class="av"><summary>Opciones avanzadas</summary><div style="display:grid;gap:12px">
      <div class="field"><label for="px">Pixel de Meta</label><select class="in-txt" id="px" data-b="pixel"><option value="">El de la marca por defecto${pixelPorDefecto() ? ` (${pixelPorDefecto()})` : ''}</option>${pixels.map(x => `<option value="${esc(x.id)}" ${b.pixel === x.id ? 'selected' : ''}>${esc(x.id)}${x.nombre ? ` · ${esc(x.nombre)}` : ''}</option>`).join('')}</select></div>
      ${campo('pref', 'Nombre de los eventos del Pixel', b.prefijo, { b: 'prefijo', ph: sugerirPrefijo(b.campana), hint: `Si lo dejas vacío se usa "${esc(sugerirPrefijo(b.campana))}".` })}
      ${campo('url', 'URL a la que se envían los registros', b.registro_url, { b: 'registro_url', op: 1, ph: 'https://…', hint: 'Sin URL, el formulario funciona en modo demo: no envía nada.' })}</div></details>`;
}
function resumen() {
  const b = S.b, s = b.sesiones[0];
  const secs = SECCIONES.filter(x => x.fija || (b.secciones[x.id] && (x.req === 'planes' ? planesValidos().length : disponible(x.req)[0]))).length;
  const archivos = Object.values(ARCH.ponentes).reduce((n, l) => n + l.length, 0) + ARCH.grupales.length + ARCH.videos.length + b.ia.length;
  const t = (paso, titulo, filas) => `<div class="card resumen"><div class="row" style="justify-content:space-between"><h3>${titulo}</h3><button class="btn-link" data-a="ir-paso" data-v="${paso}">Cambiar</button></div><dl>${filas.map(([k, v]) => `<dt>${k}</dt><dd>${esc(v)}</dd>`).join('')}</dl></div>`;
  return `<h1>Todo listo para crear</h1>
    ${S.erroresServidor ? `<div class="errores" role="alert"><p><strong>${esc(S.erroresServidor.mensaje)}</strong></p>${S.erroresServidor.detalles.length ? `<ul>${S.erroresServidor.detalles.map(d => `<li>${esc(d)}</li>`).join('')}</ul>` : ''}</div>` : ''}
    ${t(1, 'El evento', [['Nombre', b.campana], ['Cuándo', b.sesiones.map(x => `${fechaLarga(x.fecha)} · ${x.hora_inicio}`).join(' / ')], ['Dónde', `${s.lugar}, ${s.ciudad}`], ['Acceso', b.acceso === 'pagado' ? 'De pago' : 'Gratis'], ['Dirige', b.ponentes.map(id => ponente(id)?.nombre ?? id).join(', ')]])}
    ${t(2, 'Las páginas', [['Registro', b.modo === 'corto' ? 'Formulario corto en la landing' : `Cuestionario de ${b.cuestionario?.pasos.length ?? 0} pasos · ${b.filtro ? 'con filtro' : 'sin filtro, solo para conocerlos'}`], ['Versión corta', b.corta ? 'Sí' : 'No']])}
    ${t(3, 'Fotos y estilo', [['Archivos nuevos', `${archivos}`], ['Referencias', b.referencias.length ? `${b.referencias.length} link${b.referencias.length === 1 ? '' : 's'}${moldeDe(b) ? ` · se parece a ${host(moldeDe(b).url)}` : ' · solo inspiración'}` : 'Solo la marca'], ['Pedido', b.indicaciones || '—']])}
    ${t(4, 'Secciones', [['Incluidas', `${secs} secciones`], ['Grupo de WhatsApp', b.grupo || 'Sin definir'], ['Registros', b.registro_url ? 'Se envían a la URL indicada' : 'Modo demo (sin URL)']])}
    <p class="costo">Costo aproximado: ≈ 3 USD · tarda unos 10 minutos${S.config.simulado ? ' · ahora el panel está en simulación: no gasta nada' : ''}</p>`;
}

/* ---------- validación ---------- */
function validarPaso1() {
  const b = S.b, e = {};
  if (!b.campana.trim()) e.campana = 'Escribe el nombre del evento.';
  const hoy = new Date().toISOString().slice(0, 10);
  b.sesiones.forEach((s, i) => {
    if (!s.fecha) e[`s.${i}.fecha`] = 'Elige la fecha.'; else if (s.fecha < hoy) e[`s.${i}.fecha`] = 'Esa fecha ya pasó.';
    if (!s.hora_inicio) e[`s.${i}.hora_inicio`] = 'Pon la hora de inicio.';
    if (!s.hora_fin) e[`s.${i}.hora_fin`] = 'Pon la hora de término.'; else if (s.hora_inicio && s.hora_fin <= s.hora_inicio) e[`s.${i}.hora_fin`] = 'Debe ser después del inicio.';
    if (!s.ciudad.trim()) e[`s.${i}.ciudad`] = 'Escribe la ciudad.';
    if (!s.lugar.trim()) e[`s.${i}.lugar`] = 'Escribe el lugar.';
  });
  if (b.cupos !== '' && !(Number.isInteger(Number(b.cupos)) && Number(b.cupos) > 0)) e.cupos = 'Escribe un número, por ejemplo 30.';
  if (!b.ponentes.length) e.ponentes = 'Elige quién lo dirige.';
  S.errores = e; return !Object.keys(e).length;
}
function validarPaso(p) {
  if (p === 1) return validarPaso1();
  if (p === 2 && S.b.modo === 'cuestionario' && !S.b.cuestionario) { toast('Elige de dónde parten las preguntas.'); return false; }
  if (p === 4 && S.b.secciones.planes && !planesValidos().length) { S.errores = { planes: 'Pon al menos una entrada con nombre y precio, o desmarca "Entradas y precios".' }; return false; }
  S.errores = {}; return true;
}

/** Lo que espera POST /api/eventos (DatosPanel). */
function datosParaEnviar() {
  const b = S.b;
  const secciones = SECCIONES.filter(s => s.fija || (b.secciones[s.id] && (s.req === 'planes' ? planesValidos().length : disponible(s.req)[0]))).map(s => s.id);
  return {
    borrador_id: b.borrador_id, campana: b.campana.trim(),
    sesiones: b.sesiones.map(s => ({ ciudad: s.ciudad.trim(), lugar: s.lugar.trim(), direccion: s.direccion.trim(), fecha: s.fecha, hora_inicio: s.hora_inicio, hora_fin: s.hora_fin, hora_registro: s.hora_registro || null })),
    acceso: b.acceso, cupos: b.cupos === '' ? null : Number(b.cupos), ponentes: b.ponentes,
    modo: b.modo, filtro: b.filtro, corta: b.corta, cuestionario: b.modo === 'cuestionario' ? b.cuestionario : null,
    referencias: b.referencias, indicaciones: b.indicaciones, secciones,
    planes: b.secciones.planes ? planesValidos().map(p => ({ nombre: p.nombre.trim(), precio: Number(p.precio), incluye: String(p.incluye).split('\n').map(x => x.trim()).filter(Boolean), link_pago: p.link_pago.trim() || null })) : [],
    grupo_whatsapp: b.grupo.trim() || null, pixel_id: b.pixel || null, prefijo_eventos: b.prefijo.trim() || sugerirPrefijo(b.campana), registro_url: b.registro_url.trim() || null,
    videos_vimeo: b.vimeo, ia: b.ia.map(f => ({ id: f.id, ponente: f.ponente })), ...(b.previos ? { previos: b.previos } : {}),
    ...(b.crm_variante_id ? { crm_variante_id: b.crm_variante_id } : {}),
  };
}

/* ---------- archivos ---------- */
export function agregarArchivos(clave, files) {
  const lista = ponente(clave) ? (ARCH.ponentes[clave] ??= []) : ARCH[clave];
  for (const f of files) {
    if (clave === 'videos' ? !/\.mp4$/i.test(f.name) : !/^image\/(jpeg|png|webp)$/.test(f.type)) { toast(`"${f.name}" no es ${clave === 'videos' ? 'un video MP4' : 'una foto JPG, PNG o WebP'}.`); continue; }
    if (f.size > 100 * 1024 * 1024) { toast(`"${f.name}" pesa más de 100 MB.`); continue; }
    lista.push({ file: f, url: URL.createObjectURL(f) });
  }
}

/* ---------- acciones ---------- */
export const acciones = {
  'atras': (el, ctx) => { if (S.paso === 1) return ctx.ir('inicio'); S.paso--; persistir(); ctx.render(true); },
  'siguiente': (el, ctx) => {
    if (!validarPaso(S.paso)) { ctx.render(); const f = document.querySelector('.in-txt.bad, .err'); f?.scrollIntoView({ block: 'center' }); if (f?.focus) f.focus(); return; }
    S.paso++; S.erroresServidor = null; persistir(); ctx.render(true);
  },
  'ir-paso': (el, ctx) => { S.paso = Number(el.dataset.v); persistir(); ctx.render(true); },
  'agregar-sesion': (el, ctx) => { S.b.sesiones.push(sesionVacia(S.b.sesiones[0].ciudad)); ctx.render(); },
  'quitar-sesion': (el, ctx) => { S.b.sesiones.splice(Number(el.dataset.i), 1); S.errores = {}; ctx.render(); },
  'acceso': (el, ctx) => { S.b.acceso = el.dataset.v; if (S.b.acceso === 'pagado' && !S.b.secciones.planes) { S.b.secciones.planes = true; toast('Agrega las entradas y sus precios en el paso 4.'); } ctx.render(); },
  'ponente': (el, ctx) => { const v = el.dataset.v, l = S.b.ponentes; S.b.ponentes = l.includes(v) ? (l.length > 1 ? l.filter(x => x !== v) : (toast('Elige al menos un ponente.'), l)) : [...l, v]; ctx.render(); },
  'modo': (el, ctx) => {
    S.b.modo = el.dataset.v;
    if (S.b.modo === 'cuestionario' && !S.b.cuestionario) {
      const p = S.plantillas[0];
      S.b.partida = p ? `plantilla:${p.id}` : 'cero'; S.b.cuestionario = p ? clon(p.cuestionario) : cuestionarioDeCero();
    }
    ctx.render();
  },
  'partida': async (el, ctx) => {
    const v = el.dataset.v; S.b.partida = v; S.errorIA = null;
    if (v.startsWith('plantilla:')) S.b.cuestionario = clon(S.plantillas.find(p => `plantilla:${p.id}` === v).cuestionario);
    if (v === 'cero') S.b.cuestionario = cuestionarioDeCero();
    if (v === 'ia') {
      S.armando = true; ctx.render();
      try {
        const r = await api('/api/cuestionarios/proponer', { method: 'POST', json: { campana: S.b.campana, indicaciones: S.b.indicaciones, filtro: S.b.filtro, acceso: S.b.acceso, ciudad: S.b.sesiones[0]?.ciudad } });
        S.b.cuestionario = r.cuestionario;
        toast(r.avisos?.length ? r.avisos[0] : 'La IA armó un borrador. Revísalo antes de usarlo.');
      } catch (e) { S.errorIA = e.message; }
      S.armando = false;
    }
    persistir(); ctx.render();
  },
  'editor': (el, ctx) => ctx.abrirEditor({ de: 'b', cuestionario: S.b.cuestionario, filtro: S.b.filtro, volver: 'asistente' }),
  'quitar-foto': (el, ctx) => { const k = el.dataset.k, l = ponente(k) ? ARCH.ponentes[k] : ARCH[k]; const [a] = l.splice(Number(el.dataset.i), 1); URL.revokeObjectURL(a.url); ctx.render(); },
  'quitar-previos': (el, ctx) => { const k = el.dataset.k; if (ponente(k)) delete S.b.previos.ponentes[k]; else S.b.previos[k] = []; ctx.render(); },
  'quitar-ia': async (el, ctx) => { S.b.ia = S.b.ia.filter(f => f.id !== el.dataset.id); ctx.render(); },
  'ia-abrir': (el, ctx) => { const v = el.dataset.v; S.ia = S.ia?.p === v ? null : { p: v, chips: [], txt: '', ok: false, estado: null, fotos: [], error: null }; ctx.render(); },
  'ia-chip': (el, ctx) => { const v = el.dataset.v; S.ia.chips = S.ia.chips.includes(v) ? S.ia.chips.filter(x => x !== v) : [...S.ia.chips, v]; ctx.render(); },
  'ia-ok': (el, ctx) => { S.ia.ok = el.checked; ctx.render(); },
  'ia-otra': (el, ctx) => { S.ia.fotos = []; ctx.render(); },
  'ia-crear': async (el, ctx) => {
    const ia = S.ia, p = ponente(ia.p); if (!ia.ok) return;
    const form = new FormData();
    form.append('borrador_id', S.b.borrador_id); form.append('ponente', p.id); form.append('consentimiento', 'true');
    form.append('cambios', ia.chips.join(',')); form.append('texto', ia.txt);
    (ARCH.ponentes[p.id] ?? []).slice(0, 4).forEach(a => form.append('referencias', a.file, a.file.name));
    p.fotos.slice(0, 4).forEach(rel => form.append('referencias_marca', rel));
    ia.estado = 'creando'; ia.error = null; ia.aviso = null; ctx.render();
    try { const r = await api('/api/fotos-ia', { method: 'POST', form }); ia.fotos = r.fotos.map(f => ({ ...f, estado: 'nueva' })); ia.aviso = r.aviso ?? null; }
    catch (e) { ia.error = e.message; }
    ia.estado = null; ctx.render();
  },
  'ia-usar': (el, ctx) => { const f = S.ia.fotos[Number(el.dataset.i)]; f.estado = 'usada'; S.b.ia.push({ id: f.id, url: f.url, ponente: S.ia.p }); persistir(); toast('Foto agregada.'); ctx.render(); },
  'ia-descartar': async (el, ctx) => {
    const i = Number(el.dataset.i), f = S.ia.fotos[i];
    try { await api(f.url, { method: 'DELETE' }); } catch { /* si ya no existe, igual se quita */ }
    S.ia.fotos.splice(i, 1); toast('Foto descartada y borrada.'); ctx.render();
  },
  'vimeo': (el, ctx) => { const x = $('#vimeo'); const v = x.value.trim(); if (!/^https?:\/\/(www\.|player\.)?vimeo\.com\/\S+/.test(v)) return toast('Pega un link de Vimeo, por ejemplo https://vimeo.com/123456.'); S.b.vimeo.push(v); persistir(); ctx.render(); },
  'quitar-vimeo': (el, ctx) => { S.b.vimeo.splice(Number(el.dataset.i), 1); persistir(); ctx.render(); },
  'ref': (el, ctx) => {
    const v = S.b.ref.trim();
    if (!/^https?:\/\/\S+\.\S+/.test(v)) return toast('Pega un link completo, que empiece con https://');
    if (S.b.referencias.some(r => r.url === v)) return toast('Ese link ya está en la lista.');
    S.b.referencias.push({ url: v, modo: 'inspiracion' }); S.b.ref = ''; persistir(); ctx.render();
  },
  'ref-modo': (el, ctx) => {
    const i = Number(el.dataset.i), modo = el.dataset.v === 'modelo' ? 'modelo' : 'inspiracion';
    const antes = moldeDe(S.b);
    // Solo una puede ser el molde: elegir otra le pasa la marca.
    S.b.referencias.forEach((r, j) => { r.modo = j === i ? modo : (modo === 'modelo' ? 'inspiracion' : r.modo); });
    if (modo === 'modelo') toast(antes && antes.url !== S.b.referencias[i].url ? `Ahora el molde es ${host(S.b.referencias[i].url)}.` : 'La página se va a parecer a esta.');
    persistir(); ctx.render();
  },
  'quitar-ref': (el, ctx) => { S.b.referencias.splice(Number(el.dataset.i), 1); persistir(); ctx.render(); },
  'sug': (el, ctx) => { S.b.indicaciones = (S.b.indicaciones ? S.b.indicaciones.replace(/[\s,]*$/, '') + ', ' : '') + el.dataset.v; persistir(); ctx.render(); },
  'agregar-plan': (el, ctx) => { S.b.planes.push({ nombre: '', precio: '', incluye: '', link_pago: '' }); ctx.render(); },
  'quitar-plan': (el, ctx) => { S.b.planes.splice(Number(el.dataset.i), 1); if (!S.b.planes.length) S.b.secciones.planes = false; ctx.render(); },
  'crear': async (el, ctx) => {
    if (!validarPaso1()) { S.paso = 1; ctx.render(true); return; }
    const form = new FormData();
    form.append('datos', JSON.stringify(datosParaEnviar()));
    for (const [pid, l] of Object.entries(ARCH.ponentes)) if (S.b.ponentes.includes(pid)) l.forEach(a => form.append(`ponente__${pid}`, a.file, a.file.name));
    ARCH.grupales.forEach(a => form.append('grupales', a.file, a.file.name));
    ARCH.videos.forEach(a => form.append('videos', a.file, a.file.name));
    S.enviando = true; S.erroresServidor = null; ctx.render();
    try {
      const r = await api('/api/eventos', { method: 'POST', form });
      S.enviando = false; reiniciarBorrador();
      ctx.seguirTrabajo(r.trabajo_id, r.evento);
    } catch (e) { S.enviando = false; S.erroresServidor = { mensaje: e.message, detalles: e.detalles ?? [] }; ctx.render(true); }
  },
};

/** Lo que se escribe en los campos del asistente (sin volver a pintar, para no perder el foco). */
export function escribir(t) {
  const clave = t.dataset.b; if (!clave) return false;
  const b = S.b;
  if (clave === 'corta' || clave === 'filtro') { b[clave] = t.checked; return 'render'; }
  if (clave.startsWith('s.')) {
    const [, i, k] = clave.split('.'); b.sesiones[i][k] = t.value;
    if (k === 'hora_inicio' && t.value && (!b.sesiones[i].hora_fin || b.sesiones[i].hora_fin <= t.value)) { b.sesiones[i].hora_fin = sumarHoras(t.value, 3); const hf = document.getElementById('hf' + i); if (hf) hf.value = b.sesiones[i].hora_fin; }
  } else if (clave.startsWith('p.')) { const [, i, k] = clave.split('.'); b.planes[i][k] = t.value; }
  else b[clave] = t.value;
  if (S.errores[clave]) { delete S.errores[clave]; t.classList.remove('bad'); t.removeAttribute('aria-invalid'); t.parentElement.querySelector('.err')?.remove(); }
  persistir();
  return true;
}
