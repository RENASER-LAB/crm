/**
 * Cómo se identifica el generador ante OpenAI (LANDINGS_AUTH):
 * - `chatgpt`: con la suscripción de ChatGPT, como «Sign in with ChatGPT» de Codex. Usa la sesión guardada en
 *   CODEX_HOME/auth.json (la deja `codex login`; ver deploy/landings.md). Codex renueva los tokens y reescribe
 *   ese archivo: CODEX_HOME tiene que ser una carpeta persistente y con permiso de escritura.
 * - `apikey`: con la clave de la API (OPENAI_API_KEY), que se paga por uso.
 * Sin LANDINGS_AUTH: `chatgpt` si hay una sesión de ChatGPT en CODEX_HOME/auth.json; si no, `apikey`.
 *
 * Lo que hace el binario de Codex (probado con @openai/codex-sdk 0.167.0):
 * - CODEX_API_KEY en el entorno de `codex exec` (el SDK lo pone cuando recibe `apiKey`) gana sobre auth.json:
 *   con una clave a mano, la suscripción no se usa. Por eso en modo chatgpt no se le pasa ninguna clave.
 * - OPENAI_API_KEY en el entorno no la usa `codex exec`; igual no se le pasa (el agente filtra las claves).
 * - No se pone `forced_login_method = "chatgpt"`: si por error llegara una clave, Codex «cierra la sesión» y
 *   BORRA auth.json. Sin clave en el entorno no hace falta.
 */
import fs from 'node:fs';
import path from 'node:path';
import { rutas } from './rutas.ts';

export type ModoAuth = 'chatgpt' | 'apikey';
export const MODOS_AUTH: readonly ModoAuth[] = ['chatgpt', 'apikey'];

/** Carpeta de Codex (RN_CODEX_HOME, por defecto trabajo/_codex): su sesión, configuración, sesiones y la skill de diseño. */
export const codexHome = () => process.env.RN_CODEX_HOME ? path.resolve(process.env.RN_CODEX_HOME) : path.join(rutas('x').raiz, 'trabajo', '_codex');

/** El archivo donde Codex guarda la sesión de ChatGPT. */
export const archivoSesion = (home = codexHome()) => path.join(home, 'auth.json');

/** ¿Hay una sesión de ChatGPT guardada (no una clave de API guardada con `codex login --with-api-key`)? */
export function haySesionChatGPT(home = codexHome()): boolean {
  try {
    const a = JSON.parse(fs.readFileSync(archivoSesion(home), 'utf8')) as { auth_mode?: string; tokens?: { refresh_token?: string; access_token?: string } | null };
    if (a.auth_mode && !/chatgpt/i.test(a.auth_mode)) return false;
    return !!(a.tokens?.refresh_token || a.tokens?.access_token);
  } catch { return false; }
}

/** El modo de autenticación: LANDINGS_AUTH, o el que corresponda a lo que hay en CODEX_HOME. */
export function modoAuth(valor = process.env.LANDINGS_AUTH, home = codexHome()): ModoAuth {
  const v = valor?.trim().toLowerCase();
  if (v === 'chatgpt' || v === 'apikey') return v;
  return haySesionChatGPT(home) ? 'chatgpt' : 'apikey';
}

/** La clave de la API de OpenAI del entorno, si hay. */
export const claveApi = () => process.env.OPENAI_API_KEY?.trim() || process.env.CODEX_API_KEY?.trim() || undefined;

export const SIN_SESION_CHATGPT = 'Falta iniciar sesión con ChatGPT en el generador: copia el auth.json de `codex login` al servidor (deploy/landings.md, «Suscripción de ChatGPT») y toca «Intentar de nuevo».';
export const SESION_VENCIDA = 'La sesión de ChatGPT del generador venció o se cerró: falta iniciar sesión con ChatGPT en el generador otra vez (deploy/landings.md, «Suscripción de ChatGPT»). Luego toca «Intentar de nuevo».';
export const LIMITE_SUSCRIPCION = 'Se llegó al límite de uso de la suscripción de ChatGPT. Espera a que se renueve (el uso de Codex se ve en la configuración de chatgpt.com) y toca «Intentar de nuevo»: se sigue desde donde quedó.';

/** Para el panel: con qué se identifica la IA y si está lista. */
export function estadoAuth(): { modo: ModoAuth; lista: boolean; mensaje: string | null } {
  const modo = modoAuth();
  if (modo === 'chatgpt') return haySesionChatGPT() ? { modo, lista: true, mensaje: null } : { modo, lista: false, mensaje: SIN_SESION_CHATGPT };
  return claveApi() ? { modo, lista: true, mensaje: null } : { modo, lista: false, mensaje: 'Falta la clave de OpenAI (OPENAI_API_KEY) o iniciar sesión con ChatGPT en el generador (deploy/landings.md).' };
}
