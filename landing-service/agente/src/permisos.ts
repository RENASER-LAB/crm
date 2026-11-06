/**
 * Qué puede hacer el agente diseñador. Función pura: se prueba sola.
 * Con Codex no hay un permiso por herramienta: guardia.ts usa decidir('Write', …) al final de la sesión para
 * deshacer las escrituras prohibidas, y la regla de Bash queda como referencia (el sandbox de Codex manda;
 * el máximo de revisiones lo aplica revisar/cli.ts).
 *
 * - Escribir y editar: solo dentro de sitio/src/eventos/<id>/, salvo evento.json y cuestionario.json
 *   (esos los escribe el código a partir del brief) y ajustes.json (lo escribe el editor visual del panel).
 * - Leer y buscar: dentro del repositorio, salvo secretos (.env) y node_modules.
 * - Bash: solo `npm run exportar|revisar|capturar -- <id>` y los scripts locales de la skill de diseño.
 *   La revisión se puede correr como mucho MAX_REVISIONES veces por sesión (cada ronda cuesta turnos y capturas).
 * - Todo lo demás (web, subagentes, otras herramientas) se niega con un motivo.
 */
import path from 'node:path';
import { dentroDe } from './rutas.ts';

export interface ContextoPermisos {
  /** Raíz del repositorio. */
  raiz: string;
  /** Carpeta sitio/ (cwd de la sesión). */
  sitio: string;
  /** Id del evento que se está diseñando. */
  id: string;
}

export type Decision =
  | { behavior: 'allow'; updatedInput: Record<string, unknown> }
  | { behavior: 'deny'; message: string };

export interface Registro {
  /** Veces que el agente corrió la revisión. */
  revisiones: number;
  denegaciones: string[];
  /** Archivos que escribió o editó (para saber si un diseño cortado alcanzó a hacer algo). */
  escrituras?: number;
}

/** Veces que el agente puede correr `npm run revisar` en una sesión. Al final, generar() la corre una vez más. */
export const MAX_REVISIONES = 4;

const permitir = (input: Record<string, unknown>): Decision => ({ behavior: 'allow', updatedInput: input });
const negar = (message: string): Decision => ({ behavior: 'deny', message });

const ESCRIBEN = new Set(['Write', 'Edit', 'MultiEdit', 'NotebookEdit']);
const LEEN = new Set(['Read', 'Glob', 'Grep', 'LS']);
const INOFENSIVAS = new Set(['TodoWrite', 'Skill']);
const META = /[;&|`$<>(){}\\\n\r*?!#~]/;

const rutaDe = (input: Record<string, unknown>) =>
  (input.file_path ?? input.notebook_path ?? input.path ?? '') as string;

export function decidir(herramienta: string, input: Record<string, unknown>, ctx: ContextoPermisos, reg?: Registro): Decision {
  let d = decidirSinRegistro(herramienta, input, ctx);
  const esRevision = herramienta === 'Bash' && /^npm run revisar\b/.test(String(input.command ?? '').trim());
  if (reg && esRevision && d.behavior === 'allow' && reg.revisiones >= MAX_REVISIONES)
    d = negar(`Ya corriste la revisión ${MAX_REVISIONES} veces, el máximo. Cierra con tu resumen: el sistema la corre una vez más al final.`);
  if (reg) {
    if (d.behavior === 'deny') reg.denegaciones.push(`${herramienta}: ${d.message}`);
    else if (esRevision) reg.revisiones++;
    else if (ESCRIBEN.has(herramienta)) reg.escrituras = (reg.escrituras ?? 0) + 1;
  }
  return d;
}

function decidirSinRegistro(herramienta: string, input: Record<string, unknown>, ctx: ContextoPermisos): Decision {
  const carpetaEvento = path.join(ctx.sitio, 'src/eventos', ctx.id);

  if (ESCRIBEN.has(herramienta)) {
    const r = rutaDe(input);
    if (!r) return negar('Falta la ruta del archivo.');
    const abs = path.resolve(ctx.sitio, r);
    if (!dentroDe(carpetaEvento, abs))
      return negar(`Solo puedes escribir dentro de src/eventos/${ctx.id}/. El kit (src/kit/) y el resto del sitio son fijos.`);
    const base = path.basename(abs);
    if (base === 'evento.json' || base === 'cuestionario.json')
      return negar(`${base} lo escribe el código a partir del brief: los datos del evento no se tocan.`);
    if (path.relative(carpetaEvento, abs) === 'ajustes.json')
      return negar('ajustes.json son los ajustes a mano del equipo (editor visual): no se tocan. Si un pedido los contradice, dilo en tu resumen.');
    return permitir(input);
  }

  if (LEEN.has(herramienta)) {
    const r = rutaDe(input);
    const abs = r ? path.resolve(ctx.sitio, r) : ctx.sitio;
    if (!dentroDe(ctx.raiz, abs)) return negar('Solo puedes leer dentro del repositorio.');
    if (/(^|[\\/])\.env(\.|$)/.test(abs) || /(^|[\\/])\.env$/.test(abs)) return negar('Los archivos .env tienen claves: no se leen.');
    if (abs.split(path.sep).includes('node_modules') && herramienta !== 'Read') return negar('No busques dentro de node_modules.');
    return permitir(input);
  }

  if (INOFENSIVAS.has(herramienta)) {
    if (herramienta === 'Skill' && input.skill && !String(input.skill).startsWith('impeccable'))
      return negar('Solo está disponible la skill de diseño "impeccable".');
    return permitir(input);
  }

  if (herramienta === 'Bash') {
    const cmd = String(input.command ?? '').trim();
    if (!cmd) return negar('Comando vacío.');
    if (META.test(cmd)) return negar('No se permiten tuberías, redirecciones, comodines ni varios comandos juntos.');
    const id = ctx.id.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    const npm = new RegExp(`^npm run (exportar|revisar|capturar) -- ${id}( --(pixel (stub|real)|base /[a-z0-9/_-]*|registro-url https?://[^\\s]+|solo [a-z0-9,-]+))*$`);
    if (npm.test(cmd)) return permitir(input);
    const skill = /^node (\S*\.claude\/skills\/impeccable\/scripts\/[a-z0-9-]+\.mjs)( [^\s]+)*$/.exec(cmd);
    if (skill) {
      const script = path.resolve(ctx.sitio, skill[1]);
      if (dentroDe(path.join(ctx.raiz, '.claude/skills/impeccable/scripts'), script)) return permitir(input);
    }
    return negar(`Solo puedes correr: npm run exportar -- ${ctx.id}, npm run revisar -- ${ctx.id} o npm run capturar -- ${ctx.id}.`);
  }

  if (herramienta === 'WebFetch' || herramienta === 'WebSearch') return negar('Sin internet: las referencias ya están capturadas en trabajo/.');
  if (herramienta === 'Task' || herramienta === 'Agent') return negar('No se lanzan subagentes en esta sesión.');
  return negar(`La herramienta ${herramienta} no está disponible en esta sesión.`);
}
