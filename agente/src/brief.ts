import fs from 'node:fs';
import path from 'node:path';
import {
  Brief, Cuestionario, Marca, erroresBrief, eventoDesdeBrief, seccionesPosibles, validarContraMarca,
  SECCIONES_CORTA, type Evento, type SeccionId,
} from '@rn/contratos';
import { escribirJson, leerJson, rutas } from './rutas.ts';

export class ErrorBrief extends Error {
  constructor(public errores: string[]) { super(`El brief tiene ${errores.length} error(es): ${errores.join('; ')}`); }
}

export interface Preparado {
  brief: Brief;
  marca: Marca;
  evento: Evento;
  /** null en modo corto: el kit usa cuestionarioCorto(). */
  cuestionario: Cuestionario | null;
  /** Secciones por página: la principal y cada variante. */
  secciones: Record<string, SeccionId[]>;
  avisos: string[];
}

const mensajeZod = (e: { issues: { path: (string | number)[]; message: string }[] }) =>
  e.issues.map(i => `${i.path.join('.') || 'brief'}: ${i.message}`);

export function cargarMarca(): Marca {
  const r = rutas('x');
  const res = Marca.safeParse(leerJson(r.marcaJson));
  if (!res.success) throw new ErrorBrief(mensajeZod(res.error).map(m => `marca.json ${m}`));
  return res.data;
}

/** Plantilla por ruta (relativa a la raíz del repo o absoluta) u objeto. */
export function resolverCuestionario(b: Brief): Cuestionario | null {
  if (b.registro.modo !== 'cuestionario') return null;
  const c = b.registro.cuestionario;
  const crudo = typeof c === 'string' ? leerJson(path.isAbsolute(c) ? c : path.join(rutas(b.evento).raiz, c)) : c;
  const res = Cuestionario.safeParse(crudo);
  if (!res.success) throw new ErrorBrief(mensajeZod(res.error).map(m => `cuestionario ${m}`));
  return res.data;
}

export interface OpcionesPreparar {
  ahora?: number;
  esCambio?: boolean;
  /** Reintento de una creación que no terminó: el evento puede existir a medias. */
  retomar?: boolean;
}

/** Valida el brief contra los esquemas, la marca y el estado del sitio. Lanza ErrorBrief. */
export function prepararBrief(entrada: unknown, op: OpcionesPreparar = {}): Preparado {
  const res = Brief.safeParse(entrada);
  if (!res.success) throw new ErrorBrief(mensajeZod(res.error));
  const brief = res.data;
  const marca = cargarMarca();
  const errores = [...erroresBrief(brief, op.ahora), ...validarContraMarca(eventoDesdeBriefSeguro(brief), marca)];
  const r = rutas(brief.evento);
  const existe = fs.existsSync(path.join(r.evento, 'landing/Landing.astro'));
  if (existe && !op.esCambio && !op.retomar) errores.push(`Ya existe un evento "${brief.evento}". Usa otro nombre o pide cambios.`);
  if (!existe && op.esCambio) errores.push(`No existe el evento "${brief.evento}" para pedirle cambios.`);
  let cuestionario: Cuestionario | null = null;
  try { cuestionario = resolverCuestionario(brief); } catch (e) { errores.push(...(e instanceof ErrorBrief ? e.errores : [String(e)])); }
  if (errores.length) throw new ErrorBrief(errores);

  const { secciones: principal, avisos } = seccionesPosibles(brief, marca);
  const secciones: Record<string, SeccionId[]> = { landing: principal };
  for (const v of brief.variantes.slice(1)) secciones[v] = v === 'corta' ? SECCIONES_CORTA.filter(s => principal.includes(s)) : principal;
  return { brief, marca, evento: eventoDesdeBrief(brief), cuestionario, secciones, avisos };
}

function eventoDesdeBriefSeguro(b: Brief): Evento {
  try { return eventoDesdeBrief(b); } catch (e) {
    const issues = (e as { issues?: { path: (string | number)[]; message: string }[] }).issues;
    throw new ErrorBrief(issues ? mensajeZod({ issues }) : [String(e)]);
  }
}

/** evento.json y registro/cuestionario.json: los datos que la IA no toca. */
export function escribirDatos(p: Preparado) {
  const r = rutas(p.brief.evento);
  escribirJson(path.join(r.evento, 'evento.json'), p.evento);
  const fc = path.join(r.evento, 'registro/cuestionario.json');
  if (p.cuestionario) escribirJson(fc, p.cuestionario);
  else if (fs.existsSync(fc)) fs.rmSync(fc);
}
