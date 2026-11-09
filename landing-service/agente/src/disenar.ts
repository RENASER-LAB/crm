/**
 * Sesión de Codex (OpenAI, @openai/codex-sdk) que diseña las páginas del evento.
 *
 * Codex corre como un agente con su propio sandbox: lee y escribe archivos y corre comandos en el sitio.
 * Lo que el SDK de Claude resolvía con `canUseTool` aquí se reparte así (ver specs/fase-2-agente-disenador.md §3):
 * - el sandbox `workspace-write` solo deja escribir en sitio/, trabajo/<id>/ y salida/;
 * - guardia.ts deshace al final lo que permisos.ts no permite (kit, otros eventos, datos del evento);
 * - la revisión cuenta sus rondas (revisar/cli.ts) y la sesión se corta al pasar el tope de pasos.
 * Se identifica con la suscripción de ChatGPT o con la clave de la API: ver autenticacion.ts (LANDINGS_AUTH).
 */
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { Codex, type CodexOptions, type ThreadEvent, type ThreadItem, type ThreadOptions, type TurnOptions } from '@openai/codex-sdk';
import type { CausaCorte } from '@rn/contratos';
import { MAX_REVISIONES } from './permisos.ts';
import { rutas } from './rutas.ts';
import { costoUsd, tokensDeUso, tokensVacios, type Tokens } from './costo.ts';
import { fotografiar, revisarGuardia } from './guardia.ts';
import { LIMITE_SUSCRIPCION, SESION_VENCIDA, SIN_SESION_CHATGPT, claveApi, codexHome, haySesionChatGPT, modoAuth, type ModoAuth } from './autenticacion.ts';

export { codexHome } from './autenticacion.ts';

export const MODELO_POR_DEFECTO = 'gpt-6.1-sol';
/** Modelo de OpenAI del diseño (MODELO). */
export const modelo = (valor = process.env.MODELO) => valor?.trim() || MODELO_POR_DEFECTO;
export const SKILL = 'impeccable';

/**
 * Cuánto razona el modelo (ESFUERZO). El razonamiento se cobra como salida, así que más alto es más caro.
 * No se ofrecen `ultra` ni `persistent`: delegan en subagentes y el costo se dispara.
 */
export const ESFUERZOS = ['minimal', 'low', 'medium', 'high', 'xhigh', 'max'] as const;
export type Esfuerzo = (typeof ESFUERZOS)[number];
export const esfuerzo = (valor = process.env.ESFUERZO): Esfuerzo =>
  (ESFUERZOS as readonly string[]).includes(valor ?? '') ? (valor as Esfuerzo) : 'medium';

/**
 * Tope de pasos de la sesión (MAX_PASOS): cada comando que corre o cada cambio de archivos que hace el agente.
 * Codex no tiene un tope de turnos como el SDK de Claude: al pasarlo, la sesión se corta.
 */
export const maxPasos = (valor = process.env.MAX_PASOS) => {
  const n = Number(valor);
  return Number.isInteger(n) && n >= 20 && n <= 400 ? n : 120;
};

/**
 * Sandbox de los comandos (RN_SANDBOX). `workspace-write` (por defecto) usa bubblewrap; si el contenedor no lo
 * deja (Docker sin espacios de nombres de usuario), `danger-full-access`: el contenedor hace de sandbox y la
 * guardia de archivos sigue deshaciendo lo que no se permite.
 */
export const sandbox = (valor = process.env.RN_SANDBOX): NonNullable<ThreadOptions['sandboxMode']> =>
  valor === 'danger-full-access' ? 'danger-full-access' : 'workspace-write';

/** Secciones de KIT.md que el agente no necesita (son de coordinación, del panel o del editor). */
const KIT_SIN = ['Quién toca qué', 'Modos de generación del panel', 'Editor visual'];

/** KIT.md sin las secciones que no usa el agente. */
export function kitParaAgente(texto: string): string {
  return texto.split(/\n(?=## )/).filter(b => !KIT_SIN.some(t => b.startsWith(`## ${t}`))).join('\n').trim();
}

/**
 * Instrucciones fijas de la sesión: prompt-sistema.md, el contrato del kit y el contexto de la marca
 * (marca/PRODUCT.md y marca/DESIGN.md). Van ya leídos para que el agente no gaste pasos abriéndolos.
 * Codex las recibe como `developer_instructions` (se suman a las suyas, como el `append` del SDK de Claude).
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

type Corte = { causa: CausaCorte; mensaje: string };
const REINTENTAR = 'Espera unos minutos y toca «Intentar de nuevo»: se sigue desde donde quedó.';

/** Errores de la API de OpenAI, en palabras simples. */
export const ERRORES_API = {
  sin_saldo: { causa: 'sin_saldo', mensaje: 'Sin saldo en OpenAI: la cuenta se quedó sin créditos o llegó a su tope de gasto. Recarga en platform.openai.com (Billing) y toca «Intentar de nuevo»: se sigue desde donde quedó.' },
  clave: { causa: 'clave', mensaje: 'La clave de OpenAI no funciona: revisa OPENAI_API_KEY en el .env del servidor.' },
  sin_clave: { causa: 'clave', mensaje: 'Falta la clave de OpenAI: pon OPENAI_API_KEY en el .env del servidor o inicia sesión con ChatGPT en el generador (deploy/landings.md).' },
  sin_sesion: { causa: 'clave', mensaje: SIN_SESION_CHATGPT },
  sesion_vencida: { causa: 'clave', mensaje: SESION_VENCIDA },
  limite_suscripcion: { causa: 'saturado', mensaje: LIMITE_SUSCRIPCION },
  cuenta: { causa: 'clave', mensaje: 'La cuenta u organización de OpenAI está desactivada o no tiene permiso: revísala en platform.openai.com.' },
  limite: { causa: 'saturado', mensaje: `OpenAI frenó las llamadas por el límite de uso de la cuenta. ${REINTENTAR}` },
  saturado: { causa: 'saturado', mensaje: `OpenAI está saturado o tuvo un error de su lado. ${REINTENTAR}` },
} satisfies Record<string, Corte>;

/** Un error de OpenAI (por su texto: Codex no trae el tipo) en palabras simples, o null si no es de la API. */
export function errorDeTexto(texto: string, nombreModelo = modelo(), modo: ModoAuth = 'apikey'): Corte | null {
  if (modo === 'chatgpt') {
    // Con la suscripción: la sesión de ChatGPT venció o no está, o se llegó al límite del plan.
    if (/could not be refreshed|refresh token|sign in again|log ?out and sign in|not logged in|token_expired|token.{0,20}(expired|revoked|invalid)/i.test(texto)) return ERRORES_API.sesion_vencida;
    if (/usage limit|usage_limit_reached|hit your usage/i.test(texto)) return ERRORES_API.limite_suscripcion;
    if (/\b401\b|unauthori[sz]ed/i.test(texto)) return ERRORES_API.sesion_vencida;
  }
  if (/insufficient_quota|exceeded your current quota|quota exceeded|billing_hard_limit|check your plan and billing|billing details/i.test(texto)) return ERRORES_API.sin_saldo;
  if (/model.{0,60}(does not exist|not found|not supported|do not have access|not available)|model_not_found|unsupported model/i.test(texto))
    return { causa: 'clave', mensaje: `El modelo ${nombreModelo} no está disponible para esta cuenta de OpenAI. Revisa MODELO en el .env del servidor.` };
  if (/account.{0,30}(deactivated|disabled|suspended)|organization.{0,30}(deactivated|disabled|suspended)|\b403\b|forbidden/i.test(texto)) return ERRORES_API.cuenta;
  if (/\b401\b|unauthori[sz]ed|invalid.{0,20}api.?key|incorrect api key|invalid_api_key|missing.{0,20}api.?key|no api key/i.test(texto)) return ERRORES_API.clave;
  if (/rate.?limit|\b429\b|too many requests/i.test(texto)) return ERRORES_API.limite;
  if (/overloaded|server_error|service unavailable|internal server error|bad gateway|gateway time-?out|\b(500|502|503|504)\b/i.test(texto)) return ERRORES_API.saturado;
  return null;
}

/** Variables que no pasan al agente: claves y contraseñas (OPENAI_API_KEY va aparte, como CODEX_API_KEY). */
const SECRETO = /KEY|SECRET|TOKEN|PASSWORD|PASS\b|CLAVE|CREDENCIAL/i;

/** Copia la skill de diseño (.claude/skills/impeccable) a CODEX_HOME/skills, donde Codex la busca. */
export function prepararSkill(home = codexHome()): boolean {
  const origen = path.join(rutas('x').raiz, '.claude/skills', SKILL);
  const destino = path.join(home, 'skills', SKILL);
  // Codex no arranca si CODEX_HOME no existe.
  fs.mkdirSync(home, { recursive: true });
  if (!fs.existsSync(path.join(origen, 'SKILL.md'))) return false;
  try {
    fs.rmSync(destino, { recursive: true, force: true });
    fs.cpSync(origen, destino, { recursive: true, dereference: true });
    return fs.existsSync(path.join(destino, 'SKILL.md'));
  } catch { return false; }
}

export interface ConfigSesion { codex: CodexOptions; hilo: ThreadOptions }

/**
 * El entorno de `codex exec`: el del proceso sin claves ni contraseñas, con CODEX_HOME. El SDK no hereda nada más,
 * así que ni OPENAI_API_KEY ni CODEX_API_KEY llegan a Codex: la clave solo va si se pasa `apiKey` (modo apikey).
 */
export function entornoCodex(home = codexHome(), extra: Record<string, string> = {}): Record<string, string> {
  const env: Record<string, string> = {};
  for (const [k, v] of Object.entries(process.env)) if (v !== undefined && !SECRETO.test(k)) env[k] = v;
  return Object.assign(env, { CODEX_HOME: home }, extra);
}

/** Configuración de Codex común al diseño y al cuestionario. */
export const configBaseCodex = () => ({
  // La sesión de ChatGPT va en CODEX_HOME/auth.json (en el contenedor no hay llavero del sistema).
  cli_auth_credentials_store: 'file',
  // Nada de subagentes, imágenes generadas, navegador ni plugins: cuestan y no hacen falta.
  features: { multi_agent: false, image_generation: false, browser_use: false, computer_use: false, in_app_browser: false, apps: false, plugins: false, hooks: false, memories: false },
});

/** Opciones de Codex y del hilo: ver specs/fase-2-agente-disenador.md §3. En modo chatgpt, `apiKey` no se pasa. */
export function opcionesSesion(id: string, extra: { apiKey?: string; contadorRevisiones?: string } = {}): ConfigSesion {
  const r = rutas(id);
  const env = entornoCodex(codexHome(), {
    // La skill de diseño busca PRODUCT.md y DESIGN.md: están en marca/.
    IMPECCABLE_CONTEXT_DIR: r.marca,
    RN_MAX_REVISIONES: String(MAX_REVISIONES),
    ...(extra.contadorRevisiones ? { RN_REVISIONES_ARCHIVO: extra.contadorRevisiones } : {}),
  });
  return {
    codex: {
      ...(extra.apiKey ? { apiKey: extra.apiKey } : {}),
      env,
      config: {
        ...configBaseCodex(),
        developer_instructions: promptSistema(),
        // Las instrucciones ya van completas: sin AGENTS.md del sitio (son de desarrollo de Astro).
        project_doc_max_bytes: 0,
      },
    },
    hilo: {
      model: modelo(),
      modelReasoningEffort: esfuerzo(),
      workingDirectory: r.sitio,
      skipGitRepoCheck: true,
      sandboxMode: sandbox(),
      // Escribe en el sitio (cwd) y en estas carpetas: la revisión deja capturas en trabajo/<id>/ y exportar, salida/.
      additionalDirectories: [r.trabajo, path.dirname(r.salida)],
      // La revisión levanta un servidor local y Chromium pide Google Fonts: los comandos necesitan red.
      networkAccessEnabled: true,
      webSearchMode: 'disabled',
      approvalPolicy: 'never',
    },
  };
}

export interface ResultadoDiseno {
  ok: boolean;
  /** En palabras simples. */
  mensaje: string;
  /** Pasos de la sesión (comandos y cambios de archivos). */
  turnos: number;
  revisiones: number;
  /** Si se cortó por algo de afuera: saldo, clave, OpenAI saturado o un tope. */
  causa?: CausaCorte;
  /** Archivos que escribió o editó el agente en la carpeta del evento. */
  escrituras?: number;
  tokens: Tokens;
  /** Estimado con los precios de costo.ts (Codex no informa el costo). 0 con la suscripción de ChatGPT. */
  costo_usd: number;
  /** Costo informado por el SDK. Codex no lo da: queda en 0. */
  costo_sdk_usd: number;
  skillCargada: boolean;
  /** Lo que el agente hizo y no podía (se deshizo) o que se le negó. */
  denegaciones: string[];
  resumen: string;
  /** Id del hilo de Codex (para buscarlo en CODEX_HOME/sessions). */
  hilo?: string;
}

/** Lo que hace falta de un hilo de Codex. Las pruebas lo reemplazan. */
export interface HiloDiseno { runStreamed(input: string, opciones?: TurnOptions): Promise<{ events: AsyncGenerator<ThreadEvent> }> }
export type CrearHilo = (c: ConfigSesion) => HiloDiseno;

export interface OpcionesDiseno {
  id: string;
  prompt: string;
  presupuestoUsd: number;
  signal?: AbortSignal;
  alProgreso?: (texto: string) => void;
  /** Para pruebas: reemplaza a Codex. */
  crearHilo?: CrearHilo;
  /** Para pruebas: la clave (por defecto, OPENAI_API_KEY). Solo se usa en modo apikey. */
  apiKey?: string;
  /** Para pruebas: el modo de autenticación (por defecto, modoAuth()). */
  modo?: ModoAuth;
}

const enEvento = (ruta: string) => ruta.split('/src/eventos/')[1]?.split('/').slice(1).join('/') || null;

/** Qué está haciendo el agente, para el panel. */
export function describir(item: ThreadItem): string | null {
  if (item.type === 'file_change') {
    const c = item.changes[0];
    if (!c) return null;
    const f = enEvento(c.path);
    return c.kind === 'add' ? `Escribiendo ${f ?? 'un archivo'}` : c.kind === 'update' ? `Ajustando ${f ?? 'un archivo'}` : null;
  }
  if (item.type === 'command_execution') {
    const cmd = item.command;
    if (/npm run revisar\b/.test(cmd)) return 'Revisando que todo funcione';
    if (/npm run exportar\b/.test(cmd)) return 'Compilando las páginas';
    if (/npm run capturar\b/.test(cmd)) return 'Mirando capturas';
    if (/impeccable/.test(cmd)) return 'Usando la skill de diseño';
    return null;
  }
  return null;
}

/** La primera línea que dice algo de un error de Codex (sin sus avisos «WARNING:» ni el prefijo del SDK). */
export const lineaUtil = (texto: string) =>
  texto.replace(/^Codex Exec exited with [^:]*:\s*/, '').split('\n').map(l => l.trim()).find(l => l && !/^WARNING:/i.test(l)) ?? '';

const crearHiloCodex: CrearHilo = c => new Codex(c.codex).startThread(c.hilo);

export async function disenar(o: OpcionesDiseno): Promise<ResultadoDiseno> {
  const r = rutas(o.id);
  const modo = o.modo ?? modoAuth();
  // Con la suscripción de ChatGPT no se pasa ninguna clave: CODEX_API_KEY ganaría sobre la sesión de auth.json.
  const apiKey = modo === 'apikey' ? o.apiKey ?? claveApi() : undefined;
  let tokens = tokensVacios(), pasos = 0, ok = false, resumen = '', hilo: string | undefined;
  let mensaje = 'La sesión de diseño terminó sin resultado.';
  let causa: CausaCorte | undefined;
  let porTope = false;
  const denegaciones: string[] = [];
  const base = { revisiones: 0, escrituras: 0, costo_sdk_usd: 0, skillCargada: false, denegaciones, resumen: '', turnos: 0, tokens, costo_usd: 0 };
  if (!o.crearHilo) {
    if (modo === 'apikey' && !apiKey) return { ...base, ok: false, ...ERRORES_API.sin_clave };
    if (modo === 'chatgpt' && !haySesionChatGPT()) return { ...base, ok: false, ...ERRORES_API.sin_sesion };
  }

  const skillCargada = prepararSkill();
  if (!skillCargada) o.alProgreso?.('Aviso: la skill de diseño no se cargó en la sesión.');
  const contador = path.join(r.trabajo, 'revisiones-sesion.txt');
  fs.mkdirSync(r.trabajo, { recursive: true });
  fs.writeFileSync(contador, '0');
  const foto = fotografiar(o.id);
  const tope = maxPasos();

  const ac = new AbortController();
  const alAbortar = () => ac.abort();
  o.signal?.addEventListener('abort', alAbortar, { once: true });
  const cortar = (e: Corte | null) => { if (e) { causa = e.causa; mensaje = e.mensaje; } return !!e; };
  let yaFallo = false;
  const fallo = (texto: string, prefijo: string) => {
    if (yaFallo) return;
    yaFallo = true;
    if (!cortar(errorDeTexto(texto, modelo(), modo))) mensaje = `${prefijo}: ${lineaUtil(texto) || 'error desconocido'}.`;
  };
  try {
    const t = (o.crearHilo ?? crearHiloCodex)(opcionesSesion(o.id, { apiKey, contadorRevisiones: contador }));
    const { events } = await t.runStreamed(o.prompt, { signal: ac.signal });
    for await (const ev of events) {
      if (ev.type === 'thread.started') hilo = ev.thread_id;
      else if (ev.type === 'item.started') {
        const txt = describir(ev.item);
        if (txt) o.alProgreso?.(txt);
      } else if (ev.type === 'item.completed') {
        const it = ev.item;
        if (it.type === 'agent_message') resumen = it.text;
        if (it.type === 'file_change' && it.status === 'completed') { const txt = describir(it); if (txt) o.alProgreso?.(txt); }
        if (it.type === 'command_execution' || it.type === 'file_change' || it.type === 'mcp_tool_call' || it.type === 'web_search') {
          pasos++;
          if (pasos >= tope) { porTope = true; ac.abort(); break; }
        }
      } else if (ev.type === 'turn.completed') {
        tokens = tokensDeUso(ev.usage);
        ok = true;
        mensaje = 'Diseño terminado.';
      } else if (ev.type === 'turn.failed') { fallo(ev.error.message, 'La sesión de diseño falló'); }
      else if (ev.type === 'error') { fallo(ev.message, 'La sesión de diseño falló'); }
    }
  } catch (e) {
    const texto = (e as Error).message ?? String(e);
    if (!porTope && o.signal?.aborted) mensaje = 'Se canceló el diseño.';
    // Si Codex ya dijo por qué falló (turn.failed), su salida con código 1 no agrega nada.
    else if (!porTope) fallo(texto, 'No se pudo correr el diseño');
    ok = false;
  } finally {
    o.signal?.removeEventListener('abort', alAbortar);
  }
  if (porTope) { ok = false; causa = 'tope'; mensaje = `El diseño llegó al tope de ${tope} pasos antes de terminar.`; }

  // Lo que el agente no podía tocar se deshace, terminara bien o no.
  const g = revisarGuardia(o.id, foto);
  denegaciones.push(...g.revertidos.map(f => `Se deshizo un cambio fuera de su carpeta: ${f}`));
  denegaciones.push(...g.sinRevertir.map(f => `Cambió un archivo fuera de su carpeta y no se pudo deshacer: ${f}`));
  const revisiones = Number(fs.readFileSync(contador, 'utf8')) || 0;
  fs.rmSync(contador, { force: true });

  // Con la suscripción de ChatGPT no se paga por uso: el costo queda en 0 (los tokens sí se informan).
  const costo = modo === 'chatgpt' ? 0 : costoUsd(tokens);
  // Codex solo informa el uso al final del turno: el presupuesto no puede cortar a mitad. Se avisa si se pasó.
  if (ok && costo > o.presupuestoUsd) denegaciones.push(`El diseño costó ~${costo} USD, más que el presupuesto de ${o.presupuestoUsd} USD.`);
  return {
    ok, mensaje, turnos: pasos, revisiones, escrituras: g.escrituras, ...(ok || !causa ? {} : { causa }),
    tokens, costo_usd: costo, costo_sdk_usd: 0, skillCargada, denegaciones, resumen, ...(hilo ? { hilo } : {}),
  };
}
