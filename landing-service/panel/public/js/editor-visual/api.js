/* Llamadas del editor visual al servidor del panel (specs/fase-4-editor-visual.md §3, Panel).
   Todas están aquí: si cambia una ruta o una respuesta, se ajusta solo este archivo. */

const enc = encodeURIComponent;

/** fetch que no tira en 409/422: devuelve el cuerpo para que el editor decida (ambiguos, errores por cambio). */
async function pedir(ruta, init = {}) {
  let resp;
  try { resp = await fetch(ruta, init); } catch { return { ok: false, status: 0, datos: { error: 'No hay conexión con el servidor del panel. ¿Está encendido?' } }; }
  const datos = await resp.json().catch(() => ({}));
  return { ok: resp.ok, status: resp.status, datos };
}
const json = cuerpo => ({ method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify(cuerpo) });

/** { paginas: [{ id, nombre, ruta }], ajustes, medios: { evento: [nombres], marca: ["marca/fotos/…"] }, ediciones: [{ id, en, etiqueta }], ocupado } */
export const info = evento => pedir(`/api/eventos/${enc(evento)}/editor`);

/** { textos: [{ antes, despues, pista?, todas? }], imagenes: [...], ajustes } → 200 | 409 { ambiguos } | 409 ocupado | 422 errores */
export const guardar = (evento, cuerpo) => pedir(`/api/eventos/${enc(evento)}/editor/guardar`, json(cuerpo));

export const restaurar = (evento, edicion) => pedir(`/api/eventos/${enc(evento)}/editor/restaurar`, json({ edicion }));

/** Sube una foto a medios/ del evento. Devuelve el nombre con que quedó guardada. */
export async function subirFoto(evento, archivo) {
  const form = new FormData();
  form.append('foto', archivo, archivo.name);
  const r = await pedir(`/api/eventos/${enc(evento)}/medios`, { method: 'POST', body: form });
  if (r.ok) r.nombre = r.datos.nombre ?? r.datos.archivo ?? r.datos.medio ?? null;
  return r;
}

/** URL de la página dentro del editor: /editor-vista/<evento>/<ruta>. Acepta la ruta como venga (/vista/…, /editor-vista/… o relativa). */
export function urlVista(evento, ruta = '/') {
  if (ruta.startsWith('/editor-vista/')) return ruta;
  let rel = ruta.replace(new RegExp(`^/vista/${evento}(@\\d+)?/?`), '').replace(/^\/+/, '');
  if (rel && !rel.endsWith('/') && !/\.[a-z0-9]+$/i.test(rel)) rel += '/';
  return `/editor-vista/${enc(evento)}/${rel}`;
}

/** Miniatura de una foto del evento ("kelin-1.png") o de la marca ("marca/fotos/kelin/retrato.jpg"). */
export function urlFoto(evento, nombre) {
  if (/^marca\/fotos\//.test(nombre)) return `/api/marca/fotos/${nombre.split('/').slice(-2).map(enc).join('/')}`;
  return `/api/eventos/${enc(evento)}/medios/${nombre.replace(/^\.?\/?(medios\/)?/, '').split('/').map(enc).join('/')}`;
}

/** Mensajes de error de un 422: acepta { errores: [{ indice, tipo, mensaje }] } o { detalles: [texto] }. */
export function erroresDe(datos) {
  if (Array.isArray(datos?.errores)) return datos.errores.map(e => typeof e === 'string' ? { mensaje: e } : e);
  if (Array.isArray(datos?.detalles) && datos.detalles.length) return datos.detalles.map(d => typeof d === 'string' ? { mensaje: d } : d);
  return [{ mensaje: datos?.error || 'No se pudo guardar.' }];
}
