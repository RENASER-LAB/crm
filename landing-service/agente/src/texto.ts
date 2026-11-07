/**
 * Una respuesta JSON de Codex, sin herramientas: la usa el panel para proponer el cuestionario con la
 * suscripción de ChatGPT (LANDINGS_AUTH=chatgpt), donde no hay clave para la Responses API.
 * El hilo corre en una carpeta vacía, con sandbox de solo lectura, sin red ni búsqueda web, y con
 * salida estructurada (`--output-schema`).
 */
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { Codex, type Input, type ThreadOptions, type TurnOptions } from '@openai/codex-sdk';
import { codexHome, haySesionChatGPT, modoAuth, claveApi, estadoAuth, type ModoAuth } from './autenticacion.ts';
import { ERRORES_API, configBaseCodex, entornoCodex, errorDeTexto, esfuerzo, lineaUtil, modelo, type Esfuerzo } from './disenar.ts';

export { estadoAuth, modoAuth, haySesionChatGPT };

/** Un error de Codex en palabras simples; `causa` como en el informe del diseño. */
export class ErrorCodex extends Error {
  constructor(mensaje: string, readonly causa?: string) { super(mensaje); this.name = 'ErrorCodex'; }
}

export interface PedidoJson {
  /** Instrucciones de sistema (van como developer_instructions). */
  instrucciones: string;
  entrada: string;
  /** JSON Schema estricto de la respuesta. */
  esquema: Record<string, unknown>;
  /** Imágenes locales que el modelo mira junto a la entrada (van como `local_image`). */
  imagenes?: string[];
  /** Esfuerzo de razonamiento (por defecto, ESFUERZO). */
  esfuerzo?: Esfuerzo;
  signal?: AbortSignal;
}

/** Lo que hace falta de un hilo de Codex. Las pruebas lo reemplazan. */
export interface HiloTexto { run(input: Input, opciones?: TurnOptions): Promise<{ finalResponse: string }> }
export type CrearHiloTexto = (c: { codex: ConstructorParameters<typeof Codex>[0]; hilo: ThreadOptions }) => HiloTexto;

const crearHiloCodex: CrearHiloTexto = c => new Codex(c.codex).startThread(c.hilo);

/** Opciones de Codex para una respuesta sin herramientas. `apiKey` solo en modo apikey. */
export function opcionesTexto(instrucciones: string, carpeta: string, apiKey?: string) {
  return {
    codex: {
      ...(apiKey ? { apiKey } : {}),
      env: entornoCodex(codexHome()),
      config: { ...configBaseCodex(), developer_instructions: instrucciones, project_doc_max_bytes: 0 },
    },
    hilo: {
      model: modelo(), modelReasoningEffort: esfuerzo(), workingDirectory: carpeta, skipGitRepoCheck: true,
      sandboxMode: 'read-only', networkAccessEnabled: false, webSearchMode: 'disabled', approvalPolicy: 'never',
    } satisfies ThreadOptions,
  };
}

/**
 * Pide a Codex una respuesta que cumpla `esquema` y devuelve su texto (JSON). Lanza ErrorCodex con el
 * motivo en palabras simples (sesión de ChatGPT vencida, límite de la suscripción, modelo, etc.).
 */
export async function pedirJson(p: PedidoJson, op: { modo?: ModoAuth; crearHilo?: CrearHiloTexto } = {}): Promise<string> {
  const modo = op.modo ?? modoAuth();
  const apiKey = modo === 'apikey' ? claveApi() : undefined;
  if (!op.crearHilo) {
    if (modo === 'chatgpt' && !haySesionChatGPT()) throw new ErrorCodex(ERRORES_API.sin_sesion.mensaje, 'clave');
    if (modo === 'apikey' && !apiKey) throw new ErrorCodex(ERRORES_API.sin_clave.mensaje, 'clave');
  }
  const home = codexHome();
  fs.mkdirSync(home, { recursive: true });
  const carpeta = fs.mkdtempSync(path.join(os.tmpdir(), 'rn-texto-'));
  try {
    const opciones = opcionesTexto(p.instrucciones, carpeta, apiKey);
    if (p.esfuerzo) opciones.hilo.modelReasoningEffort = p.esfuerzo;
    const hilo = (op.crearHilo ?? crearHiloCodex)(opciones);
    const entrada: Input = p.imagenes?.length
      ? [{ type: 'text', text: p.entrada }, ...p.imagenes.map(path => ({ type: 'local_image' as const, path }))]
      : p.entrada;
    const r = await hilo.run(entrada, { outputSchema: p.esquema, ...(p.signal ? { signal: p.signal } : {}) });
    return r.finalResponse;
  } catch (e) {
    if (e instanceof ErrorCodex) throw e;
    const texto = (e as Error)?.message ?? String(e);
    const corte = errorDeTexto(texto, modelo(), modo);
    throw new ErrorCodex(corte?.mensaje ?? `La IA no pudo responder: ${lineaUtil(texto) || 'error desconocido'}.`, corte?.causa);
  } finally {
    fs.rmSync(carpeta, { recursive: true, force: true });
  }
}
