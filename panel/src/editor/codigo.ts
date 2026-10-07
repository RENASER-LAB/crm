/**
 * Cambios del editor visual en el código del evento (specs/fase-4-editor-visual.md §3): reescribir un
 * texto o cambiar la foto de un <Imagen>. Trabaja sobre el contenido en memoria, sin disco: recibe los
 * archivos del evento y devuelve los que cambian, o por qué no se pudo.
 */
import { createRequire } from 'node:module';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { RAIZ_REPO } from '../rutas.ts';

export interface CambioTexto {
  antes: string; despues: string; pista?: string; todas?: boolean;
  /** Confirmado: el texto es el nombre del evento. */
  dato?: 'campana';
  /**
   * Contenido nuevo con formato (solo texto, <strong>, <em> y <br>) para el elemento de `pista`, que
   * tiene que estar escrito directo en la plantilla. `antes` y `despues` son su texto sin formato.
   */
  html?: string;
}
export interface CambioFoto { antes: string; despues: string; pista?: string; todas?: boolean }
export type TipoCambio = 'texto' | 'foto';
export interface ErrorCambio { indice: number; tipo: TipoCambio; mensaje: string }
export interface Ambiguo { indice: number; tipo: TipoCambio; ocurrencias: number }
/** Un texto que no está en el código pero es el nombre del evento (o un pedazo): hay que confirmarlo. */
export interface DatoPorConfirmar { indice: number; campo: 'campana'; antes: string; despues: string }
export interface ResultadoCambios {
  /** Solo los archivos que cambian (ruta relativa a la carpeta del evento → contenido nuevo). */
  archivos: Map<string, string>;
  errores: ErrorCambio[];
  ambiguos: Ambiguo[];
  porConfirmar: DatoPorConfirmar[];
  /** El nombre nuevo del evento, si se confirmó un cambio. */
  campana?: string;
}

/**
 * El nombre del evento con `antes` reemplazado por `despues`, si `antes` es el nombre entero o un
 * pedazo de palabras completas que aparece una sola vez ("reino" en "Crea tu reino"). Si no, null.
 */
export function nuevoNombre(campana: string, antes: string, despues: string): string | null {
  const c = limpiar(campana), a = limpiar(antes);
  if (!a) return null;
  if (c === a) return limpiar(despues);
  const hits = [...c.matchAll(new RegExp(`(^|\\s)${a.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}(?=\\s|$)`, 'g'))];
  if (hits.length !== 1) return null;
  const i = hits[0].index! + hits[0][1].length;
  return limpiar(c.slice(0, i) + despues + c.slice(i + a.length));
}

export const MAX_TEXTO = 2000;
export const MENSAJES = {
  vacio: 'El texto no puede quedar vacío.',
  largo: `El texto es demasiado largo (máximo ${MAX_TEXTO} caracteres).`,
  noEsta: 'Este texto no está en el código del evento: sale de los datos o del kit.',
  fotoNoEsta: 'Esta foto no se elige en el código del evento: sale de la marca o del kit.',
  fotoNoExiste: (n: string) => `La foto "${n}" no está en las fotos del evento ni en las de la marca.`,
  choque: 'Dos cambios tocan el mismo texto. Guarda uno y después el otro.',
  sinFormato: 'La negrita y los saltos de línea solo se pueden usar en textos escritos directo en la página. Este sale de una lista o de un dato: edítalo sin formato.',
  formatoNoPermitido: 'Ese texto trae un formato que no se puede guardar: solo negrita, cursiva y saltos de línea.',
  cambioElCodigo: 'Este texto cambió en el código desde que abriste el editor. Recarga la página y vuelve a editarlo.',
} as const;

/* ---------- parser de Astro (el mismo del sitio) ---------- */

type Parse = (fuente: string) => { ast: any; diagnostics?: { severity?: string }[] };
let parser: Promise<Parse> | null = null;
export function cargarParser(): Promise<Parse> {
  parser ??= (async () => {
    const req = createRequire(path.join(RAIZ_REPO, 'sitio', 'package.json'));
    const m = await import(pathToFileURL(req.resolve('@astrojs/compiler-rs')).href);
    return m.parse as Parse;
  })();
  return parser;
}

/* ---------- tramos de texto de un archivo ---------- */

type Contexto = 'plantilla' | 'js' | 'atributo';
interface Tramo {
  /** Contenido sin comillas: [inicio, fin). */
  inicio: number; fin: number;
  contexto: Contexto;
  comilla?: string;
  /** El literal completo, con comillas (para reescribir un atributo como expresión). */
  nodo: [number, number];
  /** Valor ya interpretado (solo literales de JS y atributos). */
  valor?: string;
}
interface Elemento { inicio: number; fin: number }
interface Lectura { tramos: Tramo[]; elementos: Map<number, Elemento> }

const SIN_TEXTO = new Set(['style', 'script']);

function leerTramos(parse: Parse, archivo: string, contenido: string): Lectura | null {
  // Los .ts/.js/.json se leen como frontmatter de un .astro vacío; luego se corrigen las posiciones.
  let fuente = contenido, corrimiento = 0;
  if (!archivo.endsWith('.astro')) {
    const prefijo = archivo.endsWith('.json') ? '---\nconst __rn = ' : '---\n';
    fuente = `${prefijo}${contenido}${archivo.endsWith('.json') ? ';' : ''}\n---\n`;
    corrimiento = prefijo.length;
  }
  let ast: any;
  try { ast = parse(fuente).ast; } catch { return null; }
  if (!ast) return null;
  const tramos: Tramo[] = [], elementos = new Map<number, Elemento>();
  const a = (n: number) => n - corrimiento;

  const visitar = (nodo: any, dentroDeHtml: boolean, sinTexto: boolean) => {
    if (!nodo || typeof nodo !== 'object') return;
    if (Array.isArray(nodo)) { for (const x of nodo) visitar(x, dentroDeHtml, sinTexto); return; }
    const t: string | undefined = nodo.type;
    if (t?.startsWith('TS') || t === 'ImportDeclaration' || t === 'AstroComment') return;
    if (t === 'JSXElement') {
      const nombre = nodo.openingElement?.name?.type === 'JSXIdentifier' ? String(nodo.openingElement.name.name) : '';
      const esHtml = /^[a-z]/.test(nombre);
      elementos.set(a(nodo.start), { inicio: a(nodo.start), fin: a(nodo.end) });
      // Atributos de una etiqueta HTML (alt, class, aria-*): no son texto de la página.
      if (!esHtml) visitar(nodo.openingElement?.attributes, false, sinTexto);
      visitar(nodo.children, false, sinTexto || SIN_TEXTO.has(nombre));
      return;
    }
    if (t === 'JSXText') {
      if (!sinTexto) tramos.push({ inicio: a(nodo.start), fin: a(nodo.end), contexto: 'plantilla', nodo: [a(nodo.start), a(nodo.end)] });
      return;
    }
    if (t === 'JSXAttribute' && nodo.value?.type === 'Literal') {
      const v = nodo.value;
      if (typeof v.value === 'string') tramos.push({ inicio: a(v.start) + 1, fin: a(v.end) - 1, contexto: 'atributo', comilla: v.raw?.[0] ?? '"', nodo: [a(v.start), a(v.end)], valor: v.value });
      return;
    }
    if (t === 'Literal' && typeof nodo.value === 'string') {
      tramos.push({ inicio: a(nodo.start) + 1, fin: a(nodo.end) - 1, contexto: 'js', comilla: nodo.raw?.[0] ?? "'", nodo: [a(nodo.start), a(nodo.end)], valor: nodo.value });
      return;
    }
    if (t === 'TemplateElement') {
      const fin = fuente.slice(nodo.end - 2, nodo.end) === '${' ? nodo.end - 2 : nodo.end - 1;
      tramos.push({ inicio: a(nodo.start) + 1, fin: a(fin), contexto: 'js', comilla: '`', nodo: [a(nodo.start), a(nodo.end)], valor: nodo.value?.cooked ?? undefined });
      return;
    }
    for (const [k, v] of Object.entries(nodo)) if (k !== 'parent' && v && typeof v === 'object') visitar(v, dentroDeHtml, sinTexto);
  };
  visitar(ast.frontmatter, false, false);
  visitar(ast.body, false, false);
  return { tramos: tramos.filter(x => x.fin > x.inicio && x.inicio >= 0 && x.fin <= contenido.length), elementos };
}

/* ---------- búsqueda ---------- */

const EQUIVALENTES: Record<string, string> = {
  '&': '(?:&|&amp;|&#38;)',
  '<': '(?:<|&lt;)',
  '>': '(?:>|&gt;)',
  '"': '(?:"|&quot;|&#34;|\\\\")',
  "'": "(?:'|&#39;|&apos;|\\\\')",
  '{': '(?:\\{|&#123;|&lbrace;)',
  '}': '(?:\\}|&#125;|&rbrace;)',
  '…': '(?:…|&hellip;)',
};

/** Patrón que encuentra el texto tal como se ve, aunque en el código tenga otros espacios o entidades. */
export function patron(texto: string): string {
  let p = '';
  for (const parte of texto.trim().split(/([\s ]+)/)) {
    if (!parte) continue;
    if (/^[\s ]+$/.test(parte)) { p += '(?:\\s|&nbsp;|&#160;)+'; continue; }
    for (const c of parte) p += EQUIVALENTES[c] ?? c.replace(/[.*+?^${}()|[\]\\/-]/g, '\\$&');
  }
  return p;
}

interface Ocurrencia { archivo: string; inicio: number; fin: number; tramo: Tramo }

function buscar(lecturas: Map<string, Lectura>, contenidos: Map<string, string>, antes: string, exacto: (t: Tramo, c: string) => boolean | null): Ocurrencia[] {
  const completas: Ocurrencia[] = [], parciales: Ocurrencia[] = [];
  const p = patron(antes);
  if (!p) return [];
  const todo = new RegExp(`^(?:\\s|&nbsp;|&#160;)*(${p})(?:\\s|&nbsp;|&#160;)*$`), parte = new RegExp(p, 'g');
  for (const [archivo, l] of lecturas) {
    const c = contenidos.get(archivo)!;
    for (const tramo of l.tramos) {
      const s = c.slice(tramo.inicio, tramo.fin);
      const decidido = exacto(tramo, s);
      if (decidido === true) { completas.push({ archivo, inicio: tramo.inicio, fin: tramo.fin, tramo }); continue; }
      if (decidido === false) continue;
      const m = todo.exec(s);
      if (m) { const ini = tramo.inicio + s.indexOf(m[1]); completas.push({ archivo, inicio: ini, fin: ini + m[1].length, tramo }); continue; }
      for (const x of s.matchAll(parte)) parciales.push({ archivo, inicio: tramo.inicio + x.index!, fin: tramo.inicio + x.index! + x[0].length, tramo });
    }
  }
  // Un texto que ocupa todo un tramo gana a uno que solo aparece dentro de otro más largo.
  return completas.length ? completas : parciales;
}

/** "secciones/Portada.astro:20:5" → archivo y posición, si el archivo es del evento. */
function leerPista(pista: string | undefined, contenidos: Map<string, string>): { archivo: string; posicion: number } | null {
  const m = /^(.+):(\d+):(\d+)$/.exec(pista ?? '');
  if (!m || !contenidos.has(m[1])) return null;
  const lineas = contenidos.get(m[1])!.split('\n');
  const linea = Number(m[2]) - 1;
  if (linea < 0 || linea >= lineas.length) return null;
  let posicion = 0;
  for (let i = 0; i < linea; i++) posicion += lineas[i].length + 1;
  return { archivo: m[1], posicion: posicion + Number(m[3]) - 1 };
}

/** Con varias ocurrencias, la pista elige la de su archivo o la que está dentro de su elemento. */
function porPista(ocs: Ocurrencia[], pista: string | undefined, contenidos: Map<string, string>, lecturas: Map<string, Lectura>): Ocurrencia | null {
  const p = leerPista(pista, contenidos);
  if (!p) return null;
  const delArchivo = ocs.filter(o => o.archivo === p.archivo);
  if (delArchivo.length === 1) return delArchivo[0];
  const el = lecturas.get(p.archivo)?.elementos.get(p.posicion);
  if (!el) return null;
  const dentro = delArchivo.filter(o => o.inicio >= el.inicio && o.fin <= el.fin);
  return dentro.length === 1 ? dentro[0] : null;
}

/* ---------- escape según dónde cae ---------- */

const escJs = (s: string, q: string) => {
  let r = s.replace(/\\/g, '\\\\').split(q).join('\\' + q);
  if (q === '`') r = r.replace(/\$\{/g, '\\${');
  return r;
};
const escPlantilla = (s: string) => s.replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/\{/g, '&#123;').replace(/\}/g, '&#125;');

interface Reemplazo { archivo: string; inicio: number; fin: number; texto: string; indice: number; tipo: TipoCambio }

function reemplazo(o: Ocurrencia, nuevo: string, contenido: string, indice: number, tipo: TipoCambio): Reemplazo {
  const { tramo } = o;
  if (tramo.contexto === 'plantilla') return { archivo: o.archivo, inicio: o.inicio, fin: o.fin, texto: escPlantilla(nuevo), indice, tipo };
  if (tramo.contexto === 'js') return { archivo: o.archivo, inicio: o.inicio, fin: o.fin, texto: escJs(nuevo, tramo.comilla ?? "'"), indice, tipo };
  // Atributo de un componente: no admite escapes. Si el texto trae su comilla, el atributo pasa a expresión.
  if (!nuevo.includes(tramo.comilla ?? '"')) return { archivo: o.archivo, inicio: o.inicio, fin: o.fin, texto: nuevo, indice, tipo };
  const valor = contenido.slice(tramo.inicio, o.inicio) + nuevo + contenido.slice(o.fin, tramo.fin);
  return { archivo: o.archivo, inicio: tramo.nodo[0], fin: tramo.nodo[1], texto: `{${JSON.stringify(valor)}}`, indice, tipo };
}

/* ---------- negrita y saltos de línea ---------- */

/** Las únicas etiquetas que puede tener un texto con formato. */
const FORMATO = new Set(['strong', 'b', 'em', 'i', 'br']);
interface ElementoConFormato { interior: [number, number]; texto: string }

const ENTIDADES: Record<string, string> = { amp: '&', lt: '<', gt: '>', quot: '"', apos: "'", nbsp: ' ', hellip: '…', lbrace: '{', rbrace: '}' };
export const decodificar = (s: string) => s.replace(/&(#x[0-9a-f]+|#\d+|[a-z]+);/gi, (m, e: string) =>
  e[0] === '#' ? String.fromCodePoint(e[1].toLowerCase() === 'x' ? parseInt(e.slice(2), 16) : Number(e.slice(1))) : ENTIDADES[e.toLowerCase()] ?? m);
/** Texto sin formato para comparar: entidades leídas, espacios duros como espacios. */
const plano = (s: string) => limpiar(s.replace(/\u00a0/g, ' '));

/**
 * Elementos HTML del archivo cuyo contenido está escrito directo en la plantilla: texto y <strong>,
 * <b>, <em>, <i> o <br> sin atributos (sin expresiones {…} ni componentes). Clave: inicio de la etiqueta,
 * la misma posición que marca data-rn-src.
 */
function elementosConFormato(parse: Parse, contenido: string): Map<number, ElementoConFormato> {
  const mapa = new Map<number, ElementoConFormato>();
  let ast: any;
  try { ast = parse(contenido).ast; } catch { return mapa; }
  const nombre = (n: any) => n.openingElement?.name?.type === 'JSXIdentifier' ? String(n.openingElement.name.name) : '';
  const textoDe = (hijos: any[]): string | null => {
    let t = '';
    for (const h of hijos) {
      if (h.type === 'JSXText') { t += decodificar(contenido.slice(h.start, h.end)); continue; }
      if (h.type !== 'JSXElement' || !FORMATO.has(nombre(h)) || h.openingElement.attributes?.length) return null;
      if (nombre(h) === 'br') { if (h.children?.length) return null; t += ' '; continue; }
      if (!h.closingElement) return null;
      const dentro = textoDe(h.children ?? []);
      if (dentro === null) return null;
      t += dentro;
    }
    return t;
  };
  const visitar = (n: any) => {
    if (!n || typeof n !== 'object') return;
    if (Array.isArray(n)) { n.forEach(visitar); return; }
    if (n.type === 'JSXElement') {
      const nm = nombre(n);
      if (/^[a-z]/.test(nm) && !FORMATO.has(nm) && !SIN_TEXTO.has(nm) && n.closingElement && !n.openingElement.selfClosing) {
        const t = textoDe(n.children ?? []);
        if (t !== null && plano(t)) mapa.set(n.openingElement.start, { interior: [n.openingElement.end, n.closingElement.start], texto: plano(t) });
      }
    }
    for (const [k, v] of Object.entries(n)) if (k !== 'parent' && v && typeof v === 'object') visitar(v);
  };
  visitar(ast.body);
  return mapa;
}

/** Línea y columna (desde 1) de una posición, como las calcula el plugin que marca data-rn-src. */
function lineaColumna(fuente: string) {
  const inicios = [0];
  for (let i = 0; i < fuente.length; i++) if (fuente[i] === '\n') inicios.push(i + 1);
  return (pos: number): [number, number] => {
    let a = 0, b = inicios.length - 1;
    while (a < b) { const m = (a + b + 1) >> 1; if (inicios[m] <= pos) a = m; else b = m - 1; }
    return [a + 1, pos - inicios[a] + 1];
  };
}

/** Las pistas (data-rn-src) de los elementos que aceptan negrita y saltos de línea. */
export async function pistasConFormato(contenidos: Map<string, string>): Promise<string[]> {
  const parse = await cargarParser();
  const lista: string[] = [];
  for (const [archivo, c] of contenidos) {
    if (!archivo.endsWith('.astro')) continue;
    const lugar = lineaColumna(c);
    for (const pos of elementosConFormato(parse, c).keys()) { const [l, col] = lugar(pos); lista.push(`${archivo}:${l}:${col}`); }
  }
  return lista.sort();
}

/**
 * HTML que manda el editor → código de plantilla. Acepta texto (con entidades), <strong>/<b>, <em>/<i>
 * y <br>, sin atributos y bien cerrados; null si trae cualquier otra cosa. Devuelve también el texto sin
 * formato (un salto cuenta como un espacio).
 */
export function htmlAPlantilla(html: string): { fuente: string; texto: string } | null {
  let fuente = '', texto = '';
  const abiertas: string[] = [];
  for (const parte of html.split(/(<[^<>]*>)/)) {
    if (!parte) continue;
    if (parte.startsWith('<')) {
      const m = /^<\s*(\/)?\s*([a-z]+)\s*(\/)?\s*>$/i.exec(parte);
      if (!m) return null;
      const etiqueta = ({ b: 'strong', i: 'em' } as Record<string, string>)[m[2].toLowerCase()] ?? m[2].toLowerCase();
      if (etiqueta === 'br') { if (m[1]) return null; fuente += '<br />'; texto += ' '; continue; }
      if ((etiqueta !== 'strong' && etiqueta !== 'em') || m[3]) return null;
      if (m[1]) { if (abiertas.pop() !== etiqueta) return null; fuente += `</${etiqueta}>`; }
      else { abiertas.push(etiqueta); fuente += `<${etiqueta}>`; }
      continue;
    }
    if (/[<>]/.test(parte)) return null;
    const t = decodificar(parte).replace(/[\r\n\t]+/g, ' ');
    fuente += escPlantilla(t.replace(/&/g, '&amp;'));
    texto += t;
  }
  if (abiertas.length) return null;
  return { fuente: fuente.replace(/<(strong|em)><\/\1>/g, ''), texto: plano(texto) };
}

const limpiar = (s: string) => s.replace(/[\r\n\t]+/g, ' ').replace(/ {2,}/g, ' ').trim();
export const NOMBRE_MEDIO = /^(?:marca\/fotos\/)?[A-Za-z0-9][A-Za-z0-9 ._()-]*(?:\/[A-Za-z0-9][A-Za-z0-9 ._()-]*)*$/;

/**
 * Aplica los cambios a los archivos del evento. Todo o nada: si hay errores o ambigüedades, `archivos`
 * vuelve vacío. `medios` son los nombres válidos para una foto nueva (del evento y "marca/fotos/…").
 */
export async function aplicarCambios(contenidos: Map<string, string>, textos: CambioTexto[], imagenes: CambioFoto[], medios: Set<string>, campanaActual?: string): Promise<ResultadoCambios> {
  const parse = await cargarParser();
  const lecturas = new Map<string, Lectura>();
  for (const [archivo, c] of contenidos) { const l = leerTramos(parse, archivo, c); if (l) lecturas.set(archivo, l); }
  const errores: ErrorCambio[] = [], ambiguos: Ambiguo[] = [], reemplazos: Reemplazo[] = [], porConfirmar: DatoPorConfirmar[] = [];
  let campana = campanaActual, campanaCambiada = false;

  // Si el mismo texto se editó dos veces (A → B y B → C), vale como A → C. Los que traen formato van aparte.
  const pendientes = textos.map((t, indice) => ({ ...t, indice, antes: limpiar(t.antes ?? ''), despues: limpiar(t.despues ?? '') })).filter(t => t.html === undefined);
  const conFormato = textos.map((t, indice) => ({ ...t, indice })).filter(t => typeof t.html === 'string');
  for (let i = pendientes.length - 1; i > 0; i--) {
    const previo = pendientes.slice(0, i).reverse().find(p => p.despues === pendientes[i].antes);
    if (previo) { previo.despues = pendientes[i].despues; previo.todas ||= pendientes[i].todas; previo.dato ??= pendientes[i].dato; pendientes.splice(i, 1); }
  }

  const resolver = (ocs: Ocurrencia[], c: { pista?: string; todas?: boolean }, indice: number, tipo: TipoCambio, noEsta: string): Ocurrencia[] | null => {
    if (!ocs.length) { errores.push({ indice, tipo, mensaje: noEsta }); return null; }
    if (ocs.length === 1 || c.todas) return ocs;
    const elegida = porPista(ocs, c.pista, contenidos, lecturas);
    if (elegida) return [elegida];
    ambiguos.push({ indice, tipo, ocurrencias: ocs.length });
    return null;
  };

  for (const t of pendientes) {
    if (!t.despues) { errores.push({ indice: t.indice, tipo: 'texto', mensaje: MENSAJES.vacio }); continue; }
    if (t.despues.length > MAX_TEXTO) { errores.push({ indice: t.indice, tipo: 'texto', mensaje: MENSAJES.largo }); continue; }
    if (!t.antes || t.antes === t.despues) continue;
    const encontradas = buscar(lecturas, contenidos, t.antes, () => null);
    // No está en el código, pero es el nombre del evento: se cambia en evento.json si se confirma.
    const nombre = !encontradas.length && campana !== undefined ? nuevoNombre(campana, t.antes, t.despues) : null;
    if (nombre !== null) {
      if (t.dato === 'campana') { campana = nombre; campanaCambiada = true; }
      else porConfirmar.push({ indice: t.indice, campo: 'campana', antes: limpiar(campana!), despues: nombre });
      continue;
    }
    const ocs = resolver(encontradas, t, t.indice, 'texto', MENSAJES.noEsta);
    for (const o of ocs ?? []) reemplazos.push(reemplazo(o, t.despues, contenidos.get(o.archivo)!, t.indice, 'texto'));
  }

  // Con formato: se reemplaza el contenido entero del elemento de la pista.
  const formatoDe = new Map<string, Map<number, ElementoConFormato>>();
  for (const t of conFormato) {
    const p = leerPista(t.pista, contenidos);
    if (p && !formatoDe.has(p.archivo) && p.archivo.endsWith('.astro')) formatoDe.set(p.archivo, elementosConFormato(parse, contenidos.get(p.archivo)!));
    const el = p ? formatoDe.get(p.archivo)?.get(p.posicion) : undefined;
    if (!p || !el) { errores.push({ indice: t.indice, tipo: 'texto', mensaje: MENSAJES.sinFormato }); continue; }
    if (plano(t.antes ?? '') && el.texto !== plano(t.antes)) { errores.push({ indice: t.indice, tipo: 'texto', mensaje: MENSAJES.cambioElCodigo }); continue; }
    const nuevo = htmlAPlantilla(t.html!);
    if (!nuevo) { errores.push({ indice: t.indice, tipo: 'texto', mensaje: MENSAJES.formatoNoPermitido }); continue; }
    if (!nuevo.texto) { errores.push({ indice: t.indice, tipo: 'texto', mensaje: MENSAJES.vacio }); continue; }
    if (nuevo.texto.length > MAX_TEXTO) { errores.push({ indice: t.indice, tipo: 'texto', mensaje: MENSAJES.largo }); continue; }
    reemplazos.push({ archivo: p.archivo, inicio: el.interior[0], fin: el.interior[1], texto: nuevo.fuente, indice: t.indice, tipo: 'texto' });
  }

  imagenes.forEach((f, indice) => {
    const antes = (f.antes ?? '').trim(), despues = (f.despues ?? '').trim();
    if (!antes || antes === despues) return;
    if (!NOMBRE_MEDIO.test(despues) || !medios.has(despues)) { errores.push({ indice, tipo: 'foto', mensaje: MENSAJES.fotoNoExiste(despues) }); return; }
    // Una foto es un string entero igual al src del <Imagen>; nunca un pedazo de otro texto.
    const ocs = resolver(buscar(lecturas, contenidos, antes, t => t.contexto !== 'plantilla' && t.valor === antes), f, indice, 'foto', MENSAJES.fotoNoEsta);
    for (const o of ocs ?? []) reemplazos.push({ archivo: o.archivo, inicio: o.tramo.inicio, fin: o.tramo.fin, texto: o.tramo.contexto === 'js' ? escJs(despues, o.tramo.comilla ?? "'") : despues, indice, tipo: 'foto' });
  });

  // Dos cambios sobre el mismo pedazo de código no se pueden aplicar juntos.
  const porArchivo = new Map<string, Reemplazo[]>();
  for (const r of reemplazos) (porArchivo.get(r.archivo) ?? porArchivo.set(r.archivo, []).get(r.archivo)!).push(r);
  for (const lista of porArchivo.values()) {
    lista.sort((x, y) => x.inicio - y.inicio);
    for (let i = 1; i < lista.length; i++) if (lista[i].inicio < lista[i - 1].fin && lista[i].indice !== lista[i - 1].indice)
      errores.push({ indice: lista[i].indice, tipo: lista[i].tipo, mensaje: MENSAJES.choque });
  }

  const archivos = new Map<string, string>();
  if (errores.length || ambiguos.length || porConfirmar.length) return { archivos, errores, ambiguos, porConfirmar };
  for (const [archivo, lista] of porArchivo) {
    let c = contenidos.get(archivo)!;
    for (const r of [...lista].sort((x, y) => y.inicio - x.inicio)) c = c.slice(0, r.inicio) + r.texto + c.slice(r.fin);
    archivos.set(archivo, c);
  }
  return { archivos, errores, ambiguos, porConfirmar, ...(campanaCambiada ? { campana } : {}) };
}
