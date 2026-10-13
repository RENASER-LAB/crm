/**
 * El evento anterior más parecido, para que el agente no arranque de cero:
 * - con el mismo molde, se copia su diseño a la carpeta nueva y el agente solo lo adapta;
 * - si no, se le muestra como ejemplo de uso del kit en las mismas secciones (el diseño va distinto).
 * Solo cuentan los eventos con brief y cuya última revisión pasó.
 */
import fs from 'node:fs';
import path from 'node:path';
import type { Brief, SeccionId } from '@rn/contratos';
import { leerJson, rutas } from './rutas.ts';

export interface Parecido {
  evento: string;
  /** Mismo molde ("Que se parezca a esta") que el evento nuevo. */
  mismoMolde: boolean;
  /** Secciones de la landing principal que tienen los dos. */
  comunes: SeccionId[];
  puntaje: number;
}

/** host + ruta, sin www, sin barra final ni query: "open.cruip.com/". */
export function normalizarUrl(u: string): string {
  try { const x = new URL(u); return `${x.host.replace(/^www\./, '')}${x.pathname.replace(/\/+$/, '')}`.toLowerCase(); } catch { return u.trim().toLowerCase(); }
}

const moldeDe = (b: Pick<Brief, 'referencias'>) => {
  const m = (b.referencias ?? []).find(r => typeof r === 'object' && r.modo === 'modelo');
  return m && typeof m === 'object' ? normalizarUrl(m.url) : null;
};

export function eventoParecido(brief: Brief, secciones: Record<string, SeccionId[]>): Parecido | null {
  const r = rutas(brief.evento);
  if (!fs.existsSync(r.eventos)) return null;
  const molde = moldeDe(brief);
  const propias = new Set(secciones.landing ?? []);
  let mejor: (Parecido & { fecha: number }) | null = null;
  for (const d of fs.readdirSync(r.eventos, { withFileTypes: true })) {
    if (!d.isDirectory() || d.name === brief.evento || d.name.startsWith('_')) continue;
    const c = rutas(d.name);
    const landing = path.join(c.evento, 'landing/Landing.astro');
    if (!fs.existsSync(landing)) continue;
    let otro: Brief, revision: { ok?: boolean }, secs: Record<string, SeccionId[]>;
    try {
      otro = leerJson<Brief>(path.join(c.trabajo, 'brief.json'));
      revision = leerJson(path.join(c.trabajo, 'revision.json'));
      secs = leerJson(path.join(c.trabajo, 'secciones.json'));
    } catch { continue; }
    if (revision.ok !== true) continue;
    const suyas = new Set(secs.landing ?? []);
    const comunes = [...propias].filter(s => suyas.has(s));
    const union = new Set([...propias, ...suyas]).size || 1;
    const mismoMolde = !!molde && moldeDe(otro) === molde;
    const puntaje = (mismoMolde ? 100 : 0) + (comunes.length / union) * 10 + (otro.registro.modo === brief.registro.modo ? 3 : 0)
      + (JSON.stringify(otro.variantes) === JSON.stringify(brief.variantes) ? 2 : 0);
    const fecha = fs.statSync(landing).mtimeMs;
    if (!mejor || puntaje > mejor.puntaje || (puntaje === mejor.puntaje && fecha > mejor.fecha))
      mejor = { evento: d.name, mismoMolde, comunes, puntaje: Math.round(puntaje * 100) / 100, fecha };
  }
  if (!mejor) return null;
  const { fecha: _f, ...p } = mejor;
  return p;
}

/**
 * Copia el diseño de `origen` a la carpeta del evento nuevo, sin sus datos (evento.json, cuestionario),
 * sin sus fotos ni sus ajustes a mano, y sin las páginas que el brief nuevo no tiene. Las fuentes que ya
 * están no se pisan. Devuelve los archivos copiados (relativos a la carpeta del evento).
 */
export function copiarDiseno(origen: string, brief: Brief): string[] {
  const de = rutas(origen).evento, a = rutas(brief.evento).evento;
  let variantesOrigen: string[] = [];
  try { variantesOrigen = leerJson<Brief>(path.join(rutas(origen).trabajo, 'brief.json')).variantes.slice(1); } catch { /* sin brief */ }
  const sobran = new Set(variantesOrigen.filter(v => !brief.variantes.includes(v)));
  const copiados: string[] = [];
  const recorrer = (rel: string) => {
    for (const e of fs.readdirSync(path.join(de, rel), { withFileTypes: true })) {
      const r = rel ? `${rel}/${e.name}` : e.name;
      if (['evento.json', 'ajustes.json', 'medios', 'registro/cuestionario.json'].includes(r) || sobran.has(r)) continue;
      if (r === 'registro' && brief.registro.modo !== 'cuestionario') continue;
      if (e.isDirectory()) { recorrer(r); continue; }
      if (!e.isFile()) continue;
      const destino = path.join(a, r);
      if (r.startsWith('fuentes/') && fs.existsSync(destino)) continue;
      fs.mkdirSync(path.dirname(destino), { recursive: true });
      fs.copyFileSync(path.join(de, r), destino);
      copiados.push(r);
    }
  };
  recorrer('');
  return copiados.sort();
}
