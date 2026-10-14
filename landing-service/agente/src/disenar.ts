/** Sesión del Claude Agent SDK que diseña las páginas del evento. */
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { query, type Options, type SDKAssistantMessageError, type SDKMessage } from '@anthropic-ai/claude-agent-sdk';
import type { CausaCorte } from '@rn/contratos';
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

/** Tope de turnos de la sesión (MAX_TURNOS). Cada turno vuelve a leer todo el contexto, así que pesa en el costo. */
export const maxTurnos = (valor = process.env.MAX_TURNOS) => {
  const n = Number(valor);
  return Number.isInteger(n) && n >= 10 && n <= 200 ? n : 40;
};

/** Secciones de KIT.md que el agente no necesita (son de coordinación, del panel o del editor). */
const KIT_SIN = ['Quién toca qué', 'Modos de generación del panel', 'Editor visual'];

/** KIT.md sin las secciones que no usa el agente. */
export function kitParaAgente(texto: string): string {
  return texto.split(/\n(?=## )/).filter(b => !KIT_SIN.some(t => b.startsWith(`## ${t}`))).join('\n').trim();
}

/**
 * Instrucciones fijas de la sesión: prompt-sistema.md, el contrato del kit y el contexto de la marca
 * (marca/PRODUCT.md y marca/DESIGN.md). Van ya leídos para que el agente no gaste turnos abriéndolos.
 */
export function promptSistema(): string {
  const r = rutas('x');
  const leer = (f: string) => { try { return fs.readFileSync(f, 'utf8').trim(); } catch { return null; } };
  const partes = [fs.readFileSync(path.join(path.dirname(fileURLToPath(import.meta.url)), 'prompt-sistema.md'), 'utf8').trim()];
  const kit = leer(path.join(r.contratos, 'KIT.md'));
  if (kit) partes.push(`# Contrato del kit (contratos/KIT.md, ya leído: no lo abras)\n\n${kitParaAgente(kit).replace(/^# .*\n+/, '')}`);
  for (const [archivo, titulo] of [['PRODUCT.md', 'Producto'], ['DESIGN.md', 'Diseño de la marca']]) {
    const t = leer(path.join(r.marca, archivo));
    if (t) partes.push(`# ${titulo} (marca/${archivo}, ya leído: no lo abras)\n\n${t}`);
  }
  return partes.join('\n\n---\n\n') + '\n';
}

/** Errores de la API de Anthropic, en palabras simples. */
const ERRORES_API: Partial<Record<SDKAssistantMessageError, { causa: CausaCorte; mensaje: string }>> = {
  billing_error: { causa: 'sin_saldo', mensaje: 'Sin saldo en Anthropic: la cuenta se quedó sin créditos. Recarga en console.anthropic.com (Billing) y toca «Intentar de nuevo»: se sigue desde donde quedó.' },
  authentication_failed: { causa: 'clave', mensaje: 'La clave de Anthropic no funciona: revisa ANTHROPIC_API_KEY en el .env del servidor.' },
  account_on_hold: { causa: 'clave', mensaje: 'La cuenta de Anthropic está suspendida: revísala en console.anthropic.com.' },
  oauth_org_not_allowed: { causa: 'clave', mensaje: 'Esta cuenta de Anthropic no tiene permiso para usar la API: revisa la clave del .env.' },
  model_not_found: { causa: 'clave', mensaje: `El modelo ${MODELO} no está disponible para esta cuenta de Anthropic.` },
  rate_limit: { causa: 'saturado', mensaje: 'Anthropic frenó las llamadas por el límite de uso de la cuenta. Espera unos minutos y toca «Intentar de nuevo».' },
  overloaded: { causa: 'saturado', mensaje: 'Anthropic está saturado en este momento. Espera unos minutos y toca «Intentar de nuevo».' },
  server_error: { causa: 'saturado', mensaje: 'Anthropic tuvo un error de su lado. Espera unos minutos y toca «Intentar de nuevo».' },
};

/** Lo mismo, a partir del texto de un error (cuando el SDK no trae el tipo). */
export function errorDeTexto(texto: string): { causa: CausaCorte; mensaje: string } | null {
  if (/credit balance|insufficient.?(credit|fund)|billing/i.test(texto)) return ERRORES_API.billing_error!;
  if (/authentication|invalid.{0,10}api.?key|x-api-key|\b401\b/i.test(texto)) return ERRORES_API.authentication_failed!;
  if (/rate.?limit|\b429\b/i.test(texto)) return ERRORES_API.rate_limit!;
  if (/overloaded|\b529\b/i.test(texto)) return ERRORES_API.overloaded!;
  return null;
}
export const errorDeApi = (e: SDKAssistantMessageError | undefined) => (e ? ERRORES_API[e] ?? null : null);

/** Opciones de query(): ver specs/fase-2-agente-disenador.md §3. */
export function opcionesSesion(id: string, presupuestoUsd: number, reg: Registro, abortController?: AbortController): Options {
  const r = rutas(id);
  return {
    model: MODELO,
    effort: esfuerzo(),
    // La skill de diseño busca PRODUCT.md y DESIGN.md: están en marca/.
    env: { ...process.env, IMPECCABLE_CONTEXT_DIR: r.marca },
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
    maxTurns: maxTurnos(),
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
  /** Si se cortó por algo de afuera: saldo, clave, Anthropic saturado o un tope. */
  causa?: CausaCorte;
  /** Archivos que escribió o editó el agente. */
  escrituras?: number;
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
  const reg: Registro = { revisiones: 0, denegaciones: [], escrituras: 0 };
  const ac = new AbortController();
  o.signal?.addEventListener('abort', () => ac.abort(), { once: true });
  const consulta: Consulta = o.consulta ?? (p => query(p));
  const vistos = new Set<string>();
  let tokens = tokensVacios(), turnos = 0, costoSdk = 0, skillCargada = false, ok = false, resumen = '';
  let mensaje = 'La sesión de diseño terminó sin resultado.';
  let causa: CausaCorte | undefined;
  let errorApi: SDKAssistantMessageError | undefined;
  const cortar = (e: { causa: CausaCorte; mensaje: string } | null) => { if (e) { causa = e.causa; mensaje = e.mensaje; } return !!e; };
  try {
    for await (const m of consulta({ prompt: o.prompt, options: opcionesSesion(o.id, o.presupuestoUsd, reg, ac) })) {
      if (m.type === 'system' && m.subtype === 'init') {
        skillCargada = (m.skills ?? []).some(s => s === SKILL || s.endsWith(`:${SKILL}`));
        if (!skillCargada) o.alProgreso?.('Aviso: la skill de diseño no se cargó en la sesión.');
      } else if (m.type === 'assistant') {
        if (m.error) errorApi = m.error;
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
        else if (m.subtype === 'error_max_budget_usd') { causa = 'tope'; mensaje = `Se llegó al tope de ${o.presupuestoUsd} USD antes de terminar.`; }
        else if (m.subtype === 'error_max_turns') { causa = 'tope'; mensaje = 'El diseño se quedó sin turnos antes de terminar.'; }
        else {
          const texto = m.subtype === 'success' ? m.result : (m.errors ?? []).join(' ');
          if (!cortar(errorDeApi(errorApi)) && !cortar(errorDeTexto(texto ?? '')))
            mensaje = `La sesión de diseño falló: ${texto?.trim() || 'error desconocido'}.`;
        }
      }
    }
  } catch (e) {
    const texto = (e as Error).message ?? String(e);
    if (o.signal?.aborted) mensaje = 'Se canceló el diseño.';
    else if (!cortar(errorDeApi(errorApi)) && !cortar(errorDeTexto(texto))) mensaje = `No se pudo correr el diseño: ${texto.split('\n')[0]}`;
    ok = false;
  }
  return { ok, mensaje, turnos, revisiones: reg.revisiones, escrituras: reg.escrituras ?? 0, ...(ok || !causa ? {} : { causa }), tokens, costo_usd: costoUsd(tokens), costo_sdk_usd: costoSdk, skillCargada, denegaciones: reg.denegaciones, resumen };
}
