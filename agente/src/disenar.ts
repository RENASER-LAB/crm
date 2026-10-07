/** Sesión del Claude Agent SDK que diseña las páginas del evento. */
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { query, type Options, type SDKMessage } from '@anthropic-ai/claude-agent-sdk';
import { decidir, type Registro } from './permisos.ts';
import { rutas } from './rutas.ts';
import { costoUsd, sumarTokens, tokensDeUso, tokensVacios, type Tokens, type UsoApi } from './costo.ts';

export const MODELO = 'claude-opus-5-5';
export const SKILL = 'impeccable';

/** Cuánto razona el modelo. El razonamiento se cobra como salida, así que más alto es más caro. */
export const ESFUERZOS = ['low', 'medium', 'high', 'xhigh', 'max'] as const;
export type Esfuerzo = (typeof ESFUERZOS)[number];
export const esfuerzo = (valor = process.env.ESFUERZO): Esfuerzo =>
  (ESFUERZOS as readonly string[]).includes(valor ?? '') ? (valor as Esfuerzo) : 'medium';

export const promptSistema = () => fs.readFileSync(path.join(path.dirname(fileURLToPath(import.meta.url)), 'prompt-sistema.md'), 'utf8');

/** Opciones de query(): ver specs/fase-2-agente-disenador.md §3. */
export function opcionesSesion(id: string, presupuestoUsd: number, reg: Registro, abortController?: AbortController): Options {
  const r = rutas(id);
  return {
    model: MODELO,
    effort: esfuerzo(),
    cwd: r.sitio,
    additionalDirectories: [r.trabajo, r.marca, r.contratos],
    // Herramientas disponibles. Ninguna va en allowedTools: así toda escritura y todo Bash pasan por canUseTool.
    tools: ['Read', 'Write', 'Edit', 'Glob', 'Grep', 'Bash'],
    disallowedTools: ['WebFetch', 'WebSearch', 'Task'],
    canUseTool: async (herramienta, input) => decidir(herramienta, input, { raiz: r.raiz, sitio: r.sitio, id }, reg),
    permissionMode: 'default',
    skills: [SKILL],
    settingSources: ['project'],
    systemPrompt: { type: 'preset', preset: 'claude_code', append: promptSistema() },
    maxTurns: 80,
    maxBudgetUsd: presupuestoUsd,
    ...(abortController ? { abortController } : {}),
  };
}

export interface ResultadoDiseno {
  ok: boolean;
  /** En palabras simples. */
  mensaje: string;
  turnos: number;
  revisiones: number;
  tokens: Tokens;
  costo_usd: number;
  /** Estimación del propio SDK, para comparar. */
  costo_sdk_usd: number;
  skillCargada: boolean;
  denegaciones: string[];
  resumen: string;
}

type Consulta = (p: { prompt: string; options: Options }) => AsyncIterable<SDKMessage>;

export interface OpcionesDiseno {
  id: string;
  prompt: string;
  presupuestoUsd: number;
  signal?: AbortSignal;
  alProgreso?: (texto: string) => void;
  /** Para pruebas: reemplaza query() del SDK. */
  consulta?: Consulta;
}

const describirHerramienta = (nombre: string, input: Record<string, unknown>) => {
  const f = String(input.file_path ?? '').split('/src/eventos/')[1];
  if (nombre === 'Write') return `Escribiendo ${f ?? 'un archivo'}`;
  if (nombre === 'Edit') return `Ajustando ${f ?? 'un archivo'}`;
  if (nombre === 'Bash') return /revisar/.test(String(input.command)) ? 'Revisando que todo funcione' : /exportar/.test(String(input.command)) ? 'Compilando las páginas' : 'Corriendo un comando';
  if (nombre === 'Read' && /capturas|referencias|mosaico/.test(String(input.file_path))) return 'Mirando capturas';
  return null;
};

export async function disenar(o: OpcionesDiseno): Promise<ResultadoDiseno> {
  const reg: Registro = { revisiones: 0, denegaciones: [] };
  const ac = new AbortController();
  o.signal?.addEventListener('abort', () => ac.abort(), { once: true });
  const consulta: Consulta = o.consulta ?? (p => query(p));
  const vistos = new Set<string>();
  let tokens = tokensVacios(), turnos = 0, costoSdk = 0, skillCargada = false, ok = false, resumen = '';
  let mensaje = 'La sesión de diseño terminó sin resultado.';
  try {
    for await (const m of consulta({ prompt: o.prompt, options: opcionesSesion(o.id, o.presupuestoUsd, reg, ac) })) {
      if (m.type === 'system' && m.subtype === 'init') {
        skillCargada = (m.skills ?? []).some(s => s === SKILL || s.endsWith(`:${SKILL}`));
        if (!skillCargada) o.alProgreso?.('Aviso: la skill de diseño no se cargó en la sesión.');
      } else if (m.type === 'assistant') {
        const id = m.message.id;
        if (id && !vistos.has(id)) { vistos.add(id); tokens = sumarTokens(tokens, tokensDeUso(m.message.usage as UsoApi)); }
        for (const b of m.message.content ?? []) {
          if (b.type === 'tool_use') { const t = describirHerramienta(b.name, b.input as Record<string, unknown>); if (t) o.alProgreso?.(t); }
        }
      } else if (m.type === 'result') {
        turnos = m.num_turns;
        costoSdk = m.total_cost_usd ?? 0;
        if (m.usage) tokens = tokensDeUso(m.usage as UsoApi);
        if (m.subtype === 'success' && !m.is_error) { ok = true; resumen = m.result; mensaje = 'Diseño terminado.'; }
        else if (m.subtype === 'error_max_budget_usd') mensaje = `Se llegó al tope de ${o.presupuestoUsd} USD antes de terminar.`;
        else if (m.subtype === 'error_max_turns') mensaje = 'El diseño se quedó sin turnos antes de terminar.';
        else mensaje = `La sesión de diseño falló: ${('errors' in m && m.errors?.[0]) || 'error desconocido'}.`;
      }
    }
  } catch (e) {
    mensaje = o.signal?.aborted ? 'Se canceló el diseño.' : `No se pudo correr el diseño: ${(e as Error).message.split('\n')[0]}`;
    ok = false;
  }
  return { ok, mensaje, turnos, revisiones: reg.revisiones, tokens, costo_usd: costoUsd(tokens), costo_sdk_usd: costoSdk, skillCargada, denegaciones: reg.denegaciones, resumen };
}
