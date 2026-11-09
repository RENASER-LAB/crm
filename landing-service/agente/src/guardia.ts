/**
 * Guardia de archivos de la sesión de diseño.
 *
 * Codex no pregunta antes de cada escritura (no hay un `canUseTool` como en el SDK de Claude): su sandbox
 * deja escribir en el sitio entero, en trabajo/<id>/ y en salida/. Por eso se saca una foto de los archivos
 * antes de la sesión y, al terminar, se deshace todo lo que permisos.ts no permite (el kit, otros eventos,
 * evento.json, cuestionario.json, ajustes.json...). También cuenta lo que el agente escribió en su carpeta.
 */
import fs from 'node:fs';
import path from 'node:path';
import { decidir } from './permisos.ts';
import { dentroDe, rutas } from './rutas.ts';

/** Carpetas que no se miran: dependencias, compilaciones y cachés. */
const SALTAR = new Set(['node_modules', 'dist', '.astro', '.vite', '.git', '.cache']);
/** Hasta este tamaño se guarda el contenido para poder restaurarlo. */
const MAX_CONTENIDO = 2 * 1024 * 1024;
/**
 * En los otros eventos solo se copian los archivos de texto: sus fotos y videos son muchos y pesados (la memoria
 * del contenedor es poca). Si el agente los cambiara, se avisa sin poder deshacerlo.
 */
const TEXTO = /\.(astro|css|json|ts|js|mjs|md|html|svg|txt)$/i;

interface Entrada { tam: number; mtime: number; contenido?: Buffer }
export interface Foto { raices: string[]; archivos: Map<string, Entrada>; carpetaEvento: string }

function recorrer(dir: string, alVer: (f: string, st: fs.Stats) => void) {
  let lista: fs.Dirent[];
  try { lista = fs.readdirSync(dir, { withFileTypes: true }); } catch { return; }
  for (const d of lista) {
    if (SALTAR.has(d.name)) continue;
    const f = path.join(dir, d.name);
    if (d.isDirectory()) recorrer(f, alVer);
    else if (d.isFile()) { try { alVer(f, fs.statSync(f)); } catch { /* se borró mientras tanto */ } }
  }
}

/**
 * Lo que se vigila: el sitio, el contrato, el código del agente y del panel, y la skill.
 * No se vigila marca/: el panel la puede cambiar mientras se diseña (y el sandbox no deja escribirla).
 */
export const raicesVigiladas = (id: string) => {
  const r = rutas(id);
  return [r.sitio, r.contratos, path.join(r.raiz, 'agente'), path.join(r.raiz, 'panel'), path.join(r.raiz, '.claude')];
};

/**
 * Datos de otros eventos que el panel puede escribir mientras corre la sesión (Datos del evento, editor
 * visual): no se tocan, para no deshacer lo que hizo el equipo.
 */
const DATOS_PANEL = new Set(['evento.json', 'cuestionario.json', 'ajustes.json']);
const delPanel = (id: string, f: string) => {
  const r = rutas(id);
  return dentroDe(r.eventos, f) && !dentroDe(r.evento, f) && DATOS_PANEL.has(path.basename(f));
};

export function fotografiar(id: string, raices = raicesVigiladas(id)): Foto {
  const r = rutas(id);
  const archivos = new Map<string, Entrada>();
  for (const raiz of raices) recorrer(raiz, (f, st) => {
    // Lo que el agente puede tocar no hace falta guardarlo: solo se compara para contar escrituras.
    const libre = (dentroDe(r.evento, f) && permitido(id, f)) || delPanel(id, f);
    const copiar = !libre && st.size <= MAX_CONTENIDO && (!dentroDe(r.eventos, f) || TEXTO.test(f));
    archivos.set(f, { tam: st.size, mtime: st.mtimeMs, ...(copiar ? { contenido: fs.readFileSync(f) } : {}) });
  });
  return { raices, archivos, carpetaEvento: r.evento };
}

const permitido = (id: string, f: string) => {
  const r = rutas(id);
  return decidir('Write', { file_path: f }, { raiz: r.raiz, sitio: r.sitio, id }).behavior === 'allow';
};

const cambio = (a: Entrada, st: fs.Stats, f: string) =>
  a.tam !== st.size || a.mtime !== st.mtimeMs ? (a.contenido ? !a.contenido.equals(fs.readFileSync(f)) : true) : false;

export interface ResultadoGuardia {
  /** Archivos de la carpeta del evento que el agente creó o cambió (y puede tocar). */
  escrituras: number;
  /** Lo que se deshizo, con la ruta relativa a la raíz. */
  revertidos: string[];
  /** Cambios que no se pudieron deshacer (archivos grandes sin copia). */
  sinRevertir: string[];
}

/** Compara con la foto y deshace lo que el agente no podía tocar. */
export function revisarGuardia(id: string, foto: Foto): ResultadoGuardia {
  const r = rutas(id);
  const rel = (f: string) => path.relative(r.raiz, f);
  const res: ResultadoGuardia = { escrituras: 0, revertidos: [], sinRevertir: [] };
  const vistos = new Set<string>();
  for (const raiz of foto.raices) recorrer(raiz, (f, st) => {
    vistos.add(f);
    const antes = foto.archivos.get(f);
    if (delPanel(id, f) || (antes && !cambio(antes, st, f))) return;
    if (dentroDe(r.evento, f) && permitido(id, f)) { res.escrituras++; return; }
    if (!antes) { fs.rmSync(f, { force: true }); res.revertidos.push(`${rel(f)} (nuevo, se borró)`); }
    else if (antes.contenido) { fs.writeFileSync(f, antes.contenido); res.revertidos.push(rel(f)); }
    else res.sinRevertir.push(rel(f));
  });
  for (const [f, antes] of foto.archivos) {
    if (vistos.has(f) || delPanel(id, f) || (dentroDe(r.evento, f) && permitido(id, f))) continue;
    if (antes.contenido) { fs.mkdirSync(path.dirname(f), { recursive: true }); fs.writeFileSync(f, antes.contenido); res.revertidos.push(`${rel(f)} (borrado, se restauró)`); }
    else res.sinRevertir.push(`${rel(f)} (borrado)`);
  }
  return res;
}
