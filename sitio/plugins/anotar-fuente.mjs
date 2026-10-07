// Marca de origen para el editor visual (specs/fase-4-editor-visual.md): a cada elemento HTML de los
// .astro del evento le agrega data-rn-src="<archivo relativo a la carpeta del evento>:<línea>:<columna>".
// Corre en `load` (Astro compila en `transform`), así el compilador ya recibe el código marcado.
// `exportar` quita las marcas de la salida; sitio/dist/<evento>/ las conserva para el editor.
import { readFileSync } from 'node:fs';
import path from 'node:path';
import { parse } from '@astrojs/compiler-rs';

/** Etiquetas que no se marcan: no se ven o no aceptan atributos extra. */
const SIN_MARCA = new Set(['style', 'script', 'slot', 'template', 'title', 'meta', 'link', 'base', 'head', 'html', 'body', 'noscript']);

/** Línea y columna (desde 1) de cada posición; las posiciones del parser son en caracteres. */
function posiciones(fuente) {
  const inicios = [0];
  for (let i = 0; i < fuente.length; i++) if (fuente[i] === '\n') inicios.push(i + 1);
  return pos => {
    let a = 0, b = inicios.length - 1;
    while (a < b) { const m = (a + b + 1) >> 1; if (inicios[m] <= pos) a = m; else b = m - 1; }
    return [a + 1, pos - inicios[a] + 1];
  };
}

/** Devuelve la fuente con las marcas, o null si no hay nada que marcar o no se pudo leer. */
export function anotar(fuente, archivo) {
  let ast;
  try { ast = parse(fuente).ast; } catch { return null; }
  if (!ast?.body) return null;
  const lugar = posiciones(fuente);
  const cortes = [];
  const visitar = nodo => {
    if (!nodo || typeof nodo !== 'object') return;
    if (Array.isArray(nodo)) { for (const n of nodo) visitar(n); return; }
    if (nodo.type === 'JSXElement') {
      const abre = nodo.openingElement;
      const nombre = abre?.name;
      if (nombre?.type === 'JSXIdentifier' && /^[a-z]/.test(nombre.name) && !SIN_MARCA.has(nombre.name)
        && !abre.attributes?.some(x => x.name?.name === 'data-rn-src')) {
        const [linea, columna] = lugar(abre.start);
        cortes.push({ en: nombre.end, texto: ` data-rn-src="${archivo}:${linea}:${columna}"` });
      }
    }
    for (const [k, v] of Object.entries(nodo)) if (k !== 'parent' && v && typeof v === 'object') visitar(v);
  };
  visitar(ast.body);
  if (!cortes.length) return null;
  cortes.sort((a, b) => b.en - a.en);
  let salida = fuente;
  for (const c of cortes) salida = salida.slice(0, c.en) + c.texto + salida.slice(c.en);
  return salida;
}

/** Plugin de Vite: solo toca los .astro dentro de `carpeta` (src/eventos/<EVENTO>/). */
export function anotarFuente({ carpeta }) {
  const raiz = path.resolve(carpeta) + path.sep;
  return {
    name: 'rn:anotar-fuente',
    enforce: 'pre',
    load(id) {
      if (id.includes('?') || !id.endsWith('.astro')) return null;
      const archivo = path.resolve(id);
      if (!archivo.startsWith(raiz)) return null;
      const fuente = readFileSync(archivo, 'utf8');
      const marcada = anotar(fuente, path.relative(raiz, archivo).split(path.sep).join('/'));
      return marcada ?? fuente;
    },
  };
}
