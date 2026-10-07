/* Estado del editor visual: lo pendiente (textos, fotos y ajustes), deshacer/rehacer y las reglas por
   dispositivo. Los nodos del iframe no viven aquí (los guarda marco.js): esto se puede clonar. */
import { ajustesCss } from '../ajustes-css.js';

const clon = o => JSON.parse(JSON.stringify(o));
export const vacios = () => ({ version: 1, tema: {}, reglas: [] });

export const E = {
  evento: null, info: null, cargando: false, error: null,
  pagina: 'landing', paginaId: 'landing', dispositivo: 'celular', enLosDos: false,
  ajustes: vacios(), guardados: vacios(),
  /** [{ id, antes, despues, pista, todas?, html? }]; con html, es el contenido entero del elemento de la pista. */
  textos: [], imagenes: [],
  /** data-rn-src de los elementos que aceptan negrita y saltos de línea (los da el servidor). */
  formato: new Set(),
  /** Reglas guardadas que en esta página ya no encuentran su elemento (o encuentran varios). */
  sinAplicar: [],
  historia: [], rehacer: [], ultima: { clave: null, en: 0 },
  sel: null, editando: null, guardando: false, erroresGuardado: null, colores: [],
  /** Lo llama cambiar(): repintar CSS, DOM y panel. Lo pone index.js. */
  alCambiar: null,
};

export function reiniciar(evento) {
  Object.assign(E, {
    evento, info: null, cargando: true, error: null, pagina: 'landing', paginaId: 'landing',
    ajustes: vacios(), guardados: vacios(), textos: [], imagenes: [], historia: [], rehacer: [],
    ultima: { clave: null, en: 0 }, sel: null, editando: null, guardando: false, erroresGuardado: null, colores: [],
    formato: new Set(), sinAplicar: [],
  });
}
export function conInfo(info) {
  E.info = info;
  const a = info.ajustes && typeof info.ajustes === 'object' ? info.ajustes : vacios();
  E.ajustes = { version: 1, tema: { ...(a.tema ?? {}) }, reglas: clon(a.reglas ?? []).map(r => ({ ...r, dispositivo: r.dispositivo ?? 'todos' })) };
  E.guardados = clon(E.ajustes);
  E.formato = new Set(Array.isArray(info.formato) ? info.formato : []);
}

let n = 0;
export const nuevoId = () => `c${Date.now().toString(36)}${(n++).toString(36)}`;

/* ---------- deshacer / rehacer ---------- */
const foto = () => clon({ ajustes: E.ajustes, textos: E.textos, imagenes: E.imagenes });
const volcar = f => { E.ajustes = f.ajustes; E.textos = f.textos; E.imagenes = f.imagenes; };

/**
 * Aplica un cambio guardando antes cómo estaba. Con la misma "clave" en menos de 1 s (un deslizador que
 * se arrastra) no se apila otra foto: un solo Deshacer vuelve al valor de antes de arrastrar.
 */
export function cambiar(fn, clave = null) {
  const ahora = Date.now();
  if (!(clave && E.ultima.clave === clave && ahora - E.ultima.en < 1000)) {
    E.historia.push(foto());
    if (E.historia.length > 200) E.historia.shift();
  }
  E.ultima = { clave, en: ahora };
  E.rehacer = [];
  fn();
  E.alCambiar?.();
}
export function deshacer() {
  if (!E.historia.length) return false;
  E.rehacer.push(foto()); volcar(E.historia.pop()); E.ultima = { clave: null, en: 0 };
  E.alCambiar?.(); return true;
}
export function rehacer() {
  if (!E.rehacer.length) return false;
  E.historia.push(foto()); volcar(E.rehacer.pop()); E.ultima = { clave: null, en: 0 };
  E.alCambiar?.(); return true;
}

export const hayPendientes = () => E.textos.length > 0 || E.imagenes.length > 0 || JSON.stringify(E.ajustes) !== JSON.stringify(E.guardados);
export const cuantosPendientes = () => {
  const reglas = (a) => JSON.stringify([a.tema, a.reglas]);
  return E.textos.length + E.imagenes.length + (reglas(E.ajustes) !== reglas(E.guardados) ? 1 : 0);
};

/* ---------- reglas ---------- */
/** Id estable por página + dispositivo + selector (el contrato pide [a-z0-9-], máx. 40). */
export function reglaId(pagina, dispositivo, selector) {
  let h = 5381;
  for (const c of `${pagina}|${dispositivo}|${selector}`) h = ((h << 5) + h + c.charCodeAt(0)) >>> 0;
  return `a-${dispositivo.slice(0, 3)}-${h.toString(36)}`;
}
export const dispositivoActivo = () => E.enLosDos ? 'todos' : E.dispositivo;
const regla = (dispositivo, selector) => E.ajustes.reglas.find(r => r.pagina === E.pagina && r.dispositivo === dispositivo && r.selector === selector);

/** Valor del ajuste que se ve en el dispositivo elegido: el propio del dispositivo o el de "todos". */
export function valorAjuste(selector, prop) {
  if (!selector) return undefined;
  const propio = E.enLosDos ? undefined : regla(E.dispositivo, selector)?.propiedades[prop];
  return propio ?? regla('todos', selector)?.propiedades[prop];
}
/** ¿Este elemento tiene algún ajuste en esta página? */
export const tieneAjustes = selector => E.ajustes.reglas.some(r => r.pagina === E.pagina && r.selector === selector);

/** Pone (o con valor null quita) una propiedad. Sin cambiar(): lo llama quien arma el cambio. */
export function fijar(selector, prop, valor, etiqueta, dispositivo = dispositivoActivo()) {
  let r = regla(dispositivo, selector);
  if (valor === null || valor === undefined || valor === '') {
    if (r) { delete r.propiedades[prop]; if (!Object.keys(r.propiedades).length) E.ajustes.reglas.splice(E.ajustes.reglas.indexOf(r), 1); }
  } else {
    if (!r) { r = { id: reglaId(E.pagina, dispositivo, selector), pagina: E.pagina, dispositivo, selector, propiedades: {} }; if (etiqueta) r.etiqueta = etiqueta.slice(0, 120); E.ajustes.reglas.push(r); }
    r.propiedades[prop] = String(valor);
  }
  // "En los dos": lo propio de cada dispositivo taparía el valor común, así que se quita.
  if (dispositivo === 'todos') for (const d of ['celular', 'escritorio']) if (regla(d, selector)?.propiedades[prop] !== undefined) fijar(selector, prop, null, null, d);
}
export function quitarAjustes(selector) {
  E.ajustes.reglas = E.ajustes.reglas.filter(r => !(r.pagina === E.pagina && r.selector === selector));
}
export const reglasDePagina = () => E.ajustes.reglas.filter(r => r.pagina === E.pagina);

export const css = () => ajustesCss(E.ajustes, E.pagina);
