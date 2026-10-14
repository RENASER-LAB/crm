/* Etapas del recorrido (contratos/src/embudo.ts): la lista que se edita en Marca (la de todos los eventos) y en
   los datos de un evento (las suyas). Cada etapa es un nombre y lo que la dispara; al Pixel va como
   Etapa_<prefijo>_<Nombre>. Aquí solo se pinta y se revisa: cada pantalla guarda la lista a su manera. */
import { esc, sinTildes, ICO } from './util.js';

/** «Vio los precios» → «Vio_Los_Precios», como claveEtapa de los contratos. */
export const clave = n => sinTildes(n).replace(/[^A-Za-z0-9]+/g, ' ').trim().split(' ').filter(Boolean).map(p => p[0].toUpperCase() + p.slice(1)).join('_');
export const enPixel = (prefijo, nombre) => ['Etapa', prefijo, clave(nombre)].filter(Boolean).join('_');

/** Lo que no deja guardar: { 'et.0.nombre': '…', etapas: '…' }. Las etapas que no se disparan son avisos, no errores. */
export function validar(etapas, { max = 7, prefijo = null, maxEvento = 50 } = {}) {
  const e = {}, claves = etapas.map(x => clave(x.nombre));
  etapas.forEach((x, i) => {
    const n = String(x.nombre ?? '').trim();
    if (!n || !claves[i]) e[`et.${i}.nombre`] = 'Ponle un nombre con letras o números.';
    else if (n.length > 40) e[`et.${i}.nombre`] = 'Hasta 40 letras.';
    else if (claves.indexOf(claves[i]) !== i) e[`et.${i}.nombre`] = 'Ya hay una etapa con este nombre.';
    else if (prefijo !== null && enPixel(prefijo, n).length > maxEvento) e[`et.${i}.nombre`] = `En el Pixel pasa de ${maxEvento} letras: acórtalo.`;
    if (etapas.findIndex(y => y.disparador === x.disparador) !== i) e[`et.${i}.disparador`] = 'Otra etapa ya cuenta con esto.';
  });
  if (etapas.length > max) e.etapas = `Hasta ${max} etapas.`;
  return e;
}

/** Una etapa nueva: lo primero de la lista que todavía no se usa y que esta landing tiene. */
export function nueva(etapas, disparadores) {
  const libres = disparadores.filter(d => !etapas.some(x => x.disparador === d.valor));
  return { nombre: '', disparador: (libres.find(d => !d.falta) ?? libres[0] ?? disparadores[0]).valor };
}

/** Las etapas en solo lectura (las de la marca, vistas desde un evento). */
export function vLectura(etapas, { disparadores, prefijo, falta }) {
  return `<ol class="et-lista lectura">${etapas.map((x, i) => {
    const motivo = falta(x.disparador);
    return `<li class="et-fila"><span class="et-n">${i + 1}</span><div class="et-campos">
      <strong>${esc(x.nombre)}</strong><span class="small muted">${esc(etiqueta(x.disparador, disparadores))}</span>
      <code class="et-px">${esc(enPixel(prefijo, x.nombre))}</code>
      ${motivo ? `<p class="aviso small"><i></i>No se va a contar: ${esc(motivo)}.</p>` : ''}</div></li>`;
  }).join('')}</ol>`;
}

/**
 * La lista editable. `a` es el prefijo de las acciones de la pantalla (data-a="<a>-subir"…) y los campos van con
 * data-et="<i>.nombre|disparador". `falta(d)` dice por qué una etapa no se contaría (null = se cuenta).
 */
export function vLista(etapas, { a, disparadores, prefijo, falta = () => null, errores = {}, max = 7, nota = () => null }) {
  const grupos = [...new Set(disparadores.map(d => d.grupo))];
  const opciones = sel => grupos.map(g => `<optgroup label="${esc(g)}">${disparadores.filter(d => d.grupo === g).map(d =>
    `<option value="${esc(d.valor)}" ${d.valor === sel ? 'selected' : ''}>${esc(d.etiqueta)}${falta(d.valor) ? ' (no en esta landing)' : ''}</option>`).join('')}</optgroup>`).join('');
  const filas = etapas.map((x, i) => {
    const eN = errores[`et.${i}.nombre`], eD = errores[`et.${i}.disparador`], motivo = falta(x.disparador), n = nota(x.disparador);
    return `<li class="et-fila"><span class="et-n">${i + 1}</span><div class="et-campos">
      <input class="in-txt${eN ? ' bad' : ''}" id="et-${i}-nombre" data-et="${i}.nombre" value="${esc(x.nombre)}" maxlength="40" placeholder="Vio el video" aria-label="Nombre de la etapa ${i + 1}"${eN ? ' aria-invalid="true"' : ''}>
      ${eN ? `<p class="err">${esc(eN)}</p>` : ''}
      <select class="in-txt${eD ? ' bad' : ''}" data-et="${i}.disparador" aria-label="Cuándo cuenta la etapa ${i + 1}">${opciones(x.disparador)}</select>
      ${eD ? `<p class="err">${esc(eD)}</p>` : ''}
      <code class="et-px" id="et-${i}-px">${esc(enPixel(prefijo, x.nombre || '…'))}</code>
      ${motivo ? `<p class="aviso small"><i></i>No se va a contar: ${esc(motivo)}.</p>` : n ? `<p class="hint">${esc(n)}</p>` : ''}</div>
      <div class="et-acc">
        <button class="mini" data-a="${a}-subir" data-i="${i}" aria-label="Subir la etapa ${i + 1}" ${i === 0 ? 'disabled' : ''}>${ICO.arriba}</button>
        <button class="mini" data-a="${a}-bajar" data-i="${i}" aria-label="Bajar la etapa ${i + 1}" ${i === etapas.length - 1 ? 'disabled' : ''}>${ICO.abajo}</button>
        <button class="mini" data-a="${a}-quitar" data-i="${i}" aria-label="Quitar la etapa ${i + 1}">${ICO.borrar}</button></div></li>`;
  }).join('');
  return `${etapas.length ? `<ol class="et-lista">${filas}</ol>` : '<p class="small muted">Sin etapas: la landing no manda ninguna al Pixel ni al CRM.</p>'}
    <div class="row"><button class="btn" data-a="${a}-agregar" ${etapas.length >= max ? 'disabled' : ''}>${ICO.mas}Agregar etapa</button><span class="small muted">${etapas.length} de ${max}</span></div>
    ${errores.etapas ? `<p class="err">${esc(errores.etapas)}</p>` : ''}`;
}

const etiqueta = (d, disparadores) => disparadores.find(x => x.valor === d)?.etiqueta ?? d;

/** Mover, quitar y escribir en la lista (las acciones de cada pantalla llaman a esto). */
export function mover(etapas, i, paso) { const j = i + paso; if (j < 0 || j >= etapas.length) return; [etapas[i], etapas[j]] = [etapas[j], etapas[i]]; }

/** Lo que se escribe en un campo data-et. Devuelve 'render' si hay que volver a pintar (cambió el disparador). */
export function escribir(etapas, t, prefijo) {
  const [i, campo] = t.dataset.et.split('.'), x = etapas[Number(i)];
  if (!x) return false;
  x[campo] = t.value;
  if (campo === 'disparador') return 'render';
  const px = document.getElementById(`et-${i}-px`);
  if (px) px.textContent = enPixel(prefijo, t.value || '…');
  if (t.classList.contains('bad')) { t.classList.remove('bad'); t.removeAttribute('aria-invalid'); if (t.nextElementSibling?.classList.contains('err')) t.nextElementSibling.remove(); }
  return true;
}
